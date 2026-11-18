package com.zycomic.app.novel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 从 URL 拉取书源 JSON。
 *
 * 支持 GitHub raw / jsDelivr / 普通站点；GitHub 直连不稳时自动走镜像：
 * jsDelivr（raw → cdn）与 gh-proxy。
 */
object NovelSourceFetcher {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 生成候选地址：原始 URL + 可用镜像。 */
    fun candidates(url: String): List<String> {
        val clean = url.trim()
        if (clean.isEmpty()) return emptyList()
        val list = mutableListOf(clean)
        if (clean.startsWith("https://raw.githubusercontent.com/")) {
            val rest = clean.removePrefix("https://raw.githubusercontent.com/")
            val parts = rest.split("/")
            if (parts.size >= 4) {
                val user = parts[0]
                val repo = parts[1]
                val branch = parts[2]
                val path = parts.drop(3).joinToString("/")
                list += "https://cdn.jsdelivr.net/gh/$user/$repo@$branch/$path"
            }
            list += "https://gh-proxy.com/$clean"
            list += "https://ghfast.top/$clean"
        }
        return list.distinct()
    }

    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (candidate in candidates(url)) {
            try {
                val request = Request.Builder()
                    .url(candidate)
                    .header("User-Agent", "Mozilla/5.0 CFComic")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val text = response.body.string()
                    if (text.isNotBlank()) return@withContext text
                }
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError ?: IOException("下载书源失败")
    }
}
