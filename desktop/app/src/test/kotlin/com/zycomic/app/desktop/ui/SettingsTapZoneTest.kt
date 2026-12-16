package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 设置页「阅读」分区里的点击区选项。 */
@OptIn(ExperimentalTestApi::class)
class SettingsTapZoneTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-settings-tap")
        return AppState(
            LibraryStore(dir.resolve("library.db")),
            downloadStore = DownloadStore(dir.resolve("downloads")),
            secretKeyProvider = { ByteArray(32) { 7 } },
        )
    }

    @Test
    fun `设置页显示三组点击区且点选会写入状态`() = runComposeUiTest {
        val state = newState()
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
        onNodeWithText("浏览显示").assertExists()
        // 「显示」页内容较长，先滑一屏让阅读分区进入组合
        onNodeWithTag("settings-list").performTouchInput { swipeUp() }
        waitForIdle()
        onNodeWithTag("settings-list").performScrollToNode(hasText("点击左区"))
        waitForIdle()

        val tags = listOf("left", "center", "right").flatMap { zone ->
            listOf("prev", "next", "menu", "none").map { "settings-tap-$zone-$it" }
        }
        tags.forEach { onNodeWithTag(it).assertExists() }

        onNodeWithTag("settings-tap-left-next").performClick()
        onNodeWithTag("settings-tap-center-menu").performClick()
        onNodeWithTag("settings-tap-right-none").performClick()
        waitForIdle()

        // 选中态绑错会表现为点击后高亮不跟随，单看 state 查不出来
        onNodeWithTag("settings-tap-left-next").assertIsSelected()
        onNodeWithTag("settings-tap-center-menu").assertIsSelected()
        onNodeWithTag("settings-tap-right-none").assertIsSelected()

        assertEquals(TapZoneAction.NEXT, state.readerTapLeft)
        assertEquals(TapZoneAction.MENU, state.readerTapCenter)
        assertEquals(TapZoneAction.NONE, state.readerTapRight)
    }
}
