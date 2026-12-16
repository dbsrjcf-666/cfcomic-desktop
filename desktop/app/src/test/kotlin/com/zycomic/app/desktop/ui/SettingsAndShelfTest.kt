package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.download.DownloadStore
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
        // 注入临时下载目录，避免书架扫到用户真实的 %APPDATA%\ZYComic\downloads
        return AppState(store, downloadStore = DownloadStore(dir.resolve("downloads")))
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
        onNodeWithTag("settings-list").performScrollToNode(hasText("登录 PicACG"))
        onNodeWithText("登录 PicACG").assertIsNotEnabled()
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
        onNodeWithTag("picacg-email").performTextInput("user@example.test")
        onNodeWithTag("picacg-password").performTextInput("secret123")
        onNodeWithText("登录 PicACG").performClick()

        assertEquals("user@example.test", email)
        assertEquals("secret123", password)
    }
    @Test
    fun `已登录漫蛙时显示同步与签到入口`() = runComposeUiTest {
        val state = newState()
        state.manwaStateForTest(
            user = com.zycomic.app.net.ManwaUser(uid = "42", point = 120, level = 3, nickname = "阿甲"),
            welfare = com.zycomic.app.net.ManwaWelfareData(
                consecutiveSign = 3,
                signList = listOf(
                    com.zycomic.app.net.ManwaSignDay(date = "2026-11-01", status = "signedin"),
                    com.zycomic.app.net.ManwaSignDay(date = "2026-11-23", status = "signedin"),
                ),
            ),
            signDate = java.time.LocalDate.now().toString(),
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
        onNodeWithText("账号").performClick()
        onNodeWithTag("settings-list").performScrollToNode(hasText("导入站点历史"))
        onNodeWithText("导入站点历史").assertIsDisplayed()
        onNodeWithText("重新签到").assertIsDisplayed()
        onNodeWithTag("settings-list").performScrollToNode(hasText("今天已签", substring = true))
        onNodeWithText("今天已签", substring = true).assertIsDisplayed()
    }

    @Test
    fun `设置页线路与图源数量跟随配置`() = runComposeUiTest {
        val state = newState()
        state.link.applyPools(
            com.zycomic.app.net.RemoteRouteConfig(
                version = 117,
                lines = (1..11).map { "https://api$it.example" },
                sources = (1..101).map { "img$it.example" },
                lines2 = (1..5).map { "https://jm$it.example" },
                sources2 = (1..11).map { "jmimg$it.example" },
            ),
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
        // 顶部概览一行同时覆盖三个平台的线路/图源数量
        onNodeWithTag("settings-list").performScrollToNode(hasText("线路 / 图源"))
        onNodeWithText(
            "漫蛙 11 条 / 101 个 · JM 5 条 / 11 个 · 哔咔 2 条 / 3 个",
            substring = true,
        ).assertIsDisplayed()
        onNodeWithText("11 条（配置 lines）").assertIsDisplayed()
        onNodeWithText("101 个（配置 sources）").assertIsDisplayed()
    }

    @Test
    fun `配置出现未知字段时给出提示`() = runComposeUiTest {
        val state = newState()
        state.configUnknownFieldsForTest(listOf("lines4", "sources4"))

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
        onNodeWithText("本版本还不认识的字段", substring = true).assertIsDisplayed()
        onNodeWithText("lines4", substring = true).assertIsDisplayed()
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
