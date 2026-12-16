package com.zycomic.app.net

import com.zycomic.app.core.ZyJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** JM 列表项（搜索结果用）。 */
data class JmListItem(
    val id: String,
    val name: String,
    val author: String,
)

/** `/promote` 的一个推荐板块。`id` 用于定位（26 = 连载更新）。 */
data class JmPromoteSection(
    val id: String,
    val title: String,
    val items: List<JmListItem>,
)

/** 周更期号（`/week` 返回的分期）。 */
data class JmWeekIssue(
    val id: String,
    val title: String,
)

/** JM 章节。 */
data class JmChapter(
    val id: String,
    val name: String,
    val sort: Int,
)

/** JM 专辑详情。 */
data class JmAlbum(
    val id: String,
    val name: String,
    val author: String,
    val description: String,
    val tags: List<String>,
    val chapters: List<JmChapter>,
)

/**
 * JM 接口客户端（最小集）。
 *
 * 只实现三个接口：`/search`、`/album`、`/chapter`——够"搜到 -> 看详情章节 -> 读图"这条链。
 * Android 端还有 6 种浏览模式（分类/周更/连载/推荐板块…），响应结构与分页规则各不相同，
 * 这里先不做；要做时照 `JmSource.browse()` 的分支逐个补。
 *
 * 鉴权与解密在 [JmInterceptor]；图片不走这个客户端（见 [JmClients.image]）。
 */
class JmApi(
    private val baseUrl: () -> String,
    private val imageHost: () -> String,
    private val client: OkHttpClient = JmClients.api(),
) {

    suspend fun search(query: String, page: Int = 1, searchType: String? = null): List<JmListItem> {
        // 与 Android 端一致：search_query + page；search_type 可选（site/author/tag）
        val params = mutableListOf("search_query" to query, "page" to page.toString())
        if (searchType != null) params += "search_type" to searchType
        val body = get("/search", params)
        val list = body["content"]?.asArray() ?: return emptyList()
        return list.mapNotNull { element ->
            val item = element.asObjectOrNull() ?: return@mapNotNull null
            val id = item.text("id")
            val name = item.text("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            JmListItem(id = id, name = name, author = item.firstText("author"))
        }
    }

    /** 诊断用：返回搜索接口的原始 JSON 文本。 */
    suspend fun searchDebug(query: String, page: Int = 1, extra: List<Pair<String, String>> = emptyList()): String {
        val params = mutableListOf("search_query" to query, "page" to page.toString())
        params += extra
        return getElement("/search", params).toString()
    }

    /**
     * 轻量探活：`/setting` 是客户端配置接口（约 2KB），仍走完整签名 + AES 解密。
     *
     * 手机端测速用的就是这个路径；比 `/search?search_query=test` 轻得多。
     */
    suspend fun setting(): JsonObject =
        get("/setting", listOf("app_img_shunt" to "1", "express" to "", "lang" to "TW"))

    suspend fun album(albumId: String): JmAlbum {
        if (!albumId.matches(Regex("\\d+"))) throw IOException("JM 专辑 ID 无效: $albumId")
        val body = get("/album", listOf("id" to albumId))
        val obj = body

        val name = obj.text("name")
        if (name.isBlank()) throw IOException("JM /album 缺少 name")

        val parsed = (obj["series"]?.asArrayOrNull() ?: JsonArray(emptyList())).mapNotNull { element ->
            val item = element.asObjectOrNull() ?: return@mapNotNull null
            val id = item.text("id")
            if (id.isBlank()) return@mapNotNull null
            val rawSort = item.text("sort")
            JmChapter(
                id = id,
                name = item.text("name").ifBlank { rawSort },
                sort = rawSort.toIntOrNull() ?: 0,
            )
        }

        // 单话专辑的 series 是空数组，Android 端会用专辑 id 合成第 1 话（见 JmResponseParser.chapters）
        val chapters = parsed.ifEmpty {
            listOf(JmChapter(id = albumId, name = "第1话", sort = 1))
        }

        val tags = (obj["tags"]?.asArrayOrNull() ?: JsonArray(emptyList())).mapNotNull { element ->
            when {
                element is JsonObject -> element.text("name").ifBlank { null }
                element is JsonPrimitive -> element.content.ifBlank { null }
                else -> null
            }
        }

        return JmAlbum(
            id = albumId,
            name = name,
            author = obj.firstText("author"),
            description = obj.text("description"),
            tags = tags,
            chapters = chapters,
        )
    }

    /**
     * 章节图片的完整 URL。
     *
     * 规则来自 `JmSource.getPageList`：
     * `https://<图源域名>/media/photos/<章节 id>/<图片名>?_jm_scramble=<scramble_id>`。
     */
    suspend fun chapterImages(chapterId: String): List<String> {
        if (!chapterId.matches(Regex("\\d+"))) throw IOException("JM 章节 ID 无效: $chapterId")
        val body = get("/chapter", listOf("id" to chapterId))
        val obj = body

        val host = imageHost().trim()
        if (host.isBlank()) throw IOException("JM 图源域名为空（配置里的 sources2）")

        // 字段是 images[]（不是 series[]）：Android 端 JmResponseParser.chapterImages 读的也是 images
        val names = (obj["images"]?.asArrayOrNull() ?: obj["series"]?.asArrayOrNull())
            ?.mapNotNull { element -> (element as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() } }
            .orEmpty()
        if (names.isEmpty()) {
            throw IOException("JM /chapter 缺少 images[]（响应字段: ${obj.keys.sorted().joinToString(",")}）")
        }

        val scramble = obj.text("scramble_id").toIntOrNull()
        val base = "https://${host.removePrefix("https://").removePrefix("http://")}".toHttpUrl()
            .newBuilder()
            .addPathSegment("media")
            .addPathSegment("photos")
            .addPathSegment(chapterId)
            .build()

        return names.map { name ->
            base.newBuilder()
                .addPathSegment(name)
                .apply { if (scramble != null) addQueryParameter("_jm_scramble", scramble.toString()) }
                .build()
                .toString()
        }
    }

    /**
     * 首页推荐（`/promote`）。
     *
     * 响应是**区块数组**：`[{type, content:[{id,name,author}]}]`，
     * 只有 `type == "promote"` 或 `type` 含 `category_id` 的块才是漫画卡片
     * （同 Android 端 `JmBrowseParameters.hasComicPreview`）。
     * 页码是**零基**的，这里对外用 1 基，内部减 1。
     */
    suspend fun promote(page: Int = 1): List<JmListItem> =
        promoteSections(page).flatMap { it.items }.distinctBy { it.id }

    /** 保留板块结构；随机本需要只从「连载更新」板块里抽。 */
    suspend fun promoteSections(page: Int = 1): List<JmPromoteSection> {
        val element = getElement("/promote", listOf("page" to (page - 1).coerceAtLeast(0).toString()))
        val blocks = element as? JsonArray ?: throw IOException("JM /promote 响应不是 JSON 数组")

        val result = mutableListOf<JmPromoteSection>()
        for (block in blocks) {
            val obj = block as? JsonObject ?: continue
            val type = obj.text("type")
            if (!(type == "promote" || type.contains("category_id"))) continue

            val id = obj.text("id").takeIf { it.matches(Regex("\\d+")) } ?: continue
            val content = obj["content"] as? JsonArray ?: continue
            val items = content.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val albumId = item.text("id")
                val name = item.text("name")
                if (albumId.isBlank() || name.isBlank()) return@mapNotNull null
                JmListItem(id = albumId, name = name, author = item.text("author"))
            }
            result += JmPromoteSection(
                id = id,
                title = obj.text("title").ifBlank { "板块 $id" },
                items = items,
            )
        }
        return result
    }
    /**
     * 分类浏览（`/categories/filter`）。
     *
     * 响应是 `{content:[{id,name,author}], total:"N"}`。
     * `category` 必须是接口认可的 slug（见 [JmCategories.CONFIRMED]），不接受数字 ID。
     * 页码 1 基；`o=mr` 是 Android 端在分类页使用的更新时间排序。
     */
    suspend fun categories(page: Int, category: String, order: String = "mr"): List<JmListItem> {
        if (category.isBlank()) throw IOException("JM 分类 slug 不能为空")
        val params = buildList {
            add("page" to page.coerceAtLeast(1).toString())
            if (order.isNotBlank()) add("o" to order)
            add("c" to category)
        }
        val body = get("/categories/filter", params)
        val list = body["content"] as? JsonArray ?: return emptyList()
        return list.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.text("id")
            val name = item.text("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            JmListItem(id = id, name = name, author = item.firstText("author"))
        }.distinctBy { it.id }
    }
    /** 封面：`https://<图源域名>/media/albums/<专辑 id>_3x4.jpg`（同 Android 端 `coverUrl`）。 */
    fun coverUrl(albumId: String): String {
        val host = imageHost().trim().removePrefix("https://").removePrefix("http://")
        return if (host.isBlank()) "" else "https://$host/media/albums/${albumId}_3x4.jpg"
    }

    /**
     * 连载（`/serialization`）。
     *
     * `date` 是星期（1=周一 … 7=周日），页码 1 基；响应是 `{total, list[]}`。
     */
    suspend fun serialization(page: Int, day: Int, type: String = "all"): List<JmListItem> {
        val params = listOf(
            "type" to type.ifBlank { "all" },
            "date" to day.coerceIn(1, 7).toString(),
            "page" to page.coerceAtLeast(1).toString(),
        )
        return parseTotalList(get("/serialization", params), "/serialization")
    }

    /** 周更期号（`/week` 的 `categories[{id, time}]`），返回的 id 用于 [weekFilter]。 */
    suspend fun weeks(): List<JmWeekIssue> {
        val body = get("/week", emptyList())
        val categories = body["categories"] as? JsonArray ?: return emptyList()
        return categories.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.text("id")
            if (id.isBlank()) return@mapNotNull null
            JmWeekIssue(id = id, title = item.text("time").ifBlank { id })
        }.distinctBy { it.id }
    }

    /** 某一期的周更列表（`/week/filter?id=&type=manga&page=`）。 */
    suspend fun weekFilter(page: Int, weekId: String, type: String = "manga"): List<JmListItem> {
        if (!weekId.matches(Regex("\\d+"))) throw IOException("JM 周更期号无效: $weekId")
        val params = listOf(
            "id" to weekId,
            "type" to type.ifBlank { "manga" },
            "page" to page.coerceAtLeast(1).toString(),
        )
        return parseTotalList(get("/week/filter", params), "/week/filter")
    }

    /** `/serialization` 与 `/week/filter` 共用的 `{total, list[]}` 解析。 */
    private fun parseTotalList(body: JsonObject, label: String): List<JmListItem> {
        val list = body["list"] as? JsonArray
            ?: throw IOException("JM $label 缺少 list[]（字段: ${body.keys.sorted().joinToString(",")}）")
        return list.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.text("id")
            val name = item.text("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            JmListItem(id = id, name = name, author = item.firstText("author"))
        }.distinctBy { it.id }
    }
    // ---------- 内部 ----------

    private suspend fun get(path: String, params: List<Pair<String, String>>): JsonObject =
        getElement(path, params) as? JsonObject
            ?: throw IOException("JM $path 响应不是 JSON 对象")

    private suspend fun getElement(path: String, params: List<Pair<String, String>>): kotlinx.serialization.json.JsonElement {
        val raw = withContext(Dispatchers.IO) {
            val base = baseUrl().trimEnd('/')
            val builder = "$base/${path.trimStart('/')}".toHttpUrl().newBuilder()
            params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
            val request = Request.Builder().url(builder.build()).build()
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) {
                    throw IOException("JM HTTP ${response.code} for $path: ${text.take(160)}")
                }
                text
            }
        }
        return ZyJson.parseToJsonElement(raw)
    }


    private fun kotlinx.serialization.json.JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject

    private fun kotlinx.serialization.json.JsonElement.asArray(): JsonArray? = this as? JsonArray

    private fun kotlinx.serialization.json.JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.content?.trim().orEmpty()

    /** 字段可能是字符串，也可能是数组（JM 的作者/标签就是数组），取第一个非空值。 */
    private fun JsonObject.firstText(key: String): String {
        when (val value = this[key]) {
            is JsonPrimitive -> return value.content.trim()
            is JsonArray -> return value.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
            else -> return ""
        }
    }
}

/**
 * JM 的 OkHttp 客户端。
 *
 * `api` 挂 [JmInterceptor]（token + 信封解密）；`image` 只带浏览器化请求头——
 * JM 的图片地址不需要 token，但要 UA/Referer，否则容易被拦。
 */
object JmClients {

    fun api(callTimeoutMs: Long = 25_000): OkHttpClient = OkHttpClient.Builder().applyProxy()
        .addInterceptor(JmInterceptor())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    /** 图片客户端：连接超时压到 4 秒，被墙的图源别让封面/正文图干等（同漫蛙）。 */
    fun image(): OkHttpClient = ImageClientPool.get("jm-image") {
        OkHttpClient.Builder().applyProxy()
            .dispatcher(imageDispatcher())
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
/** JM 分类 slug（来自 Android 端 `JmBrowseParameters.confirmedCategorySlugs`）。 */
object JmCategories {

    /** slug -> 中文标签；空 slug 表示"首页推荐"。 */
    val ALL: List<Pair<String, String>> = listOf(
        "" to "推荐",
        "doujin" to "同人",
        "single" to "单本",
        "short" to "短篇",
        "hanman" to "韩漫",
        "meiman" to "美漫",
        "another" to "其他",
        "another_cosplay" to "Cosplay",
        "3D" to "3D",
        "禁漫漢化組" to "漢化組",
    )

    val CONFIRMED: Set<String> = ALL.map { it.first }.filter { it.isNotEmpty() }.toSet()

    /** 分类排序（对应 `/categories/filter` 的 `o` 参数），来自 Android 端 `orderOptions`。 */
    val ORDERS: List<Pair<String, String>> = listOf(
        "mr" to "最新",
        "mv" to "总排行",
        "mv_m" to "月排行",
        "mv_w" to "周排行",
        "mv_t" to "日排行",
        "mp" to "最多图片",
        "tf" to "最多喜欢",
    )
}
