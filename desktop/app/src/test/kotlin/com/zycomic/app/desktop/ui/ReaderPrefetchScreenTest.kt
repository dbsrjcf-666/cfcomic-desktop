package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.sun.net.httpserver.HttpServer
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.Screen
import com.zycomic.app.storage.LibraryStore
import org.junit.After
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.UUID
import kotlin.test.assertTrue

/**
 * 阅读器接线：打开章节后应当自动把「当前页之后的所有图片」写进磁盘缓存。
 *
 * 这里跑真实的 [ReaderScreen]，图片来自本地假服务端；断言的是缓存文件真的出现了，
 * 也就是「下次翻到这一页不用再等下载」这件事成立。
 */
@OptIn(ExperimentalTestApi::class)
class ReaderPrefetchScreenTest {

    private var server: HttpServer? = null
    private val written = mutableListOf<String>()

    private fun startServer(): String {
        val png = java.awt.image.BufferedImage(3, 3, java.awt.image.BufferedImage.TYPE_INT_RGB).let { img ->
            val out = java.io.ByteArrayOutputStream()
            javax.imageio.ImageIO.write(img, "png", out)
            out.toByteArray()
        }
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, png.size.toLong())
            ex.responseBody.use { it.write(png) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @After
    fun tearDown() {
        server?.stop(0)
        ReaderPrefetcher.cancel()
        written.forEach { ImageDiskCache.remove(it) }
        written.clear()
    }

    @Test
    fun `打开章节后自动预取整章图片`() = runComposeUiTest {
        val base = startServer()
        val tag = UUID.randomUUID().toString().take(8)
        val urls = (1..6).map { "$base/$tag-$it.png" }
        written += urls

        val dir = Files.createTempDirectory("zy-reader-prefetch")
        val state = AppState(LibraryStore(dir.resolve("library.db")))
        assertTrue(state.readerPreloadChapter, "预加载应默认开启")

        val reader = Screen.Reader(
            mangaId = "manga-$tag",
            mangaTitle = "测试漫画",
            coverUrl = "",
            chapterId = "chapter-$tag",
            chapterName = "第 1 话",
            pages = urls,
            startPage = 0,
        )

        setContent {
            MaterialTheme { ReaderScreen(state, reader) }
        }

        waitUntil(timeoutMillis = 30_000) { urls.all { ImageDiskCache.has(it) } }
        assertTrue(urls.all { ImageDiskCache.has(it) }, "整章都应落盘")
    }
}
