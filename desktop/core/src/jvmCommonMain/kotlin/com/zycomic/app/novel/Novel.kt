package com.zycomic.app.novel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 搜索结果里的一部小说。 */
data class NovelHit(
    val url: String,
    val title: String,
    val author: String = "",
    val latest: String = "",
    val cover: String = "",
)

/** 小说详情。 */
data class NovelInfo(
    val url: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val intro: String = "",
)

/** 目录里的一章。 */
data class NovelChapter(
    val title: String,
    val url: String,
)

/**
 * 小说书源接口。
 *
 * 目前只有内置的笔趣阁实现；后续可以接 JSON 规则书源或插件。
 */
interface NovelSource {
    val id: String
    val name: String
    val baseUrl: String

    suspend fun search(keyword: String): List<NovelHit>
    suspend fun detail(url: String): NovelInfo
    suspend fun chapters(url: String): List<NovelChapter>
    suspend fun content(url: String): String
}

/**
 * 笔趣阁（bqg9.xyz）书源。
 *
 * 站点是 GBK 编码，正文在 `#content` 的 `<p>` 里，目录在 `#list dd a`。
 */
class BqgSource(
    override val baseUrl: String = "https://www.bqg9.xyz",
    override val id: String = "bqg9",
    override val name: String = "笔趣阁",
) : NovelSource {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/124.0 Safari/537.36",
                )
                .header("Referer", baseUrl)
                .build()
            chain.proceed(request)
        }
        .build()

    override suspend fun search(keyword: String): List<NovelHit> {
        val url = "$baseUrl/modules/article/search.php?searchkey=${encode(keyword)}"
        return BqgParser.parseSearch(fetch(url), baseUrl)
    }

    override suspend fun detail(url: String): NovelInfo =
        BqgParser.parseDetail(fetch(absolute(url)), baseUrl)

    override suspend fun chapters(url: String): List<NovelChapter> =
        BqgParser.parseChapters(fetch(absolute(url)), baseUrl)

    override suspend fun content(url: String): String =
        BqgParser.parseContent(fetch(absolute(url)))

    private fun absolute(url: String): String =
        if (url.startsWith("http")) url else baseUrl + (if (url.startsWith("/")) url else "/$url")

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}: $url")
            val bytes = response.body.bytes()
            val charset = response.header("Content-Type")
                ?.substringAfter("charset=", "")
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            decode(bytes, charset)
        }
    }

    /** 站点是 GBK；有些镜像返回 UTF-8，先试 UTF-8 再退回 GB18030。 */
    private fun decode(bytes: ByteArray, charset: String?): String {
        if (!charset.isNullOrBlank()) {
            runCatching { return bytes.toString(charset(charset)) }
        }
        val utf8 = runCatching { bytes.toString(Charsets.UTF_8) }.getOrDefault("")
        val replacement = utf8.count { it == '\uFFFD' }
        if (utf8.isNotEmpty() && replacement * 100 / utf8.length < 1) return utf8
        return runCatching { bytes.toString(charset("GB18030")) }.getOrDefault(utf8)
    }

    private fun charset(name: String): java.nio.charset.Charset = runCatching {
        java.nio.charset.Charset.forName(name)
    }.getOrDefault(Charsets.UTF_8)
}

/** 笔趣阁页面解析（纯函数，便于单测）。 */
object BqgParser {

    fun parseSearch(html: String, baseUrl: String): List<NovelHit> {
        val doc = Jsoup.parse(html, baseUrl)
        val hits = mutableListOf<NovelHit>()
        val seen = mutableSetOf<String>()

        // 结果表：<tr><td class="odd"><a href="/8_8187/">书名</a></td>…<td>作者</td>
        doc.select("tr").forEach { row ->
            val link = row.selectFirst("a[href]") ?: return@forEach
            val href = link.attr("href")
            if (!Regex("^/\\d+_\\d+/?$").matches(href)) return@forEach
            val title = link.text().trim()
            if (title.isEmpty()) return@forEach
            val url = absolute(baseUrl, href)
            if (!seen.add(url)) return@forEach
            val cells = row.select("td")
            val author = cells.getOrNull(2)?.text()?.trim().orEmpty()
            val latest = cells.getOrNull(1)?.text()?.trim().orEmpty()
            hits += NovelHit(url = url, title = title, author = author, latest = latest)
        }

        // 兜底：有些搜索页直接平铺链接
        if (hits.isEmpty()) {
            doc.select("a[href]").forEach { link ->
                val href = link.attr("href")
                if (!Regex("^/\\d+_\\d+/?$").matches(href)) return@forEach
                val title = link.text().trim()
                if (title.isEmpty()) return@forEach
                val url = absolute(baseUrl, href)
                if (seen.add(url)) hits += NovelHit(url = url, title = title)
            }
        }
        return hits
    }

    fun parseDetail(html: String, baseUrl: String): NovelInfo {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.selectFirst("#info h1")?.text()?.trim()
            ?: doc.selectFirst("h1")?.text()?.trim().orEmpty()
        val infoText = doc.selectFirst("#info")?.text().orEmpty()
        val author = Regex("作\\s*者[：:]\\s*(\\S+)").find(infoText)?.groupValues?.get(1).orEmpty()
        val cover = doc.selectFirst("#fmimg img")?.attr("src")
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty()
        val intro = doc.selectFirst("#intro")?.text()?.trim().orEmpty()
        return NovelInfo(
            url = "",
            title = title,
            author = author,
            cover = absolute(baseUrl, cover),
            intro = intro,
        )
    }

    fun parseChapters(html: String, baseUrl: String): List<NovelChapter> {
        val doc = Jsoup.parse(html, baseUrl)
        val items = doc.select("#list dd a")
        val chapters = items.mapNotNull { link ->
            val href = link.attr("href").trim()
            val title = link.text().trim()
            if (href.isEmpty() || title.isEmpty()) return@mapNotNull null
            NovelChapter(title = title, url = absolute(baseUrl, href))
        }
        return chapters.distinctBy { it.url }
    }

    fun parseContent(html: String): String {
        val doc = Jsoup.parse(html)
        val container = doc.selectFirst("#content")
            ?: doc.selectFirst("#chaptercontent")
            ?: doc.selectFirst(".content")
            ?: return ""
        container.select("script, style, ins, iframe, div").remove()
        val paragraphs = container.select("p")
        val text = if (paragraphs.isNotEmpty()) {
            paragraphs.map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        } else {
            container.text().trim()
        }
        return cleanText(text)
    }

    /** 去掉常见广告尾巴与多余空白。 */
    private fun cleanText(raw: String): String {
        var text = raw
        listOf(
            "笔趣阁",
            "请记住本书首发域名",
            "最快更新",
            "手机版阅读网址",
            "本章未完，请点击下一页继续阅读",
        ).forEach { marker ->
            if (marker.isNotEmpty() && text.contains(marker)) {
                text = text.lines().filterNot { it.contains(marker) }.joinToString("\n")
            }
        }
        return text.replace(Regex("[ \t\u3000]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun absolute(baseUrl: String, href: String): String {
        val value = href.trim()
        if (value.isEmpty()) return ""
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        if (value.startsWith("//")) return "https:" + value
        val base = baseUrl.trimEnd('/')
        return if (value.startsWith("/")) base + value else "$base/$value"
    }
}
