package com.zycomic.app.ext

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Keiyoushi 扩展仓库的索引条目。
 *
 * 桌面端优先用 `jarUrl`（里面是 JVM 字节码，可以直接装载）；没有 jar 才退回 apk。
 */
data class ExtensionEntry(
    val name: String,
    val pkg: String,
    val version: String,
    val jarUrl: String,
    val apkUrl: String,
    val languages: List<String>,
    /** 扩展图标（keiyoushi 源仓库的 png）。 */
    val iconUrl: String = "",
    /** 内容分级：CONTENT_WARNING_NSFW / SAFE / MIXED。 */
    val contentWarning: String,
) {
    val downloadUrl: String get() = jarUrl.ifBlank { apkUrl }
    val fileName: String get() = downloadUrl.substringAfterLast('/').ifBlank { "$pkg.apk" }
    val isNsfw: Boolean get() = contentWarning.contains("NSFW", ignoreCase = true)
}

/**
 * 扩展商店：拉取索引、判断已安装、下载 jar/apk。
 *
 * 索引来自 jsDelivr 镜像（GitHub raw 在部分网络下不可达），格式是
 * `{ extensionList: { extensions: [ ... ] } }`。
 */
object ExtensionMarket {

    /** 索引地址（按顺序尝试：不同网络下可用性差别很大）。 */
    val INDEX_URLS: List<String> = listOf(
        "https://cdn.jsdelivr.net/gh/keiyoushi/extensions@repo/index.json",
        "https://gcore.jsdelivr.net/gh/keiyoushi/extensions@repo/index.json",
        "https://fastly.jsdelivr.net/gh/keiyoushi/extensions@repo/index.json",
        "https://gh-proxy.com/https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.json",
        "https://raw.gitmirror.com/keiyoushi/extensions/repo/index.json",
        "https://cdn.statically.io/gh/keiyoushi/extensions/repo/index.json",
    )

    /** 兼容旧引用。 */
    const val INDEX_URL = "https://cdn.jsdelivr.net/gh/keiyoushi/extensions@repo/index.json"

    /** 下载兜底：GitHub release 在部分网络下要过代理。 */
    private const val GITHUB_PROXY = "https://gh-proxy.com/"

    fun client(): OkHttpClient = OkHttpClient.Builder()
        // 国内网络下很多站点的 IPv6 是死的：优先 IPv4，失败再回退 IPv6
        .dns { hostname ->
            val all = okhttp3.Dns.SYSTEM.lookup(hostname)
            all.sortedBy { if (it is java.net.Inet4Address) 0 else 1 }
        }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    /** 拉索引并解析。 */
    suspend fun fetchIndex(client: OkHttpClient = client()): List<ExtensionEntry> {
        var lastError: String = ""
        for (url in INDEX_URLS) {
            val result = runCatching {
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    response.body.string()
                }
            }
            result.onSuccess { body ->
                val parsed = parseIndex(body)
                if (parsed.isNotEmpty()) return parsed
                lastError = "索引解析为空（$url）"
            }.onFailure { lastError = "${it.message ?: it::class.simpleName}（$url）" }
        }
        error("扩展索引下载失败：$lastError")
    }

    /** 解析索引 JSON；结构变化时返回空列表而不是抛异常。 */
    fun parseIndex(json: String): List<ExtensionEntry> {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
        val list = (root["extensionList"] as? JsonObject)?.get("extensions") as? JsonArray
            ?: (root["extensions"] as? JsonArray)
            ?: root["extensionList"] as? JsonArray
            ?: return emptyList()

        return list.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.text("name")
            val pkg = obj.text("packageName").ifBlank { obj.text("pkg") }
            if (name.isBlank() || pkg.isBlank()) return@mapNotNull null
            val resources = obj["resources"] as? JsonObject
            val languages = (obj["sources"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.text("language")?.takeIf { lang -> lang.isNotBlank() } }
                ?.distinct()
                .orEmpty()
            ExtensionEntry(
                name = name,
                pkg = pkg,
                version = obj.text("versionName").ifBlank { obj.text("version") },
                jarUrl = resources?.text("jarUrl").orEmpty(),
                apkUrl = resources?.text("apkUrl").orEmpty(),
                languages = languages,
                // 图标走 jsDelivr：cdn 域在部分网络被墙，换成 gcore 镜像（实测可用）
                iconUrl = resources?.text("iconUrl").orEmpty()
                    .replace("cdn.jsdelivr.net", "gcore.jsdelivr.net"),
                contentWarning = obj.text("contentWarning"),
            )
        }
    }

    /** 扩展目录里已安装的文件（按文件名倒推，够用来判断"已装/可更新"）。 */
    fun installedFiles(dir: Path): List<Path> {
        if (!Files.isDirectory(dir)) return emptyList()
        return runCatching {
            Files.list(dir).use { stream ->
                stream.toList().filter {
                    val name = it.fileName.toString().lowercase()
                    name.endsWith(".jar") || name.endsWith(".apk")
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 已安装条目：扩展名里的包名关键词（`tachiyomi-en.mangakakalot-v1.6.28.jar` → `mangakakalot`）。 */
    fun installedKeys(dir: Path): Set<String> = installedFiles(dir).mapNotNull { installedKey(it.fileName.toString()) }.toSet()

    fun installedKey(fileName: String): String? {
        val lower = fileName.lowercase()
        if (!lower.endsWith(".jar") && !lower.endsWith(".apk")) return null
        val base = fileName.dropLast(4)
        // 形如 tachiyomi-en.mangakakalot-v1.6.28 → 取 "-v" 之前那段，再去掉语言前缀
        val head = base.substringBeforeLast("-v", base)
        val key = head.substringAfter('.', head)
        return key.lowercase().takeIf { it.isNotBlank() && key != base }
    }

    /** 这个条目是否已安装（文件名里包含包名最后一段）。 */
    fun isInstalled(entry: ExtensionEntry, installed: Set<String>): Boolean {
        val key = entry.pkg.substringAfterLast('.').lowercase()
        return installed.any { it == key || key.endsWith(it) || it.endsWith(key) }
    }

    /** 下载到扩展目录，返回写入的文件。已存在同名文件时用新文件名，避免覆盖正在使用的 jar。 */
    suspend fun download(
        entry: ExtensionEntry,
        dir: Path,
        client: OkHttpClient = client(),
    ): Path {
        val url = entry.downloadUrl
        require(url.isNotBlank()) { "扩展 ${entry.name} 没有可下载的 jar/apk" }
        Files.createDirectories(dir)
        fun fetch(url: String): ByteArray {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("下载失败：HTTP ${response.code}")
                return response.body.bytes()
            }
        }
        // GitHub release 直连失败时过一层代理再试
        val bytes = runCatching { fetch(url) }
            .getOrElse { error ->
                if (url.contains("github.com")) {
                    fetch(GITHUB_PROXY + url)
                } else {
                    throw error
                }
            }
        // 目标文件已存在（更新场景）：换一个带时间戳的名字，让新版本立即能加载，
        // 旧文件留到下次启动时清理（Windows 下被 classloader 占用的 jar 删不掉）
        val desired = dir.resolve(entry.fileName)
        val target = if (Files.exists(desired)) {
            val base = entry.fileName.substringBeforeLast('.')
            val ext = entry.fileName.substringAfterLast('.', "")
            dir.resolve("$base-${System.currentTimeMillis()}.$ext")
        } else {
            desired
        }
        run {
            // 先写临时文件再改名，避免下载中断留下半个文件
            val tmp = dir.resolve("${target.fileName}.part")
            Files.write(tmp, bytes)
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        return target
    }

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.content?.trim().orEmpty()
}
