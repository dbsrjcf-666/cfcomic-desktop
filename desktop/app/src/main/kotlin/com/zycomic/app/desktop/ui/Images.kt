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
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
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

    /**
     * 下载/解码失败过的 URL（带时间戳）：短时间内不再重复请求。
     *
     * 以前是永久集合：一次超时就把这张图钉死成「失败」，重开章节也只看得到「加载失败」，
     * 必须一页一页点重试。现在过期后自动允许再试。
     */
    private val failed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 失败标记的有效期；过期后允许重新尝试（测试里可调短）。 */
    internal var failedTtlMs = 20_000L

    @Synchronized
    fun get(url: String): ImageBitmap? = entries[url]

    fun isFailed(url: String): Boolean {
        val at = failed[url] ?: return false
        if (System.currentTimeMillis() - at > failedTtlMs) {
            failed.remove(url)
            return false
        }
        return true
    }

    fun markFailed(url: String) {
        if (failed.size > 500) failed.clear()
        failed[url] = System.currentTimeMillis()
    }

    /** 手动重试（或自动重试）时清掉失败标记。 */
    fun clearFailed(url: String) {
        failed.remove(url)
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

/**
 * 下载 + 解密 + 解码为 ImageBitmap；失败返回 null（调用方显示占位）。
 *
 * 取消（协程被取消，例如列表项滚出屏幕）不算失败：以前 `runCatching` 会把
 * CancellationException 也吞掉并标记「失败」，导致滚回来时这张图直接显示加载失败。
 */
suspend fun loadRemoteImage(url: String): ImageBitmap? {
    RemoteImageCache.get(url)?.let { return it }

    // 同一张图可能被"可见项"和"预取"同时请求，用按 URL 的互斥量合并成一次下载：
    // 后到者等在锁上，拿到锁时先查缓存，命中就直接返回。
    val mutex = loadLocks.getOrPut(url) { Mutex() }
    return mutex.withLock {
        RemoteImageCache.get(url) ?: withContext(Dispatchers.IO) {
            runCatching {
                // 已下载章节用 file:// 路径，下载时已解密，直接读盘
                val decoded = if (url.startsWith("file:")) {
                    java.nio.file.Files.readAllBytes(java.nio.file.Path.of(java.net.URI(url)))
                } else {
                    fetchImageBytes(url) ?: throw java.io.IOException("图片获取失败")
                }
                downscale(SkiaImage.makeFromEncoded(decoded), MAX_IMAGE_WIDTH).toComposeImageBitmap()
            }.getOrElse { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }?.also { RemoteImageCache.put(url, it) }
                ?: run { RemoteImageCache.markFailed(url); null }
        }
    }
}

/**
 * 图片宽高比缓存（宽 / 高）：双页模式的「跨页匹配」靠它认出横版跨页。
 *
 * 用 Compose 快照 Map：图片解码出宽高后写进来，阅读器按新的分屏自动重排。
 */
object ImageAspectCache {

    private val aspects = androidx.compose.runtime.mutableStateMapOf<String, Float>()

    fun remember(url: String, image: ImageBitmap) {
        if (image.width <= 0 || image.height <= 0) return
        val ratio = image.width.toFloat() / image.height
        if (aspects[url] != ratio) aspects[url] = ratio
    }

    fun aspectOf(url: String): Float? = aspects[url]

    fun clear() = aspects.clear()
}

/**
 * 取一张图的「解密后字节」：先查磁盘缓存，未命中再下载/解密并落盘；失败返回 null。
 *
 * **不解码成位图**，所以可以放心地拿来整章预取：字节缓存几十 KB~几百 KB，
 * 解码后的位图却是几十 MB，全放内存会把 LRU 挤爆。
 *
 * 取图策略：候选地址按「最近打赢的域名优先、冷却中的域名排最后」排序后**并发竞速**
 * （见 [raceCandidates]），谁先成功用谁；全部失败后再对首选地址补一次重试。
 * 成功的结果统一写回**原 URL** 的缓存键，下次直接命中。
 */
internal suspend fun fetchImageBytes(url: String): ByteArray? {
    if (url.startsWith("file:")) return null
    ImageDiskCache.read(url)?.let { return it }

    // 与 loadRemoteImage 用不同的锁：那边持锁后会调到这里，同一把锁会自锁
    val mutex = byteLocks.getOrPut(url) { Mutex() }
    return mutex.withLock {
        ImageDiskCache.read(url) ?: withContext(Dispatchers.IO) {
            val candidates = ImageHostHealth.order(imageCandidates(url))
            var bytes = raceCandidates(candidates) { candidate ->
                val got = tryOnce(candidate)
                val host = hostOf(candidate)
                if (got != null) ImageHostHealth.reportSuccess(host) else ImageHostHealth.reportFailure(host)
                got
            }
            if (bytes == null && candidates.isNotEmpty()) {
                // 全部候选都没成：对首选地址再补一次（CDN 偶发抖动），仍失败就放弃
                delay(RETRY_BACKOFF_MS)
                val first = candidates.first()
                bytes = tryOnce(first)?.also { ImageHostHealth.reportSuccess(hostOf(first)) }
            }
            bytes?.let { ImageDiskCache.write(url, it) }
            bytes
        }
    }
}

private const val RETRY_BACKOFF_MS = 400L

/** 候选地址里的主机名（含端口，和地址写法一致；没有端口就只有域名）。 */
internal fun hostOf(url: String): String =
    url.substringAfter("://", "").substringBefore('/').trim()

/**
 * 候选地址竞速：第一个成功的结果胜出，其余立刻取消。
 *
 * 不在第一个候选上死等：先发第一个，经过 [staggerMs] 还没回来就并行发下一个，
 * 谁先成功用谁（hedged request）；某个候选很快失败（连接被拒 / DNS 失败）时
 * 立刻补上下一个，不用白等 stagger 时间。
 */
internal suspend fun raceCandidates(
    candidates: List<String>,
    staggerMs: Long = 800L,
    attempt: suspend (String) -> ByteArray?,
): ByteArray? = coroutineScope {
    if (candidates.isEmpty()) return@coroutineScope null
    val results = Channel<Pair<ByteArray?, String>>(Channel.UNLIMITED)
    val jobs = mutableListOf<Job>()
    var next = 0
    var inFlight = 0

    fun launchNext() {
        val candidate = candidates[next++]
        inFlight++
        jobs += launch(Dispatchers.IO) {
            val bytes = try {
                attempt(candidate)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            results.send(bytes to candidate)
        }
    }

    launchNext()
    var answer: ByteArray? = null
    while (answer == null && inFlight > 0) {
        val more = next < candidates.size
        // 用 select 的 onTimeout 而不是 withTimeoutOrNull：超时和取结果原子二选一，
        // 不会出现「结果刚好到了却被超时取消丢掉」导致永远等不到的情况
        val result: Pair<ByteArray?, String>? = if (more) {
            select {
                results.onReceive { it }
                onTimeout(staggerMs) { null }
            }
        } else {
            results.receive()
        }
        if (result == null) {
            // 当前候选还在路上：追加下一个并行竞速
            launchNext()
            continue
        }
        inFlight--
        if (result.first != null) {
            answer = result.first
        } else if (more) {
            // 失败就立刻换下一个
            launchNext()
        }
    }
    jobs.forEach { it.cancel() }
    answer
}

/**
 * 一张图的候选地址，按尝试顺序：
 * 改写后的域名（裸 IP / 旧域名，见 [ImageHostGroups.rewriteHost]）→ 原地址 → 同组备用域名。
 *
 * 抽出来是为了能在单测里验证「服务端给了裸 IP 地址时会换到图源池的域名」。
 */
internal fun imageCandidates(url: String, alternates: Int = 2): List<String> {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return listOf(url)
    val rewritten = ImageHostGroups.rewriteHost(url)
    val base = rewritten ?: url
    val host = base.substringAfter("://").substringBefore('/')
    return buildList {
        add(base)
        if (rewritten != null) add(url)
        ImageHostGroups.alternatesFor(host).take(alternates).forEach { alternate ->
            val swapped = withImageHost(base, alternate)
            if (swapped != base && swapped !in this) add(swapped)
        }
    }.distinct()
}

/** 单次尝试；取消照常向上抛，其它异常都视为失败返回 null。 */
private suspend fun tryOnce(url: String): ByteArray? = runCatching {
    downloadDecodedBytes(url)
}.getOrElse { e ->
    if (e is kotlinx.coroutines.CancellationException) throw e
    null
}

/** 单次下载 + 解密/还原（JM 正文图走 JmImageLoader，其它走通用图片管道）。 */
private suspend fun downloadDecodedBytes(url: String): ByteArray = when {
    com.zycomic.app.image.JmImageLoader.isJmImageUrl(url) -> {
        // 用 Skia 原生解码/还原，比默认的 ImageIO（纯 Java webp 解码）快一个数量级
        SkiaJmRestorer.install()
        com.zycomic.app.image.JmImageLoader.load(url)
    }
    else -> downloadImageBytes(url)
}

/**
 * 第三方图片（宇总排行的 B 站/腾讯/快看封面）。
 *
 * 这些 CDN 会拒绝漫蛙的 `X-Requested-With`/`Referer`，必须走不带源站头的
 * [ImagePipeline.downloadExternal]，否则封面全部 403。
 */
@Composable
fun rememberExternalImage(url: String?): ImageBitmap? {
    var image by remember(url) { mutableStateOf(url?.let { RemoteImageCache.get(it) }) }

    LaunchedEffect(url) {
        if (url == null || image != null) return@LaunchedEffect
        val loaded = loadExternalImage(url)
        if (loaded != null) image = loaded
    }

    return image
}

suspend fun loadExternalImage(url: String): ImageBitmap? {
    RemoteImageCache.get(url)?.let { return it }
    if (RemoteImageCache.isFailed(url)) return null

    val mutex = loadLocks.getOrPut(url) { Mutex() }
    return mutex.withLock {
        RemoteImageCache.get(url) ?: withContext(Dispatchers.IO) {
            runCatching {
                val cachedBytes = ImageDiskCache.read(url)
                val bytes = cachedBytes ?: ImagePipeline.downloadExternal(url)
                if (cachedBytes == null) ImageDiskCache.write(url, bytes)
                downscale(SkiaImage.makeFromEncoded(bytes), MAX_IMAGE_WIDTH).toComposeImageBitmap()
            }.getOrElse { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }?.also { RemoteImageCache.put(url, it) }
                ?: run { RemoteImageCache.markFailed(url); null }
        }
    }
}

/**
 * 同一图源的多域名分组（由 `AppState` 在加载配置/测速后写入）。
 *
 * 封面、阅读页图片都不带「备用域名」，某个 CDN 域名被墙/超时时整页空白；
 * 这里按分组自动换同组其它域名重试一次。
 *
 * 另外服务端偶尔把图片地址写成裸 IP（`https://52.128.242.34:8088/static/upload3/...`），
 * 这种地址既不在图源池里、换不到备用域名，又常常只有站点自己的网络能连
 * （实测书架里几本漫蛙书的封面就是这么挂掉的）。所以按路径特征认出所属源后，
 * 直接改写成该源图源池里的域名（[rewriteHost]）。
 */
object ImageHostGroups {

    /** 分组顺序：与 [update] 传入的分组一一对应（漫蛙 / JM / 哔咔）。 */
    private val TAGS = listOf("manwa", "jm", "picacg")

    /** 同组互换用的分组：只有一个候选的组换了也没意义，直接丢掉。 */
    @Volatile
    private var groups: List<List<String>> = emptyList()

    /** 每个源完整的图源池（含只有一个候选的组）；组内第一个是测速选中的优先域名。 */
    @Volatile
    private var pools: Map<String, List<String>> = emptyMap()

    fun update(newGroups: List<List<String>>) {
        val cleaned = newGroups.map { group -> group.map(::cleanHost).filter { it.isNotBlank() }.distinct() }
        groups = cleaned.filter { it.size > 1 }
        pools = TAGS.mapIndexed { index, tag -> tag to cleaned.getOrNull(index).orEmpty() }.toMap()
    }

    fun alternatesFor(host: String): List<String> {
        val clean = cleanHost(host)
        return groups.firstOrNull { clean in it }?.filter { it != clean }.orEmpty()
    }

    /** 某个主机属于哪个源的图源池（"manwa" / "jm" / "picacg"），池外地址返回 null。 */
    fun tagForHost(host: String): String? {
        val clean = cleanHost(host)
        return pools.entries.firstOrNull { clean in it.value }?.key
    }

    /**
     * 把「裸 IP / 已不在图源池里的旧域名」改写成本源图源池里的域名。
     *
     * 只按路径特征动手（漫蛙 `/static/upload*`、JM `/media/albums|photos/`），
     * 插件封面、小说封面、哔咔 `tobeimg` 这些对不上特征，不会被误改。返回 null 表示不改。
     */
    fun rewriteHost(url: String): String? {
        val tag = tagOfPath(url) ?: return null
        val pool = pools[tag].orEmpty()
        if (pool.isEmpty()) return null
        val rest = url.substringAfter("://", "")
        val host = rest.substringBefore('/')
        if (host.isBlank()) return null
        // 池内域名交给 alternatesFor（同组互换），这里只处理池外的地址
        if (pools.values.any { host in it }) return null
        return "https://${pool.first()}${rest.substring(host.length)}"
    }

    /** 按路径特征判断一张图属于哪个源。 */
    private fun tagOfPath(url: String): String? {
        val path = url.substringAfter("://", "").substringAfter('/', "")
        return when {
            // JM：封面 /media/albums/…、正文 /media/photos/…
            path.startsWith("media/albums/", ignoreCase = true) ||
                path.startsWith("media/photos/", ignoreCase = true) -> "jm"
            // 漫蛙：/static/upload2/…、/static/upload3/…（哔咔是 /static/tobeimg/…，不匹配）
            path.startsWith("static/upload", ignoreCase = true) -> "manwa"
            else -> null
        }
    }

    private fun cleanHost(raw: String): String =
        raw.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
}

/**
 * 图片域名健康度：失败冷却 + 竞速胜者优先。
 *
 * 漫蛙 / JM 的图源域名经常「有的通、有的超时」。以前一张图按候选顺序串行试，
 * 每次都先撞那个不通的域名、等满 4 秒超时再换下一个，整章几十页就是几十次白等。
 * 这里记住两件事：
 * - 哪个域名连续失败（达到阈值进冷却，冷却期内排到候选末尾）；
 * - 哪个域名最近竞速赢了（下次排到第一个）。
 */
object ImageHostHealth {

    /** 连续失败多少次进入冷却。 */
    internal var failureThreshold = 2

    /** 冷却时长（毫秒）：冷却期内该域名排到候选末尾，但仍保留（其它都不通时还会试它）。 */
    internal var cooldownMs = 60_000L

    private val failures = ConcurrentHashMap<String, Int>()
    private val coolingUntil = ConcurrentHashMap<String, Long>()
    private val preferred = ConcurrentHashMap<String, String>()

    fun reportSuccess(host: String) {
        val clean = normalize(host)
        if (clean.isBlank()) return
        failures.remove(clean)
        coolingUntil.remove(clean)
        ImageHostGroups.tagForHost(clean)?.let { tag -> preferred[tag] = clean }
    }

    fun reportFailure(host: String) {
        val clean = normalize(host)
        if (clean.isBlank()) return
        val count = (failures[clean] ?: 0) + 1
        if (count >= failureThreshold) {
            failures[clean] = 0
            coolingUntil[clean] = System.currentTimeMillis() + cooldownMs
        } else {
            failures[clean] = count
        }
    }

    fun isCooling(host: String, now: Long = System.currentTimeMillis()): Boolean {
        val clean = normalize(host)
        val until = coolingUntil[clean] ?: return false
        if (now < until) return true
        coolingUntil.remove(clean)
        return false
    }

    private fun normalize(host: String): String =
        host.trim().removePrefix("https://").removePrefix("http://").substringBefore('/')

    /**
     * 候选排序：胜出的域名排第一，冷却中的域名排最后，其余保持原顺序。
     *
     * 纯函数（除冷却判定外无副作用），方便单测验证。
     */
    fun order(candidates: List<String>, now: Long = System.currentTimeMillis()): List<String> {
        if (candidates.size <= 1) return candidates
        val fresh = mutableListOf<String>()
        val cooling = mutableListOf<String>()
        candidates.forEach { url ->
            if (isCooling(hostOf(url), now)) cooling += url else fresh += url
        }
        val winners = preferred.values.toSet()
        val best = fresh.firstOrNull { hostOf(it) in winners }
        return buildList {
            if (best != null) add(best)
            fresh.forEach { if (it != best) add(it) }
            addAll(cooling)
        }
    }

    /** 清空全部记录（测试用）。 */
    fun reset() {
        failures.clear()
        coolingUntil.clear()
        preferred.clear()
    }
}

/**
 * 下载并解密一张普通图片。
 *
 * 1. 先用漫蛙那套请求头（多数图源认这个）；
 * 2. 失败换干净请求头重试——哔咔/B 站这类 CDN 会因为多出来的
 *    `X-Requested-With`/`Referer` 直接 403，表现就是阅读页一直转圈；
 *
 * 换域名重试在 [fetchImageBytes] 里统一按 [imageCandidates] 的顺序做，这里不重复。
 */
private suspend fun downloadImageBytes(url: String): ByteArray {
    val primary = runCatching { ImagePipeline.decode(ImagePipeline.download(url)) }
    primary.getOrNull()?.let { return it }
    val secondary = runCatching { ImagePipeline.decode(ImagePipeline.downloadExternal(url)) }
    secondary.getOrNull()?.let { return it }
    throw primary.exceptionOrNull() ?: secondary.exceptionOrNull() ?: IllegalStateException("图片下载失败")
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

/** 预取：把后面几页提前解码进内存缓存，滚动到位时直接命中。 */
fun prefetch(urls: List<String>, scope: CoroutineScope) {
    urls.forEach { url ->
        if (RemoteImageCache.get(url) != null) return@forEach
        scope.launch {
            // 预取失败不能记成「永久失败」：带宽被整章预取占满时很容易超时，
            // 记了之后页面上会直接显示「加载失败」，用户只能手动重试。
            if (loadRemoteImage(url) == null) RemoteImageCache.clearFailed(url)
        }
    }
}

/**
 * 整章预取的排队顺序：从当前页往后，再回头补已经翻过的页。
 *
 * 单独抽出来是为了能离线测试（真正的下载没法在单测里跑）。
 */
internal fun prefetchOrder(pages: List<String>, start: Int): List<String> {
    if (pages.isEmpty()) return emptyList()
    val from = start.coerceIn(0, pages.lastIndex)
    return (from until pages.size).map { pages[it] } + (0 until from).map { pages[it] }
}

/** 预取排期：去掉空白与本地已下载的（`file://`），去重且保持顺序。 */
internal fun prefetchPlan(urls: List<String>): List<String> =
    urls.map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("file:") }
        .distinct()

/**
 * 下一话预热：[ReaderPrefetcher] 的轻量补充。
 *
 * 独立队列，不影响当前话的预取进度；往往用户读到本章末尾才触发，
 * 所以只取前 [DEFAULT_LIMIT] 页——足够撑过换话后的前几十秒。
 */
object NextChapterPrefetcher {

    const val DEFAULT_LIMIT = 10
    private const val CONCURRENCY = 2

    var total by mutableStateOf(0)
        private set
    var done by mutableStateOf(0)
        private set
    var running by mutableStateOf(false)
        private set

    private var job: kotlinx.coroutines.Job? = null

    fun cancel() {
        job?.cancel()
        job = null
        running = false
    }

    fun start(
        urls: List<String>,
        scope: CoroutineScope,
        limit: Int = DEFAULT_LIMIT,
        concurrency: Int = CONCURRENCY,
    ): kotlinx.coroutines.Job? {
        cancel()
        val targets = prefetchPlan(urls).take(limit.coerceAtLeast(1))
        if (targets.isEmpty()) {
            total = 0
            done = 0
            return null
        }
        total = targets.size
        done = 0
        running = true
        val counter = java.util.concurrent.atomic.AtomicInteger()
        val task = scope.launch {
            try {
                val pending = withContext(Dispatchers.IO) { targets.filterNot { ImageDiskCache.has(it) } }
                done = targets.size - pending.size
                if (pending.isEmpty()) return@launch
                val channel = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                pending.forEach { channel.trySend(it) }
                channel.close()
                kotlinx.coroutines.coroutineScope {
                    repeat(concurrency.coerceIn(1, 8).coerceAtMost(pending.size)) {
                        launch(Dispatchers.IO) {
                            for (url in channel) {
                                fetchImageBytes(url)
                                done = targets.size - pending.size + counter.incrementAndGet()
                            }
                        }
                    }
                }
            } finally {
                running = false
            }
        }
        job = task
        return task
    }
}

/**
 * 阅读时的整章预取。
 *
 * 只把「解密后的字节」写进磁盘缓存，**不解码成位图**：解码后的图一章可能几百 MB，
 * 全放内存会把 [RemoteImageCache] 的 LRU 挤爆，反而让当前页被淘汰；
 * 字节落盘后翻到那一页只需本地解码，几乎瞬开，也不会再走网络。
 *
 * 队列用 [concurrency] 个工人顺序消费，避免一次性开几十个请求把图源打限流。
 */
object ReaderPrefetcher {

    /** 预取并发数：太大容易被图源限流，太小又追不上阅读速度。 */
    const val CONCURRENCY = 3

    /** 进度（阅读器顶栏显示）；[running] 为 false 表示当前章节已取完或被取消。 */
    var total by mutableStateOf(0)
        private set
    var done by mutableStateOf(0)
        private set
    var running by mutableStateOf(false)
        private set

    /** 已成功落盘的页数（失败的不计入，但不会卡住队列）。 */
    var failed by mutableStateOf(0)
        private set

    private var job: kotlinx.coroutines.Job? = null

    fun cancel() {
        job?.cancel()
        job = null
        running = false
    }

    /**
     * 开始预取一批图片。
     *
     * @param urls 按「先取的排前面」给出；已缓存的会直接跳过
     * @return 后台任务；调用方通常不用等它
     */
    fun start(urls: List<String>, scope: CoroutineScope, concurrency: Int = CONCURRENCY): kotlinx.coroutines.Job? {
        cancel()
        val targets = prefetchPlan(urls)
        if (targets.isEmpty()) {
            total = 0
            done = 0
            return null
        }
        total = targets.size
        done = 0
        failed = 0
        running = true
        val counter = java.util.concurrent.atomic.AtomicInteger()
        val failedCounter = java.util.concurrent.atomic.AtomicInteger()
        val task = scope.launch {
            try {
                val pending = withContext(Dispatchers.IO) { targets.filterNot { ImageDiskCache.has(it) } }
                done = targets.size - pending.size
                if (pending.isEmpty()) return@launch
                val channel = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                pending.forEach { channel.trySend(it) }
                channel.close()
                kotlinx.coroutines.coroutineScope {
                    repeat(concurrency.coerceIn(1, 8).coerceAtMost(pending.size)) {
                        launch(Dispatchers.IO) {
                            for (url in channel) {
                                val ok = fetchImageBytes(url) != null
                                if (!ok) failedCounter.incrementAndGet()
                                done = targets.size - pending.size + counter.incrementAndGet()
                                failed = failedCounter.get()
                            }
                        }
                    }
                }
                // 整章下来可能把磁盘缓存撑到上限以上，收尾时按 LRU 裁一次
                withContext(Dispatchers.IO) { ImageDiskCache.trim() }
            } finally {
                running = false
            }
        }
        job = task
        return task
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

    /** 只判断「是否已有新鲜缓存」，不读整个文件（预取排期时用）。 */
    fun has(url: String): Boolean = runCatching {        val file = fileFor(url)
        if (!java.nio.file.Files.exists(file)) return false
        val age = System.currentTimeMillis() - java.nio.file.Files.getLastModifiedTime(file).toMillis()
        age <= TTL_MS
    }.getOrDefault(false)

    fun write(url: String, bytes: ByteArray) = runCatching {
        if (bytes.isEmpty()) return@runCatching
        java.nio.file.Files.write(fileFor(url), bytes)
    }

    /** 删掉某张图的磁盘缓存（测试清理、单张失效时用）。 */
    fun remove(url: String) = runCatching {
        java.nio.file.Files.deleteIfExists(fileFor(url))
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
        var tries = 0
        while (true) {
            RemoteImageCache.clearFailed(url)
            val loaded = loadRemoteImageWithFallback(url, fallbacks)
            if (loaded != null) {
                image = loaded
                return@LaunchedEffect
            }
            // 封面失败也自动再试一次（CDN 偶发超时），不必等用户刷新
            if (tries >= 1) break
            kotlinx.coroutines.delay(1_500)
            tries++
        }
    }

    return image
}

/**
 * 先试主 URL，再试备用图源；成功结果按主 URL 缓存，切回时不必再试。
 *
 * 备用域名只试前 2 个：全部不通时逐个等超时会把「失败」拖到一两分钟。
 */
suspend fun loadRemoteImageWithFallback(url: String, fallbacks: List<String>): ImageBitmap? {
    loadRemoteImage(url)?.let { return it }
    for (fallback in fallbacks.asSequence().filter { it != url }.take(2)) {
        val loaded = loadRemoteImage(fallback)
        if (loaded != null) {
            RemoteImageCache.put(url, loaded)
            return loaded
        }
    }
    return null
}

private val loadLocks = ConcurrentHashMap<String, Mutex>()

/** 字节级互斥：与 [loadLocks] 分开，避免 `loadRemoteImage` 持锁后再取同一把锁。 */
private val byteLocks = ConcurrentHashMap<String, Mutex>()
