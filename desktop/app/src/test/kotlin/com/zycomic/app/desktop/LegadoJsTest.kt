package com.zycomic.app.desktop

import com.zycomic.app.novel.LegadoJs
import com.zycomic.app.novel.NovelSelector
import com.zycomic.app.novel.NovelSourceFetcher
import org.jsoup.Jsoup
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Legado JS 规则、## 后处理、URL 导入镜像。 */
class LegadoJsTest {

    @Test
    fun `js 能读 result 并返回字符串`() {
        assertEquals("abc!".replace("!", ""), LegadoJs.eval("result", "abc"))
        assertEquals("x-y", LegadoJs.eval("result + '-y'", "x"))
    }

    @Test
    fun `js 模板拼搜索地址`() {
        val rendered = LegadoJs.renderTemplate("https://a.com/<js>'s?q=' + key</js>", "https://a.com", "万古")
        assertEquals("https://a.com/s?q=万古", rendered)
    }

    @Test
    fun `js 不能访问 Java 类`() {
        val value = LegadoJs.eval("java.lang.System.getProperty('user.home')")
        assertTrue(value == null || value.isBlank())
    }

    @Test
    fun `## 正则后处理生效`() {
        val doc = Jsoup.parse("<div id='c'>你好&amp;世界</div>")
        val text = NovelSelector.extract(doc.selectFirst("body")!!, "#c@html##<[^>]+>")
        assertTrue(text.contains("你好"))
    }

    @Test
    fun `github raw 会生成镜像候选`() {
        val url = "https://raw.githubusercontent.com/a/b/main/sources.json"
        val list = NovelSourceFetcher.candidates(url)
        assertTrue(list.any { it.contains("cdn.jsdelivr.net") })
        assertTrue(list.any { it.contains("gh-proxy") })
        assertEquals(url, list.first())
    }
}