package com.zycomic.app.desktop

import com.zycomic.app.novel.LegadoConverter
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 「阅读/Legado」书源 → 本项目规则。 */
class LegadoConverterTest {

    private val sample = """
    {
      "bookSourceName": "示例书源",
      "bookSourceUrl": "https://www.example.com",
      "searchUrl": "/search?q={{key}}",
      "ruleSearch": {
        "bookList": "class.result-item",
        "name": "tag.h3.0@text",
        "author": "class.author.0@text",
        "bookUrl": "tag.a.0@href",
        "coverUrl": "tag.img.0@src"
      },
      "ruleBookInfo": { "name": "id.info@text", "intro": "class.intro@text", "coverUrl": "tag.img.0@src" },
      "ruleToc": { "chapterList": "class.chapter-list@tag.li", "chapterName": "tag.a.0@text", "chapterUrl": "tag.a.0@href" },
      "ruleContent": { "content": "id.content@html" }
    }
    """.trimIndent()

    @Test
    fun `转换出可用的规则`() {
        val results = LegadoConverter.convertMany(sample)
        assertEquals(1, results.size)
        val rule = results[0].rule
        assertNotNull(rule)
        assertEquals("示例书源", rule.name)
        assertEquals(listOf("https://www.example.com"), rule.baseUrls)
        assertEquals(".result-item", rule.search.item)
        assertEquals("h3:eq(0)", rule.search.title)
        assertEquals("a:eq(0)@href", rule.search.link)
        assertEquals("#content@html", rule.content.text)
    }

    @Test
    fun `选择器支持 class id tag 与索引`() {
        assertEquals(".item:eq(0)" to "href", LegadoConverter.css("class.item.0@href"))
        assertEquals("#content" to "text", LegadoConverter.css("id.content@text"))
        assertEquals("a" to "src", LegadoConverter.css("tag.a@src"))
    }

    @Test
    fun `JS 规则会被保留而不是丢弃`() {
        val converted = LegadoConverter.css("@js:'第' + 1 + '章'")
        assertNotNull(converted)
        assertTrue(converted.first.startsWith("@js:"))
    }

    @Test
    fun `CSS 加 JS 组合规则保留两段`() {
        val converted = LegadoConverter.css("class.content@js:result.replace('a','b')")
        assertNotNull(converted)
        assertTrue(converted.first.contains(".content"))
        assertTrue(converted.first.contains("@js:"))
    }

    @Test
    fun `数组书源逐个转换`() {
        val json = "[$sample,$sample]"
        assertEquals(2, LegadoConverter.convertMany(json).size)
    }
}