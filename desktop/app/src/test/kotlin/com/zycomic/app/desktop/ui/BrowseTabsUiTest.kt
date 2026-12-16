package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.platform.PlatformRankItem
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class BrowseTabsUiTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-tabs-ui")
        return AppState(
            store = LibraryStore(dir.resolve("library.db")),
            rankFetcher = { platform, sub ->
                listOf(PlatformRankItem(1, "${platform.label}-$sub", ""))
            },
        )
    }

    @Test
    fun `标签栏显示并点击宇总排行会切换`() = runComposeUiTest {
        val state = newState()
        setContent {
            MaterialTheme { BrowseTabBar(state) }
        }

        onNodeWithText("宇总排行").assertIsDisplayed()
        onNodeWithText("漫蛙 · 一般向").assertIsDisplayed()
        onNodeWithText("宇总排行").performClick()
        waitForIdle()

        assertEquals("yuzong", state.activeBrowseTabId)
        assertEquals("哔哩哔哩-1", state.yuzongItems.first().title)
    }

    @Test
    fun `宇总排行页面显示榜单并可切换平台`() = runComposeUiTest {
        val state = newState()
        runBlocking { state.selectBrowseTab("yuzong") }

        setContent {
            MaterialTheme { YuzongRankScreen(state) }
        }

        onNodeWithText("哔哩哔哩-1").assertIsDisplayed()
        onNodeWithText("腾讯").performClick()
        waitForIdle()

        onNodeWithText("腾讯-pay").assertIsDisplayed()
        assertEquals("TENCENT", state.yuzongPlatformId)
    }
}
