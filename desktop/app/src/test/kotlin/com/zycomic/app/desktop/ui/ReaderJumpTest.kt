package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files

/**
 * 阅读器新增的跳页/进度条/下一话入口：
 * 点顶栏页码弹跳页框、底部有进度条、分页模式最后一页有「下一话」按钮。
 */
@OptIn(ExperimentalTestApi::class)
class ReaderJumpTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-reader-jump").resolve("library.db")))

    private fun reader(startPage: Int = 0, next: String? = null) = Screen.Reader(
        mangaId = "j1",
        mangaTitle = "测试",
        coverUrl = "",
        chapterId = "c1",
        chapterName = "第1话",
        pages = (1..6).map { "file:///nonexistent/p$it.png" },
        startPage = startPage,
        nextChapterId = next,
    )

    @Test
    fun `点顶栏页码可以跳页`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithText("第 1 / 6 页").performClick()
        waitForIdle()
        onNodeWithTag("reader-jump-input").performTextReplacement("5")
        onNodeWithTag("reader-jump-confirm").performClick()
        waitForIdle()

        onNodeWithText("第 5 / 6 页").assertExists()
    }

    @Test
    fun `页码越界会提示且不跳页`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithText("第 1 / 6 页").performClick()
        waitForIdle()
        onNodeWithTag("reader-jump-input").performTextReplacement("99")
        onNodeWithTag("reader-jump-confirm").performClick()
        waitForIdle()

        onNodeWithText("请输入 1 ~ 6 之间的页码").assertExists()
        onNodeWithText("第 1 / 6 页").assertExists()
    }

    @Test
    fun `底部有进度条`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithTag("reader-progress").assertExists()
        onNodeWithTag("reader-progress-slider").assertExists()
    }

    @Test
    fun `分页模式最后一页显示下一话按钮`() = runComposeUiTest {
        val state = newState()
        state.switchReaderMode(ReaderMode.PAGED)
        setContent { MaterialTheme { ReaderScreen(state, reader(startPage = 5, next = "c2")) } }
        waitForIdle()

        onNodeWithTag("reader-next-chapter").assertExists()
    }

    @Test
    fun `条漫模式章末有下一话按钮`() = runComposeUiTest {
        val state = newState()
        // 条漫：页脚按钮放在图片列表最后，滚到章末才出现
        setContent { MaterialTheme { ReaderScreen(state, reader(startPage = 5, next = "c2")) } }
        waitForIdle()

        onNode(hasScrollAction()).performScrollToNode(hasTestTag("reader-next-chapter-footer"))
        waitForIdle()
        onNodeWithTag("reader-next-chapter-footer").assertExists()
    }
}
