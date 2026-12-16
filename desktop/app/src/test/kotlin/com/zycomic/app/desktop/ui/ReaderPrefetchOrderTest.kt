package com.zycomic.app.desktop.ui

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 整章预取的排期。
 *
 * 真正的下载没法在单测里跑，这里覆盖纯逻辑：排队顺序、去重、跳过已下载/空白。
 */
class ReaderPrefetchOrderTest {

    @Test
    fun `从当前页开始，先往后再补前面的`() {
        val pages = (0..4).map { "https://img/$it.jpg" }
        assertEquals(
            listOf(
                "https://img/2.jpg", "https://img/3.jpg", "https://img/4.jpg",
                "https://img/0.jpg", "https://img/1.jpg",
            ),
            prefetchOrder(pages, start = 2),
        )
    }

    @Test
    fun `起始页越界时夹回有效范围`() {
        val pages = listOf("a", "b", "c")
        assertEquals(listOf("c", "a", "b"), prefetchOrder(pages, start = 99))
        assertEquals(listOf("a", "b", "c"), prefetchOrder(pages, start = -5))
    }

    @Test
    fun `空章节不排队`() {
        assertTrue(prefetchOrder(emptyList(), 0).isEmpty())
    }

    @Test
    fun `空白与本地已下载的页不进队列`() {
        val plan = prefetchPlan(listOf(" https://a/1.jpg ", "", "   ", "file:///tmp/2.jpg", "https://a/1.jpg"))
        assertEquals(listOf("https://a/1.jpg"), plan)
    }

    @Test
    fun `保持顺序去重`() {
        val plan = prefetchPlan(listOf("https://a/1.jpg", "https://a/2.jpg", "https://a/1.jpg"))
        assertEquals(listOf("https://a/1.jpg", "https://a/2.jpg"), plan)
    }
}
