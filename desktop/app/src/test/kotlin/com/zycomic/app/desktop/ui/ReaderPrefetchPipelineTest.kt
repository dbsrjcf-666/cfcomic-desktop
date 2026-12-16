package com.zycomic.app.desktop.ui

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.net.InetSocketAddress
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 整章预取的下载管线（本地假服务端，不联网）。
 *
 * 断言的是「预取只落字节、不解码」这条路径真的把每一页都写进了磁盘缓存，
 * 单页失败也不会把整条队列卡死。
 */
class ReaderPrefetchPipelineTest {

    private var server: HttpServer? = null

    private fun startServer(): String {
        val png = tinyPng()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            if (ex.requestURI.path.contains("boom")) {
                ex.sendResponseHeaders(500, -1)
                ex.close()
            } else {
                ex.responseHeaders.add("Content-Type", "image/png")
                ex.sendResponseHeaders(200, png.size.toLong())
                ex.responseBody.use { it.write(png) }
            }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    /** 1×1 真 PNG：图片管道会校验魔数并解密，假字节过不了。 */
    private fun tinyPng(): ByteArray {
        val image = java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, 0xFFFF00FF.toInt())
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    @After
    fun tearDown() {
        server?.stop(0)
        ReaderPrefetcher.cancel()
        // 测试写进的是真实缓存目录，收尾删掉，别污染用户的图片缓存
        written.forEach { ImageDiskCache.remove(it) }
        written.clear()
    }

    private val written = mutableListOf<String>()

    @Test
    fun `预取把所有页写进磁盘缓存`() = runBlocking {
        val base = startServer()
        // 用一次性前缀避免和真实缓存混淆
        val tag = UUID.randomUUID().toString().take(8)
        val urls = (1..6).map { "$base/$tag-$it.jpg" }
        written += urls

        val scope = CoroutineScope(Dispatchers.Default)
        val job = ReaderPrefetcher.start(urls, scope) ?: error("应该排队")
        assertEquals(6, ReaderPrefetcher.total)
        assertEqualsEventually(6) { urls.count { ImageDiskCache.has(it) } }
        withTimeout(20_000) { job.join() }

        assertTrue(urls.all { ImageDiskCache.has(it) }, "全部页面都应落盘")
    }

    @Test
    fun `单页失败不影响其它页`() = runBlocking {
        val base = startServer()
        val tag = UUID.randomUUID().toString().take(8)
        val good = (1..3).map { "$base/$tag-ok$it.jpg" }
        val bad = "$base/$tag-boom.jpg"
        written += good + bad

        val scope = CoroutineScope(Dispatchers.Default)
        val job = ReaderPrefetcher.start(good + bad, scope) ?: error("应该排队")
        assertEqualsEventually(3) { good.count { ImageDiskCache.has(it) } }
        withTimeout(20_000) { job.join() }

        assertTrue(good.all { ImageDiskCache.has(it) }, "好页应全部落盘")
        assertTrue(!ImageDiskCache.has(bad), "失败页不该写进缓存")
        assertTrue(!ReaderPrefetcher.running, "队列结束后不该还在运行")
    }

    /** 轮询等待条件成立（避免依赖固定 sleep）。 */
    private suspend fun assertEqualsEventually(expected: Int, actual: () -> Int) {
        withTimeout(20_000) {
            while (actual() < expected) delay(80)
        }
    }
}
