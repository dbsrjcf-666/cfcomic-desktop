package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * 设置页与书架页的界面测试。
 *
 * 用临时目录里的 SQLite（不碰 `%APPDATA%` 的真实数据），也不发起任何网络请求。
 */
@OptIn(ExperimentalTestApi::class)
class SettingsAndShelfTest {

    private fun newState(vararg items: ShelfItem): AppState {
        val dir = Files.createTempDirectory("zycomic-ui-test")
        val store = LibraryStore(dir.resolve("library.db"))
        items.forEach { store.addToShelf(it) }
        return AppState(store)
    }

    @Test
    fun `设置页显示书架数量与清理按钮`() = runComposeUiTest {
        val state = newState(ShelfItem(mangaId = "1", title = "作品甲"))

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
        onNodeWithText("存储").performClick()
        onNodeWithTag("settings-list").performScrollToNode(hasText("1 本"))
        onNodeWithText("1 本").assertIsDisplayed()
        onNodeWithTag("settings-list").performScrollToNode(hasText("清空历史"))
        onNodeWithText("清空历史").assertIsDisplayed()
        onNodeWithText("清空已下载").assertIsDisplayed()
        onNodeWithText("备份").performClick()
        onNodeWithTag("settings-list").performScrollToNode(hasText("关于"))
        onNodeWithText("关于").assertIsDisplayed()
    }

    @Test
    fun `设置页的清理按钮会回调`() = runComposeUiTest {
        var historyCalls = 0
        var downloadCalls = 0
        val state = newState()

        setContent {
            MaterialTheme {
                SettingsScreen(
                    state = state,
                    onPinLine = {},
                    onAutoSelect = {},
                    onClearHistory = { historyCalls++ },
                    onClearDownloads = { downloadCalls++ },
                    onRefreshConfig = {},
                )
            }
        }

        waitForIdle()
        onNodeWithText("存储").performClick()
        onNodeWithTag("settings-list").performScrollToNode(hasText("清空历史"))
        onNodeWithText("清空历史").performClick()
        // 清空下载现在有二次确认
        onNodeWithText("清空已下载").performClick()
        onNodeWithText("确认清空").performClick()

        assertEquals(1, historyCalls)
        assertEquals(1, downloadCalls)
    }

    @Test
    fun `未登录时显示 PicACG 提示与登录表单`() = runComposeUiTest {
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
        // 设置页加了「线路 · JM / 线路 · PicACG」后内容变长，先滚到目标节点
        onNodeWithText("账号").performClick()
        onNodeWithTag("settings-list").performScrollToNode(hasText("PicACG 的所有接口都需要账号，未登录时该源不可用。"))
        onNodeWithText("PicACG 账号").assertExists()
        onNodeWithText("PicACG 的所有接口都需要账号，未登录时该源不可用。").assertExists()
        // 登录按钮在更下面，懒加载列表要先滚过去
        onNodeWithTag("settings-list").performScrollToNode(hasText("登录"))
        onNodeWithText("登录").assertIsNotEnabled()
    }

    @Test
    fun `填入账号密码后登录按钮可用并回调`() = runComposeUiTest {
        var email = ""
        var password = ""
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
                    onLoginPicacg = { e, p -> email = e; password = p },
                )
            }
        }

        waitForIdle()
        onNodeWithText("账号").performClick()
        onNodeWithTag("settings-list").performScrollToNode(hasText("邮箱"))
        onNodeWithText("邮箱").performTextInput("user@example.test")
        onNodeWithText("密码").performTextInput("secret123")
        onNodeWithText("登录").performClick()

        assertEquals("user@example.test", email)
        assertEquals("secret123", password)
    }
    @Test
    fun `书架显示分类筛选条`() = runComposeUiTest {
        val dir = Files.createTempDirectory("zycomic-ui-cat")
        val store = LibraryStore(dir.resolve("library.db"))
        store.addToShelf(ShelfItem(mangaId = "1", title = "收藏的作品", onShelf = true))
        store.createCategory("我的分类")
        val state = AppState(store)

        setContent {
            MaterialTheme {
                ShelfScreen(state = state, onResume = {})
            }
        }

        waitForIdle()
        onNodeWithText("全部").assertIsDisplayed()
        onNodeWithText("未分类").assertIsDisplayed()
        onNodeWithText("我的分类").assertIsDisplayed()
        onNodeWithText("+ 新建分类").assertIsDisplayed()
        onNodeWithText("加入时间").assertIsDisplayed()
        onNodeWithText("最近阅读").assertIsDisplayed()
        onNodeWithText("标题").assertIsDisplayed()
        onNodeWithText("列表").assertIsDisplayed()
    }
    @Test
    fun `书架为空时显示引导文案`() = runComposeUiTest {
        val state = newState()

        setContent {
            MaterialTheme {
                ShelfScreen(state = state, onResume = {})
            }
        }

        waitForIdle()
        onNodeWithText("书架还是空的").assertIsDisplayed()
    }

    @Test
    fun `书架有条目时显示标题并可点击续读`() = runComposeUiTest {
        val state = newState(ShelfItem(mangaId = "7", title = "收藏的作品", onShelf = true))
        var resumed: ShelfItem? = null

        setContent {
            MaterialTheme {
                ShelfScreen(state = state, onResume = { resumed = it })
            }
        }

        waitForIdle()
        onNodeWithText("收藏的作品").assertIsDisplayed()
        onNodeWithText("收藏的作品").performClick()

        assertEquals("7", resumed?.mangaId)
    }
}
