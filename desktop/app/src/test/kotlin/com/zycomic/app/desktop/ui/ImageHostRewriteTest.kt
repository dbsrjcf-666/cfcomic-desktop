package com.zycomic.app.desktop.ui

import org.junit.Test
import kotlin.test.assertEquals

/** 换图源域名：保留路径，只替换 host。 */
class ImageHostRewriteTest {

    @Test
    fun `替换 https 域名`() {
        assertEquals(
            "https://b.example.com/media/1.jpg",
            withImageHost("https://a.example.com/media/1.jpg", "b.example.com"),
        )
    }

    @Test
    fun `备用域名带协议也能处理`() {
        assertEquals(
            "https://b.example.com/media/1.jpg",
            withImageHost("https://a.example.com/media/1.jpg", "https://b.example.com"),
        )
    }

    @Test
    fun `不是完整地址时原样返回`() {
        assertEquals("media/1.jpg", withImageHost("media/1.jpg", "b.example.com"))
    }
}