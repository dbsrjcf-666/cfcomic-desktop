package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.input.key.Key
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files

/**
 * 双页模式翻页回归：按 → 应该从第 1-2 页翻到第 3-4 页。
 *
 * 图片用不存在的本地路径，加载失败会显示页码占位文本，正好用来断言当前页。
 */
@OptIn(ExperimentalTestApi::class)
class ReaderDoublePageTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-reader")
        return AppState(LibraryStore(dir.resolve("library.db"))).apply {
            switchReaderMode(ReaderMode.PAGED)
            if (!doublePage) switchDoublePage()
        }
    }

    @Test
    fun `双页模式按方向键可以翻页`() = runComposeUiTest {
        val state = newState()
        val reader = Screen.Reader(
            mangaId = "1",
            mangaTitle = "测试",
            coverUrl = "",
            chapterId = "c1",
            chapterName = "第1话",
            pages = (1..6).map { "file:///nonexistent/$it.png" },
            startPage = 0,
        )

        setContent { MaterialTheme { ReaderScreen(state, reader) } }
        waitForIdle()

        onNodeWithText("1").assertExists()
        onNodeWithText("2").assertExists()

        onNodeWithText("1").performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()

        onNodeWithText("3").assertExists()
        onNodeWithText("4").assertExists()

        // 再试点击右侧翻页
        onNodeWithTag("reader-pager").performTouchInput {
            click(androidx.compose.ui.geometry.Offset(width * 0.9f, height / 2f))
        }
        waitForIdle()
        onNodeWithText("5").assertExists()
        onNodeWithText("6").assertExists()

        // 点左侧回退
        onNodeWithTag("reader-pager").performTouchInput {
            click(androidx.compose.ui.geometry.Offset(width * 0.1f, height / 2f))
        }
        waitForIdle()
        onNodeWithText("3").assertExists()

        // 拖动翻页（触控板/鼠标横向滑动）
        onNodeWithTag("reader-pager").performTouchInput { swipeLeft() }
        waitForIdle()
        onNodeWithText("5").assertExists()
    }

    @Test
    fun `窗口层的阅读器命令也能翻页`() = runComposeUiTest {
        val state = newState()
        val reader = Screen.Reader(
            mangaId = "2",
            mangaTitle = "测试2",
            coverUrl = "",
            chapterId = "c2",
            chapterName = "第2话",
            pages = (1..6).map { "file:///nonexistent/b$it.png" },
            startPage = 0,
        )

        setContent { MaterialTheme { ReaderScreen(state, reader) } }
        waitForIdle()
        onNodeWithText("1").assertExists()

        // 模拟窗口层拦截后发出的命令
        runOnUiThread { state.sendReaderCommand(com.zycomic.app.desktop.ReaderCommand.NEXT) }
        waitForIdle()
        onNodeWithText("3").assertExists()
    }
}