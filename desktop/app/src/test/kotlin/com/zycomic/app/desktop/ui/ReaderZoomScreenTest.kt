package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.Screen
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 阅读器缩放控件：顶部 − / 百分比 / + 能改变缩放，点百分比还原 100%。
 */
@OptIn(ExperimentalTestApi::class)
class ReaderZoomScreenTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-zoom-ui")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    private fun reader() = Screen.Reader(
        mangaId = "zoom-1",
        mangaTitle = "测试",
        coverUrl = "",
        chapterId = "zoom-c1",
        chapterName = "第1话",
        pages = listOf("file:///nonexistent/zoom1.png"),
        startPage = 0,
    )

    @Test
    fun `顶部缩放按钮能缩小放大并还原`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithText("100%").assertExists()

        onNodeWithContentDescription("缩小图片（-）").performClick()
        waitForIdle()
        assertEquals(0.9f, state.readerZoom)
        onNodeWithText("90%").assertExists()

        // 点百分比还原
        onNodeWithText("90%").performClick()
        waitForIdle()
        assertEquals(1f, state.readerZoom)

        onNodeWithContentDescription("放大图片（+）").performClick()
        waitForIdle()
        assertEquals(1.1f, state.readerZoom)
    }

    @Test
    fun `条漫可以缩到 50%，达到下限后缩小按钮不可用`() = runComposeUiTest {
        val state = newState()
        state.switchReaderZoom(0.5f)
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithText("50%").assertExists()
        onNodeWithContentDescription("缩小图片（-）").assertIsNotEnabled()
    }

    @Test
    fun `缩小后条漫页宽变窄并居中`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        val full = onNodeWithTag("reader-page-0").fetchSemanticsNode().boundsInRoot
        runOnUiThread { state.switchReaderZoom(0.5f) }
        waitForIdle()
        val half = onNodeWithTag("reader-page-0").fetchSemanticsNode().boundsInRoot

        assertTrue(
            half.width < full.width * 0.6f && half.width > full.width * 0.4f,
            "50% 时页宽应约为一半：full=${full.width} half=${half.width}",
        )
        // 居中：左右留白大致相等
        val leftGap = half.left
        val rightGap = full.right - half.right
        assertTrue(kotlin.math.abs(leftGap - rightGap) < 4f, "应居中：left=$leftGap right=$rightGap")
    }
}
