package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zycomic.app.data.dto.Manga
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 浏览网格的界面测试。
 *
 * 只喂纯数据，不触发网络：测试用的 [Manga] 不带封面地址，
 * 所以 `rememberRemoteImage` 不会发起请求。
 */
@OptIn(ExperimentalTestApi::class)
class BrowseScreenTest {

    /** 筛选条默认折叠（第一屏留给内容），测试里先展开再点标签。 */
    private fun ComposeUiTest.expandFilters() = onNodeWithText("筛选").performClick()

    @Test
    fun `空列表时显示提示`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                BrowseScreen(mangas = emptyList(), onOpen = {}, emptyHint = "这里空空如也")
            }
        }
        onNodeWithText("这里空空如也").assertIsDisplayed()
    }

    @Test
    fun `有数据时显示标题并可点击`() = runComposeUiTest {
        var opened: Manga? = null
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲"), Manga(id = "2", name = "作品乙")),
                    onOpen = { opened = it },
                )
            }
        }

        onNodeWithText("作品甲").assertIsDisplayed()
        onNodeWithText("作品乙").assertIsDisplayed()

        onNodeWithText("作品甲").performClick()
        assertEquals("1", opened?.id)
    }

    @Test
    fun `有下一页时显示加载更多并回调`() = runComposeUiTest {
        var loadMoreCalls = 0
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    hasMore = true,
                    onLoadMore = { loadMoreCalls++ },
                )
            }
        }

        onNodeWithText("加载更多").assertIsDisplayed()
        onNodeWithText("加载更多").performClick()
        assertEquals(1, loadMoreCalls)
    }

    @Test
    fun `没有更多时不显示加载更多`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    hasMore = false,
                    onLoadMore = {},
                )
            }
        }
        onNodeWithText("加载更多").assertDoesNotExist()
    }

    @Test
    fun `有标题时渲染在筛选条上方`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    headerText = "同人 · 周排行 · 已加载 80 条",
                    chipRows = listOf(
                        ChipRow(options = listOf("a" to "选项A"), selected = "a", onSelect = {}),
                    ),
                )
            }
        }

        onNodeWithText("同人 · 周排行 · 已加载 80 条").assertIsDisplayed()
    }
    @Test
    fun `筛选条默认折叠只显示摘要`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    chipRows = listOf(
                        ChipRow(
                            options = listOf("" to "全部", "热血" to "热血", "校园" to "校园"),
                            selected = "热血",
                            onSelect = {},
                        ),
                    ),
                )
            }
        }

        // 折叠态：只有「筛选」按钮 + 一行摘要，具体标签按钮不占版面
        onNodeWithText("筛选").assertIsDisplayed()
        onNodeWithText("热血").assertIsDisplayed()
        onNodeWithText("校园").assertDoesNotExist()
        onNodeWithText("全部").assertDoesNotExist()
    }

    @Test
    fun `筛选条可点击并回调 key`() = runComposeUiTest {
        var picked: String? = null
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    chipRows = listOf(
                        ChipRow(
                            options = listOf("" to "推荐", "doujin" to "同人"),
                            selected = "",
                            onSelect = { picked = it },
                        ),
                    ),
                )
            }
        }

        expandFilters()

        onNodeWithText("同人").assertIsDisplayed()
        onNodeWithText("同人").performClick()
        assertEquals("doujin", picked)
    }

    @Test
    fun `多行筛选条同时渲染且各自回调`() = runComposeUiTest {
        var mode: String? = null
        var day: String? = null
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    chipRows = listOf(
                        ChipRow(
                            options = listOf("promote" to "推荐", "serialization" to "连载"),
                            selected = "promote",
                            onSelect = { mode = it },
                        ),
                        ChipRow(
                            options = listOf("1" to "周一", "3" to "周三"),
                            selected = "1",
                            onSelect = { day = it },
                        ),
                    ),
                )
            }
        }

        expandFilters()

        onNodeWithText("连载").assertIsDisplayed()
        onNodeWithText("周三").assertIsDisplayed()

        onNodeWithText("连载").performClick()
        onNodeWithText("周三").performClick()

        assertEquals("serialization", mode)
        assertEquals("3", day)
    }

    @Test
    fun `列表为空时源切换条仍然显示`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = emptyList(),
                    onOpen = {},
                    emptyHint = "没有内容",
                    sourceOptions = listOf("manwa" to "漫蛙", "picacg" to "哔咔"),
                    selectedSource = "picacg",
                    onSelectSource = {},
                )
            }
        }

        expandFilters()

        // 回归：切到加载不出内容的源时，标签条不能跟着消失（否则回不去）
        onNodeWithText("漫蛙").assertIsDisplayed()
        onNodeWithText("哔咔").assertIsDisplayed()
        onNodeWithText("没有内容").assertIsDisplayed()
    }

    @Test
    fun `浏览页内置源切换条并回调`() = runComposeUiTest {
        var picked: String? = null
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    sourceOptions = listOf(
                        "manwa" to "漫蛙",
                        "jm" to "JM",
                        "picacg" to "哔咔",
                        "local" to "本地",
                    ),
                    selectedSource = "manwa",
                    onSelectSource = { picked = it },
                )
            }
        }

        expandFilters()

        onNodeWithText("漫蛙").assertIsDisplayed()
        onNodeWithText("JM").assertIsDisplayed()
        onNodeWithText("哔咔").assertIsDisplayed()
        onNodeWithText("本地").assertIsDisplayed()

        onNodeWithText("JM").performClick()
        assertEquals("jm", picked)
    }

    @Test
    fun `点当前源不会重复回调`() = runComposeUiTest {
        var calls = 0
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    sourceOptions = listOf("manwa" to "漫蛙", "jm" to "JM"),
                    selectedSource = "manwa",
                    onSelectSource = { calls++ },
                )
            }
        }

        expandFilters()

        onNodeWithText("漫蛙").performClick()
        assertEquals(0, calls)
    }

    @Test
    fun `多选筛选条把已选项显示为选中并可切换`() = runComposeUiTest {
        val picked = mutableListOf<String>()
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                    chipRows = listOf(
                        ChipRow(
                            options = listOf("热血" to "热血", "校园" to "校园", "治愈" to "治愈"),
                            multi = setOf("热血", "治愈"),
                            onToggle = { picked += it },
                        ),
                    ),
                )
            }
        }

        expandFilters()

        // 所有标签都要渲染出来（包括未选中的）
        onNodeWithText("热血").assertIsDisplayed()
        onNodeWithText("校园").assertIsDisplayed()
        onNodeWithText("治愈").assertIsDisplayed()

        // 多选不互斥：点已选中的「热血」应当仍然回调（由上层决定取消选择）
        onNodeWithText("热血").performClick()
        onNodeWithText("校园").performClick()

        assertEquals(listOf("热血", "校园"), picked)
    }

    @Test
    fun `搜索页不再重复铺搜索历史`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                BrowseScreen(
                    mangas = listOf(Manga(id = "1", name = "作品甲")),
                    onOpen = {},
                )
            }
        }

        // 历史只在顶栏下拉里出现，网格里不应再有第二份标签墙
        onNodeWithText("搜索历史").assertDoesNotExist()
        onNodeWithText("热血").assertDoesNotExist()
    }
}
