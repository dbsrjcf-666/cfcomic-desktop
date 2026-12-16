package com.zycomic.app.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zycomic.app.net.JmApi
import com.zycomic.app.net.PicacgApi
import com.zycomic.app.net.ResilientManwa
import com.zycomic.app.net.RouteConfigLoader
import com.zycomic.app.storage.LibraryStore

/** PicACG 图片/封面默认域名（手机端实测可用的三个之一）。 */
internal const val PICACG_IMAGE_HOST = "storage-b.picacomic.com"

/** 哔咔图源候选（按手机端实测耗时排序，测速从这里挑）。 */
internal val PICACG_IMAGE_CANDIDATES = listOf(
    "storage-b.safedataplj.com",
    "storage-b.picacomic.com",
    "storage-b.go2778.com",
)

/**
 * 内容源的连接 / 线路 / 测速会话。
 *
 * 这里只放「跟站点打交道的运行态」：已建立的客户端、当前线路、平台开关、
 * 线路池与图源池、测速结果与耗时历史。业务流程（bootstrap、切源、重测）仍由
 * [AppState] 编排，但所有读写都经过这里，源相关判断不再散落在 AppState 各分支里。
 */
class SourceSession {
    private var store: LibraryStore? = null
    private var clock: () -> Long = System::currentTimeMillis
    private var notify: (String) -> Unit = {}

    // ---------- 当前源与连接 ----------
    var selected by mutableStateOf(ContentSource.MANWA)
    var line by mutableStateOf<String?>(null)
    var manwa: ResilientManwa? = null
    var jm: JmApi? = null
    var picacg: PicacgApi? = null
    var booted = false

    // ---------- 平台开关 ----------
    var manwaEnabled by mutableStateOf(true)
    var jmEnabled by mutableStateOf(true)
    var picacgEnabled by mutableStateOf(true)

    // ---------- 线路 / 图源计划 ----------
    var planManwa by mutableStateOf("")
    var planJm by mutableStateOf("")
    var planPicacg by mutableStateOf("")
    var planManwaImage by mutableStateOf("")
    var planJmImage by mutableStateOf("")
    var planPicacgImage by mutableStateOf("")

    /** JM 图源域名（来自配置 sources2，JM 请求需要它）。 */
    var jmImageHost: String = ""

    /** 哔咔线路与图源。 */
    var picacgHost: String? = null
    var picacgImageHost by mutableStateOf(PICACG_IMAGE_HOST)

    // ---------- 线路池 / 图源池 ----------
    /**
     * 线路池只来自配置文件的 `lines` / `lines2`。
     *
     * 以前把配置的图源域名（`sources`）也算进线路池，结果漫蛙线路数虚高到 100+，
     * 启动测速要挨个试一遍、失败数也虚高；图源域名根本不是 API 线路，测了也没用。
     */
    var availableLines by mutableStateOf<List<String>>(emptyList())
    var availableLines2 by mutableStateOf<List<String>>(emptyList())
    var manwaImageCandidates by mutableStateOf<List<String>>(emptyList())
    var jmImageCandidates by mutableStateOf<List<String>>(emptyList())

    /** 哔咔线路：配置有 `lines3` 就用它，否则用内置池（配置里目前没有哔咔字段）。 */
    var picacgLines by mutableStateOf<List<String>>(com.zycomic.app.net.PicacgHosts.API)

    /** 哔咔图源：配置有 `sources3` 就用它，否则用内置候选。 */
    var picacgImageCandidates by mutableStateOf<List<String>>(PICACG_IMAGE_CANDIDATES)

    /** 哔咔线路/图源是否来自配置文件（设置页据此标注来源）。 */
    var picacgFromConfig by mutableStateOf(false)
        private set

    // ---------- 测速状态 ----------
    /** 启动测速界面用的进度列表；空表示还没开始。 */
    var routeSteps by mutableStateOf<List<PlatformProbe>>(emptyList())
    var imageProbes by mutableStateOf<List<ImageHostProbe>>(emptyList())
    var routesReady by mutableStateOf(false)
    var preparingRoutes by mutableStateOf(false)
    var prepareGeneration by mutableStateOf(0)
    var forceFullProbe = false
    var lastProbeWasCached by mutableStateOf(false)
    var lastFullProbeAt by mutableStateOf(0L)
    var probeHistoryCount by mutableStateOf(0)

    /** 线路历史耗时（line -> 最近一次毫秒）。 */
    private val probeHistory = mutableMapOf<String, Long>()

    /** 每条线路最后一次成功探测的时刻，用于判断快测缓存是否还新鲜。 */
    private val probeTime = mutableMapOf<String, Long>()

    fun attach(store: LibraryStore, clock: () -> Long, notify: (String) -> Unit) {
        this.store = store
        this.clock = clock
        this.notify = notify
    }

    // ---------- 平台开关 ----------
    fun enabledNetworkSources(): List<ContentSource> =
        listOf(ContentSource.MANWA, ContentSource.JM, ContentSource.PICACG).filter(::isSourceEnabled)

    fun isSourceEnabled(target: ContentSource): Boolean = when (target) {
        ContentSource.MANWA -> manwaEnabled
        ContentSource.JM -> jmEnabled
        ContentSource.PICACG -> picacgEnabled
        else -> true
    }

    /**
     * 启用/关闭网络平台并落盘。
     *
     * @return false 表示该源不支持开关（本地/插件）。
     */
    fun setEnabled(target: ContentSource, enabled: Boolean): Boolean {
        when (target) {
            ContentSource.MANWA -> {
                manwaEnabled = enabled
                runCatching { store?.putState(KEY_MANWA_ENABLED, if (enabled) "1" else "0") }
            }
            ContentSource.JM -> {
                jmEnabled = enabled
                runCatching { store?.putState(KEY_JM_ENABLED, if (enabled) "1" else "0") }
            }
            ContentSource.PICACG -> {
                picacgEnabled = enabled
                runCatching { store?.putState(KEY_PICACG_ENABLED, if (enabled) "1" else "0") }
            }
            else -> return false
        }
        return true
    }

    fun loadSwitches(store: LibraryStore) {
        this.store = store
        manwaEnabled = runCatching { store.getState(KEY_MANWA_ENABLED) }.getOrNull() != "0"
        jmEnabled = runCatching { store.getState(KEY_JM_ENABLED) }.getOrNull() != "0"
        picacgEnabled = runCatching { store.getState(KEY_PICACG_ENABLED) }.getOrNull() != "0"
    }

    // ---------- 线路 / 图源 ----------
    fun planOf(target: ContentSource): String = when (target) {
        ContentSource.MANWA -> planManwa
        ContentSource.JM -> planJm
        ContentSource.PICACG -> planPicacg
        else -> ""
    }

    fun imagePlanOf(target: ContentSource): String = when (target) {
        ContentSource.MANWA -> planManwaImage
        ContentSource.JM -> planJmImage
        ContentSource.PICACG -> planPicacgImage
        else -> ""
    }

    /** 当前是否停在这个源上（替代散落的 `source == ContentSource.X`）。 */
    fun isActive(target: ContentSource): Boolean = selected == target

    /** 某源当前实际生效的线路：正在用该源时是运行时线路，否则是测速缓存。 */
    fun currentLine(target: ContentSource): String =
        (if (selected == target) line else null) ?: planOf(target)

    /** 记录测速选出的线路（内存 + 落盘）。 */
    fun setPlan(target: ContentSource, value: String) {
        if (value.isBlank()) return
        when (target) {
            ContentSource.MANWA -> {
                planManwa = value
                runCatching { store?.putState(planKeyOf(target), value) }
            }
            ContentSource.JM -> {
                planJm = value
                runCatching { store?.putState(planKeyOf(target), value) }
            }
            ContentSource.PICACG -> {
                planPicacg = value
                runCatching { store?.putState(planKeyOf(target), value) }
            }
            else -> return
        }
    }

    private fun planKeyOf(target: ContentSource): String = when (target) {
        ContentSource.MANWA -> KEY_PLAN_MANWA
        ContentSource.JM -> KEY_PLAN_JM
        ContentSource.PICACG -> KEY_PLAN_PICACG
        else -> ""
    }

    private fun imagePlanKeyOf(target: ContentSource): String = when (target) {
        ContentSource.MANWA -> KEY_PLAN_MANWA_IMAGE
        ContentSource.JM -> KEY_PLAN_JM_IMAGE
        ContentSource.PICACG -> KEY_PLAN_PICACG_IMAGE
        else -> ""
    }

    /** 记录某个源选中的图源域名，并立刻生效。 */
    fun setImagePlan(target: ContentSource, value: String) {
        if (value.isBlank()) return
        when (target) {
            ContentSource.MANWA -> {
                planManwaImage = value
                runCatching { store?.putState(imagePlanKeyOf(target), value) }
            }
            ContentSource.JM -> {
                planJmImage = value
                jmImageHost = value
                runCatching { store?.putState(imagePlanKeyOf(target), value) }
            }
            ContentSource.PICACG -> {
                planPicacgImage = value
                picacgImageHost = value
                runCatching { store?.putState(imagePlanKeyOf(target), value) }
            }
            else -> return
        }
        // 选中的图源要排到池子最前面，图片层才知道优先换到哪条域名
        refreshImageHostGroups()
    }

    /** 把配置里的线路池/图源池写进状态（bootstrap、启动测速、刷新配置共用）。 */
    fun applyPools(config: com.zycomic.app.net.RemoteRouteConfig) {
        // 线路只取配置里的 lines / lines2；图源域名是图片 CDN，不能当 API 线路
        availableLines = config.normalizedLines
        availableLines2 = config.normalizedLines2
        manwaImageCandidates = config.sources.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        jmImageCandidates = config.sources2.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val picacgConfigLines = config.normalizedLines3
        picacgLines = picacgConfigLines.ifEmpty { com.zycomic.app.net.PicacgHosts.API }
        val picacgConfigImages = config.normalizedSources3
        picacgImageCandidates = picacgConfigImages.ifEmpty { PICACG_IMAGE_CANDIDATES }
        picacgFromConfig = picacgConfigLines.isNotEmpty() || picacgConfigImages.isNotEmpty()
        dropStaleSelections()
        pruneProbeHistory()
        refreshImageHostGroups()
    }

    /**
     * 只保留当前配置池里的线路耗时。
     *
     * 以前图源域名被当成线路混进池子，测速历史里因此留下一百多条无效记录；
     * 配置换版后旧线路也会永远躺在历史里，诊断日志看起来像"还有那么多线路"。
     */
    fun pruneProbeHistory() {
        // 配置没读到时漫蛙/JM 池都是空的，此时清理会把历史全抹掉
        if (availableLines.isEmpty() && availableLines2.isEmpty() && !picacgFromConfig) return
        val keep = (availableLines + availableLines2 + picacgLines).map { it.trim() }.toSet()
        if (keep.isEmpty()) return
        val stale = probeHistory.keys.filterNot { it in keep }
        if (stale.isEmpty()) return
        stale.forEach {
            probeHistory.remove(it)
            probeTime.remove(it)
        }
        probeHistoryCount = probeHistory.size
        persistProbeHistory()
    }

    /**
     * 配置换了一版之后，之前测速选中的线路/图源可能已经不在池子里。
     *
     * 留着它会让「当前线路」指向一条配置里已经不存在的域名，所以直接从状态里清掉，
     * 交给下一轮测速重新选。
     */
    private fun dropStaleSelections() {
        fun clearPlan(target: ContentSource) {
            when (target) {
                ContentSource.MANWA -> planManwa = ""
                ContentSource.JM -> planJm = ""
                ContentSource.PICACG -> planPicacg = ""
                else -> return
            }
            runCatching { store?.putState(planKeyOf(target), "") }
        }
        fun clearImagePlan(target: ContentSource) {
            when (target) {
                ContentSource.MANWA -> planManwaImage = ""
                ContentSource.JM -> {
                    planJmImage = ""
                    jmImageHost = ""
                }
                ContentSource.PICACG -> planPicacgImage = ""
                else -> return
            }
            runCatching { store?.putState(imagePlanKeyOf(target), "") }
        }

        if (planManwa.isNotBlank() && planManwa !in availableLines) clearPlan(ContentSource.MANWA)
        if (planJm.isNotBlank() && planJm !in availableLines2) clearPlan(ContentSource.JM)
        if (planPicacg.isNotBlank() && planPicacg !in picacgLines) clearPlan(ContentSource.PICACG)

        if (planManwaImage.isNotBlank() && planManwaImage !in manwaImageCandidates) clearImagePlan(ContentSource.MANWA)
        if (planJmImage.isNotBlank() && planJmImage !in jmImageCandidates) clearImagePlan(ContentSource.JM)
        if (planPicacgImage.isNotBlank() && planPicacgImage !in picacgImageCandidates) {
            clearImagePlan(ContentSource.PICACG)
        }
    }

    /**
     * 告诉图片层「哪些域名可以互相顶替」。
     *
     * 封面与阅读页图片本身不带备用域名，同组域名互换是唯一的兜底手段。
     * 测速选中的图源排在最前面：换域名、改写裸 IP 地址时都优先用它。
     */
    fun refreshImageHostGroups() {
        com.zycomic.app.desktop.ui.ImageHostGroups.update(
            listOf(
                preferredFirst(planManwaImage, manwaImageCandidates),
                preferredFirst(jmImageHost.ifBlank { planJmImage }, jmImageCandidates),
                preferredFirst(planPicacgImage.ifBlank { picacgImageHost }, picacgImageCandidates),
            ),
        )
    }

    /** 把测速选中的图源挪到池子最前面（不在池里就不动，免得多出个失效域名）。 */
    private fun preferredFirst(preferred: String, pool: List<String>): List<String> {
        fun clean(raw: String) = raw.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        val host = clean(preferred)
        val list = pool.map(::clean).filter { it.isNotBlank() }.distinct()
        return if (host.isNotBlank() && host in list) listOf(host) + list.filter { it != host } else list
    }

    // ---------- 连接 ----------
    /** 网络源是否已经有可用连接（本地/插件由 AppState 判断）。 */
    fun hasLiveClient(target: ContentSource): Boolean = when (target) {
        ContentSource.MANWA -> manwa != null
        ContentSource.JM -> jm != null
        ContentSource.PICACG -> picacg != null
        else -> false
    }

    /** 切源/关闭平台时清掉连接运行态（不影响书架、设置）。 */
    fun clearRuntime() {
        manwa = null
        jm = null
        picacg = null
        line = null
        booted = false
    }

    // ---------- 测速历史 ----------
    fun probeHistoryOf(line: String): Long? = probeHistory[line.trim()]

    /** 诊断日志用：线路耗时快照。 */
    fun probeHistorySnapshot(): Map<String, Long> = probeHistory.toMap()

    /** 按历史耗时排序：历史快的排前面，没测过的排最后。 */
    fun orderedByHistory(pool: List<String>): List<String> =
        pool.sortedBy { probeHistory[it.trim()] ?: Long.MAX_VALUE }

    fun recordProbeHistory(line: String, millis: Long) {
        if (millis <= 0 || millis >= Long.MAX_VALUE) return
        val key = line.trim()
        if (key.isEmpty()) return
        probeHistory[key] = millis
        probeTime[key] = clock()
        probeHistoryCount = probeHistory.size
        persistProbeHistory()
    }

    fun clearProbeHistory() {
        probeHistory.clear()
        probeTime.clear()
        probeHistoryCount = 0
        lastFullProbeAt = 0L
        runCatching { store?.putState(KEY_PROBE_HISTORY, "") }
        runCatching { store?.putState(KEY_LAST_FULL_PROBE, "") }
        notify("测速历史已清空")
    }

    fun loadProbeHistory(store: LibraryStore) {
        this.store = store
        val now = clock()
        runCatching { store.getState(KEY_PROBE_HISTORY) }.getOrNull()?.let { raw ->
            raw.split("\n").forEach { row ->
                if (row.isBlank()) return@forEach
                val parts = row.split("=")
                if (parts.size < 2) return@forEach
                val line = parts[0].trim()
                val ms = parts[1].trim().toLongOrNull()
                if (line.isEmpty() || ms == null) return@forEach
                probeHistory[line] = ms
                // 老格式没有第三段：视为很久以前测的，下次启动会重新全量测速
                probeTime[line] = parts.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L
            }
        }
        lastFullProbeAt = runCatching { store.getState(KEY_LAST_FULL_PROBE) }
            .getOrNull()?.trim()?.toLongOrNull() ?: 0L
        // 上限保护：时间戳明显在未来（改过系统时间）就当没有
        if (lastFullProbeAt > now + 86_400_000L) lastFullProbeAt = 0L
        probeHistoryCount = probeHistory.size
    }

    private fun persistProbeHistory() {
        val store = store ?: return
        runCatching {
            // 格式：线路=毫秒=时间戳；老数据只有「线路=毫秒」，读取时按无时间戳处理
            val rows = probeHistory.entries.joinToString("\n") { (line, ms) ->
                val at = probeTime[line] ?: 0L
                "$line=$ms=$at"
            }
            store.putState(KEY_PROBE_HISTORY, rows)
        }
    }

    /**
     * 快测缓存是否仍然可用。
     *
     * 只要求「当前启用的平台」都有计划线路，且 lastFullProbeAt 与各计划线路的
     * 最近成功探测时间都在 [ProbeCachePolicy.TTL_MS] 内。关闭的平台不参与判断。
     */
    fun fastProbeCacheFresh(now: Long = clock()): Boolean {
        if (!ProbeCachePolicy.isFresh(lastFullProbeAt, now)) return false
        val enabled = enabledNetworkSources()
        if (enabled.isEmpty()) return false
        return enabled.all { source ->
            val plan = planOf(source).trim()
            plan.isNotBlank() && ProbeCachePolicy.isFresh(probeTime[plan] ?: 0L, now)
        }
    }

    /** 缓存剩余有效时间（毫秒），已过期返回 0。 */
    fun fastProbeCacheRemaining(now: Long = clock()): Long {
        if (lastFullProbeAt <= 0L) return 0L
        return (ProbeCachePolicy.TTL_MS - (now - lastFullProbeAt))
            .coerceIn(0L, ProbeCachePolicy.TTL_MS)
    }

    fun markFullProbeDone() {
        lastFullProbeAt = clock()
        runCatching { store?.putState(KEY_LAST_FULL_PROBE, lastFullProbeAt.toString()) }
        persistProbeHistory()
    }

    // ---------- 测速明细 ----------
    fun imageProbesFor(platform: String): List<ImageHostProbe> =
        imageProbes.filter { it.platform == platform }

    /** 覆盖某个平台的图源测速明细。 */
    fun putImageProbes(platform: String, rows: List<ImageHostProbe>) {
        imageProbes = imageProbes.filterNot { it.platform == platform } + rows
    }

    /** 更新某个平台在启动测速列表里的进度。 */
    fun setRouteStep(target: ContentSource, probe: PlatformProbe) {
        val index = STARTUP_PLATFORMS.indexOfFirst { it.source == target }
        if (index < 0) return
        routeSteps = routeSteps.toMutableList().also {
            if (index < it.size) it[index] = probe
        }
    }

    fun resetRouteSteps() {
        routeSteps = STARTUP_PLATFORMS.map { platform ->
            if (isSourceEnabled(platform.source)) PlatformProbe.pending(platform.label)
            else PlatformProbe.disabled(platform.label)
        }
    }

    /** 开始新的一轮测速：轮次 +1，界面回到「未就绪」。 */
    fun beginReprobe(forceFull: Boolean) {
        // 已排队的“完整测速”不会被随后的平台开关降级成快测
        forceFullProbe = forceFullProbe || forceFull
        prepareGeneration++
        preparingRoutes = false
        routesReady = false
        lastProbeWasCached = false
        resetRouteSteps()
    }

    private companion object {
        const val KEY_PLAN_MANWA = "plan_manwa"
        const val KEY_PLAN_JM = "plan_jm"
        const val KEY_PLAN_PICACG = "plan_picacg"
        const val KEY_PLAN_MANWA_IMAGE = "plan_manwa_image"
        const val KEY_PLAN_JM_IMAGE = "plan_jm_image"
        const val KEY_PLAN_PICACG_IMAGE = "plan_picacg_image"
        const val KEY_PROBE_HISTORY = "probe_history"
        const val KEY_LAST_FULL_PROBE = "last_full_probe_at"
        const val KEY_MANWA_ENABLED = "manwa_enabled"
        const val KEY_JM_ENABLED = "jm_enabled"
        const val KEY_PICACG_ENABLED = "picacg_enabled"
    }
}
