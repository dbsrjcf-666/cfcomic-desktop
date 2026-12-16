package com.zycomic.app.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * 线路配置加载器。
 *
 * 加载顺序（先命中先用）：
 * 1. 显式传入的 [source]（本地路径或 http(s) URL）；
 * 2. `%APPDATA%\ZYComic\doh.json` —— 用户在设置里"刷新配置"后写下的副本；
 * 3. 工作目录下的 `config/doh.json` —— 开发时的本地快照；
 * 4. **jar 内置资源** `zycomic-doh.json` —— 打包版兜底，保证首次启动、离线也能连上；
 * 5. 远程 [REMOTE_URL]。
 *
 * 之所以不是"远程优先"：远程失败或很慢时会让启动卡住。内置快照可能过期，
 * 但它只在没有更新副本时才用，而且设置页提供了手动刷新。
 */
object RouteConfigLoader {

    const val REMOTE_URL = "https://zygongyi.de5.net/doh.json"

    /** 备用地址：该站 HTTPS 经常握手超时，HTTP 通常 1 秒内返回。 */
    private val REMOTE_URLS = listOf(
        // 该站 HTTPS 握手经常 10 秒以上甚至超时，HTTP 通常 1 秒内返回；
        // 配置只是线路/图源列表，解析失败会回退到本地副本。
        "http://zygongyi.de5.net/doh.json",
        "https://zygongyi.de5.net/doh.json",
    )

    /** 本地快照（开发用）相对工作目录的默认位置。 */
    const val LOCAL_SNAPSHOT = "config/doh.json"

    /** jar 内置资源名。 */
    private const val BUNDLED_RESOURCE = "/zycomic-doh.json"

    /** 用户级配置副本的路径（与 library.db 同目录）。 */
    fun userConfigPath(): Path {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) {
            Path.of(appData, "ZYComic")
        } else {
            Path.of(System.getProperty("user.home"), ".zycomic")
        }
        return base.resolve("doh.json")
    }

    suspend fun load(
        source: String? = null,
        client: OkHttpClient = plainClient(),
    ): RemoteRouteConfig = withContext(Dispatchers.IO) {
        RemoteRouteConfig.parse(readConfigText(source, client))
    }

    /**
     * 从远程拉最新配置并写入用户副本，返回解析结果。
     * 失败时抛异常，由调用方提示（设置页）。
     */
    suspend fun refreshFromRemote(client: OkHttpClient = plainClient()): RemoteRouteConfig {
        val (config, text) = fetchRemote(client)
        saveUserCopy(text)
        return config
    }

    /**
     * 只下载并解析远程配置，**不**写本地副本。
     *
     * 用于「先比版本再决定要不要落盘」：远程比本地旧时不该覆盖用户的副本。
     *
     * @return 解析结果与原始文本
     */
    suspend fun fetchRemote(client: OkHttpClient = plainClient()): Pair<RemoteRouteConfig, String> =
        withContext(Dispatchers.IO) {
            val text = downloadFirstAvailable(client)
            val config = RemoteRouteConfig.parse(text)
            require(config.normalizedLines.isNotEmpty()) { "远程配置里没有可用线路" }
            config to text
        }

    /** 把配置文本写入用户副本（`%APPDATA%\ZYComic\doh.json`）。 */
    suspend fun saveUserCopy(text: String) = withContext(Dispatchers.IO) {
        val target = userConfigPath()
        Files.createDirectories(target.parent)
        Files.write(target, text.toByteArray())
    }

    /** 按顺序试 [REMOTE_URLS]：HTTPS 经常握手超时，HTTP 通常更快。 */
    private fun downloadFirstAvailable(client: OkHttpClient): String {
        var last: Exception? = null
        for (url in REMOTE_URLS) {
            val result = runCatching { download(url, client) }
            result.getOrNull()?.let { return it }
            last = result.exceptionOrNull() as? Exception ?: last
        }
        throw last ?: IllegalStateException("下载线路配置失败：没有可用地址")
    }

    /** 当前配置是否来自 jar 内置资源（设置页用于提示"可能过期"）。 */
    fun isUsingBundled(): Boolean =
        !Files.exists(userConfigPath()) && !Files.exists(Path.of(LOCAL_SNAPSHOT))

    // ==================== 内部 ====================

    private fun readConfigText(source: String?, client: OkHttpClient): String = when {
        source != null && (source.startsWith("http://") || source.startsWith("https://")) ->
            download(source, client)

        source != null -> readFile(Path.of(source))

        else -> {
            val userCopy = userConfigPath()
            when {
                Files.exists(userCopy) -> readFile(userCopy)
                Files.exists(Path.of(LOCAL_SNAPSHOT)) -> readFile(Path.of(LOCAL_SNAPSHOT))
                else -> readBundled() ?: downloadFirstAvailable(client)
            }
        }
    }

    /** 读 jar 内资源；资源不存在返回 null。 */
    private fun readBundled(): String? = runCatching {
        RouteConfigLoader::class.java.getResourceAsStream(BUNDLED_RESOURCE)
            ?.use { it.readBytes().decodeToString() }
    }.getOrNull()

    /** 平台 [ManwaClients] 之外的"干净"客户端：系统 DNS、正常证书校验，只用来取配置。 */
    fun plainClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun download(url: String, client: OkHttpClient): String =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "下载线路配置失败 HTTP ${response.code}: $url" }
            response.body.string()
        }

    private fun readFile(path: Path): String {
        check(Files.exists(path)) { "配置文件不存在: ${path.toAbsolutePath()}" }
        return Files.readAllBytes(path).decodeToString()
    }
}
