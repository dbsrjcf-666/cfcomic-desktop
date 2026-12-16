package com.zycomic.app.net

import com.zycomic.app.core.ZyJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * PicACG（哔咔）签名。
 *
 * 与 Manwa / JM 都不同：不是 AES，而是 **HMAC-SHA256**。
 * 签名消息 = `(路径去掉开头斜杠 + 秒级时间 + nonce + 小写方法 + API_KEY)` **整体再转小写**，
 * 用固定密钥做 HMAC-SHA256，输出十六进制。
 *
 * 关键细节：API_KEY 也参与签名且包含在转小写的范围内；查询串的顺序与百分号编码必须原样保留
 * （整串转小写会把 `%2F` 变成 `%2f`，这是协议要求，不是 bug）。
 */
object PicacgSigner {

    const val API_KEY = "C69BAF41DA5ABD1FFEDC6D2FEA56B"

    private const val HMAC_KEY =
        "~d}\$Q7\$eIni=V)9\\RK/P.RM4;9[7|@/CA}b~OW!3?EV`:<>M7pddUBL5n|0/*Cn"

    fun sign(pathAndQuery: String, method: String, timeSeconds: Long, nonce: String): String {
        require(pathAndQuery.startsWith('/')) { "Picacg path must begin with /" }
        require(nonce.matches(Regex("[a-z0-9]{32}"))) { "Picacg nonce must be 32 lowercase alphanumeric characters" }
        val message = (pathAndQuery.removePrefix("/") + timeSeconds + nonce + method.lowercase(Locale.ROOT) + API_KEY)
            .lowercase(Locale.ROOT)
            .toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(HMAC_KEY.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message).joinToString("") { "%02x".format(it) }
    }
}

/** PicACG 的一本漫画（列表/详情共用）。 */
data class PicacgComic(
    val id: String,
    val title: String,
    val author: String,
    val description: String,
    val coverPath: String,
    val categories: List<String>,
    val finished: Boolean,
    val totalViews: Int,
    val episodes: List<PicacgEpisode> = emptyList(),
)

/** PicACG 的一话。 */
data class PicacgEpisode(
    val id: String,
    val title: String,
    val order: Int,
)

/**
 * PicACG 接口客户端（最小集）。
 *
 * 与另外两个源的根本差异：**所有接口都要登录**（`authorization: <token>`），
 * 只有 `/auth/sign-in`、`/auth/register` 例外。所以没有账号时只能验证签名与信封，
 * 拿不到任何内容。
 */
class PicacgApi(
    private val baseUrl: () -> String,
    private val token: () -> String? = { null },
    private val imageHost: () -> String = { "" },
    private val client: OkHttpClient = PicacgClients.api(),
    private val epochSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val nonce: () -> String = ::newNonce,
    private val appUuid: String = UUID.randomUUID().toString().replace("-", ""),
) {

    // ---------- 接口 ----------

    /** 登录，返回 token。失败抛 [IOException]，消息取服务端 `message`/`error`。 */
    suspend fun login(email: String, password: String): String {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        val data = request("/auth/sign-in", "POST", body, authenticated = false)
        val value = (data["token"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (value.isBlank()) throw IOException("Picacg 登录响应没有 token")
        return value
    }

    /**
     * 浏览。`sort` 取值 dd（最新）/da（最快升）/ld（最多喜欢）/vd（最多观看）。
     * 页码 1 基。
     */
    suspend fun browse(page: Int, sort: String = "dd", category: String? = null): List<PicacgComic> {
        val query = buildList {
            add("page=" + page.coerceAtLeast(1))
            category?.takeIf { it.isNotBlank() }?.let { add("c=" + it) }
            add("s=" + sort)
        }.joinToString("&")
        val data = request("/comics?$query")
        return parseComicList(data)
    }

    /**
     * 分类列表（`/categories`）。
     *
     * 响应形如 `{ "categories": [ { "_id": "...", "title": "…", "active": true, "isWeb": false } ] }`；
     * `isWeb` 的是网页端专用分类，客户端用不了，直接过滤。
     */
    suspend fun categories(): List<PicacgCategory> = parseCategories(request("/categories"))

    /** 解析分类响应；`isWeb` 与 `active=false` 的条目会被过滤掉。 */
    fun parseCategories(data: JsonObject): List<PicacgCategory> {
        val array = data["categories"] as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.text("_id").ifBlank { obj.text("id") }
            val title = obj.text("title")
            val isWeb = (obj["isWeb"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
            val active = (obj["active"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: true
            if (id.isBlank() || title.isBlank() || isWeb || !active) null else PicacgCategory(id, title)
        }
    }

    /** 搜索（`POST /comics/advanced-search`）。 */
    suspend fun search(keyword: String, page: Int = 1, sort: String = "dd"): List<PicacgComic> {
        val body = buildJsonObject { put("keyword", keyword) }
        val data = request("/comics/advanced-search?page=${page.coerceAtLeast(1)}&s=$sort", "POST", body)
        return parseComicList(data)
    }

    /**
     * 详情（`/comics/{id}`），含章节列表。
     *
     * 章节**不能只看详情响应**：`/comics/{id}` 里通常没有 `eps`，
     * 必须再翻 `/comics/{id}/eps?page=N`（与手机端 `allEpisodes` 一致），
     * 否则详情页会出现「共 0 话」。
     */
    suspend fun detail(comicId: String): PicacgComic {
        val data = request("/comics/${encodePathSegment(comicId)}")
        val comic = data["comic"] as? JsonObject ?: throw IOException("Picacg 详情响应缺少 comic")
        val inline = (data["eps"]?.let { parseEpisodes(it) }.orEmpty())
            .ifEmpty { comic["eps"]?.let { parseEpisodes(it) }.orEmpty() }
        // 详情自带章节就直接用；没有才翻页（线上通常没有，翻页是主要路径）
        val episodes = if (inline.isNotEmpty()) {
            inline
        } else {
            runCatching { allEpisodes(comicId) }.getOrDefault(emptyList())
        }
        return parseComic(comic).copy(episodes = episodes)
    }

    /** 分页章节列表（`/comics/{id}/eps?page=`）。 */
    suspend fun episodes(comicId: String, page: Int = 1): PicacgEpisodesPage {
        val data = request("/comics/${encodePathSegment(comicId)}/eps?page=${page.coerceAtLeast(1)}")
        val eps = data["eps"] as? JsonObject ?: throw IOException("Picacg 章节响应缺少 eps")
        val docs = eps["docs"] as? JsonArray ?: throw IOException("Picacg 章节响应缺少 docs[]")
        val pages = (eps["pages"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1
        return PicacgEpisodesPage(parseEpisodes(docs), page < pages, page)
    }

    /** 逐页拉完全部章节（最多 100 页，防止异常响应把内存打满）。 */
    suspend fun allEpisodes(comicId: String): List<PicacgEpisode> {
        val result = mutableListOf<PicacgEpisode>()
        var page = 1
        while (page <= MAX_EPISODE_PAGES) {
            val current = episodes(comicId, page)
            result += current.items
            if (!current.hasMore) break
            page++
        }
        return result.sortedBy { it.order }
    }

    /**
     * 某一话的图片 URL 列表（`/comics/{id}/order/{order}/pages?page=`）。
     *
     * 图片地址 = `https://<图源域名>/static/<path>`；`path` 可能已带 `static/` 前缀，需要去掉。
     */
    suspend fun pages(comicId: String, order: Int, page: Int = 1): List<String> {
        val data = request("/comics/${encodePathSegment(comicId)}/order/$order/pages?page=${page.coerceAtLeast(1)}")
        val pages = data["pages"] as? JsonObject ?: throw IOException("Picacg 图片响应缺少 pages")
        val docs = pages["docs"] as? JsonArray ?: throw IOException("Picacg 图片响应缺少 docs[]")
        val host = imageHost().trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        if (host.isBlank()) throw IOException("Picacg 图源域名未配置")

        return docs.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val media = item["media"] as? JsonObject ?: return@mapNotNull null
            val path = (media["path"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (path.isBlank()) return@mapNotNull null
            val fileServer = (media["fileServer"] as? JsonPrimitive)?.content
                ?.trim()
                ?.removePrefix("https://")
                ?.removePrefix("http://")
                ?.trimEnd('/')
                ?.takeIf { it.isNotBlank() && it != "null" }
            val effectiveHost = fileServer ?: host
            "https://$effectiveHost/static/${path.trimStart('/').removePrefix("static/")}"
        }
    }

    // ---------- 内部 ----------

    /**
     * 线路探活：`/init` 不需要登录，但**必须带签名头**（裸请求会被 400 拒绝）。
     *
     * 之前测速只发裸 HTTP 请求，永远 400，导致哔咔每次都判"不可用"并重新测速。
     */
    suspend fun probe(): Boolean = probeDetailed().first

    /**
     * 诊断版探活：返回 (是否可用, 说明)。
     *
     * `/init` 需要登录，所以未登录时服务端会回 `unauthorized`（HTTP 401 / code 1005）。
     * **这也是线路可达的证明**——之前把 401 当成失败，导致哔咔永远判不可用、每次点都重测。
     */
    suspend fun probeDetailed(): Pair<Boolean, String> = runCatching {
        request("/init", authenticated = false)
        true to "ok"
    }.getOrElse { error ->
        val message = error.message ?: error::class.simpleName ?: ""
        val alive = when (error) {
            is PicacgException -> error.httpCode == 401 || error.code == 1005 ||
                message.contains("unauthorized", ignoreCase = true)
            else -> false
        }
        alive to (if (alive) "reachable(unauthorized)" else message)
    }

    /** 发一个请求，校验信封并返回 `data` 对象。 */
    private suspend fun request(
        pathAndQuery: String,
        method: String = "GET",
        body: JsonObject? = null,
        authenticated: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        require(pathAndQuery.startsWith('/')) { "Picacg 路径必须以 / 开头" }
        val base = baseUrl().trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://")) { "Picacg 线路未配置" }

        val time = epochSeconds()
        val requestNonce = nonce()
        val url = (base + pathAndQuery).toHttpUrl()
        val signedPath = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
        val signature = PicacgSigner.sign(signedPath, method, time, requestNonce)

        val builder = Request.Builder()
            .url(url)
            .header("accept", "application/vnd.picacomic.com.v1+json")
            .header("time", time.toString())
            .header("nonce", requestNonce)
            .header("signature", signature)
            .header("api-key", PicacgSigner.API_KEY)
            .header("app-channel", "1")
            .header("app-version", "2.3.1.20241111")
            .header("app-uuid", appUuid)
            .header("app-platform", "android")
            .header("app-build-version", "20250144")
            .header("image-quality", "medium")
            .header("User-Agent", "okhttp/3.8.1")

        if (authenticated) {
            val current = token()?.trim()
            if (current.isNullOrBlank()) throw IOException("Picacg 需要先登录")
            builder.header("authorization", current)
        }

        if (method.equals("POST", true)) {
            builder.post((body?.toString() ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
            builder.header("Content-Type", "application/json; charset=UTF-8")
        } else {
            builder.get()
        }

        client.newCall(builder.build()).execute().use { response ->
            val text = response.body.string()
            val json = runCatching { ZyJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw IOException("Picacg 响应不是 JSON（HTTP ${response.code}）")

            val code = (json["code"] as? JsonPrimitive)?.content?.toIntOrNull() ?: response.code
            val message = (json["message"] as? JsonPrimitive)?.content.orEmpty()
            val error = (json["error"] as? JsonPrimitive)?.content.orEmpty()

            if (!response.isSuccessful || (code != 200 && code != 0)) {
                val detail = listOf(message, error).filter { it.isNotBlank() }.joinToString(" / ")
                throw PicacgException(response.code, code, error, detail.ifBlank { "HTTP ${response.code}" })
            }

            json["data"] as? JsonObject ?: JsonObject(emptyMap())
        }
    }

    /**
     * 解析列表响应。
     *
     * 哔咔的 `/comics` 实际返回**分页对象**：
     * `{ "comics": { "docs": [...], "total": n, "page": 1, "pages": n } }`。
     * 早期版本（以及收藏接口）可能是 `comics` 直接为数组，这里两种都兼容。
     */
    fun parseComicList(data: JsonObject): List<PicacgComic> {
        val container = (data["comics"] as? JsonObject) ?: (data["favourite"] as? JsonObject) ?: data
        val docs = (container["docs"] as? JsonArray)
            ?: (data["docs"] as? JsonArray)
            ?: (data["comics"] as? JsonArray)
            ?: return emptyList()
        return docs.mapNotNull { (it as? JsonObject)?.let(::parseComic) }
    }

    /** 列表总页数（找不到就当 1 页）。 */
    fun pageCount(data: JsonObject): Int {
        val container = (data["comics"] as? JsonObject) ?: (data["favourite"] as? JsonObject) ?: data
        return (container["pages"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1
    }

    private fun parseComic(comic: JsonObject): PicacgComic {
        val thumb = comic["thumb"] as? JsonObject
        val categories = (comic["categories"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            .orEmpty()

        return PicacgComic(
            id = comic.text("_id").ifBlank { comic.text("id") },
            title = comic.text("title"),
            author = comic.text("author"),
            description = comic.text("description"),
            coverPath = (thumb?.get("path") as? JsonPrimitive)?.content.orEmpty(),
            categories = categories,
            finished = (comic["finished"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
            totalViews = comic.text("totalViews").toIntOrNull() ?: 0,
        )
    }

    private fun parseEpisodes(element: kotlinx.serialization.json.JsonElement): List<PicacgEpisode> {
        val docs = when (element) {
            is JsonArray -> element
            is JsonObject -> (element["docs"] as? JsonArray).orEmpty()
            else -> JsonArray(emptyList())
        }
        return docs.mapNotNull { doc ->
            val item = doc as? JsonObject ?: return@mapNotNull null
            val id = item.text("_id").ifBlank { item.text("id") }
            val order = item.text("order").toIntOrNull() ?: 0
            if (id.isBlank() || order <= 0) return@mapNotNull null
            PicacgEpisode(id = id, title = item.text("title").ifBlank { "第 $order 话" }, order = order)
        }.sortedBy { it.order }
    }

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.content?.trim().orEmpty()

    private fun encodePathSegment(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        /** 章节翻页上限。 */
        private const val MAX_EPISODE_PAGES = 100

        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        private val random = SecureRandom()
        private const val NONCE_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

        fun newNonce(): String = buildString(32) {
            repeat(32) { append(NONCE_CHARS[random.nextInt(NONCE_CHARS.length)]) }
        }
    }
}

/** PicACG 章节的一页。 */
data class PicacgEpisodesPage(
    val items: List<PicacgEpisode>,
    val hasMore: Boolean,
    val page: Int,
)

/** PicACG 的分类。 */
data class PicacgCategory(
    val id: String,
    val title: String,
)

/** PicACG 的业务错误（带服务端 code/error）。 */
class PicacgException(
    val httpCode: Int,
    val code: Int,
    val error: String,
    message: String,
) : IOException(message)

/** PicACG 的内置线路（取自 Android 端 `PicacgBuiltinNetwork.apiUrls`）。 */
object PicacgHosts {
    val API: List<String> = listOf(
        "https://picaapi.go2778.com/",
        "https://picaapi.picacomic.com/",
    )
}

/** PicACG 的 OkHttp 客户端：不走 cookie，重定向不自动跟（同 Android 端策略）。 */
object PicacgClients {
    fun api(callTimeoutMs: Long = 30_000): OkHttpClient = OkHttpClient.Builder().applyProxy()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}
