package com.zycomic.app.desktop

import com.zycomic.app.novel.BqgParser
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 笔趣阁页面解析（用精简的 HTML 片段，不联网）。 */
class NovelParserTest {

    private val base = "https://www.bqg9.xyz"

    @Test
    fun `搜索页解析出书名作者和链接`() {
        val html = """
            <table>
              <tr><td class="odd"><a href="/8_8187/">万古神帝</a></td>
                  <td class="even"><a href="/8_8187/1.html">第1章</a></td>
                  <td class="odd">飞天鱼</td><td class="even">3153K</td></tr>
              <tr><td class="odd"><a href="/9_9001/">另一本</a></td>
                  <td class="even"><a href="/9_9001/1.html">第1章</a></td>
                  <td class="odd">某作者</td><td class="even">100K</td></tr>
            </table>
        """.trimIndent()
        val hits = BqgParser.parseSearch(html, base)
        assertEquals(2, hits.size)
        assertEquals("万古神帝", hits[0].title)
        assertEquals("飞天鱼", hits[0].author)
        assertEquals("$base/8_8187/", hits[0].url)
    }

    @Test
    fun `详情页解析书名作者简介封面`() {
        val html = """
            <div id="info"><h1>万古神帝</h1><p>作&nbsp;者：飞天鱼</p></div>
            <div id="intro"><p>一段简介文字</p></div>
            <div id="fmimg"><img src="http://img.example/8187s.jpg"></div>
        """.trimIndent()
        val info = BqgParser.parseDetail(html, base)
        assertEquals("万古神帝", info.title)
        assertEquals("飞天鱼", info.author)
        assertTrue(info.intro.contains("简介"))
        assertEquals("http://img.example/8187s.jpg", info.cover)
    }

    @Test
    fun `目录解析成章节列表`() {
        val html = """
            <div id="list"><dl>
              <dd><a href="/8_8187/1.html">1.第1章 开始</a></dd>
              <dd><a href="/8_8187/2.html">2.第2章 继续</a></dd>
            </dl></div>
        """.trimIndent()
        val chapters = BqgParser.parseChapters(html, base)
        assertEquals(2, chapters.size)
        assertEquals("1.第1章 开始", chapters[0].title)
        assertEquals("$base/8_8187/1.html", chapters[0].url)
    }

    @Test
    fun `正文只保留段落文字`() {
        val html = """
            <div id="content">
              <script>ad()</script>
              <p>第一段。</p><p>第二段。</p>
              <div class="ad">广告</div>
            </div>
        """.trimIndent()
        val text = BqgParser.parseContent(html)
        assertEquals("第一段。\n\n第二段。", text)
    }
}