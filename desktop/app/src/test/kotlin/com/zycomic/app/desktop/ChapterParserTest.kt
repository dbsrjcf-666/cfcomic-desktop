package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 结构化章节解析与排序。 */
class ChapterParserTest {

    private fun sort(titles: List<String>): List<String> =
        titles.map { it to ChapterParser.parse(it) }
            .sortedWith(
                compareBy(
                    { ChapterEdition.rank(it.second.edition) },
                    { it.second.edition },
                    { it.second.order },
                    { it.first },
                ),
            )
            .map { it.first }

    @Test
    fun `序章与宣传公告的归属`() {
        assertEquals(ChapterInfo.Type.PROLOGUE, ChapterParser.parse("序章 大荒").type)
        assertEquals(ChapterInfo.Type.PROMO, ChapterParser.parse("动画宣传2").type)
        assertEquals(ChapterInfo.Type.PROMO, ChapterParser.parse("第1回官方人气投票").type)
        assertEquals(ChapterInfo.Type.PROMO, ChapterParser.parse("求一张月票").type)
        assertEquals(ChapterInfo.Type.EXTRA, ChapterParser.parse("第12话 番外").type)
        assertEquals(ChapterInfo.Type.APPENDIX, ChapterParser.parse("01卷附录").type)
    }

    @Test
    fun `附录排在对应卷一正文之后`() {
        val titles = listOf("第02话", "01卷附录", "第01话", "02卷附录", "第1卷")
        assertEquals(
            listOf("第01话", "第1卷", "01卷附录", "第02话", "02卷附录"),
            sort(titles),
        )
    }

    @Test
    fun `宣传与番外排到后面`() {
        val titles = listOf("动画宣传2", "第01话", "第02话", "第12话 番外", "求一张月票")
        val sorted = sort(titles)
        assertEquals("第01话", sorted[0])
        assertEquals("第02话", sorted[1])
        assertEquals("第12话 番外", sorted[2])
        assertTrue(sorted.indexOf("动画宣传2") > sorted.indexOf("第12话 番外"))
        assertTrue(sorted.indexOf("求一张月票") > sorted.indexOf("动画宣传2"))
    }

    @Test
    fun `小数章节号`() {
        val info = ChapterParser.parse("第42.5话")
        assertEquals(42.5, info.order, 0.001)
    }

    @Test
    fun `中文数字章节`() {
        assertEquals(108.0, ChapterParser.parse("第一百零八章").order, 0.001)
        assertEquals(12.0, ChapterParser.parse("全彩版：第12話[全彩]").order, 0.001)
    }
}
