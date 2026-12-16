package com.zycomic.app.image

import com.zycomic.app.net.ManwaClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 图源域名选择。
 *
 * 漫蛙的章节内容会返回若干 `img_domains`，其中"推荐图源"经常先挂掉（实测推荐域名超时、
 * 其余域名里仍有可用的）。只用推荐域名会导致整章图片打不开，所以这里并发探一下，
 * 选第一个能连上的；全都连不上才退回推荐值。
 */
object ImageHostPicker {

    suspend fun pick(
        hosts: List<String>,
        timeoutMs: Long = 4_000,
        client: OkHttpClient = probeClient(timeoutMs),
    ): String? = coroutineScope {
        val candidates = hosts
            .map { it.trim().removePrefix("https://").removePrefix("http://").trimEnd('/') }
            .filter { it.isNotBlank() }
            .distinct()
        if (candidates.isEmpty()) return@coroutineScope null

        val results = candidates
            .map { host -> async(Dispatchers.IO) { host to probeDetail(host, client) } }
            .awaitAll()

        if (System.getProperty("zycomic.debug.hosts") != null) {
            results.forEach { (host, outcome) -> System.err.println("[图源探测] $host -> $outcome") }
        }

        results.firstOrNull { it.second }?.first ?: candidates.first()
    }

    /**
     * 按响应耗时挑最快的图源域名（和手机端「图源测速」一致）。
     *
     * 返回 `host to 耗时毫秒`；全部失败返回 null。
     */
    suspend fun pickFastest(
        hosts: List<String>,
        timeoutMs: Long = 3_000,
    ): Pair<String, Long>? = coroutineScope {
        val candidates = hosts
            .map { it.trim().removePrefix("https://").removePrefix("http://").trimEnd('/') }
            .filter { it.isNotBlank() }
            .distinct()
        if (candidates.isEmpty()) return@coroutineScope null

        val client = probeClient(timeoutMs)
        val results = candidates.map { host ->
            async(Dispatchers.IO) {
                val started = System.currentTimeMillis()
                val ok = runCatching { probeDetail(host, client) }.getOrDefault(false)
                Triple(host, ok, System.currentTimeMillis() - started)
            }
        }.awaitAll()

        results.filter { it.second }.minByOrNull { it.third }?.let { (host, _, ms) -> host to ms }
    }

    /**
     * 逐个测速：返回 `host to 耗时毫秒`，失败的是 `null`。
     *
     * 与 [pickFastest] 的区别是**保留失败项**，设置页要把「哪个图源超时」也显示出来。
     */
    suspend fun probeAll(
        hosts: List<String>,
        timeoutMs: Long = 3_000,
    ): List<Pair<String, Long?>> = coroutineScope {
        val candidates = hosts
            .map { it.trim().removePrefix("https://").removePrefix("http://").trimEnd('/') }
            .filter { it.isNotBlank() }
            .distinct()
        if (candidates.isEmpty()) return@coroutineScope emptyList()

        val client = probeClient(timeoutMs)
        candidates.map { host ->
            async(Dispatchers.IO) {
                val started = System.currentTimeMillis()
                val ok = runCatching { probeDetail(host, client) }.getOrDefault(false)
                host to (if (ok) System.currentTimeMillis() - started else null)
            }
        }.awaitAll()
    }

    /**
     * 返回 true 表示该域名可用。
     *
     * 用 GET 而不是 HEAD：哔咔的 `storage-*` CDN 对 HEAD 直接超时/拒绝，
     * 但真实图片 GET 是 200（手机端日志 `real_image_get` 也是这么测的）。
     * 只取前 1KB（Range），既能确认真能取到内容，又不会把整张图拉下来。
     */
    private suspend fun probeDetail(host: String, client: OkHttpClient): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://$host/")
                .header("Range", "bytes=0-1023")
                .header("Accept", "image/*,*/*;q=0.8")
                .header("User-Agent", "ZYComic/1.0")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                // CDN 根目录常见 200/204/206/403/404；5xx 与重定向才算不可用
                response.code in 200..499
            }
        }.getOrDefault(false)
    }

    private fun probeClient(timeoutMs: Long): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()
}
