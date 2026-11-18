package com.zycomic.app.image

import com.zycomic.app.net.Crypto
import com.zycomic.app.net.ManwaClients
import com.zycomic.app.net.ManwaInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * 图片管道：下载 -> 判断是否需要解密 -> 解密 -> 校验魔数。
 *
 * 对应 Android 端的 [com.zycomic.app.net.ImageInterceptor]（745 行，含图源竞速、限流、
 * 失败恢复、封面采样、缓存）。桌面第一版只保留"能正确解出图"的最小闭环：
 * 真实 Host 直连、请求头对齐、AES/CBC/NOPADDING 解密、魔数校验。
 *
 * 尚未移植（后续补）：
 * - `RouteManager.imgRewriteTarget` 图源域名改写；
 * - 域名竞速 / 失败重试 / 限流 / 磁盘缓存（ImageCacheManager）。
 */
object ImagePipeline {

    /** 与 Android 端一致的体积上限，防止异常响应把内存打满。 */
    const val MAX_IMAGE_BYTES = 25L * 1024 * 1024

    private const val HEADER_X_REQUESTED_WITH = "X-Requested-With"
    private const val VALUE_X_REQUESTED_WITH = "zycomic.com"

    /**
     * 下载图片原始字节（可能是密文）。
     *
     * 请求头与 [com.zycomic.app.net.ImageInterceptor] 对齐：UA、X-Requested-With、Referer、Accept。
     */
    suspend fun download(
        url: String,
        client: OkHttpClient = ManwaClients.image(),
    ): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ManwaInterceptor.UA)
            .header(HEADER_X_REQUESTED_WITH, VALUE_X_REQUESTED_WITH)
            .header("Referer", ManwaInterceptor.REFERER)
            .header("Accept", "*/*")
            .header("Connection", "keep-alive")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("图片下载失败 HTTP ${response.code}: $url")
            }
            val declared = response.body.contentLength()
            if (declared > MAX_IMAGE_BYTES) {
                throw IOException("图片超过上限 ${declared}B: $url")
            }
            val bytes = response.body.bytes()
            if (bytes.size > MAX_IMAGE_BYTES) {
                throw IOException("图片超过上限 ${bytes.size}B: $url")
            }
            bytes
        }
    }

    /**
     * 普通 GET（不带漫蛙专用请求头）。
     *
     * 用于扩展图标这类第三方 CDN 资源：带 `X-Requested-With`/`Referer` 有时会被 CDN 拒。
     */
    suspend fun downloadExternal(
        url: String,
        client: OkHttpClient = ManwaClients.image(),
    ): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ZYComic/1.0")
            .header("Accept", "image/*,*/*;q=0.8")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("下载失败 HTTP ${response.code}: $url")
            response.body.bytes()
        }
    }

    /** 如果是加密图就解密，否则原样返回。 */
    fun decode(raw: ByteArray): ByteArray =
        if (Crypto.isEncryptedImage(raw)) Crypto.decryptImage(raw) else raw

    /**
     * 按魔数识别图片类型。
     * 解密后的数据尾部可能残留 CBC 填充块，只看头部即可。
     */
    fun detectMime(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return when {
            b0 == 0xFF && b1 == 0xD8 -> "image/jpeg"
            b0 == 0x89 && b1 == 0x50 && bytes[2].toInt() and 0xFF == 0x4E -> "image/png"
            b0 == 0x47 && b1 == 0x49 && bytes[2].toInt() and 0xFF == 0x46 -> "image/gif"
            b0 == 0x52 && b1 == 0x49 && bytes[2].toInt() and 0xFF == 0x46 && bytes[3].toInt() and 0xFF == 0x46 ->
                if (String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP") "image/webp" else null
            else -> null
        }
    }

    /** 解密并校验；返回 (mime, 解码后字节)。 */
    fun decodeAndValidate(raw: ByteArray): Pair<String, ByteArray>? {
        val decoded = decode(raw)
        val mime = detectMime(decoded) ?: return null
        return mime to decoded
    }
}
