package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ReaderFilter
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 阅读器收尾功能：保存当前页、滤镜（黑白/反色）、翻页动画开关、双页跨页匹配。
 */
@OptIn(ExperimentalTestApi::class)
class ReaderPolishTest {

    private fun newState(dir: Path = Files.createTempDirectory("zy-reader-polish")): AppState =
        AppState(LibraryStore(dir.resolve("library.db")))

    private fun reader(pages: List<String>, startPage: Int = 0) = Screen.Reader(
        mangaId = "p1",
        mangaTitle = "测试/漫画:1",
        coverUrl = "",
        chapterId = "c1",
        chapterName = "第1话",
        pages = pages,
        startPage = startPage,
    )

    /** 写一张真的 png 到临时目录：宽高比可用来触发跨页匹配。 */
    private fun pngFile(dir: Path, name: String, width: Int, height: Int): String {
        val image = java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val file = dir.resolve(name)
        javax.imageio.ImageIO.write(image, "png", file.toFile())
        return file.toUri().toString()
    }

    @After
    fun tearDown() {
        ImageAspectCache.clear()
    }

    @Test
    fun `滤镜循环切换并持久化`() {
        val store = LibraryStore(Files.createTempDirectory("zy-filter").resolve("library.db"))
        val state = AppState(store)
        assertEquals(ReaderFilter.NORMAL, state.readerFilter)

        state.cycleReaderFilter()
        assertEquals(ReaderFilter.GRAYSCALE, state.readerFilter)
        state.cycleReaderFilter()
        assertEquals(ReaderFilter.INVERT, state.readerFilter)
        state.cycleReaderFilter()
        assertEquals(ReaderFilter.NORMAL, state.readerFilter)

        state.switchReaderFilter(ReaderFilter.INVERT)
        assertEquals(ReaderFilter.INVERT, AppState(store).readerFilter, "滤镜要跨重启保持")
    }

    @Test
    fun `翻页动画默认开启且可关掉并持久化`() {
        val store = LibraryStore(Files.createTempDirectory("zy-anim").resolve("library.db"))
        val state = AppState(store)
        assertTrue(state.readerPageAnimation)

        state.switchReaderPageAnimation(false)
        assertFalse(AppState(store).readerPageAnimation)
    }

    @Test
    fun `保存当前页图片到指定目录并清理非法字符`() = runBlocking {
        val sourceDir = Files.createTempDirectory("zy-save-src")
        val saveDir = Files.createTempDirectory("zy-save-dst")
        val pageUrl = pngFile(sourceDir, "page1.png", 8, 12)
        val state = newState()

        val saved = state.saveReaderPage(reader(listOf(pageUrl)), 0, saveDir)
        assertNotNull(saved, "本地页应该能保存")
        val file = Path.of(saved)
        assertTrue(Files.exists(file))
        assertEquals("png", file.fileName.toString().substringAfterLast('.', ""), "按魔数认出是 png")
        assertTrue(file.parent.fileName.toString().contains("测试_漫画_1"), "书名里的 / : 要换成安全字符：$saved")
        assertTrue(file.fileName.toString().contains("第1话_1"), "文件名应带章节与页码：$saved")
    }

    @Test
    fun `取不到图片时保存返回 null`() = runBlocking {
        val state = newState()
        val saved = state.saveReaderPage(
            reader(listOf("file:///nonexistent/1.png")),
            0,
            Files.createTempDirectory("zy-save-fail"),
        )
        assertEquals(null, saved)
    }

    @Test
    fun `跨页匹配让横版页独占一屏`() {
        val pages = (1..4).map { "p$it" }
        val aspects = mapOf("p2" to 1.6f)
        assertEquals(
            listOf(listOf(0), listOf(1), listOf(2, 3)),
            buildDoubleScreens(pages) { aspects[it] },
        )
    }

    @Test
    fun `没有宽高信息时按两页一屏`() {
        val pages = (1..5).map { "p$it" }
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3), listOf(4)),
            buildDoubleScreens(pages) { null },
        )
    }

    @Test
    fun `顶栏滤镜按钮点了会切到黑白`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader((1..3).map { "file:///nonexistent/p$it.png" })) } }
        waitForIdle()

        onNodeWithContentDescription("滤镜：原图（点击切换）").performClick()
        waitForIdle()

        assertEquals(ReaderFilter.GRAYSCALE, state.readerFilter)
        onNodeWithContentDescription("滤镜：黑白（点击切换）").assertExists()
    }

    @Test
    fun `保存失败会弹出提示`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader(listOf("file:///nonexistent/p1.png"))) } }
        waitForIdle()

        onNodeWithContentDescription("保存当前页图片").performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag("reader-toast").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("保存失败", substring = true).assertExists()
    }

    @Test
    fun `双页模式下横版页加载后自动整幅显示`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-spread")
        val wide = pngFile(dir, "wide.png", 60, 30)
        val state = newState()
        state.switchReaderMode(ReaderMode.PAGED)
        if (!state.doublePage) state.switchDoublePage()

        setContent {
            MaterialTheme { ReaderScreen(state, reader(listOf(wide, "file:///nonexistent/2.png"))) }
        }
        // 横版图解码出宽高后独占一屏，图片的无障碍描述变成「第 1 / 2 页」
        waitUntil(timeoutMillis = 15_000) {
            onAllNodesWithContentDescription("第 1 / 2 页").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithContentDescription("第 1 / 2 页").assertExists()
    }
}
