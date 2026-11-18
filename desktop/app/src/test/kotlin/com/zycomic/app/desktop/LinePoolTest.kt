package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 线路池合并：API 线路 + 备用域名。 */
class LinePoolTest {

    @Test
    fun `备用域名补 https 前缀`() {
        val pool = fullLinePool(listOf("https://api.example.com"), listOf("img1.example.com", "img2.example.com"))
        assertEquals(
            listOf("https://api.example.com", "https://img1.example.com", "https://img2.example.com"),
            pool,
        )
    }

    @Test
    fun `已有协议的域名不重复加前缀`() {
        val pool = fullLinePool(emptyList(), listOf("http://a.example.com", "https://b.example.com"))
        assertEquals(listOf("http://a.example.com", "https://b.example.com"), pool)
    }

    @Test
    fun `去重并去掉空白与尾斜杠`() {
        val pool = fullLinePool(
            listOf("https://a.example.com/", "  "),
            listOf("a.example.com/", "https://a.example.com"),
        )
        assertEquals(listOf("https://a.example.com"), pool)
    }

    @Test
    fun `空配置得到空池`() {
        assertTrue(fullLinePool(emptyList(), emptyList()).isEmpty())
    }
}