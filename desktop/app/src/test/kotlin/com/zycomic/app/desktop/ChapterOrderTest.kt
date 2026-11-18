package com.zycomic.app.desktop

import com.zycomic.app.desktop.ui.chapterOrder
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 章节排序：按章节号（支持中文数字）。 */
class ChapterOrderTest {

    @Test
    fun `阿拉伯数字章节号`() {
        assertEquals(2.0, chapterOrder("第2章 开始", "abc"), 0.001)
        assertTrue(chapterOrder("第2章", "x") < chapterOrder("第10章", "x"))
    }

    @Test
    fun `中文数字也能排序`() {
        assertEquals(12.0, ChapterNumber.parse("第十二章 源头")!!, 0.001)
        assertEquals(108.0, ChapterNumber.parse("第一百零八章 回仙古")!!, 0.001)
        assertEquals(200.0, ChapterNumber.parse("第两百章")!!, 0.001)
        assertTrue(chapterOrder("第九章", "x") < chapterOrder("第十章", "x"))
        assertTrue(chapterOrder("第十章", "x") < chapterOrder("第十一章", "x"))
        assertTrue(chapterOrder("第九十九章", "x") < chapterOrder("第一百章", "x"))
    }

    @Test
    fun `全角数字章节号`() {
        assertEquals(5.0, ChapterNumber.parse("第５话")!!, 0.001)
    }

    @Test
    fun `序章排最前，番外排最后`() {
        assertEquals(-1.0, chapterOrder("序章 大荒", "chapter_77"), 0.001)
        assertEquals(1e9, chapterOrder("番外", "extra"), 0.001)
        assertTrue(chapterOrder("序章", "x") < chapterOrder("第一章", "y"))
        assertTrue(chapterOrder("番外", "x") > chapterOrder("第一百章", "y"))
    }
    @Test
    fun `公告类标题不会被当成章节号`() {
        assertEquals(null, ChapterNumber.parse("求一张月票"))
        assertEquals(null, ChapterNumber.parse("请假一天"))
        assertEquals(null, ChapterNumber.parse("三更求张月票"))
        assertEquals(null, ChapterNumber.parse("今天两章都在晚上更新"))
    }

    @Test
    fun `两位数不会排到一百后面`() {
        assertTrue(chapterOrder("第9話", "x") < chapterOrder("第100話", "x"))
        assertTrue(chapterOrder("全彩版：第19話", "x") < chapterOrder("全彩版：第20話", "x"))
    }

    @Test
    fun `卷条目按卷号排`() {
        assertEquals(11.0, ChapterNumber.parse("第11卷")!!, 0.001)
        assertEquals(1.0, ChapterNumber.parse("全彩版：第1卷")!!, 0.001)
    }
    @Test
    fun `真实漫画目录能按数字排好`() {
        val titles = listOf(
            "第05話", "第06話", "第07話", "第08話", "第09話",
            "第100話", "第101話", "第102話",
            "第125話", "第126話", "第127話", "第128話",
            "第12話", "第13話", "第14話", "第15話",
        )
        val sorted = titles.sortedWith(
            compareBy({ ChapterNumber.sortKey(it) }, { it }),
        )
        assertEquals(
            listOf(
                "第05話", "第06話", "第07話", "第08話", "第09話",
                "第12話", "第13話", "第14話", "第15話",
                "第100話", "第101話", "第102話",
                "第125話", "第126話", "第127話", "第128話",
            ),
            sorted,
        )
    }

    @Test
    fun `真实小说目录公告排到后面`() {
        val titles = listOf(
            "序章 大荒",
            "九月爆发,求保底月票!奋起冲第一",
            "新书，11月1日上传",
            "求月票保第一，明天狂化爆发，请入内一看",
            "第一千七百七十九章 天下第一烧烤大会",
            "第一千二百三十一章 天神境第一人",
            "第一章 朝气蓬勃",
            "第三百一十章 我名石昊【第一章】",
        )
        val sorted = titles.sortedWith(compareBy({ ChapterNumber.sortKey(it) }, { it }))
        assertEquals("序章 大荒", sorted.first())
        // 前五章应该是：序章 → 第一章 → 310 → 1231 → 1779
        assertEquals("第一章 朝气蓬勃", sorted[1])
        assertEquals("第三百一十章 我名石昊【第一章】", sorted[2])
        assertEquals("第一千二百三十一章 天神境第一人", sorted[3])
        assertEquals("第一千七百七十九章 天下第一烧烤大会", sorted[4])
    }
    @Test
    fun `116到120之间不会插入第11话`() {
        val titles = listOf("第116话", "第117话", "第118话", "第119话", "第11话", "第120话", "第121话")
        val sorted = titles.sortedWith(compareBy({ ChapterNumber.sortKey(it) }, { it }))
        assertEquals(
            listOf("第11话", "第116话", "第117话", "第118话", "第119话", "第120话", "第121话"),
            sorted,
        )
    }

    @Test
    fun `107到113之间不会插入第10话`() {
        val titles = listOf("第107话", "第108话", "第109话", "第10话", "第110话", "第111话", "第112话", "第113话")
        val sorted = titles.sortedWith(compareBy({ ChapterNumber.sortKey(it) }, { it }))
        assertEquals(
            listOf("第10话", "第107话", "第108话", "第109话", "第110话", "第111话", "第112话", "第113话"),
            sorted,
        )
    }
}