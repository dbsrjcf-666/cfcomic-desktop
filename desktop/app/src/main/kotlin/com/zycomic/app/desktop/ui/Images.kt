package com.zycomic.app.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.zycomic.app.image.ImagePipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.util.concurrent.ConcurrentHashMap

/**
 * 远程图片解码与内存缓存。
 *
 * 没有用 Coil 3，原因有二：
 * 1. Coil 需要自定义 Fetcher 才能解密 Manwa 的加密图片流，接入面比直接解码更大；
 * 2. 桌面第一版只需要"取到、解密、显示"，缓存策略和预取逻辑后面会和阅读器一起重做。
 *
 * 缓存按字节数封顶而不是条数：条漫单页解码后可能几 MB，按条数算会直接把内存撑爆。
 * TODO(P3)：按目标宽度缩放解码（Skia 二次采样），进一步压内存。
 */
object RemoteImageCache {

    private const val MAX_BYTES = 192L * 1024 * 1024

    private val entries = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {}

    private var usedBytes = 0L

    /** 下载/解码失败过的 URL：不再重复请求（如站点加密封面）。 */
    private val failed = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    @Synchronized
    fun get(url: String): ImageBitmap? = entries[url]

    fun isFailed(url: String): Boolean = url in failed

    fun markFailed(url: String) {
        if (failed.size > 500) failed.clear()
        failed += url
    }

    @Synchronized
    fun put(url: String, image: ImageBitmap) {
        if (entries.containsKey(url)) return
        entries[url] = image
        usedBytes += sizeOf(image)

        val iterator = entries.entries.iterator()
        while (usedBytes > MAX_BYTES && iterator.hasNext()) {
            val eldest = iterator.next()
            usedBytes -= sizeOf(eldest.value)
            iterator.remove()
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        usedBytes = 0
    }

    private fun sizeOf(image: ImageBitmap): Long = image.width.toLong() * image.height * 4L
}

/** 下载 + 解密 + 解码为 ImageBitmap；失败返回 null（调用方显示占位）。 */
suspend fun loadRemoteImage(url: String): ImageBitmap? {
    RemoteImageCache.get(url)?.let { return it }

    // 同一张图可能被"可见项"和"预取"同时请求，用按 URL 的互斥量合并成一次下载：
    // 后到者等在锁上，拿到锁时先查缓存，命中就直接返回。
    val mutex = loadLocks.getOrPut(url) { Mutex() }
    return mutex.withLock {
        RemoteImageCache.get(url) ?: withContext(Dispatchers.IO) {
            runCatching {
                // 已下载章节用 file:// 路径，下载时已解密，直接读盘
                val cachedBytes = if (url.startsWith("file:")) null else ImageDiskCache.read(url)
                val decoded = cachedBytes ?: when {
                    // 已下载章节用 file:// 路径，下载时已解密，直接读盘
                    url.startsWith("file:") ->
                        java.nio.file.Files.readAllBytes(java.nio.file.Path.of(java.net.URI(url)))
                    // JM 的正文图需要图床请求头 + gzip + 条带逆序还原，走专门的管道
                    com.zycomic.app.image.JmImageLoader.isJmImageUrl(url) ->
                        com.zycomic.app.image.JmImageLoader.load(url)
                    else -> ImagePipeline.decode(ImagePipeline.download(url))
                }
                if (cachedBytes == null && !url.startsWith("file:")) ImageDiskCache.write(url, decoded)
                downscale(SkiaImage.makeFromEncoded(decoded), MAX_IMAGE_WIDTH).toComposeImageBitmap()
            }.getOrNull()?.also { RemoteImageCache.put(url, it) }
        ?: run { RemoteImageCache.markFailed(url); null }
        }
    }
}

/** 解码后的最大宽度：条漫 1440 已经超过屏幕像素，再大只是白占内存。 */
private const val MAX_IMAGE_WIDTH = 1440

/**
 * 图片降采样：宽图按比例缩到 [maxWidth]，降低内存占用与解码后拷贝开销。
 *
 * 只缩不放；高度等比。缩小用 Skia 的线性采样，长条漫也适用。
 */
private fun downscale(image: SkiaImage, maxWidth: Int): SkiaImage {
    if (image.width <= maxWidth || image.width <= 0) return image
    return runCatching {
        val ratio = maxWidth.toFloat() / image.width
        val height = (image.height * ratio).toInt().coerceAtLeast(1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(maxWidth, height)
        surface.canvas.drawImageRect(
            image,
            org.jetbrains.skia.Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
            org.jetbrains.skia.Rect.makeWH(maxWidth.toFloat(), height.toFloat()),
            org.jetbrains.skia.SamplingMode.LINEAR,
            null,
            true,
        )
        val snapshot = surface.makeImageSnapshot()
        surface.close()
        image.close()
        snapshot
    }.getOrDefault(image)
}

/** 预取：把后面几页提前拉进缓存，滚动到位时直接命中。 */
fun prefetch(urls: List<String>, scope: CoroutineScope) {
    urls.forEach { url ->
        if (RemoteImageCache.get(url) != null) return@forEach
        scope.launch { loadRemoteImage(url) }
    }
}

/**
 * 磁盘缓存：解码后的图片字节按 URL 哈希落盘，减少重复下载。
 *
 * 放在 `%APPDATA%\ZYComic\imagecache`，7 天过期、总量超 300MB 时按修改时间清理。
 */
object ImageDiskCache {

    private const val TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX_BYTES = 300L * 1024 * 1024

    private val dir: java.nio.file.Path by lazy {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        java.nio.file.Path.of(base, "ZYComic", "imagecache").also {
            runCatching { java.nio.file.Files.createDirectories(it) }
        }
    }

    private fun fileFor(url: String): java.nio.file.Path {
        val digest = java.security.MessageDigest.getInstance("SHA-1")
            .digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return dir.resolve(digest)
    }

    fun read(url: String): ByteArray? = runCatching {
        val file = fileFor(url)
        if (!java.nio.file.Files.exists(file)) return null
        val age = System.currentTimeMillis() - java.nio.file.Files.getLastModifiedTime(file).toMillis()
        if (age > TTL_MS) {
            java.nio.file.Files.deleteIfExists(file)
            return null
        }
        java.nio.file.Files.readAllBytes(file)
    }.getOrNull()

    fun write(url: String, bytes: ByteArray) = runCatching {
        if (bytes.isEmpty()) return@runCatching
        java.nio.file.Files.write(fileFor(url), bytes)
    }

    /** 清理过期与超量文件（启动时调用一次即可）。 */
    fun trim() = runCatching {
        if (!java.nio.file.Files.isDirectory(dir)) return@runCatching
        val files = java.nio.file.Files.list(dir).use { stream ->
            stream.toList()
        }
        val now = System.currentTimeMillis()
        var total = 0L
        val kept = mutableListOf<Pair<java.nio.file.Path, Long>>()
        files.forEach { file ->
            val modified = runCatching { java.nio.file.Files.getLastModifiedTime(file).toMillis() }.getOrDefault(0L)
            if (now - modified > TTL_MS) {
                java.nio.file.Files.deleteIfExists(file)
            } else {
                val size = runCatching { java.nio.file.Files.size(file) }.getOrDefault(0L)
                total += size
                kept += file to modified
            }
        }
        if (total > MAX_BYTES) {
            kept.sortedBy { it.second }.forEach { (file, _) ->
                if (total <= MAX_BYTES) return@forEach
                val size = runCatching { java.nio.file.Files.size(file) }.getOrDefault(0L)
                if (java.nio.file.Files.deleteIfExists(file)) total -= size
            }
        }
    }

    fun clear() = runCatching {
        if (java.nio.file.Files.isDirectory(dir)) {
            java.nio.file.Files.list(dir).use { stream -> stream.toList() }.forEach {
                java.nio.file.Files.deleteIfExists(it)
            }
        }
    }

    /** 当前缓存占用（字节），设置页展示用。 */
    fun sizeBytes(): Long = runCatching {
        if (!java.nio.file.Files.isDirectory(dir)) return 0L
        java.nio.file.Files.list(dir).use { stream -> stream.toList() }
            .sumOf { java.nio.file.Files.size(it) }
    }.getOrDefault(0L)
}

/** 把 URL 的域名换掉（换图源兜底用）。 */
fun withImageHost(url: String, host: String): String {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return url
    val clean = host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
    if (clean.isBlank()) return url
    val withoutScheme = url.removePrefix("https://").removePrefix("http://")
    val slash = withoutScheme.indexOf('/')
    if (slash <= 0) return url
    return "https://$clean${withoutScheme.substring(slash)}"
}

/** 向后兼容：不带备用图源的版本。 */
@Composable
fun rememberRemoteImage(url: String?): ImageBitmap? = rememberRemoteImage(url, emptyList())

/**
 * 按 URL 记住一张图，失败时依次换备用图源重试。
 *
 * @param fallbacks 备用 URL（通常是同一路径换图源域名），按顺序尝试
 */
@Composable
fun rememberRemoteImage(url: String?, fallbacks: List<String> = emptyList()): ImageBitmap? {
    var image by remember(url, fallbacks) { mutableStateOf(url?.let { RemoteImageCache.get(it) }) }

    LaunchedEffect(url, fallbacks) {
        if (url == null || image != null) return@LaunchedEffect
        val loaded = loadRemoteImageWithFallback(url, fallbacks)
        if (loaded != null) image = loaded
    }

    return image
}

/** 先试主 URL，再试备用图源；成功结果按主 URL 缓存，切回时不必再试。 */
suspend fun loadRemoteImageWithFallback(url: String, fallbacks: List<String>): ImageBitmap? {
    if (RemoteImageCache.isFailed(url)) return null
    loadRemoteImage(url)?.let { return it }
    for (fallback in fallbacks) {
        if (fallback == url) continue
        val loaded = loadRemoteImage(fallback)
        if (loaded != null) {
            RemoteImageCache.put(url, loaded)
            return loaded
        }
    }
    return null
}

private val loadLocks = ConcurrentHashMap<String, Mutex>()
