package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 线路候选：上次成功的线路优先，其余按配置顺序。
 */
class RouteCandidatesTest {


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
