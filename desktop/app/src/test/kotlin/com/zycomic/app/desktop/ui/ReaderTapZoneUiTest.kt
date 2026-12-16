package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 分页阅读器点击区：默认行为与自定义动作。 */
@OptIn(ExperimentalTestApi::class)
class ReaderTapZoneUiTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-reader-tap")
        return AppState(
            LibraryStore(dir.resolve("library.db")),
            downloadStore = DownloadStore(dir.resolve("downloads")),
            secretKeyProvider = { ByteArray(32) { 7 } },
        ).apply { switchReaderMode(ReaderMode.PAGED) }
    }

    private fun reader() = Screen.Reader(
        mangaId = "tap",
        mangaTitle = "点击区测试",
        coverUrl = "",
        chapterId = "c1",
        chapterName = "第1话",
        pages = (1..6).map { "file:///nonexistent/t$it.png" },
        startPage = 0,
    )

    @Test
    fun `默认点击区中间无动作左右翻页`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithText("第 1 / 6 页").assertExists()

        onNodeWithTag("reader-pager").performTouchInput { click(Offset(width * 0.5f, height / 2f)) }
        waitForIdle()
        onNodeWithText("第 1 / 6 页").assertExists()

        onNodeWithTag("reader-pager").performTouchInput { click(Offset(width * 0.9f, height / 2f)) }
        waitForIdle()
        onNodeWithText("第 2 / 6 页").assertExists()

        onNodeWithTag("reader-pager").performTouchInput { click(Offset(width * 0.1f, height / 2f)) }
        waitForIdle()
        onNodeWithText("第 1 / 6 页").assertExists()
    }

    @Test
    fun `左区改下一页且中区改菜单后点击生效`() = runComposeUiTest {
        val state = newState()
        state.switchReaderTapLeft(TapZoneAction.NEXT)
        state.switchReaderTapCenter(TapZoneAction.MENU)
        setContent { MaterialTheme { ReaderScreen(state, reader()) } }
        waitForIdle()

        onNodeWithText("第 1 / 6 页").assertExists()
        onNodeWithTag("reader-page-label").assertExists()
        onNodeWithTag("reader-progress").assertExists()

        onNodeWithTag("reader-pager").performTouchInput { click(Offset(width * 0.1f, height / 2f)) }
        waitForIdle()
        onNodeWithText("第 2 / 6 页").assertExists()

        // 中点 MENU：切换 readerImmersive，顶栏与底部进度条一起隐藏
        onNodeWithTag("reader-pager").performTouchInput { click(Offset(width * 0.5f, height / 2f)) }
        waitForIdle()
        assertTrue(state.readerImmersive)
        onNodeWithTag("reader-page-label").assertDoesNotExist()
        onNodeWithTag("reader-progress").assertDoesNotExist()

        onNodeWithTag("reader-pager").performTouchInput { click(Offset(width * 0.5f, height / 2f)) }
        waitForIdle()
        assertFalse(state.readerImmersive)
        onNodeWithTag("reader-page-label").assertExists()
    }
}
