package com.zycomic.app.desktop

import com.zycomic.app.net.ManwaFilters
import com.zycomic.app.net.ManwaTags
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 漫蛙标签表与多选参数拼装的单元测试（不联网）。
 */
class ManwaTagsTest {

    @Test
    fun `快捷标签都来自全量表`() {
        assertTrue(ManwaTags.QUICK.isNotEmpty())
        val missing = ManwaTags.QUICK.filterNot { ManwaTags.ALL.contains(it) }
        assertTrue(missing.isEmpty(), "快捷标签不在全量表里: $missing")
    }

    @Test
    fun `全量表足够详细`() {
        // Android 端内置 610 个，桌面端保持同一份
        assertTrue(ManwaTags.ALL.size >= 500, "标签数量偏少: ${ManwaTags.ALL.size}")
        assertEquals(ManwaTags.ALL.size, ManwaTags.ALL.distinct().size, "全量表有重复项")
    }

    @Test
    fun `多选标签按逗号拼接`() {
        assertEquals("热血,校园", ManwaTags.toQuery(listOf("热血", "校园")))
        assertEquals("", ManwaTags.toQuery(emptyList()))
        // 顺序即选择顺序，不能排序
        assertEquals("校园,热血", ManwaTags.toQuery(listOf("校园", "热血")))
    }

    @Test
    fun `搜索按关键字过滤且空关键字返回全量`() {
        assertEquals(ManwaTags.ALL, ManwaTags.search(""))
        val hit = ManwaTags.search("校园")
        assertTrue(hit.isNotEmpty())
        assertTrue(hit.all { it.contains("校园") })
        assertTrue(hit.size < ManwaTags.ALL.size)
    }

    @Test
    fun `ManwaFilters快捷标签与全量表一致`() {
        assertEquals(ManwaTags.QUICK, ManwaFilters.TAGS)
    }
}
