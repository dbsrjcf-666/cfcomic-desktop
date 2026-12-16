package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.sun.net.httpserver.HttpServer
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.Screen
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 下一话预热 + 底部状态栏。
 *
 * 预热走的是 [NextChapterPrefetcher]，只取前 N 页；状态栏把进度显示出来，
 * 这样沉浸模式（顶栏隐藏）也能看到。
 */
@OptIn(ExperimentalTestApi::class)
class NextChapterPrefetchTest {

    private var server: HttpServer? = null
    private val written = mutableListOf<String>()

    private fun png(): ByteArray {
        val image = java.awt.image.BufferedImage(3, 3, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    private fun startServer(): String {
        val bytes = png()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @After
    fun tearDown() {
        server?.stop(0)
        ReaderPrefetcher.cancel()
        NextChapterPrefetcher.cancel()
        written.forEach { ImageDiskCache.remove(it) }
        written.clear()
    }

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-next-chapter")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `预热只取前 N 页并落盘`() = runBlocking {
        val base = startServer()
        val tag = UUID.randomUUID().toString().take(8)
        val urls = (1..15).map { "$base/$tag-$it.png" }
        written += urls

        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val job = NextChapterPrefetcher.start(urls, scope) ?: error("应该排队")
        assertEquals(NextChapterPrefetcher.DEFAULT_LIMIT, NextChapterPrefetcher.total)
        kotlinx.coroutines.withTimeout(30_000) { job.join() }

        val cached = urls.filter { ImageDiskCache.has(it) }
        assertEquals(NextChapterPrefetcher.DEFAULT_LIMIT, cached.size, "只该取前 10 页")
        assertTrue(urls.last() !in cached, "第 15 页不该被预热")
    }

    @Test
    fun `状态栏显示预加载进度`() = runComposeUiTest {
        val state = newState()
        NextChapterPrefetcher.start(
            listOf("https://example.invalid/a.jpg"),
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default),
        )

        setContent { MaterialTheme { AppStatusBar(state) } }

        onNodeWithTag("app-status-bar").assertIsDisplayed()
        // 左上角永远是「源 · 线路」摘要
        onNodeWithText("漫蛙", substring = true).assertIsDisplayed()
    }

    @Test
    fun `读到末尾才预热下一话`() = runComposeUiTest {
        val base = startServer()
        val tag = UUID.randomUUID().toString().take(8)
        val currentPages = (1..4).map { "$base/$tag-cur$it.png" }
        val nextPages = (1..3).map { "$base/$tag-next$it.png" }
        written += currentPages + nextPages

        val state = newState()
        // 源不可用时不联网取页表，直接给空；这里只验证「触发时机」，用 fake 页表替换
        state.peekPagesForTest = { nextPages }

        val reader = Screen.Reader(
            mangaId = "m-$tag",
            mangaTitle = "测试漫画",
            coverUrl = "",
            chapterId = "c-$tag",
            chapterName = "第 1 话",
            pages = currentPages,
            startPage = 0,
            nextChapterId = "next-$tag",
        )

        setContent { MaterialTheme { ReaderScreen(state, reader) } }

        // 还没读到末尾：下一话不该开始下载
        waitForIdle()
        assertTrue(nextPages.none { ImageDiskCache.has(it) }, "刚打开就预热太早了")

        // 跳到最后一页 → 触发预热
        state.sendReaderCommand(com.zycomic.app.desktop.ReaderCommand.END)
        waitUntil(timeoutMillis = 30_000) { nextPages.all { ImageDiskCache.has(it) } }
        assertTrue(nextPages.all { ImageDiskCache.has(it) }, "末尾应预热下一话")
    }
}
