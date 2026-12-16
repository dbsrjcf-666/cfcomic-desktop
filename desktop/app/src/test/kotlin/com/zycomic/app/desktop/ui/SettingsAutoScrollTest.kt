package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 设置页「阅读」分区的自动滚动速度滑杆。 */
@OptIn(ExperimentalTestApi::class)
class SettingsAutoScrollTest {

    @Test
    fun `滑动自动滚动速度到 5 会写入状态并落库`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zy-settings-auto")
        val store = LibraryStore(dir.resolve("library.db"))
        val state = AppState(
            store,
            downloadStore = DownloadStore(dir.resolve("downloads")),
            secretKeyProvider = { ByteArray(32) { 7 } },
        )
        setContent {
            MaterialTheme {
                SettingsScreen(
                    state = state,
                    onPinLine = {},
                    onAutoSelect = {},
                    onClearHistory = {},
                    onClearDownloads = {},
                    onRefreshConfig = {},
                )
            }
        }
        waitForIdle()

        onNodeWithText("显示").performClick()
        waitForIdle()
        onNodeWithTag("settings-list").performTouchInput { swipeUp() }
        waitForIdle()
        onNodeWithTag("settings-list").performScrollToNode(hasText("自动滚动速度"))
        waitForIdle()

        onNodeWithTag("settings-auto-scroll-speed").assertExists()
        onNodeWithTag("settings-auto-scroll-speed")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        waitForIdle()

        assertEquals(5, state.readerAutoScrollSpeed)
        assertEquals("5", store.getState("reader_auto_scroll_speed"))
        onNodeWithText("5/5").assertExists()
    }
}
