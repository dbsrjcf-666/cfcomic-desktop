package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 版本前缀识别与分组排序。 */
class ChapterEditionTest {

    @Test
    fun `识别版本前缀`() {
        assertEquals("全彩版", ChapterEdition.label("全彩版：第12話[全彩]"))
        assertEquals("单行本", ChapterEdition.label("单行本：第01卷"))
        assertEquals("", ChapterEdition.label("第01话"))
        assertEquals("全彩版", ChapterEdition.label("【全彩版】第3话"))
        assertEquals("", ChapterEdition.label("01卷附录"))
    }

    @Test
    fun `分组顺序：原版 → 全彩 → 单行本`() {
        val titles = listOf(
            "单行本：第01卷",
            "全彩版：第1话",
            "第1话",
            "全彩版：第2话",
            "第2话",
            "单行本：第02卷",
        )
        val sorted = titles.sortedWith(
            compareBy(
                { ChapterEdition.rank(ChapterEdition.label(it)) },
                { ChapterEdition.label(it) },
                { ChapterNumber.sortKey(it) },
                { it },
            ),
        )
        assertEquals(
            listOf("第1话", "第2话", "全彩版：第1话", "全彩版：第2话", "单行本：第01卷", "单行本：第02卷"),
            sorted,
        )
    }

    @Test
    fun `自然排序把数字按数值比较`() {
        assertTrue(ChapterNumber.naturalCompare("附录10", "附录2") > 0)
        assertTrue(ChapterNumber.naturalCompare("第2卷附录", "第10卷附录") < 0)
        assertEquals(0, ChapterNumber.naturalCompare("番外", "番外"))
    }
}
