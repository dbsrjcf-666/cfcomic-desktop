package com.zycomic.app.novel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 声明式书源规则。
 *
 * 选择器语法：`css` 或 `css@attr`，attr 支持 text / href / src / html。
 * 搜索 URL 里的 `{{key}}` 会被替换成 URL 编码后的关键词。
 */
@Serializable
data class NovelRule(
    val name: String,
    val baseUrls: List<String> = emptyList(),
    /** auto / utf-8 / gbk */
    val charset: String = "auto",
    val search: SearchRule = SearchRule(),
    val detail: DetailRule = DetailRule(),
    val chapters: ChaptersRule = ChaptersRule(),
    val content: ContentRule = ContentRule(),
    /** 浏览页：推荐 + 分类。 */
    val browse: BrowseRule = BrowseRule(),
    val categories: List<NovelCategory> = emptyList(),
    /** 用户自建书源标记（内置书源不可删）。 */
    val builtin: Boolean = false,
)

@Serializable
data class SearchRule(
    val url: String = "/modules/article/search.php?searchkey={{key}}",
    val item: String = "tr",
    val title: String = "a",
    val link: String = "a@href",
    val author: String = "td:nth-child(3)",
)

@Serializable
data class DetailRule(
    val title: String = "#info h1",
    val author: String = "",
    val intro: String = "#intro",
    val cover: String = "#fmimg img@src",
)

@Serializable
data class ChaptersRule(
    val item: String = "#list dd a",
    /** 目录页模板（可选），{url} 是书籍地址；很多站的目录在单独页面。 */
    val catalogUrl: String = "",
    val name: String = "",
    val url: String = "",
    /** 目录分页（可选）：下一页链接选择器。 */
    val nextPage: String = "",
)

@Serializable
data class ContentRule(
    val text: String = "#content",
    val remove: List<String> = listOf("script", "style", "ins", "iframe", "div"),
)

/** 全局 JSON 配置（宽松解析，缺字段用默认值）。 */
val NovelRuleJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

object NovelSelector {

    /** 解析 `css` / `css@attr`，返回 (css, attr)。 */
    fun split(selector: String): Pair<String, String> {
        var selector = selector.trim().removePrefix("@css:").removePrefix("@CSS:").trim()
        val at = selector.lastIndexOf('@')
        if (at <= 0) return selector.trim() to "text"
        val css = selector.substring(0, at).trim()
        val attr = selector.substring(at + 1).trim().ifEmpty { "text" }
        return css to attr
    }

    fun extract(
        root: Element,
        selector: String,
        baseUrl: String = "",
        keyword: String = "",
    ): String {
        // Legado 的 `##正则##替换` 后处理：只对最终文本生效
        val segments = selector.split("##")
        val head = segments.first()
        val replacements = segments.drop(1)

        val jsIndex = head.indexOf("@js:")
        var value = if (jsIndex >= 0) {
            val cssPart = head.substring(0, jsIndex).trim()
            val script = head.substring(jsIndex + 4).trim()
            val base = if (cssPart.isBlank()) "" else extractCss(root, cssPart)
            LegadoJs.evalField(script, base, baseUrl, keyword) ?: base
        } else {
            extractCss(root, head)
        }

        replacements.forEach { rule ->
            val pieces = rule.split("###")
            val pattern = pieces.getOrNull(0).orEmpty()
            if (pattern.isBlank()) return@forEach
            val replacement = if (pieces.size > 1) pieces[1] else ""
            value = runCatching { value.replace(Regex(pattern), replacement) }.getOrDefault(value)
        }
        return value.trim()
    }

    /** 纯 CSS（可逗号备选、可 @attr）提取。 */
    private fun extractCss(root: Element, selector: String): String {
        selector.split(",").forEach { alternative ->
            val (css, attr) = split(alternative.trim())
            if (css.isBlank()) return@forEach
            val element = runCatching { root.selectFirst(css) }.getOrNull() ?: return@forEach
            val value = when (attr.lowercase()) {
                "text", "textnodes" -> element.text().trim()
                "owntext" -> element.ownText().trim()
                "html" -> element.html()
                else -> element.attr(attr).trim()
            }
            if (value.isNotBlank()) return value
        }
        return ""
    }
}

@Serializable
data class NovelCategory(val name: String, val url: String)

/** 分类/推荐列表的解析规则。 */
@Serializable
data class BrowseRule(
    val item: String = "#newscontent li, .item",
    val title: String = "span.s2 a, dl dt a",
    val link: String = "span.s2 a@href, dl dt a@href",
    val author: String = "span.s5, dl dt span",
    val cover: String = ".image img@src",
    val intro: String = "dl dd",
)

/** 支持"推荐/分类"浏览的书源。 */
interface BrowsableNovelSource {
    val categories: List<NovelCategory>
    suspend fun browse(url: String): List<NovelHit>
}

/** 从规则构建的书源。 */
class RuleNovelSource(
    val rule: NovelRule,
    /** 当前选中的域名（多线路时用它）。 */
    val baseUrlOverride: String? = null,
) : NovelSource, BrowsableNovelSource {

    override val id: String = rule.name.lowercase()
    override val name: String = rule.name
    override val baseUrl: String = baseUrlOverride?.takeIf { it.isNotBlank() }
        ?: rule.baseUrls.firstOrNull().orEmpty()

    override val categories: List<NovelCategory> get() = rule.categories

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", UA)
                .header("Referer", baseUrl)
                .build()
            chain.proceed(request)
        }
        .build()

    override suspend fun search(keyword: String): List<NovelHit> {
        val encoded = java.net.URLEncoder.encode(keyword, "UTF-8")
        val template = LegadoJs.renderTemplate(rule.search.url, baseUrl, keyword)
        val path = if (template.trimStart().startsWith("@js:")) {
            LegadoJs.evalField(template, "", baseUrl, keyword) ?: ""
        } else {
            template.replace("{{key}}", encoded)
        }
        // Legado 的搜索地址支持 "url,{"method":"POST","body":"...","headers":{...}}"
        val parts = path.split(",", limit = 2)
        val requestUrl = if (parts.first().startsWith("http")) parts.first() else baseUrl + parts.first()
        val options = parts.getOrNull(1)?.trim()?.takeIf { it.startsWith("{") }
        val doc = Jsoup.parse(fetchRequest(searchRequest(requestUrl, options, keyword)), baseUrl)
        val hits = mutableListOf<NovelHit>()
        val seen = mutableSetOf<String>()
        doc.select(cssQuery(rule.search.item)).forEach { item ->
            val title = NovelSelector.extract(item, rule.search.title, baseUrl, keyword)
            if (title.isBlank()) return@forEach
            val href = NovelSelector.extract(item, rule.search.link, baseUrl, keyword)
            val absolute = absolute(href)
            if (absolute.isBlank() || !seen.add(absolute)) return@forEach
            val author = if (rule.search.author.isBlank()) "" else NovelSelector.extract(item, rule.search.author, baseUrl, keyword)
            hits += NovelHit(url = absolute, title = title, author = author)
        }
        return hits
    }

    /** 推荐/分类列表。 */
    override suspend fun browse(url: String): List<NovelHit> {
        val target = if (url.isBlank()) baseUrl else absolute(url)
        val doc = Jsoup.parse(fetch(target), baseUrl)
        val hits = mutableListOf<NovelHit>()
        val seen = mutableSetOf<String>()
        doc.select(cssQuery(rule.browse.item)).forEach { item ->
            val title = NovelSelector.extract(item, rule.browse.title, baseUrl).trim('《', '》', ' ')
            if (title.isBlank()) return@forEach
            val href = NovelSelector.extract(item, rule.browse.link, baseUrl)
            val absoluteUrl = absolute(href)
            if (absoluteUrl.isBlank() || !seen.add(absoluteUrl)) return@forEach
            val author = NovelSelector.extract(item, rule.browse.author, baseUrl)
            val cover = absolute(NovelSelector.extract(item, rule.browse.cover, baseUrl))
            hits += NovelHit(url = absoluteUrl, title = title, author = author, cover = cover)
        }
        return hits
    }

    override suspend fun detail(url: String): NovelInfo {
        val doc = Jsoup.parse(fetch(absolute(url)), baseUrl)
        val infoText = NovelSelector.extract(doc, rule.detail.author)
        val author = Regex("作\\s*者[：:]\\s*([^\\s，,]+)").find(infoText)?.groupValues?.get(1)
            ?: infoText.trim()
        return NovelInfo(
            url = absolute(url),
            title = NovelSelector.extract(doc, rule.detail.title),
            author = author,
            cover = absolute(NovelSelector.extract(doc, rule.detail.cover)),
            intro = NovelSelector.extract(doc, rule.detail.intro),
        )
    }

    override suspend fun chapters(url: String): List<NovelChapter> {
        val chapters = mutableListOf<NovelChapter>()
        val bookUrl = absolute(url)
        var next: String? = if (rule.chapters.catalogUrl.isBlank()) {
            bookUrl
        } else {
            absolute(
                rule.chapters.catalogUrl.replace("{url}", bookUrl.trimEnd('/') + "/"),
            )
        }
        val seenPages = mutableSetOf<String>()
        while (!next.isNullOrBlank() && seenPages.add(next) && seenPages.size <= 30) {
            val doc = Jsoup.parse(fetch(next), baseUrl)
            doc.select(cssQuery(rule.chapters.item)).forEach { element ->
                val anchor = if (element.tagName().equals("a", true)) element else element.selectFirst("a[href]")
                val title = when {
                    rule.chapters.name.startsWith("@") ->
                        (anchor ?: element).attr(rule.chapters.name.drop(1)).trim()
                    rule.chapters.name.isNotBlank() ->
                        NovelSelector.extract(element, rule.chapters.name, baseUrl)
                    else -> (anchor ?: element).text().trim()
                }
                val rawHref = when {
                    rule.chapters.url.startsWith("@") ->
                        (anchor ?: element).attr(rule.chapters.url.drop(1))
                    rule.chapters.url.isNotBlank() ->
                        NovelSelector.extract(element, rule.chapters.url, baseUrl)
                    else -> (anchor ?: element).attr("href")
                }
                val href = absolute(rawHref)
                if (title.isNotEmpty() && href.isNotBlank()) {
                    chapters += NovelChapter(title, href)
                }
            }
            next = if (rule.chapters.nextPage.isBlank()) {
                null
            } else {
                NovelSelector.extract(doc, rule.chapters.nextPage).let { if (it.isBlank()) null else absolute(it) }
            }
        }
        return chapters.distinctBy { it.url }
    }

    override suspend fun content(url: String): String {
        val doc = Jsoup.parse(fetch(absolute(url)), baseUrl)
        val (css, _) = NovelSelector.split(rule.content.text)
        val container = doc.selectFirst(css) ?: return ""
        rule.content.remove.forEach { container.select(it).remove() }
        // <br> 当段落分隔（很多站正文不用 <p>）
        container.select("br").forEach { it.replaceWith(org.jsoup.nodes.TextNode("\n\n")) }
        val paragraphs = container.select("p")
        val text = if (paragraphs.isNotEmpty()) {
            paragraphs.map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        } else {
            container.text().replace(Regex("\\n{3,}"), "\n\n").trim()
        }
        return cleanText(text)
    }

    private fun cleanText(raw: String): String {
        var text = raw
        listOf("笔趣阁", "请记住本书首发域名", "最快更新", "手机版阅读网址", "本章未完，请点击下一页继续阅读").forEach { marker ->
            if (text.contains(marker)) text = text.lines().filterNot { it.contains(marker) }.joinToString("\n")
        }
        return text.replace(Regex("[ \t\u3000]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /** 规则里的选择器可能带 @css: 前缀或 @attr 后缀，取纯 CSS 部分。 */
    private fun cssQuery(selector: String): String =
        selector.trim().removePrefix("@css:").removePrefix("@CSS:").substringBefore("@").trim().ifEmpty { "body" }

    private fun absolute(href: String): String {
        val value = href.trim()
        if (value.isEmpty()) return ""
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        if (value.startsWith("//")) return "https:$value"
        val base = baseUrl.trimEnd('/')
        return if (value.startsWith("/")) base + value else "$base/$value"
    }

    /** 构造搜索请求：解析 Legado 的 JSON 选项（method/body/headers）。 */
    private fun searchRequest(url: String, options: String?, keyword: String): okhttp3.Request {
        val builder = Request.Builder().url(url).header("Referer", baseUrl)
        if (options.isNullOrBlank()) return builder.get().build()
        val obj = runCatching { NovelRuleJson.parseToJsonElement(options).jsonObject }.getOrNull()
            ?: return builder.get().build()
        val method = obj["method"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }?.uppercase() ?: "GET"
        val headers = runCatching { obj["headers"]?.jsonObject }.getOrNull()
        headers?.forEach { (key, value) ->
            runCatching { builder.header(key, value.jsonPrimitive.content) }
        }
        val bodyTemplate = obj["body"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }.orEmpty()
        val body = LegadoJs.renderInline(bodyTemplate.replace("{{key}}", keyword), baseUrl, keyword)
        return if (method == "POST") {
            builder.post(okhttp3.RequestBody.create(null, body.toByteArray())).build()
        } else {
            builder.get().build()
        }
    }

    private suspend fun fetch(url: String): String = fetchRequest(Request.Builder().url(url).header("Referer", baseUrl).get().build())

    private suspend fun fetchRequest(request: okhttp3.Request): String = withContext(Dispatchers.IO) {
        val response = client.newCall(request).execute()
        response.use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}: ${request.url}")
            val bytes = it.body.bytes()
            val headerCharset = it.header("Content-Type")?.substringAfter("charset=", "")?.substringBefore(';')?.trim()
            NovelCharset.decode(bytes, if (rule.charset == "auto") headerCharset else rule.charset)
        }
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    }
}

/** 编码识别：优先显式声明，其次 UTF-8 试探，最后 GB18030。 */
object NovelCharset {

    fun decode(bytes: ByteArray, declared: String?): String {
        if (!declared.isNullOrBlank() && !declared.equals("auto", true)) {
            runCatching { return bytes.toString(java.nio.charset.Charset.forName(declared)) }
        }
        val utf8 = runCatching { bytes.toString(Charsets.UTF_8) }.getOrDefault("")
        val bad = utf8.count { it == '\uFFFD' }
        if (utf8.isNotEmpty() && bad * 100 / utf8.length < 1) return utf8
        return runCatching { bytes.toString(java.nio.charset.Charset.forName("GB18030")) }.getOrDefault(utf8)
    }
}

/** 内置笔趣阁书源规则（和硬编码实现等价，作为 JSON 示例）。 */
val BUILTIN_BQG_RULE: NovelRule = NovelRule(
    name = "笔趣阁",
    baseUrls = listOf("https://www.bqg9.xyz"),
    detail = DetailRule(
        title = "#info h1",
        author = "#info p",
        intro = "#intro",
        cover = "#fmimg img@src",
    ),
    categories = listOf(
        NovelCategory("玄幻", "/xuanhuanxiaoshuo/"),
        NovelCategory("修真", "/xiuzhenxiaoshuo/"),
        NovelCategory("都市", "/dushixiaoshuo/"),
        NovelCategory("穿越", "/chuanyuexiaoshuo/"),
        NovelCategory("网游", "/wangyouxiaoshuo/"),
        NovelCategory("科幻", "/kehuanxiaoshuo/"),
        NovelCategory("言情", "/yanqingxiaoshuo/"),
        NovelCategory("同人", "/tongrenxiaoshuo/"),
    ),
    builtin = true,
)

/** TXT 导入的章节切分规则。 */
object TxtChapterSplitter {

    private val patterns = listOf(
        Regex("^\\s*第[0-9一二三四五六七八九十百千万零两〇]+[章节回卷][^\\n]{0,40}$"),
        Regex("^\\s*Chapter\\s+\\d+[^\\n]{0,60}$", RegexOption.IGNORE_CASE),
        Regex("^\\s*卷[0-9一二三四五六七八九十]+[^\\n]{0,40}$"),
    )

    /** 返回 (章节标题, 章节正文) 列表；没有匹配到章节时整体算一章。 */
    fun split(text: String): List<Pair<String, String>> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val chapters = mutableListOf<Pair<String, String>>()
        var title: String? = null
        val buffer = StringBuilder()

        fun flush() {
            val body = buffer.toString().trim()
            if (title != null) {
                chapters += title!! to body
            } else if (body.isNotEmpty()) {
                chapters += "正文" to body
            }
            buffer.setLength(0)
        }

        lines.forEach { line ->
            val trimmed = line.trim()
            val isHeading = patterns.any { it.matches(trimmed) } && trimmed.length <= 80
            if (isHeading) {
                flush()
                title = trimmed
            } else {
                buffer.append(line).append('\n')
            }
        }
        flush()
        return chapters
    }
}
