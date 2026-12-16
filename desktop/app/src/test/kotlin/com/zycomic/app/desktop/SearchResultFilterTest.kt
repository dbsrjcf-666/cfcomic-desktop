package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Manga
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 搜索页客户端筛选/排序的纯逻辑回归。 */
class SearchResultFilterTest {

    private fun manga(
        id: String,
        name: String = "作品$id",
        author: String = "",
        state: String = "",
        end: String = "",
    ) = Manga(id = id, name = name, author = author, state = state, end = end)

    @Test
    fun `全部筛选和默认排序保持原顺序且不改入参`() {
        val items = listOf(
            manga("1", name = "乙", state = "连载"),
            manga("2", name = "甲", state = "完结"),
            manga("3", name = "丙", end = "完结"),
        )
        val snapshot = items.toList()
        val result = filterAndSortSearchResults(items, "", SearchSort.DEFAULT)
        assertEquals(items.map { it.id }, result.map { it.id })
        assertEquals(snapshot, items, "筛选/排序不应修改入参列表")
    }

    @Test
    fun `未知筛选值按全部处理`() {
        val items = listOf(manga("1", state = "连载"), manga("2", state = "完结"))
        val result = filterAndSortSearchResults(items, "不存在的筛选", SearchSort.DEFAULT)
        assertEquals(listOf("1", "2"), result.map { it.id })
    }

    @Test
    fun `按状态筛选且 state 或 end 任一命中`() {
        val items = listOf(
            manga("a", state = "连载"),
            manga("b", end = "完结"),
            manga("c", state = "完结", end = "连载"),
            manga("d"),
            manga("e", state = "连载", end = "完结"),
        )
        val finished = filterAndSortSearchResults(items, "完结", SearchSort.DEFAULT)
        assertEquals(listOf("b", "c", "e"), finished.map { it.id })

        // state/end 都空按未完结处理，所以「连载」也包含 d
        val ongoing = filterAndSortSearchResults(items, "连载", SearchSort.DEFAULT)
        assertEquals(listOf("a", "c", "d", "e"), ongoing.map { it.id })
    }

    @Test
    fun `按书名排序忽略大小写且空值排后保持稳定`() {
        val items = listOf(
            manga("1", name = "Beta"),
            manga("2", name = ""),
            manga("3", name = "alpha"),
            manga("4", name = "ALPHA"),
            manga("5", name = "   "),
        )
        val result = filterAndSortSearchResults(items, "", SearchSort.TITLE)
        assertEquals(listOf("3", "4", "1", "2", "5"), result.map { it.id })
    }

    @Test
    fun `按作者排序空值排后`() {
        val items = listOf(
            manga("1", author = "Zed"),
            manga("2", author = "  "),
            manga("3", author = "amy"),
            manga("4", author = ""),
            manga("5", author = "Amy"),
        )
        val result = filterAndSortSearchResults(items, "", SearchSort.AUTHOR)
        assertEquals(listOf("3", "5", "1", "2", "4"), result.map { it.id })
    }

    @Test
    fun `筛选与排序组合`() {
        val items = listOf(
            manga("1", name = "B", state = "完结"),
            manga("2", name = "A", state = "连载"),
            manga("3", name = "C", end = "完结"),
        )
        val result = filterAndSortSearchResults(items, "完结", SearchSort.TITLE)
        assertEquals(listOf("1", "3"), result.map { it.id })
    }

    @Test
    fun `空列表在任意筛选排序下仍为空`() {
        SearchSort.entries.forEach { sort ->
            listOf("", "连载", "完结").forEach { filter ->
                val result = filterAndSortSearchResults(emptyList(), filter, sort)
                assertEquals(emptyList(), result)
            }
        }
    }

    @Test
    fun `默认排序返回的列表仍与内容一致`() {
        val items = listOf(manga("1"), manga("2"))
        val snapshot = items.toList()
        val result = filterAndSortSearchResults(items, "", SearchSort.DEFAULT)
        assertEquals(items, result)
        // 允许未来实现复制列表，但内容必须一致且不能改入参
        assertEquals(snapshot, items, "筛选/排序不应修改入参列表")
    }

    @Test
    fun `无连载状态数据判定`() {
        assertFalse(hasSearchStateData(emptyList()))
        assertFalse(hasSearchStateData(listOf(manga("1"), manga("2", state = "  ", end = ""))))
        assertTrue(hasSearchStateData(listOf(manga("1"), manga("2", state = "完结"))))
        assertTrue(hasSearchStateData(listOf(manga("1", end = "连载"))))
    }
}
