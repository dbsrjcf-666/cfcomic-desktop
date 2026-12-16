package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertFalse

/** 浏览页多选条：与书架同一套 `SelectionBar`（底部条），「取消」退出多选。 */
@OptIn(ExperimentalTestApi::class)
class BrowseSelectionBarTest {

    private fun newState(): AppState =
        AppState(store = LibraryStore(Files.createTempDirectory("zy-browse-sel").resolve("library.db")))

    @Test
    fun `多选条显示已选数量与隐藏入口`() = runComposeUiTest {
        val state = newState()
        state.toggleBrowseSelectionMode()
        setContent { MaterialTheme { BrowseSelectionOverlay(state) } }

        waitForIdle()
        onNodeWithText("已选 0 本").assertIsDisplayed()
        onNodeWithText("加入书架").assertIsDisplayed()
        onNodeWithText("批量下载").assertIsDisplayed()
        onNodeWithText("隐藏").assertIsDisplayed()
    }

    @Test
    fun `多选条点取消会退出多选`() = runComposeUiTest {
        val state = newState()
        state.toggleBrowseSelectionMode()
        setContent { MaterialTheme { BrowseSelectionOverlay(state) } }

        waitForIdle()
        onNodeWithText("取消").performClick()
        waitForIdle()
        assertFalse(state.browseSelectionMode, "取消应当退出多选")
    }
}
