package com.zycomic.app.desktop

import com.zycomic.app.platform.PlatformRankItem
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 浏览标签页：默认值、持久化、排序/改名、宇总排行切换。 */
class BrowseTabsTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-tabs")
        return AppState(
            store = LibraryStore(dir.resolve("library.db")),
            rankFetcher = { platform, sub ->
                listOf(PlatformRankItem(1, "${platform.label}-$sub", "https://cover/1.jpg"))
            },
        )
    }

    @Test
    fun `默认标签页包含宇总排行和漫蛙一般向`() {
        val tabs = defaultBrowseTabs()
        assertEquals(tabs.size, tabs.map { it.id }.distinct().size)
        assertTrue(tabs.any { it.id == DEFAULT_BROWSE_TAB_ID })
        val yuzong = tabs.first { it.pageType == BrowsePageType.YUZONG_RANK }
        assertEquals(BrowsePlatform.YUZONG, yuzong.platform)
        assertEquals(null, yuzong.source)
        assertEquals("BILIBILI", yuzong.yuzongPlatformId)
    }

    @Test
    fun `标签页 JSON 往返保留筛选`() {
        val tabs = defaultBrowseTabs().map {
            if (it.id == DEFAULT_BROWSE_TAB_ID) {
                it.copy(manwaGender = 1, manwaArea = 2, manwaEnd = 1, manwaOrder = 3, manwaTags = listOf("热血", "校园"))
            } else {
                it
            }
        }
        val json = BrowseTabsJson.encodeToString(tabs)
        val back = BrowseTabsJson.decodeFromString<List<BrowseTab>>(json)
        assertEquals(tabs, back)
    }

    @Test
    fun `改名和上移会更新列表`() {
        val state = newState()
        state.renameBrowseTab("jm_home", "JM 首页")
        assertEquals("JM 首页", state.browseTabs.first { it.id == "jm_home" }.name)

        val before = state.browseTabs.indexOfFirst { it.id == "jm_home" }
        state.moveBrowseTab("jm_home", -1)
        assertEquals(before - 1, state.browseTabs.indexOfFirst { it.id == "jm_home" })
    }

    @Test
    fun `默认标签不能删除`() = runBlocking {
        val state = newState()
        state.deleteBrowseTab(DEFAULT_BROWSE_TAB_ID)
        assertTrue(state.browseTabs.any { it.id == DEFAULT_BROWSE_TAB_ID })
    }

    @Test
    fun `切换宇总平台和子榜会重新抓取`() = runBlocking {
        val state = newState()
        state.selectBrowseTab("yuzong")
        assertEquals("yuzong", state.activeBrowseTabId)
        assertEquals("哔哩哔哩-1", state.yuzongItems.first().title)

        state.selectYuzongPlatform("TENCENT")
        assertEquals("TENCENT", state.yuzongPlatformId)
        assertEquals("pay", state.yuzongSubId)
        assertEquals("腾讯-pay", state.yuzongItems.first().title)

        state.selectYuzongSub("new")
        assertEquals("new", state.yuzongSubId)
        assertEquals("腾讯-new", state.yuzongItems.first().title)
    }
}
