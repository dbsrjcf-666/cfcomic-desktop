package com.zycomic.app.image

import com.zycomic.app.net.JmClients
import com.zycomic.app.net.JmInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO

/**
 * JM 图片处理：图床请求头、gzip 解压、**条带逆序还原**。
 *
 * 移植自 Android 端的 `JmImagePolicy` + `JmImageInterceptor.restoreScrambledImage`。
 *
 * JM 的章节图（章节 ID ≥ 220980）在上传时被切成 N 条横向条带并**逆序拼接**，
 * 直接看就是"上半截跑到下面、图是花的"。条带数由 `章节ID + 文件名` 的 MD5 决定：
 *
 * - 章节 ID < 220980：不打乱；
 * - 220980 ≤ ID < 268850：固定 10 条；
 * - ≥ 268850：base = 8（≥421926）或 10，条带数 = (MD5 末位十六进制 % base) * 2 + 2。
 *
 * 注意 URL 上的 `_jm_scramble` 参数是**阈值**，不是条带数。
 */
object JmImageLoader {

    const val DEFAULT_SCRAMBLE_THRESHOLD = 220_980
    const val MID_SCRAMBLE_THRESHOLD = 268_850
    const val HIGH_SCRAMBLE_THRESHOLD = 421_926

    private const val MAX_SCRAMBLE_PIXELS = 16_000_000L
    private val GIF_SIGNATURE = byteArrayOf(0x47, 0x49, 0x46)
    private const val HEX_DIGITS = "0123456789abcdef"

    /** JM 正文图 URL 都长这样：`/media/photos/<章节ID>/<文件名>`。 */
    fun isJmImageUrl(url: String): Boolean = url.contains("/media/photos/")

    /** 从路径里取章节 ID。 */
    fun chapterId(path: String): Long? {
        val parts = path.split('/').filter(String::isNotBlank)
        if (parts.size < 4 || parts[0] != "media" || parts[1] != "photos") return null
        return parts[2].toLongOrNull()
    }

    /** 条带数；0/1 表示不用还原。 */
    fun scrambleCount(path: String, threshold: Int = DEFAULT_SCRAMBLE_THRESHOLD): Int {
        val parts = path.split('/').filter(String::isNotBlank)
        val chapterId = chapterId(path) ?: return 0
        val fileName = parts.last().substringBeforeLast('.', parts.last())
        if (chapterId < threshold) return 0
        if (chapterId < MID_SCRAMBLE_THRESHOLD) return 10

        val base = if (chapterId >= HIGH_SCRAMBLE_THRESHOLD) 8 else 10
        val digest = MessageDigest.getInstance("MD5")
            .digest("$chapterId$fileName".toByteArray(Charsets.UTF_8))
        val lastHex = HEX_DIGITS[digest.last().toInt() and 0x0f]
        return (lastHex.code % base) * 2 + 2
    }

    /**
     * 下载并还原一张 JM 图。
     *
     * @return 可直接解码为图片的字节（还原过的是 JPEG）
     */
    /** 只下载（含 gzip 解压），不还原条带；用于对照排查。 */
    suspend fun downloadRaw(
        url: String,
        client: OkHttpClient = JmClients.image(),
    ): ByteArray = withContext(Dispatchers.IO) {
        val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("JM 图片 URL 非法: $url")
        val cleanUrl = httpUrl.newBuilder().removeAllQueryParameters("_jm_scramble").build()
        val request = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", JmInterceptor.USER_AGENT)
            .header("Origin", JmInterceptor.ORIGIN)
            .header("Referer", JmInterceptor.REFERER)
            .header("X-Requested-With", JmInterceptor.PACKAGE_NAME)
            .header("Accept", "image/jpeg,image/png,image/gif,image/*;q=0.5")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("JM 图片下载失败 HTTP ${response.code}: $url")
            gunzipIfNeeded(response.body.bytes())
        }
    }

    suspend fun load(
        url: String,
        client: OkHttpClient = JmClients.image(),
    ): ByteArray = withContext(Dispatchers.IO) {
        val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("JM 图片 URL 非法: $url")
        val threshold = httpUrl.queryParameter("_jm_scramble")?.toIntOrNull() ?: DEFAULT_SCRAMBLE_THRESHOLD
        val count = scrambleCount(httpUrl.encodedPath, threshold)

        // `_jm_scramble` 只是本地提示，不能发给图床
        val cleanUrl = httpUrl.newBuilder().removeAllQueryParameters("_jm_scramble").build()
        val request = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", JmInterceptor.USER_AGENT)
            .header("Origin", JmInterceptor.ORIGIN)
            .header("Referer", JmInterceptor.REFERER)
            .header("X-Requested-With", JmInterceptor.PACKAGE_NAME)
            // 不要声明 webp/avif：桌面端 ImageIO 解不了，图床会按 Accept 给 jpeg\n            .header("Accept", "image/jpeg,image/png,image/gif,image/*;q=0.5")
            .build()

        val raw = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("JM 图片下载失败 HTTP ${response.code}: $url")
            }
            val bytes = response.body.bytes()
            if (bytes.size > ImagePipeline.MAX_IMAGE_BYTES) {
                throw IOException("JM 图片超过上限 ${bytes.size}B: $url")
            }
            gunzipIfNeeded(bytes)
        }

        if (raw.size >= 3 && raw.copyOfRange(0, 3).contentEquals(GIF_SIGNATURE)) return@withContext raw
        if (count <= 1) return@withContext raw
        descramble(raw, count)
    }

    private fun gunzipIfNeeded(bytes: ByteArray): ByteArray {
        val isGzip = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        if (!isGzip) return bytes
        return try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        } catch (e: Exception) {
            throw IOException("JM 图片 gzip 解压失败", e)
        }
    }

    /**
     * 条带逆序还原。
     *
     * 第 0 条带包含 `height % count` 的余数行，且位于最下方；还原时按
     * "从下往上取、从上往下放" 排列。
     */
    /** JVM 侧的还原实现（AWT），Android 目标没有 java.awt，所以走反射。 */
    private val jvmRestorer: java.lang.reflect.Method? by lazy {
        runCatching {
            Class.forName("com.zycomic.app.image.JvmStripRestorer")
                .getMethod("restore", ByteArray::class.java, Int::class.javaPrimitiveType)
        }.getOrNull()
    }

    /**
     * 宿主可注入更快的还原器（桌面端用 Skia 原生解码/编码）。
     *
     * 默认的 ImageIO 路径解一张 webp 要 ~700ms（纯 Java 解码器），
     * 整章 30 页光这一步就要 20 秒；Skia 原生只要几十毫秒。
     */
    @Volatile
    var fastRestorer: ((ByteArray, Int) -> ByteArray)? = null

    fun descramble(raw: ByteArray, count: Int): ByteArray {
        fastRestorer?.let { return it(raw, count) }
        val restorer = jvmRestorer
            ?: throw IOException("当前平台没有可用的 JM 条带还原实现")
        return restorer.invoke(null, raw, count) as ByteArray
    }

    @Suppress("unused")
    private fun descrambleLegacy(raw: ByteArray, count: Int): ByteArray {
        val source = ImageIO.read(ByteArrayInputStream(raw))
            ?: throw IOException("JM 图片无法解码（条带数 $count）")
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0 || count > height || width.toLong() * height > MAX_SCRAMBLE_PIXELS) {
            throw IOException("JM 图片无法按条带数 $count 安全还原（${width}x$height）")
        }

        val output = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = output.createGraphics()
        try {
            val baseHeight = height / count
            val remainder = height % count
            for (index in 0 until count) {
                val sourceHeight = baseHeight + if (index == 0) remainder else 0
                val sourceTop = height - baseHeight * (index + 1) - remainder
                val destinationTop = baseHeight * index + if (index == 0) 0 else remainder
                graphics.drawImage(
                    source,
                    0,
                    destinationTop,
                    width,
                    destinationTop + sourceHeight,
                    0,
                    sourceTop,
                    width,
                    sourceTop + sourceHeight,
                    null,
                )
            }
        } finally {
            graphics.dispose()
        }

        return ByteArrayOutputStream().use { stream ->
            if (!ImageIO.write(output, "jpg", stream)) {
                throw IOException("JM 图片还原后 JPEG 编码失败")
            }
            stream.toByteArray()
        }
    }
}
