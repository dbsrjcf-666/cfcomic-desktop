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
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.SearchSort
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 搜索页对齐浏览页：筛选条、多选入口、空态、加载更多、来源角标。 */
@OptIn(ExperimentalTestApi::class)
class SearchBrowseUnifyTest {

    private val key = ByteArray(32) { 7 }

    private fun newState(
        items: List<Manga>,
        hasMore: Boolean = false,
        loadingMore: Boolean = false,
    ): AppState {
        val dir = Files.createTempDirectory("zy-search-unify")
        val store = LibraryStore(dir.resolve("library.db"))
        val downloads = DownloadStore(dir.resolve("downloads"))
        return AppState(store, downloadStore = downloads, secretKeyProvider = { key }).also {
            it.setSearchResultsForTest(items, hasMore = hasMore, keyword = "测试", loadingMore = loadingMore)
        }
    }

    @Test
    fun `搜索页筛选条展开显示状态与排序选项`() = runComposeUiTest {
        val state = newState(listOf(Manga(id = "1", name = "作品甲", state = "连载")))
        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithTag("search-filter-bar").assertIsDisplayed()
        onNodeWithText("筛选").performClick()
        waitForIdle()

        onAllNodesWithText("全部")[0].assertIsDisplayed()
        onNodeWithText("连载").assertIsDisplayed()
        onNodeWithText("完结").assertIsDisplayed()
        onNodeWithText("默认").assertIsDisplayed()
        onNodeWithText("书名").assertIsDisplayed()
        onNodeWithText("作者").assertIsDisplayed()
    }

    @Test
    fun `选择完结后网格与标题计数同步变化`() = runComposeUiTest {
        val state = newState(
            listOf(
                Manga(id = "1", name = "连载作品", state = "连载"),
                Manga(id = "2", name = "完结作品A", state = "完结"),
                Manga(id = "3", name = "完结作品B", end = "完结"),
            ),
        )
        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithText("搜索结果 3 条").assertIsDisplayed()
        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithText("完结").performClick()
        waitForIdle()

        onNodeWithText("搜索结果 2 条（共 3 条）").assertIsDisplayed()
        onNodeWithText("连载作品").assertDoesNotExist()
        onNodeWithText("完结作品A").assertIsDisplayed()
        onNodeWithText("完结作品B").assertIsDisplayed()

        onNodeWithText("书名").performClick()
        waitForIdle()
        assertEquals(SearchSort.TITLE, state.searchSort)
    }

    @Test
    fun `过滤后为空仍显示加载更多与空态提示`() = runComposeUiTest {
        val state = newState(listOf(Manga(id = "1", name = "连载作品", state = "连载")), hasMore = true)
        state.switchSearchEndFilter("完结")
        var loadMoreCalls = 0
        setContent {
            MaterialTheme {
                SearchScreenContent(
                    state,
                    onOpen = {},
                    extraMenu = { emptyList() },
                    onLoadMore = { loadMoreCalls++ },
                )
            }
        }
        waitForIdle()

        onNodeWithText("没有符合筛选条件的作品").assertIsDisplayed()
        onNodeWithText("可以切换状态 / 排序，或点「加载更多」继续找").assertIsDisplayed()
        onNodeWithText("加载更多").assertIsDisplayed().performClick()
        assertEquals(1, loadMoreCalls)
    }

    @Test
    fun `搜索页多选入口可进入多选`() = runComposeUiTest {
        val state = newState(listOf(Manga(id = "1", name = "作品甲")))
        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithTag("search-multi-toggle").assertIsDisplayed().performClick()
        waitForIdle()
        assertTrue(state.browseSelectionMode)
    }

    @Test
    fun `搜索页卡片显示来源角标`() = runComposeUiTest {
        val state = newState(listOf(Manga(id = "1", name = "作品甲")))
        val badge = platformLabel(state.overrideSource ?: state.source)
        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithText(badge).assertIsDisplayed()
    }

    @Test
    fun `搜索页全选只选过滤后的可见集`() {
        val state = newState(
            listOf(
                Manga(id = "1", name = "连载作品", state = "连载"),
                Manga(id = "2", name = "完结作品", state = "完结"),
            ),
        )
        state.switchSearchEndFilter("完结")
        state.toggleBrowseSelectionMode()

        assertEquals(1, state.visibleBrowseCount())
        state.selectAllBrowse()
        assertEquals(setOf("2"), state.browseSelection)
        assertEquals(listOf("2"), state.selectedBrowseMangas().map { it.id })
    }

    @Test
    fun `来源色映射到平台色`() {
        assertEquals(PlatformColors.manwa, sourceColor(ContentSource.MANWA))
        assertEquals(PlatformColors.jm, sourceColor(ContentSource.JM))
        assertEquals(PlatformColors.picacg, sourceColor(ContentSource.PICACG))
        assertTrue(sourceColor(ContentSource.LOCAL) != PlatformColors.manwa)
        assertTrue(sourceColor(ContentSource.PLUGIN) != PlatformColors.picacg)
    }

    @Test
    fun `无状态数据时不显示状态筛选且筛选会被重置`() = runComposeUiTest {
        val state = newState(
            listOf(
                Manga(id = "1", name = "作品甲"),
                Manga(id = "2", name = "作品乙", state = " ", end = ""),
            ),
        )
        state.switchSearchEndFilter("完结")
        assertEquals("", state.searchEndFilter)
        assertEquals(listOf("1", "2"), state.visibleSearchResults.map { it.id })

        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithText("连载").assertDoesNotExist()
        onNodeWithText("完结").assertDoesNotExist()
        onNodeWithText("默认").assertIsDisplayed()
        onNodeWithText("书名").assertIsDisplayed()
        onNodeWithText("作者").assertIsDisplayed()
    }

    @Test
    fun `没有下一页时过滤为空不引导加载更多`() = runComposeUiTest {
        val state = newState(listOf(Manga(id = "1", name = "连载作品", state = "连载")), hasMore = false)
        state.switchSearchEndFilter("完结")
        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithText("没有符合筛选条件的作品").assertIsDisplayed()
        onNodeWithText("可以切换状态 / 排序，或换个关键词再搜").assertIsDisplayed()
        onNodeWithText("加载更多").assertDoesNotExist()
        onAllNodesWithText("加载更多", substring = true).assertCountEquals(0)
    }

    @Test
    fun `加载下一页过程中过滤为空不引导再点按钮`() = runComposeUiTest {
        val state = newState(
            listOf(Manga(id = "1", name = "连载作品", state = "连载")),
            hasMore = true,
            loadingMore = true,
        )
        state.switchSearchEndFilter("完结")
        setContent {
            MaterialTheme {
                SearchScreenContent(state, onOpen = {}, extraMenu = { emptyList() }, onLoadMore = {})
            }
        }
        waitForIdle()

        onNodeWithText("没有符合筛选条件的作品").assertIsDisplayed()
        onNodeWithText("正在加载下一页，稍候会自动刷新").assertIsDisplayed()
        onAllNodesWithText("加载更多").assertCountEquals(0)
    }

    @Test
    fun `切换筛选会裁剪多选并保持计数与批量动作一致`() {
        val state = newState(
            listOf(
                Manga(id = "1", name = "连载作品", state = "连载"),
                Manga(id = "2", name = "完结作品A", state = "完结"),
                Manga(id = "3", name = "完结作品B", end = "完结"),
            ),
        )
        state.toggleBrowseSelectionMode()
        state.selectAllBrowse()
        assertEquals(setOf("1", "2", "3"), state.browseSelection)

        state.switchSearchEndFilter("完结")
        assertEquals(setOf("2", "3"), state.browseSelection)
        assertEquals(2, state.visibleBrowseCount())
        assertEquals(listOf("2", "3"), state.selectedBrowseMangas().map { it.id })
        assertEquals(state.browseSelection.size, state.selectedBrowseMangas().size)

        // 可见集已全选时再点全选 → 取消全选；再点 → 重新全选可见集
        state.selectAllBrowse()
        assertTrue(state.browseSelection.isEmpty())
        assertTrue(state.selectedBrowseMangas().isEmpty())
        state.selectAllBrowse()
        assertEquals(setOf("2", "3"), state.browseSelection)

        assertEquals(2, state.addBrowseSelectionToShelf())
        assertTrue(state.shelfItems.any { it.mangaId == "2" })
        assertTrue(state.shelfItems.any { it.mangaId == "3" })
        assertFalse(state.shelfItems.any { it.mangaId == "1" })
    }

    @Test
    fun `新搜索会重置筛选排序与搜索页多选`() = runBlocking {
        val state = newState(
            listOf(
                Manga(id = "1", name = "连载作品", state = "连载"),
                Manga(id = "2", name = "完结作品", state = "完结"),
            ),
        )
        state.switchSearchEndFilter("完结")
        state.switchSearchSort(SearchSort.TITLE)
        state.toggleBrowseSelectionMode()
        state.toggleBrowseSelection("2")
        assertEquals(setOf("2"), state.browseSelection)

        state.switchSource(ContentSource.LOCAL)
        state.search("新关键词")

        assertEquals("", state.searchEndFilter)
        assertEquals(SearchSort.DEFAULT, state.searchSort)
        assertTrue(state.browseSelection.isEmpty())
        assertEquals("新关键词", state.lastKeyword)
    }
}
