package com.zycomic.app.desktop

import com.zycomic.app.platform.PlatformCatalog
import com.zycomic.app.platform.PlatformRankRepo
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 宇总排行三个平台的解析逻辑（纯字符串，不联网）。 */
class PlatformRankTest {

    @Test
    fun `B 站榜单解析标题封面和排名`() {
        val html = """
            <div class="_rank-item_a">
              <a title="作品甲"><img src="https://i0.hdslb.com/bfs/manga/a.avif@204w"/></a>
            </div>
            <div class="_rank-item_b">
              <a title="作品乙"><img src="https://i0.hdslb.com/bfs/manga/b.webp@204w"/></a>
            </div>
        """.trimIndent()

        val items = PlatformRankRepo.parseBilibili(html)
        assertEquals(2, items.size)
        assertEquals("作品甲", items[0].title)
        assertEquals(1, items[0].rank)
        assertTrue(items[0].coverUrl.endsWith(".avif@204w.png"))
        assertEquals("作品乙", items[1].title)
        assertEquals(2, items[1].rank)
    }

    @Test
    fun `腾讯榜单解析相对封面和专辑 id`() {
        val html = """
            <a class="comic-link" href="/comic/index/id/12345">
              <img class="comic-cover" src="/covers/1.jpg"/>
              <strong class="comic-title">作品丙</strong>
            </a>
        """.trimIndent()

        val items = PlatformRankRepo.parseTencent(html)
        assertEquals(1, items.size)
        assertEquals("作品丙", items[0].title)
        assertEquals("12345", items[0].externalId)
        assertEquals("https://m.ac.qq.com/covers/1.jpg", items[0].coverUrl)
    }

    @Test
    fun `快看榜单解析 JSON`() {
        val body = """
            {"data":{"topics":[
              {"id":11,"title":"作品丁","image_url":"https://x/1.jpg"},
              {"id":12,"title":"作品戊","image_url":"https://x/2.jpg"}
            ]}}
        """.trimIndent()

        val items = PlatformRankRepo.parseKuaikan(body)
        assertEquals(2, items.size)
        assertEquals("作品丁", items[0].title)
        assertEquals("11", items[0].externalId)
        assertEquals("https://x/2.jpg", items[1].coverUrl)
        assertEquals(2, items[1].rank)
    }

    @Test
    fun `非法榜单内容返回空列表`() {
        assertTrue(PlatformRankRepo.parseKuaikan("not json").isEmpty())
        assertTrue(PlatformRankRepo.parseBilibili("<html></html>").isEmpty())
        assertTrue(PlatformRankRepo.parseTencent("<html></html>").isEmpty())
    }

    @Test
    fun `平台目录默认子榜有效`() {
        val platform = PlatformCatalog.platforms.first { it.id.id == "BILIBILI" }
        assertTrue(platform.isValidSub(platform.defaultSub))
        assertEquals("哔哩哔哩", platform.label)
        assertEquals(3, PlatformCatalog.platforms.size)
    }
}
