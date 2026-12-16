package com.zycomic.app.desktop.ui

import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 服务端把图片地址写成裸 IP（`https://52.128.242.34:8088/static/upload3/...`）时，
 * 图片层要认出它属于哪个源、换成本源图源池里的域名，而不是干等一个连不上的 IP。
 */
class ImageHostPoolTest {

    private val manwaPool = listOf("mwfimsvfast18.cc", "mwfimsvfast40.cc", "newmwtuyuan1.cc")
    private val jmPool = listOf("cdn-msp.jpmirror1.cc", "cdn-msp.jmapinodeudzn.net")
    private val picacgPool = listOf("storage-b.picacomic.com")

    private fun setUp() = ImageHostGroups.update(listOf(manwaPool, jmPool, picacgPool))

    @After
    fun tearDown() = ImageHostGroups.update(emptyList())

    @Test
    fun `漫蛙封面的裸 IP 改写成图源池域名`() {
        setUp()
        val url = "https://52.128.242.34:8088/static/upload3/book/id/24379/cover_1.jpg?v=1723606220"
        assertEquals(
            "https://mwfimsvfast18.cc/static/upload3/book/id/24379/cover_1.jpg?v=1723606220",
            ImageHostGroups.rewriteHost(url),
        )

        val candidates = imageCandidates(url)
        assertEquals("https://mwfimsvfast18.cc/static/upload3/book/id/24379/cover_1.jpg?v=1723606220", candidates.first())
        assertTrue(url in candidates, "改写后的地址也失败时要能退回原地址")
        assertTrue(
            "https://mwfimsvfast40.cc/static/upload3/book/id/24379/cover_1.jpg?v=1723606220" in candidates,
            "同组备用域名也要排队，实际：$candidates",
        )
    }

    @Test
    fun `JM 封面与正文图的路径也认得出来`() {
        setUp()
        assertEquals(
            "https://cdn-msp.jpmirror1.cc/media/albums/1489268_3x4.jpg",
            ImageHostGroups.rewriteHost("http://172.96.160.224:8088/media/albums/1489268_3x4.jpg"),
        )
        assertEquals(
            "https://cdn-msp.jpmirror1.cc/media/photos/123.jpg",
            ImageHostGroups.rewriteHost("https://172.96.160.224:8088/media/photos/123.jpg"),
        )
    }

    @Test
    fun `第三方图床与哔咔 tobeimg 不被改写`() {
        setUp()
        assertNull(ImageHostGroups.rewriteHost("https://astramanga.org/media/titles/12157/cover.webp"), "插件封面")
        assertNull(ImageHostGroups.rewriteHost("https://cdn.banshanren.com/file/s-media/image/cover/x.webp"), "小说封面")
        assertNull(ImageHostGroups.rewriteHost("https://storage-b.picacomic.com/static/tobeimg/x.jpg"), "哔咔图床")
    }

    @Test
    fun `池内域名不动，交给同组备用域名`() {
        setUp()
        val url = "https://cdn-msp.jmapinodeudzn.net/media/albums/1489268_3x4.jpg"
        assertNull(ImageHostGroups.rewriteHost(url))
        val candidates = imageCandidates(url)
        assertEquals(url, candidates.first(), "池内域名不该被改写")
        assertTrue("https://cdn-msp.jpmirror1.cc/media/albums/1489268_3x4.jpg" in candidates, "应当排上同组备用域名")
    }

    @Test
    fun `图源池为空时不动地址`() {
        ImageHostGroups.update(emptyList())
        val url = "https://52.128.242.34:8088/static/upload3/book/id/1/cover_1.jpg"
        assertNull(ImageHostGroups.rewriteHost(url))
        assertEquals(listOf(url), imageCandidates(url))
    }
}
