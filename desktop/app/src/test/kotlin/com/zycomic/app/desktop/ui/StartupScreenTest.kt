package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.PlatformProbe
import org.junit.Test
import kotlin.test.assertEquals

/** 启动页纯数据界面：明细、百分比、平台开关、重新测速。 */
@OptIn(ExperimentalTestApi::class)
class StartupScreenTest {

    @Test
    fun `显示每平台明细和百分比`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                StartupContent(
                    steps = listOf(
                        PlatformProbe(
                            name = "漫蛙",
                            total = 54,
                            ok = 6,
                            failed = 2,
                            done = true,
                            picked = "https://manwa.example",
                            image = "img.example",
                        ),
                        PlatformProbe(
                            name = "JM",
                            total = 4,
                            ok = 3,
                            failed = 1,
                            done = true,
                            picked = "https://jm.example",
                        ),
                        PlatformProbe(name = "哔咔", total = 28, ok = 2, failed = 0, done = false),
                    ),
                    configVersion = 77,
                    configStatus = "v77 远端 更新于 2026-11-17",
                    preparing = true,
                    routesReady = false,
                    cached = false,
                    platformEnabled = { true },
                    onTogglePlatform = { _, _ -> },
                    onRetest = {},
                )
            }
        }

        onNodeWithText("线路 8/54（可用 6，失败 2）").assertIsDisplayed()
        onNodeWithText("14%").assertIsDisplayed()
        onNodeWithText("已就绪 2/3 个平台 · 首次启动会久一点，之后就秒进").assertIsDisplayed()
        onNodeWithText("线路配置 v77 远端 更新于 2026-11-17").assertIsDisplayed()
    }

    @Test
    fun `禁用平台显示已禁用并排除就绪计数`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                StartupContent(
                    steps = listOf(
                        PlatformProbe(name = "漫蛙", total = 1, ok = 1, done = true, picked = "https://m.example"),
                        PlatformProbe.disabled("JM"),
                        PlatformProbe.disabled("哔咔"),
                    ),
                    configVersion = 0,
                    configStatus = "",
                    preparing = true,
                    routesReady = false,
                    cached = false,
                    platformEnabled = { it == ContentSource.MANWA },
                    onTogglePlatform = { _, _ -> },
                    onRetest = {},
                )
            }
        }

        onAllNodesWithText("已禁用").assertCountEquals(2)
        onNodeWithText("已就绪 1/1 个平台 · 首次启动会久一点，之后就秒进").assertIsDisplayed()
    }

    @Test
    fun `缓存命中显示沿用快测缓存`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                StartupContent(
                    steps = listOf(
                        PlatformProbe.cached("漫蛙", "https://manwa.example", "img.example", 10),
                        PlatformProbe.cached("JM", "https://jm.example"),
                        PlatformProbe.cached("哔咔", "https://picacg.example"),
                    ),
                    configVersion = 0,
                    configStatus = "",
                    preparing = false,
                    routesReady = false,
                    cached = true,
                    platformEnabled = { true },
                    onTogglePlatform = { _, _ -> },
                    onRetest = {},
                )
            }
        }

        onNodeWithText("已沿用快测缓存").assertIsDisplayed()
        onAllNodesWithText("沿用快测缓存").assertCountEquals(3)
        onAllNodesWithText("100%").assertCountEquals(3)
    }

    @Test
    fun `平台开关与重新测速会回调`() = runComposeUiTest {
        var toggled: Pair<ContentSource, Boolean>? = null
        var retests = 0
        setContent {
            MaterialTheme {
                StartupContent(
                    steps = listOf(
                        PlatformProbe.pending("漫蛙"),
                        PlatformProbe.pending("JM"),
                        PlatformProbe.pending("哔咔"),
                    ),
                    configVersion = 0,
                    configStatus = "",
                    preparing = false,
                    routesReady = false,
                    cached = false,
                    platformEnabled = { true },
                    onTogglePlatform = { source, enabled -> toggled = source to enabled },
                    onRetest = { retests++ },
                )
            }
        }

        onNodeWithTag("platform-toggle-JM").performClick()
        assertEquals(ContentSource.JM to false, toggled)

        onNodeWithText("重新完整测速").performClick()
        assertEquals(1, retests)
    }
}
