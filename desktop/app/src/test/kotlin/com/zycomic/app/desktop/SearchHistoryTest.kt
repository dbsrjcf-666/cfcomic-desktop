package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 搜索历史：去重（大小写不敏感）、最近在前、超长截断。
 */
class SearchHistoryTest {

    @Test
    fun `新搜索排在最前`() {
        val list = pushSearchHistory(listOf("校园"), "热血")
        assertEquals(listOf("热血", "校园"), list)
    }

    @Test
    fun `重复搜索会被提到最前而不是重复出现`() {
        val list = pushSearchHistory(listOf("热血", "校园", "治愈"), "校园")
        assertEquals(listOf("校园", "热血", "治愈"), list)
        assertEquals(1, list.count { it == "校园" })
    }

    @Test
    fun `大小写不同视为同一条`() {
        val list = pushSearchHistory(listOf("Dragon Ball"), "dragon ball")
        assertEquals(1, list.size)
        assertEquals("dragon ball", list.first())
    }

    @Test
    fun `空白关键词不记录`() {
        val current = listOf("热血")
        assertEquals(current, pushSearchHistory(current, ""))
        assertEquals(current, pushSearchHistory(current, "   "))
    }

    @Test
    fun `超过上限时截断`() {
        var list = emptyList<String>()
        (1..30).forEach { list = pushSearchHistory(list, "关键词$it") }
        assertEquals(SEARCH_HISTORY_LIMIT, list.size)
        assertEquals("关键词30", list.first())
        assertTrue(list.none { it == "关键词1" })
    }

    @Test
    fun `首尾空白会被去掉`() {
        assertEquals(listOf("热血"), pushSearchHistory(emptyList(), "  热血  "))
    }
}
