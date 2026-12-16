package com.zycomic.app.desktop

import com.zycomic.app.image.ImageHostPicker
import com.zycomic.app.net.JmApi
import com.zycomic.app.net.JmClients
import com.zycomic.app.net.PicacgApi
import com.zycomic.app.net.PicacgClients
import com.zycomic.app.net.RouteSelector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * 一个平台的测速状态（启动页进度条 / 平台卡片共用）。
 *
 * @param total 本次要测的线路总数
 * @param ok 可用线路数
 * @param failed 失败线路数
 * @param ready 是否已测完（测完才显示百分比之外的总结论）
 * @param cached true 表示这条结果来自 24 小时内的缓存（本次没重测）
 * @param pickedMs 选中线路的耗时（毫秒），0 表示未知
 * @param error 整条链路都没跑起来时的原因（例如配置里没有该平台的线路）
 */
data class PlatformProbe(
    val name: String,
    val total: Int = 0,
    val ok: Int = 0,
    val failed: Int = 0,
    val done: Boolean = false,
    val cached: Boolean = false,
    val enabled: Boolean = true,
    val picked: String = "",
    val pickedMs: Long = 0,
    val image: String = "",
    val note: String = "",
    val error: String = "",
) {
    /** 已测线路数（进度用）。 */
    val tested: Int get() = (ok + failed).coerceAtMost(total.coerceAtLeast(0))

    /** 进度百分比 0..100。 */
    val percent: Int
        get() = when {
            !enabled -> 0
            total <= 0 -> if (done) 100 else 0
            else -> ((ok + failed) * 100 / total).coerceIn(0, 100)
        }

    /** 是否真的测到过可用线路。 */
    val available: Boolean get() = picked.isNotBlank()

    /** 手机端那种一句话状态：`线路 8/54（可用 6，失败 2）`。 */
    val summary: String
        get() = when {
            !enabled -> "已禁用"
            error.isNotBlank() -> error
            cached -> "沿用快测缓存"
            total <= 0 -> if (done) "配置里没有线路" else "读取线路…"
            else -> "线路 ${tested.coerceAtMost(total)}/$total（可用 $ok，失败 $failed）"
        }

    /** 详情行：选中线路 · 图源 · 备注（缓存/沿用上次等）。 */
    val detail: String
        get() {
            if (!enabled) return ""
            val host = picked.removePrefix("https://").removePrefix("http://").trimEnd('/')
            val parts = buildList {
                if (host.isNotBlank()) add(host)
                if (image.isNotBlank()) add("图源 $image")
                // 缓存命中的说明已经在 summary 里，detail 不重复
                if (note.isNotBlank() && !cached) add(note)
            }
            return parts.joinToString(" · ")
        }

    /** 进度条颜色档位：有可用线路 / 全部失败 / 还没测完。 */
    val level: ProbeLevel
        get() = when {
            !enabled -> ProbeLevel.PENDING
            !done && !available -> ProbeLevel.PENDING
            available -> ProbeLevel.GOOD
            else -> ProbeLevel.BAD
        }

    companion object {
        /** 未开始的占位。 */
        fun pending(name: String) = PlatformProbe(name = name)

        /** 平台被用户关闭，不参与启动测速。 */
        fun disabled(name: String) = PlatformProbe(
            name = name,
            done = true,
            enabled = false,
            note = "已禁用",
        )

        /** 24 小时内命中测速缓存，直接用上次选中的线路。 */
        fun cached(
            name: String,
            picked: String,
            image: String = "",
            pickedMs: Long = 0,
        ) = PlatformProbe(
            name = name,
            done = true,
            cached = true,
            picked = picked,
            pickedMs = pickedMs,
            image = image,
            note = "沿用快测缓存",
        )
    }
}

/** 启动页展示的三个网络平台（本地/插件不参与启动测速）。 */
data class StartupPlatform(val source: ContentSource, val label: String)

val STARTUP_PLATFORMS = listOf(
    StartupPlatform(ContentSource.MANWA, "漫蛙"),
    StartupPlatform(ContentSource.JM, "JM"),
    StartupPlatform(ContentSource.PICACG, "哔咔"),
)

/** 启动页/日志用：平台中文名。 */
fun platformLabel(source: ContentSource): String =
    STARTUP_PLATFORMS.firstOrNull { it.source == source }?.label ?: source.name

/** 单个图源域名的测速结果（`millis = null` 表示失败/超时）。 */
data class ImageHostProbe(
    val platform: String,
    val host: String,
    val millis: Long?,
) {
    /** 设置页一行文字：`storage-b.picacomic.com 1946ms` 或 `… 超时`。 */
    val label: String
        get() = host.removePrefix("https://").removePrefix("http://").trimEnd('/') +
            (millis?.let { " $it ms" } ?: " 超时")
}

/** 测速档位（界面据此选颜色）。 */
enum class ProbeLevel { PENDING, GOOD, BAD }

/**
 * 测速结果缓存（对应手机端的「首次完整测速，之后快测」）。
 *
 * 规则很简单也够用：缓存不超过 [TTL_MS] 就跳过该平台的探测，直接用上次选中的线路；
 * 过期则重新测一次。用户点「重新完整测速」时忽略缓存。
 */
object ProbeCachePolicy {

    /** 缓存有效期：24 小时。 */
    const val TTL_MS = 24 * 60 * 60 * 1000L

    /** 缓存的线路是否还能直接用。 */
    fun isFresh(probedAt: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (probedAt <= 0L) return false
        // 时钟被往回拨时也当作过期，避免永远命中一个未来的时间戳
        if (probedAt > now) return false
        return now - probedAt < TTL_MS
    }

    /** 缓存剩余有效期的文字（设置页展示）。 */
    fun describe(probedAt: Long, now: Long = System.currentTimeMillis()): String {
        if (probedAt <= 0L) return "尚未测速"
        if (!isFresh(probedAt, now)) return "已过期（超过 24 小时），下次启动会重新测速"
        val leftMinutes = (TTL_MS - (now - probedAt)) / 60_000L
        val hours = leftMinutes / 60
        val minutes = leftMinutes % 60
        return "24 小时内有效，还剩 ${hours}小时${minutes}分"
    }
}

/**
 * 三个平台的真实探测实现，抽成接口是为了让流程（并发、计数、缓存、状态回写）可以离线测试。
 */
interface PlatformProber {
    /** 漫蛙：并发探测线路池，返回每条线路的结果。 */
    suspend fun probeManwa(lines: List<String>, timeoutMs: Long): List<RouteSelector.ProbeResult>

    /** 禁漫：并发探测线路池。 */
    suspend fun probeJm(lines: List<String>, imageHost: String, timeoutMs: Long): List<RouteSelector.ProbeResult>

    /** 哔咔：并发探测内置线路池。 */
    suspend fun probePicacg(lines: List<String>, timeoutMs: Long): List<RouteSelector.ProbeResult>

    /** 图源域名测速，返回 (最快域名, 毫秒)；全失败返回 null。 */
    suspend fun pickImageHost(hosts: List<String>, timeoutMs: Long): Pair<String, Long>?

    /**
     * 图源逐个测速（含失败项），供设置页展示明细。
     *
     * 默认实现只保留最快的那一条，真实实现会返回全部候选。
     */
    suspend fun probeImageHosts(hosts: List<String>, timeoutMs: Long): List<Pair<String, Long?>> =
        listOfNotNull(pickImageHost(hosts, timeoutMs))
}

/** 真实实现：用现有的 API 客户端各发一个最轻的请求。 */
object RealPlatformProber : PlatformProber {

    override suspend fun probeManwa(lines: List<String>, timeoutMs: Long): List<RouteSelector.ProbeResult> =
        RouteSelector.probeTimed(manwaProbeTargets(lines), timeoutMs)

    override suspend fun probeJm(
        lines: List<String>,
        imageHost: String,
        timeoutMs: Long,
    ): List<RouteSelector.ProbeResult> = coroutineScope {
        val targets = lines.distinct()
        targets.map { candidate ->
            async(Dispatchers.IO) {
                val started = System.currentTimeMillis()
                // /setting 是客户端配置接口（约 2KB），仍走完整签名 + AES 解密，和手机端测速路径一致
                val ok = runCatching {
                    JmApi({ candidate }, { imageHost }, JmClients.api(timeoutMs)).setting()
                }.isSuccess
                RouteSelector.ProbeResult(
                    // 禁漫在手机上按裸域名展示，这里保留原样便于和配置对照
                    line = candidate,
                    ok = ok,
                    millis = System.currentTimeMillis() - started,
                )
            }
        }.awaitAll()
    }

    override suspend fun probePicacg(lines: List<String>, timeoutMs: Long): List<RouteSelector.ProbeResult> =
        coroutineScope {
            lines.distinct().map { candidate ->
                async(Dispatchers.IO) {
                    val started = System.currentTimeMillis()
                    // /init 必须带签名头（裸请求 400）；未登录返回 401 也算可达
                    val ok = runCatching {
                        PicacgApi(
                            baseUrl = { candidate },
                            token = { "" },
                            client = PicacgClients.api(callTimeoutMs = timeoutMs),
                        ).probe()
                    }.getOrDefault(false)
                    RouteSelector.ProbeResult(candidate, ok, System.currentTimeMillis() - started)
                }
            }.awaitAll()
        }

    override suspend fun pickImageHost(hosts: List<String>, timeoutMs: Long): Pair<String, Long>? =
        runCatching { ImageHostPicker.pickFastest(hosts, timeoutMs) }.getOrNull()

    override suspend fun probeImageHosts(hosts: List<String>, timeoutMs: Long): List<Pair<String, Long?>> =
        runCatching { ImageHostPicker.probeAll(hosts, timeoutMs) }.getOrDefault(emptyList())
}

/**
 * 漫蛙线路池里真正值得拿去测速的部分。
 *
 * 线路池现在只包含配置里的 `lines`（图源域名已经不再混进来），通常十几条，
 * 全测没问题；这里保留一个上限，避免配置异常膨胀（几百条）时启动卡住。
 */
internal fun manwaProbeTargets(pool: List<String>, limit: Int = 40): List<String> {
    val distinct = pool.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    if (distinct.size <= limit) return distinct
    val budget = (limit * 8 / 10).coerceAtLeast(10).coerceAtMost(distinct.size)
    return distinct.take(budget)
}

/**
 * 把一批探测结果折算成一个 [PlatformProbe]。
 *
 * @param previous 上一次选中的线路；本次全失败时沿用，界面会标成"探测失败，沿用上次"
 * @param image 本次测出的最快图源域名（空表示没测）
 * @param imageFallback 上次的图源域名（本次没测时显示它，但不算"可用了新的"）
 */
internal fun summarize(
    name: String,
    results: List<RouteSelector.ProbeResult>,
    previous: String = "",
    image: String = "",
    imageFallback: String = "",
    done: Boolean = true,
): PlatformProbe {
    val okList = results.filter { it.ok }
    val best = okList.minByOrNull { it.millis }
    return PlatformProbe(
        name = name,
        total = results.size,
        ok = okList.size,
        failed = results.size - okList.size,
        done = done,
        picked = best?.line ?: previous,
        pickedMs = best?.millis ?: 0,
        image = image.ifBlank { imageFallback },
    )
}

/** 全失败时给界面的备注：沿用上次 / 全部不可用。 */
internal fun probeNote(results: List<RouteSelector.ProbeResult>, previous: String): String = when {
    results.isEmpty() -> ""
    results.none { it.ok } && previous.isNotBlank() -> "本次全部失败，沿用上次"
    results.none { it.ok } -> "全部线路不可用"
    else -> ""
}
