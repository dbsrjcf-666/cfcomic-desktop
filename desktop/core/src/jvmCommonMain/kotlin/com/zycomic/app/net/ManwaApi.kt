package com.zycomic.app.net

import com.zycomic.app.core.ZyJson
import com.zycomic.app.data.dto.ApiResponse
import com.zycomic.app.data.dto.ChapterContent
import com.zycomic.app.data.dto.ClassResponse
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.data.dto.NewestResponse
import com.zycomic.app.data.dto.RankResponse
import com.zycomic.app.data.dto.SearchResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Manwa 接口客户端。
 *
 * 对应 Android 端的 Retrofit `ApiService` + `NetworkModule`。这里不去引 Retrofit：
 * 接口只有 GET + 三个通用 query 参数，签名与解密都已由 [ManwaInterceptor] 处理，
 * 手写请求反而更少依赖、更好调试；等桌面 UI 需要分页/缓存时再评估是否换回 Retrofit。
 *
 * baseUrl 用函数注入而不是构造时固定：线路切换后无需重建整个对象
 * （Android 端因为 Retrofit 把 baseUrl 固定在实例上，切换线路必须重建，见 App.kt 的注释）。
 */
class ManwaApi(
    private val baseUrl: () -> String,
    private val client: OkHttpClient = ManwaClients.api(),
) {

    // ---------- 账号 ----------

    /**
     * 登录。成功后服务端下发会话 cookie（`uid` 等），由 [ManwaCookieJar] 保存。
     *
     * @throws IOException 账号密码错误、需要验证码等；message 直接展示给用户
     */
    suspend fun login(username: String, password: String, captcha: String = ""): ManwaUser {
        val body = buildJson(
            "username" to username.trim(),
            "password" to password,
            "captcha" to captcha,
        )
        val resp = postJson("api/account/login", body)
        val parsed = ZyJson.decodeFromString<com.zycomic.app.data.dto.ApiResponse<ManwaUser>>(resp)
        if (parsed.code != 1) throw IOException(parsed.msg.ifBlank { "登录失败（code=${parsed.code}）" })
        return parsed.data ?: throw IOException("登录成功但没有返回账号信息")
    }

    /** 当前登录用户资料；未登录/会话失效时返回 null。 */
    suspend fun userInfo(): ManwaUser? {
        val resp = runCatching { get<com.zycomic.app.data.dto.ApiResponse<ManwaUser>>("api/users/info") }
            .getOrNull() ?: return null
        return if (resp.code == 1) resp.data else null
    }

    /** 退出登录（服务端清理会话）；失败也不影响本地清理。 */
    suspend fun logout() {
        runCatching { postJson("api/account/logout", "{}") }
    }

    // ---------- 收藏 / 历史 ----------

    /**
     * 站点收藏列表（一页）。
     *
     * order=2 按收藏时间、order_type=0 降序（手机端默认值）。
     */
    suspend fun favorites(page: Int = 1, order: Int = 2, orderType: Int = 0): List<ManwaFavorite> {
        val data = getData<com.zycomic.app.data.dto.ListData<ManwaFavorite>>(
            "api/users/favorite",
            listOf(
                "page" to "$page",
                "order" to "$order",
                "order_type" to "$orderType",
                "folder_id" to "0",
                "isEnd" to "-1",
                "isFullVersion" to "-1",
                "showOnlyUpdated" to "-1",
            ),
            "读取收藏失败",
        )
        return data?.list.orEmpty()
    }

    /** 站点阅读历史（一页）。 */
    suspend fun history(page: Int = 1): List<ManwaHistoryEntry> {
        val data = getData<com.zycomic.app.data.dto.ListData<ManwaHistoryEntry>>(
            "api/users/history",
            listOf("page" to "$page"),
            "读取历史失败",
        )
        return data?.list.orEmpty()
    }

    /**
     * 收藏/取消收藏（单本）。
     *
     * @param add true=收藏，false=取消
     */
    suspend fun setFavorite(bookId: String, add: Boolean) {
        val body = buildJson(
            "id" to bookId,
            "val" to if (add) "0" else "1",
        )
        val resp = postJson("api/detail/favorite", body)
        val parsed = ZyJson.decodeFromString<com.zycomic.app.data.dto.ApiResponse<kotlinx.serialization.json.JsonElement>>(resp)
        if (parsed.code != 1) throw IOException(parsed.msg.ifBlank { "收藏操作失败（code=${parsed.code}）" })
    }

    // ---------- 签到 ----------

    /**
     * 签到（调用即签到），并返回签到日历与积分。
     *
     * @param month 目标月份 1 号，格式 `yyyy-MM-01`；默认当前月（与手机端一致）
     */
    suspend fun welfare(month: String? = null): ManwaWelfareData {
        val body = buildJson("date" to (month ?: currentMonthFirstDay()))
        val json = postJson("api/users/welfare", body)
        val parsed = ZyJson.decodeFromString<ApiResponse<kotlinx.serialization.json.JsonElement>>(json)
        if (parsed.code != 1) throw IOException(parsed.msg.ifBlank { "签到失败（code=${parsed.code}）" })
        // 未登录时服务端也会返回 code=0 + data=[]，所以先判 code 再解析 data
        val data = parsed.data as? kotlinx.serialization.json.JsonObject
            ?: return ManwaWelfareData()
        return runCatching { ZyJson.decodeFromJsonElement(ManwaWelfareData.serializer(), data) }
            .getOrElse { ManwaWelfareData() }
    }

    /**
     * GET 一个 `{code,msg,data}` 信封并解析 `data`。
     *
     * 先判 `code` 再解析：未登录时服务端会把 `data` 回成 `[]`，
     * 直接按对象解码会抛 JSON 解析错误，把真正的提示（"请先登录"）盖掉。
     */
    private suspend inline fun <reified T> getData(
        path: String,
        params: List<Pair<String, String>>,
        fatal: String,
    ): T? {
        val parsed = ZyJson.decodeFromString<ApiResponse<kotlinx.serialization.json.JsonElement>>(rawGet(path, params))
        if (parsed.code != 1) throw IOException(parsed.msg.ifBlank { "$fatal（code=${parsed.code}）" })
        val obj = parsed.data as? kotlinx.serialization.json.JsonObject ?: return null
        return ZyJson.decodeFromJsonElement(kotlinx.serialization.serializer<T>(), obj)
    }

    private fun currentMonthFirstDay(): String =
        java.time.LocalDate.now().withDayOfMonth(1).toString()

    // ---------- 首页 ----------

    suspend fun index(): ApiResponse<Manga> =
        get("api/index/index")

    // ---------- 排行榜 ----------
    // type=0 人气, 1 新番, 2 完结

    suspend fun rank(type: Int = 0, page: Int = 1): RankResponse =
        get("api/rank/index", listOf("type" to "$type", "page" to "$page"))

    // ---------- 最近更新 ----------
    // nums 在响应顶层；date 格式 YYYY-MM-DD

    suspend fun newest(
        page: Int,
        date: String,
        size: Int = 30,
        cid: Int = 0,
        sort: String = "addtime",
        state: Int = 0,
    ): NewestResponse = get(
        "api/newest/index",
        listOf(
            "page" to "$page",
            "size" to "$size",
            "cid" to "$cid",
            "sort" to sort,
            "state" to "$state",
            "date" to date,
        ),
    )

    // ---------- 详情 ----------
    // data 直接是漫画对象

    suspend fun detail(bookId: String): ApiResponse<Manga> =
        get("api/detail/index", listOf("id" to bookId))

    // ---------- 搜索 ----------
    // 参数是 k，不是 keyword

    suspend fun search(keyword: String, page: Int = 1): SearchResponse =
        get("api/search/index", listOf("k" to keyword, "page" to "$page"))

    // ---------- 分类 ----------
    // tag 是标签名字符串（逗号分隔），不是数字 ID

    suspend fun classes(
        page: Int,
        gender: Int,
        tag: String = "",
        area: Int = 0,
        end: Int = 0,
        hasFull: Int = 0,
        level: Int = 0,
        st: Int = 0,
        orderBy: Int = 0,
    ): ClassResponse = get(
        "api/classes/index",
        listOf(
            "page" to "$page",
            "gender" to "$gender",
            "tag" to tag,
            "area" to "$area",
            "end" to "$end",
            "has_full" to "$hasFull",
            "level" to "$level",
            "st" to "$st",
            "orderBy" to "$orderBy",
        ),
    )

    // ---------- 全量标签 ----------
    // 返回原始 JSON：字段结构随站点变化，先不固化 DTO，由调用方自行解析/缓存

    suspend fun tagsRaw(): String = rawGet("api/classes/tags", emptyList())

    // ---------- 章节内容 ----------
    // 响应解密后为 ChapterContent（piclist + img_domains）

    suspend fun chapters(chapterId: String): ApiResponse<ChapterContent> =
        get("api/chapters/index", listOf("id" to chapterId))

    // ---------- 内部 ----------

    private suspend inline fun <reified T> get(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
    ): T = ZyJson.decodeFromString(rawGet(path, params))

    private suspend fun rawGet(
        path: String,
        params: List<Pair<String, String>>,
    ): String = withContext(Dispatchers.IO) {
        val base = baseUrl().trimEnd('/')
        val builder = "$base/${path.trimStart('/')}".toHttpUrl().newBuilder()
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }

        val request = Request.Builder().url(builder.build()).build()
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $path: ${body.take(200)}")
            }
            body
        }
    }

    /** POST JSON 并返回解密后的响应体（登录/登出走这里）。 */
    private suspend fun postJson(path: String, json: String): String = withContext(Dispatchers.IO) {
        val base = baseUrl().trimEnd('/')
        val url = "$base/${path.trimStart('/')}".toHttpUrl()
        val request = Request.Builder()
            .url(url)
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $path: ${body.take(200)}")
            }
            body
        }
    }

    private fun buildJson(vararg pairs: Pair<String, String>): String =
        pairs.joinToString(prefix = "{", postfix = "}") { (k, v) ->
            "\"$k\":\"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        }
}

/**
 * OkHttp 客户端工厂。
 *
 * - [api]：接 [ManwaInterceptor]（签名 + 响应解密），超时较短，用于接口探测与列表请求。
 * - [image]：图片专用，超时长、并发高；请求头与解密在 [com.zycomic.app.image.ImagePipeline] 里处理。
 *
 * 注意：Android 端的图片客户端还挂了路由/DNS/限流/恢复策略链
 * （NetworkModule / ImageInterceptor / RouteManager），桌面端第二步再逐步补齐，
 * 第一版先用"直连 + 真实 Host"跑通链路。
 */
object ManwaClients {

    fun api(
        callTimeoutMs: Long = 20_000,
        cookieJar: okhttp3.CookieJar? = null,
    ): OkHttpClient = OkHttpClient.Builder().applyProxy()
        .addInterceptor(ManwaInterceptor())
        .apply { cookieJar?.let { cookieJar(it) } }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    /**
     * 图片客户端：连接超时压到 4 秒。
     *
     * 图源里混着已经不可达的域名时，8 秒的连接超时会让一张封面白等很久、还要再重试；
     * 能连上的 CDN 通常 1 秒内就握手完成，4 秒足够。
     */
    fun image(): OkHttpClient = ImageClientPool.get("manwa-image") {
        OkHttpClient.Builder().applyProxy()
            .dispatcher(imageDispatcher())
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
/**
 * 漫蛙分类筛选的可选值。
 *
 * 直接取自 Android 端的 `BrowseViewModel.GENDERS / AREAS / ENDS / STS`，
 * 数值是接口要的原始值，不能改成下标。
 */
object ManwaFilters {

    /** 性向：-1 全部。 */
    val GENDERS: List<Pair<Int, String>> = listOf(
        -1 to "全部",
        2 to "一般向",
        1 to "禁漫向",
        0 to "BL向",
        3 to "TL向",
        4 to "GL向",
    )

    /** 地区。 */
    val AREAS: List<Pair<Int, String>> = listOf(
        0 to "全部",
        3 to "日漫",
        4 to "国漫",
        2 to "韩国",
        5 to "台漫",
        6 to "其他",
        1 to "未分类",
    )

    /** 状态。 */
    val ENDS: List<Pair<Int, String>> = listOf(
        0 to "全部",
        2 to "连载",
        1 to "完结",
    )

    /** 排序（接口参数 `st`）。 */
    val ORDERS: List<Pair<Int, String>> = listOf(
        0 to "最新",
        3 to "新漫",
        2 to "收藏",
        1 to "最旧",
    )

    /** 快捷标签（接口参数 `tag`，空串表示不限）。全量见 [ManwaTags]。 */
    val TAGS: List<String> get() = ManwaTags.QUICK
}
