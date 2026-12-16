package com.zycomic.app.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/** 宇总排行支持的官方平台。 */
enum class PlatformId(val id: String) {
    BILIBILI("BILIBILI"),
    TENCENT("TENCENT"),
    KUAIKAN("KUAIKAN"),
}

/** 一个平台下的子榜（例如 B 站的国漫/日漫/韩漫）。 */
data class SubRank(val id: String, val label: String)

/** 平台元数据。 */
data class PlatformMeta(
    val id: PlatformId,
    val label: String,
    val subs: List<SubRank>,
    val defaultSub: String,
) {
    fun isValidSub(subId: String): Boolean = subs.any { it.id == subId }
}

/** 与手机端一致的三个官方榜单平台。 */
object PlatformCatalog {
    val platforms: List<PlatformMeta> = listOf(
        PlatformMeta(
            id = PlatformId.BILIBILI,
            label = "哔哩哔哩",
            subs = listOf(
                SubRank("1", "国漫"),
                SubRank("0", "日漫"),
                SubRank("2", "韩漫"),
                SubRank("5", "宝藏"),
                SubRank("7", "新作"),
                SubRank("11", "男生"),
                SubRank("12", "女生"),
                SubRank("13", "完结"),
                SubRank("33", "原创"),
            ),
            defaultSub = "1",
        ),
        PlatformMeta(
            id = PlatformId.TENCENT,
            label = "腾讯",
            subs = listOf(
                SubRank("pay", "畅销"),
                SubRank("new", "新作"),
                SubRank("hot", "真香"),
            ),
            defaultSub = "pay",
        ),
        PlatformMeta(
            id = PlatformId.KUAIKAN,
            label = "快看",
            subs = listOf(
                SubRank("9", "人气"),
                SubRank("2", "新作"),
                SubRank("7", "飙升"),
                SubRank("4", "畅销"),
                SubRank("11", "韩漫"),
                SubRank("10", "日漫"),
                SubRank("6", "恋爱"),
                SubRank("25", "剧情"),
                SubRank("13", "投稿"),
                SubRank("12", "完结"),
                SubRank("28", "免费"),
                SubRank("29", "等免"),
                SubRank("109", "点赞"),
            ),
            defaultSub = "9",
        ),
    )

    val defaultPlatform: PlatformMeta get() = platforms.first()

    fun byId(id: String): PlatformMeta =
        platforms.firstOrNull { it.id.id.equals(id, ignoreCase = true) } ?: defaultPlatform
}

data class PlatformRankItem(
    val rank: Int,
    val title: String,
    val coverUrl: String,
    val externalId: String = "",
)

/**
 * 宇总排行数据源：抓取 B 站 / 腾讯 / 快看的官方榜单。
 *
 * 只保留“标题 + 封面 + 排名 + 平台内部 id”，点击后由桌面端用现有全局搜索按标题找漫画，
 * 不直接跳官方详情页。
 */
object PlatformRankRepo {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 16; PLC110 Build/BP2A.250605.015) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/150.0.7871.181 Mobile Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor(
                Interceptor { chain ->
                    chain.proceed(
                        chain.request().newBuilder()
                            .header("User-Agent", UA)
                            .build(),
                    )
                },
            )
            .build()
    }

    suspend fun fetch(
        platform: PlatformMeta,
        subId: String,
        client: OkHttpClient = this.client,
    ): List<PlatformRankItem> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val sub = if (platform.isValidSub(subId)) subId else platform.defaultSub
        when (platform.id) {
            PlatformId.BILIBILI -> parseBilibili(
                httpGet(client, "https://manga.bilibili.com/ranking/$sub?from=manga_home"),
            )
            PlatformId.TENCENT -> fetchTencent(sub, client)
            PlatformId.KUAIKAN -> parseKuaikan(
                httpGet(
                    client,
                    "https://m.kuaikanmanhua.com/mini/v1/comic/mkuaikan/rank_list" +
                        "?since=0&limit=50&need_ranks=true&rank_id=$sub",
                ),
            )
        }
    }

    private fun httpGet(
        client: OkHttpClient,
        url: String,
        block: Request.Builder.() -> Unit = {},
    ): String {
        val request = Request.Builder().url(url).apply(block).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body.string()
        }
    }

    private fun fetchTencent(
        subId: String,
        client: OkHttpClient,
    ): List<PlatformRankItem> {
        val type = if (subId in setOf("new", "hot")) subId else "pay"
        val maxPage = if (type == "pay") 10 else 3
        val referer = when (type) {
            "new" -> "https://m.ac.qq.com/rank/xinzuo"
            "hot" -> "https://m.ac.qq.com/rank/zhenxiang"
            else -> "https://m.ac.qq.com/rank/changxiao"
        }
        val out = ArrayList<PlatformRankItem>(maxPage * 10)
        for (page in 1..maxPage) {
            val url = "https://m.ac.qq.com/rank/index?_t=${System.currentTimeMillis()}" +
                "&type=$type&page=$page&pageSize=10&style=items"
            val html = httpGet(client, url) {
                header("X-Requested-With", "XMLHttpRequest")
                header("Referer", referer)
            }
            val parsed = parseTencent(html)
            if (parsed.isEmpty()) break
            parsed.forEach { out += it.copy(rank = out.size + 1) }
        }
        return out
    }

    fun parseBilibili(html: String): List<PlatformRankItem> {
        val doc = Jsoup.parse(html)
        val items = doc.select("*[class*=_rank-item_]")
        return items.take(50).mapIndexedNotNull { index, element ->
            val title = element.selectFirst("a[title]")?.attr("title")
                ?: element.selectFirst("img")?.attr("alt").orEmpty()
            val cover = fixBilibiliCover(element.selectFirst("img[src*=@204w]")?.attr("src").orEmpty())
            if (title.isBlank()) return@mapIndexedNotNull null
            PlatformRankItem(
                rank = index + 1,
                title = title.trim(),
                coverUrl = cover,
            )
        }
    }

    fun parseTencent(html: String): List<PlatformRankItem> {
        // Tencent 的封面经常是相对路径，给 Jsoup 一个 base 才能 absUrl
        val doc = Jsoup.parse(html, "https://m.ac.qq.com/")
        return doc.select("a.comic-link").mapIndexedNotNull { index, link ->
            val title = link.selectFirst("strong.comic-title")?.text().orEmpty()
            if (title.isBlank()) return@mapIndexedNotNull null
            val href = link.attr("href")
            val id = Regex("/comic/index/id/(\\d+)").find(href)?.groupValues?.getOrNull(1).orEmpty()
            val cover = link.selectFirst("img.comic-cover, img.cover-image")?.absUrl("src").orEmpty()
            PlatformRankItem(
                rank = index + 1,
                title = title.trim(),
                coverUrl = cover,
                externalId = id,
            )
        }
    }

    fun parseKuaikan(body: String): List<PlatformRankItem> {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val topics = root["data"]?.jsonObject?.get("topics")?.jsonArray ?: return emptyList()
        return topics.mapIndexedNotNull { index, element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isBlank()) return@mapIndexedNotNull null
            PlatformRankItem(
                rank = index + 1,
                title = title.trim(),
                coverUrl = obj["image_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                externalId = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    private fun fixBilibiliCover(src: String): String {
        if (src.isEmpty()) return src
        if (!src.contains("@")) return src
        val base = src.substringBefore("@").lowercase()
        return if (base.endsWith(".avif") || base.endsWith(".webp")) "$base@204w.png" else src
    }
}
