package com.zycomic.app.desktop

import com.zycomic.app.novel.BUILTIN_BQG_RULE
import com.zycomic.app.novel.NovelSelector
import com.zycomic.app.novel.RuleNovelSource
import org.jsoup.Jsoup
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 浏览规则：分类列表解析、逗号候选选择器。 */
class NovelBrowseRuleTest {

    @Test
    fun `逗号分隔的选择器会依次尝试`() {
        val html = """
            <ul><li><span class="s2">《<a href="/1_1/">书名甲</a>》</span>
                <span class="s5">作者甲</span></li></ul>
        """.trimIndent()
        val doc = Jsoup.parse(html)
        val item = doc.selectFirst("li")!!
        assertEquals("书名甲", NovelSelector.extract(item, "span.s2 a, dl dt a"))
        assertEquals("作者甲", NovelSelector.extract(item, "span.s5, dl dt span"))
        assertEquals("/1_1/", NovelSelector.extract(item, "span.s2 a@href, dl dt a@href"))
    }

    @Test
    fun `内置笔趣阁带分类`() {
        assertTrue(BUILTIN_BQG_RULE.categories.size >= 8)
        assertTrue(BUILTIN_BQG_RULE.categories.any { it.name == "玄幻" })
    }

    @Test
    fun `规则书源暴露分类`() {
        val source = RuleNovelSource(BUILTIN_BQG_RULE)
        assertEquals(BUILTIN_BQG_RULE.categories.map { it.name }, source.categories.map { it.name })
    }
}