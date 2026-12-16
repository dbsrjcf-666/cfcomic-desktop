package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import com.zycomic.app.desktop.SourceChapterPages
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import org.junit.After
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** 条漫自动滚动：顶栏开关、实际滚动、空格/单击暂停恢复、切章切模式重置、到底停住不翻章。 */
@OptIn(ExperimentalTestApi::class)
class ReaderAutoScrollUiTest {

    // Compose 桌面默认 doubleTapTimeoutMillis 约 300ms；取 1s 留足余量，避免固定 500ms 紧贴边界
    private val doubleTapSettleMs = 1_000L

    private fun newState(dir: Path): AppState = AppState(
        LibraryStore(dir.resolve("library.db")),
        downloadStore = DownloadStore(dir.resolve("downloads")),
        secretKeyProvider = { ByteArray(32) { 7 } },
    ).apply { switchReaderAutoScrollSpeed(5) }

    /** 造短页 PNG：宽度撑满后每页高度远小于视口，自动滚动很快就能跨页，测试不用等太久。 */
    private fun pages(dir: Path, count: Int = 8): List<String> {
        val image = java.awt.image.BufferedImage(1000, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
        return (1..count).map { i ->
            val file = dir.resolve("auto-page$i.png")
            javax.imageio.ImageIO.write(image, "png", file.toFile())
            file.toUri().toString()
        }
    }

    private fun reader(chapterId: String, pages: List<String>) = Screen.Reader(
        mangaId = "auto",
        mangaTitle = "自动滚动测试",
        coverUrl = "",
        chapterId = chapterId,
        chapterName = "第1话",
        pages = pages,
        startPage = 0,
    )

    private fun ComposeUiTest.pageLabel(): String {
        val config = onNodeWithTag("reader-page-label").fetchSemanticsNode().config
        return config[SemanticsProperties.Text].joinToString("") { it.text }
    }

    private fun ComposeUiTest.zoomLabel(): String {
        val config = onNodeWithTag("reader-zoom-label").fetchSemanticsNode().config
        return config[SemanticsProperties.Text].joinToString("") { it.text }
    }

    /** 开关的 phase 语义：已关闭 / 滚动中 / 已暂停（用来区分 RUNNING 与 PAUSED）。 */
    private fun ComposeUiTest.autoScrollState(): String {
        val config = onNodeWithTag("reader-auto-scroll-toggle").fetchSemanticsNode().config
        return config[SemanticsProperties.StateDescription]
    }

    private fun ComposeUiTest.autoScrollDescription(): String {
        val config = onNodeWithTag("reader-auto-scroll-toggle").fetchSemanticsNode().config
        return config[SemanticsProperties.ContentDescription].joinToString("")
    }

    private fun ComposeUiTest.waitFirstPageLoaded() {
        waitUntil(timeoutMillis = 15_000) {
            onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.startAutoScroll() {
        onNodeWithTag("reader-auto-scroll-toggle").performClick()
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "滚动中" }
        waitUntil(timeoutMillis = 5_000) { pageLabel() != "第 1 / 8 页" }
    }

    @After
    fun tearDown() {
        ImageAspectCache.clear()
    }

    @Test
    fun `条漫顶栏有自动滚动开关而分页模式没有`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-visible")
        val state = newState(dir)
        setContent { MaterialTheme { ReaderScreen(state, reader("c1", pages(dir))) } }
        waitForIdle()

        onNodeWithTag("reader-auto-scroll-toggle").assertExists()
        onNodeWithText("开启自动滚动").assertExists()
        assertEquals("已关闭", autoScrollState())
        assertEquals("开启自动滚动", autoScrollDescription())

        runOnUiThread { state.switchReaderMode(ReaderMode.PAGED) }
        waitForIdle()
        onNodeWithTag("reader-page-label").assertExists()
        onNodeWithTag("reader-auto-scroll-toggle").assertDoesNotExist()
    }

    @Test
    fun `开启后自动滚动且空格可暂停恢复`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-space")
        val state = newState(dir)
        setContent { MaterialTheme { ReaderScreen(state, reader("c1", pages(dir))) } }
        waitFirstPageLoaded()
        onNodeWithText("第 1 / 8 页").assertExists()

        startAutoScroll()
        onNodeWithText("关闭自动滚动").assertExists()
        assertEquals("关闭自动滚动", autoScrollDescription())

        // 空格：运行中 → 暂停
        onNodeWithTag("reader-webtoon").performKeyInput { pressKey(Key.Spacebar) }
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "已暂停" }
        onNodeWithText("关闭自动滚动").assertExists()

        // 暂停期间即使时间继续推进也不再换页
        val pausedLabel = pageLabel()
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        assertEquals(pausedLabel, pageLabel())

        // 空格：暂停 → 恢复
        onNodeWithTag("reader-webtoon").performKeyInput { pressKey(Key.Spacebar) }
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "滚动中" }
        waitUntil(timeoutMillis = 5_000) { pageLabel() != pausedLabel }
    }

    @Test
    fun `单击在运行与暂停之间切换`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-tap")
        val state = newState(dir)
        setContent { MaterialTheme { ReaderScreen(state, reader("c1", pages(dir))) } }
        waitFirstPageLoaded()

        startAutoScroll()

        // 单击内容区：暂停（带双击缩放，单击要等双击超时后才生效）
        onNodeWithTag("reader-webtoon").performTouchInput { click() }
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "已暂停" }
        val pausedLabel = pageLabel()
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        assertEquals(pausedLabel, pageLabel())

        // 再单击：恢复
        onNodeWithTag("reader-webtoon").performTouchInput { click() }
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "滚动中" }
        waitUntil(timeoutMillis = 5_000) { pageLabel() != pausedLabel }
    }

    @Test
    fun `暂停状态点顶栏开关直接关闭且不再滚动`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-toggle-off")
        val state = newState(dir)
        setContent { MaterialTheme { ReaderScreen(state, reader("c1", pages(dir))) } }
        waitFirstPageLoaded()

        startAutoScroll()

        // 空格暂停后，顶栏开关应直接把状态关掉（TOGGLE_ON_OFF），而不是变成「继续」语义
        onNodeWithTag("reader-webtoon").performKeyInput { pressKey(Key.Spacebar) }
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "已暂停" }

        onNodeWithTag("reader-auto-scroll-toggle").performClick()
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "已关闭" }
        onNodeWithText("开启自动滚动").assertExists()
        onNodeWithContentDescription("开启自动滚动").assertExists()

        val offLabel = pageLabel()
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        assertEquals(offLabel, pageLabel())
    }

    @Test
    fun `滚到底停住并保持当前章节不自动翻章`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-end")
        val state = newState(dir)
        val pageList = pages(dir, count = 6)
        var pagesFetched = 0
        state.pagesForTest = {
            pagesFetched++
            SourceChapterPages(urls = pageList)
        }
        // 下一话预热默认开启且会用真实站点取页表，必须 fake 掉以保证 UI 测试离线
        state.peekPagesForTest = { emptyList() }
        val current = Screen.Reader(
            mangaId = "auto",
            mangaTitle = "自动滚动测试",
            coverUrl = "",
            chapterId = "c1",
            chapterName = "第1话",
            pages = pageList,
            startPage = 0,
            nextChapterId = "c2",
        )
        setContent { MaterialTheme { ReaderScreen(state, current) } }
        waitFirstPageLoaded()

        onNodeWithTag("reader-auto-scroll-toggle").performClick()
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "滚动中" }

        // 滚到章末：状态机走 REACHED_END → 开关回 OFF，且不触发 openAdjacentChapter
        waitUntil(timeoutMillis = 15_000) { autoScrollState() == "已关闭" }
        waitForIdle()
        // 页码离开第 1 页，说明确实滚动过而不是内容变矮一上来就到底
        assertNotEquals("第 1 / 6 页", pageLabel())
        onNodeWithText("开启自动滚动").assertExists()
        assertEquals(0, pagesFetched)
        assertEquals(Screen.Browse, state.screen)
    }

    @Test
    fun `双击缩放生效且关闭时单击无动作`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-tap-zoom")
        val state = newState(dir)
        setContent { MaterialTheme { ReaderScreen(state, reader("c1", pages(dir))) } }
        waitFirstPageLoaded()
        assertEquals("100%", zoomLabel())

        // 未开启自动滚动：单击只走双击判定，不改变缩放也不滚动
        onNodeWithTag("reader-webtoon").performTouchInput { click() }
        mainClock.advanceTimeBy(doubleTapSettleMs)
        waitForIdle()
        assertEquals("100%", zoomLabel())
        assertEquals("第 1 / 8 页", pageLabel())
        assertEquals("已关闭", autoScrollState())

        // 双击 1↔2 缩放仍生效
        onNodeWithTag("reader-webtoon").performTouchInput { doubleClick() }
        waitUntil(timeoutMillis = 2_000) { zoomLabel() == "200%" }
        onNodeWithTag("reader-webtoon").performTouchInput { doubleClick() }
        waitUntil(timeoutMillis = 2_000) { zoomLabel() == "100%" }
    }

    @Test
    fun `切模式和换章后自动滚动重置为关闭`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-reset")
        val state = newState(dir)
        val pageList = pages(dir)
        var current by mutableStateOf(reader("c1", pageList))
        setContent { MaterialTheme { ReaderScreen(state, current) } }
        waitFirstPageLoaded()

        startAutoScroll()

        runOnUiThread { state.switchReaderMode(ReaderMode.PAGED) }
        waitForIdle()
        runOnUiThread { state.switchReaderMode(ReaderMode.WEBTOON) }
        waitForIdle()
        onNodeWithText("开启自动滚动").assertExists()
        assertEquals("已关闭", autoScrollState())

        onNodeWithTag("reader-auto-scroll-toggle").performClick()
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "滚动中" }
        runOnUiThread { current = reader("c2", pageList) }
        waitForIdle()
        onNodeWithText("开启自动滚动").assertExists()
        assertEquals("已关闭", autoScrollState())
    }

    @Test
    fun `手动滑动列表会暂停自动滚动`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-auto-drag")
        val state = newState(dir)
        setContent { MaterialTheme { ReaderScreen(state, reader("c1", pages(dir))) } }
        waitFirstPageLoaded()

        startAutoScroll()

        onNodeWithTag("reader-webtoon").performTouchInput { swipeUp() }
        waitUntil(timeoutMillis = 5_000) { autoScrollState() == "已暂停" }
    }
}
