package com.zycomic.app.desktop

import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 历史页相关纯逻辑：来源→内容源映射、按天分组、相对时间。
 */
class HistoryLogicTest {

    private fun item(id: String, lastReadAt: Long, source: String = "manwa") =
        ShelfItem(mangaId = id, title = "作品$id", lastReadAt = lastReadAt, source = source)

    @Test
    fun `来源标签映射到对应内容源`() {
        assertEquals(ContentSource.MANWA, sourceForHistoryTag("manwa"))
        assertEquals(ContentSource.JM, sourceForHistoryTag("jm"))
        assertEquals(ContentSource.PICACG, sourceForHistoryTag("picacg"))
        assertEquals(ContentSource.LOCAL, sourceForHistoryTag("local"))
        assertEquals(ContentSource.PLUGIN, sourceForHistoryTag("plugin"))
        // 未知来源按漫蛙处理（老数据没有 source 字段）
        assertEquals(ContentSource.MANWA, sourceForHistoryTag(""))
        // 大小写不敏感
        assertEquals(ContentSource.JM, sourceForHistoryTag("JM"))
    }

    @Test
    fun `按最近阅读时间分组`() {
        val now = 1_000_000_000_000L
        val day = 24 * 60 * 60 * 1000L
        val items = listOf(
            item("today", now - 1000),
            item("yesterday", now - day - 1000),
            item("week", now - 3 * day),
            item("old", now - 30 * day),
        )
        val groups = com.zycomic.app.desktop.ui.groupByDay(items, now)
        assertEquals(listOf("今天", "昨天", "本周", "更早"), groups.map { it.first })
        assertEquals(listOf("today"), groups[0].second.map { it.mangaId })
        assertEquals(listOf("yesterday"), groups[1].second.map { it.mangaId })
    }

    @Test
    fun `组内按时间倒序`() {
        val now = 1_000_000_000_000L
        val items = listOf(item("a", now - 3000), item("b", now - 1000), item("c", now - 2000))
        val groups = com.zycomic.app.desktop.ui.groupByDay(items, now)
        assertEquals(listOf("b", "c", "a"), groups.single().second.map { it.mangaId })
    }

    @Test
    fun `相对时间文案`() {
        val now = 1_000_000_000_000L
        assertEquals("刚刚", com.zycomic.app.desktop.ui.relativeTime(now - 10_000, now))
        assertEquals("5 分钟前", com.zycomic.app.desktop.ui.relativeTime(now - 5 * 60_000, now))
        assertEquals("3 小时前", com.zycomic.app.desktop.ui.relativeTime(now - 3 * 3_600_000, now))
        assertTrue(com.zycomic.app.desktop.ui.relativeTime(now - 40 * 86_400_000L, now).contains("-"))
        assertEquals("", com.zycomic.app.desktop.ui.relativeTime(0, now))
    }

    @Test
    fun `来源中文名`() {
        assertEquals("漫蛙", com.zycomic.app.desktop.ui.sourceLabel("manwa"))
        assertEquals("JM", com.zycomic.app.desktop.ui.sourceLabel("jm"))
        assertEquals("哔咔", com.zycomic.app.desktop.ui.sourceLabel("picacg"))
    }
}
