package com.zycomic.app.desktop.ui

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 作者字段拆分：站点的作者经常写成一个字符串里多个名字，
 * 必须拆开才能单独点搜。
 */
class AuthorParseTest {

    @Test
    fun `单个作者原样返回`() {
        assertEquals(listOf("某某老师"), parseAuthors("某某老师"))
    }

    @Test
    fun `多种分隔符都能拆`() {
        assertEquals(listOf("A", "B"), parseAuthors("A/B"))
        assertEquals(listOf("A", "B"), parseAuthors("A、B"))
        assertEquals(listOf("A", "B"), parseAuthors("A，B"))
        assertEquals(listOf("A", "B"), parseAuthors("A,B"))
        assertEquals(listOf("A", "B"), parseAuthors("A & B"))
    }

    @Test
    fun `首尾空白与重复项被清理`() {
        assertEquals(listOf("A", "B"), parseAuthors("  A /  A / B  "))
    }

    @Test
    fun `空作者返回空列表`() {
        assertTrue(parseAuthors("").isEmpty())
        assertTrue(parseAuthors("   ").isEmpty())
        assertTrue(parseAuthors("//、").isEmpty())
    }
}
