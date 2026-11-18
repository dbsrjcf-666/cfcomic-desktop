package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 线路候选：JM 要「配置的 lines2 + 内置备用」，与手机端一致。
 */
class RouteCandidatesTest {

    @Test
    fun `没有配置时用内置备用线路`() {
        val lines = jmLineCandidates(emptyList())
        assertEquals(JM_OFFLINE_LINES, lines)
        assertTrue(lines.size >= 4)
    }

    @Test
    fun `配置线路排在前面`() {
        val configured = listOf("https://a.example", "https://b.example")
        val lines = jmLineCandidates(configured)
        assertEquals(configured + JM_OFFLINE_LINES, lines)
    }

    @Test
    fun `去重且保持顺序`() {
        val configured = listOf("https://a.example", JM_OFFLINE_LINES.first(), "https://a.example")
        val lines = jmLineCandidates(configured)
        assertEquals(lines.distinct(), lines)
        assertEquals("https://a.example", lines.first())
        assertEquals(1, lines.count { it == JM_OFFLINE_LINES.first() })
    }

    @Test
    fun `空白项被过滤`() {
        assertTrue(jmLineCandidates(listOf("", "  ")).none { it.isBlank() })
    }

    @Test
    fun `上次线路排在最前`() {
        val lines = routeCandidates("https://last.example", listOf("https://a.example", "https://b.example"))
        assertEquals("https://last.example", lines.first())
        assertEquals(3, lines.size)
    }

    @Test
    fun `上次线路也在配置里时不会重复`() {
        val lines = routeCandidates("https://a.example", listOf("https://a.example", "https://b.example"))
        assertEquals(listOf("https://a.example", "https://b.example"), lines)
    }

    @Test
    fun `没有上次记录时按配置顺序`() {
        val configured = listOf("https://a.example", "https://b.example")
        assertEquals(configured, routeCandidates(null, configured))
        assertEquals(configured, routeCandidates("   ", configured))
    }
}
