package com.zycomic.app.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zycomic.app.data.dto.Chapter
import com.zycomic.app.data.dto.ChapterContent
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.data.dto.TagItem
import com.zycomic.app.download.ChapterMeta
import com.zycomic.app.download.DownloadManager
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.image.ImageHostPicker
import com.zycomic.app.local.LocalLibrary
import com.zycomic.app.plugin.DesktopSource
import com.zycomic.app.plugin.PluginLoader
import com.zycomic.app.plugin.PluginManga
import com.zycomic.app.platform.PlatformCatalog
import com.zycomic.app.desktop.ui.AUTO_SCROLL_SPEED_DEFAULT
import com.zycomic.app.desktop.ui.TapZoneAction
import com.zycomic.app.desktop.ui.clampAutoScrollSpeed
import com.zycomic.app.platform.PlatformMeta
import com.zycomic.app.platform.PlatformRankItem
import com.zycomic.app.platform.PlatformRankRepo
import com.zycomic.app.net.ManwaCookieJar
import com.zycomic.app.net.ManwaUser
import com.zycomic.app.net.ManwaWelfareData
import com.zycomic.app.net.JmApi
import com.zycomic.app.net.JmClients
import com.zycomic.app.net.JmPromoteSection
import com.zycomic.app.net.JmWeekIssue
import com.zycomic.app.net.PicacgApi
import com.zycomic.app.net.PicacgClients
import com.zycomic.app.net.PicacgComic
import com.zycomic.app.net.PicacgException
import com.zycomic.app.net.ResilientManwa
import com.zycomic.app.security.SecretStore
import com.zycomic.app.net.RouteConfigLoader
import com.zycomic.app.net.RouteSelector
import com.zycomic.app.reader.ChapterUrls
import com.zycomic.app.storage.ContentKindValue
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ReadStats
import com.zycomic.app.storage.ShelfItem
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 阅读模式。
 * - WEBTOON：条漫，竖向连续滚动（这个 App 的默认内容形态）；
 * - PAGED：单页，左右翻页（横版/整页内容更合适）。
 */
enum class ReaderMode { WEBTOON, PAGED }

/** 阅读滤镜：原图 / 黑白（灰度）/ 反色（夜间看白底漫画不刺眼）。 */
enum class ReaderFilter(val label: String) {
    NORMAL("原图"),
    GRAYSCALE("黑白"),
    INVERT("反色"),
}

/** 阅读器键盘命令（窗口层拦截后发给 ReaderScreen）。 */
enum class ReaderCommand { PREV, NEXT, HOME, END, SCROLL_UP, SCROLL_DOWN }

/** 一条待处理的阅读器命令；seq 保证同样的命令连按也能触发。 */
data class ReaderCommandEvent(val command: ReaderCommand, val seq: Int)

/** 内容源。 */
enum class ContentSource { MANWA, JM, PICACG, LOCAL, PLUGIN }

/** JM 的浏览模式。 */
enum class JmBrowseMode { PROMOTE, CATEGORY, SERIALIZATION, WEEK }

/** 漫蛙的浏览模式。 */
enum class ManwaMode { RANK, CLASSES }

/** 一条跨源搜索结果。 */
data class SearchHit(
    val manga: Manga,
    val source: ContentSource,
    /** 插件结果记录来源插件 id，打开时据此切到对应插件；其他源为空。 */
    val pluginId: String = "",
) {
    val key: String get() = "${source.name}:$pluginId:${manga.id}"
}

/** 书架排序。 */
enum class ShelfSort { ADDED, LAST_READ, TITLE }

/** 书架显示方式。 */
enum class ShelfDisplay { LIST, GRID }

/** 主题。 */
enum class ThemeMode { DARK, LIGHT }

/** 书名显示位置。 */

/** 列表显示模式。 */
enum class ViewMode { GRID, LIST }
/** 应用主模式：看漫画 / 看小说。 */
enum class AppMode { COMIC, NOVEL }

/** 小说阅读背景。 */
enum class NovelTheme { PAPER, SEPIA, DARK }


enum class AccentTheme { PINK, BLUE, GREEN, PURPLE, ORANGE, TEAL }
enum class GridTitlePlace {
    /** 封面下方（默认）。 */
    BELOW,

    /** 压在封面底部（省一行高度）。 */
    OVERLAY,

    /** 不显示书名。 */
    HIDDEN,
}

/** 小说阅读进度（独立于历史表，按书 URL 存）。 */
@kotlinx.serialization.Serializable
data class NovelProgress(
    val chapterIndex: Int = 0,
    val chapterUrl: String = "",
    val chapterName: String = "",
    val percent: Int = 0,
    val updatedAt: Long = 0,
)

/** 窗口几何（下次启动恢复）。 */
data class WindowBounds(
    val x: Int = -1,
    val y: Int = -1,
    val width: Int = 1280,
    val height: Int = 880,
    val maximized: Boolean = false,
)

/** 设置页用的存储统计。 */
data class StorageStats(
    val shelf: Int = 0,
    val history: Int = 0,
    val downloadChapters: Int = 0,
    val downloadBytes: Long = 0,
)

/** 页面。数据都挂在页面对象上，返回栈不需要额外查询。 */
sealed interface Screen {
    data object Browse : Screen
    data object Shelf : Screen
    data object Downloads : Screen
    data object Settings : Screen
    data object Search : Screen
    data object History : Screen
    data object Extensions : Screen

    data object Bookmarks : Screen
    data object NovelBookmarks : Screen

    /** 小说：搜索/详情/阅读。 */
    data object NovelBrowse : Screen
    /** 小说书架 / 小说历史：和漫画的 Shelf/History 完全分开。 */
    data object NovelShelf : Screen
    data object NovelHistory : Screen
    /** 小说缓存管理（相当于漫画的下载管理）。 */
    data object NovelCache : Screen
    data class NovelDetail(val info: com.zycomic.app.novel.NovelInfo) : Screen
    data class NovelReader(
        val info: com.zycomic.app.novel.NovelInfo,
        val chapters: List<com.zycomic.app.novel.NovelChapter>,
        val index: Int,
    ) : Screen
    data object GlobalResults : Screen
    data class Detail(val manga: Manga) : Screen

    data class Reader(
        val mangaId: String,
        val mangaTitle: String,
        val coverUrl: String,
        val chapterId: String,
        val chapterName: String,
        val pages: List<String>,
        val startPage: Int = 0,
        /** 服务端返回的上一话/下一话 id（ChapterContent.prev / next），没有则为 null。 */
        val prevChapterId: String? = null,
        val nextChapterId: String? = null,
    ) : Screen {
        val displayTitle: String get() = "$mangaTitle · $chapterName"

        fun chapterNameOf(id: String): String =
            if (id == chapterId) chapterName else "第 ${id.takeLast(6)} 话"
    }
}

/**
 * 界面状态。
 *
 * 有意保持成"一个普通类 + Compose 状态属性"，先不引入 Voyager/ScreenModel：
 * 页面数量还少（6 个），状态量也小，引入导航框架的收益不如直接看代码。
 * 等设置/图源管理堆上来再替换，`core` 层不受影响。
 */
class AppState(
    private val store: LibraryStore = LibraryStore(),
    downloadScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /** 下载目录可注入，便于自检时用临时目录、不污染用户真实下载。 */
    downloadStore: DownloadStore = DownloadStore(),
    /** 启动测速的真实实现；测试里注入假实现即可离线跑完整流程。 */
    private val platformProber: PlatformProber = RealPlatformProber,
    /** 可注入时钟：快测缓存过期、界面剩余时间都走它。 */
    private val clock: () -> Long = System::currentTimeMillis,
    /** 线路配置加载；测试里注入固定配置，避免联网。 */
    private val routeConfigLoader: suspend () -> com.zycomic.app.net.RemoteRouteConfig? = {
        runCatching { com.zycomic.app.net.RouteConfigLoader.load() }.getOrNull()
    },
    /** 宇总排行抓取；测试里注入假数据，避免联网。 */
    private val rankFetcher: suspend (PlatformMeta, String) -> List<PlatformRankItem> = { platform, sub ->
        PlatformRankRepo.fetch(platform, sub)
    },
    /** 本机加密密钥来源；测试里注入固定密钥，避免写用户目录的 secret.key。 */
    private val secretKeyProvider: () -> ByteArray = { SecretStore.loadOrCreateKey() },
) {

    /** 下载队列。UI 直接 collect 它的 tasks。 */
    val downloads: DownloadManager = DownloadManager(downloadStore, downloadScope)

    /**
     * 已下载结果被删除/清空时递增，供书架等页面重新扫盘（scan 结果不在 core 里缓存）。
     * 只在内存里：重启后书架首次挂载本来就会重新扫盘。
     */
    var downloadsRevision by mutableStateOf(0)
        private set

    fun invalidateDownloads() {
        downloadsRevision++
    }

    /** 内容源的连接 / 线路 / 测速会话（状态与判定都在这，AppState 只做编排）。 */
    val link: SourceSession = SourceSession()

    /**
     * 漫蛙登录态的 cookie 容器（所有线路域名共用）。
     *
     * 站点用 cookie 维持会话，登录成功后服务端下发 `uid` 等 cookie；
     * 变化时立刻写入 `app_state.manwa_cookies`，重启后自动恢复登录。
     */
    private val manwaCookies = ManwaCookieJar(
        clock = clock,
        onChange = { text -> persistManwaCookies(text) },
    )

    /**
     * 漫蛙 cookie 落盘：cookie 就是登录会话（拿去就能冒用账号），用本机密钥加密后存，
     * 不再明文躺在 `app_state` 里；清空（登出）直接写空串。
     */
    internal fun persistManwaCookies(text: String) {
        runCatching {
            if (text.isBlank()) {
                store.putState(KEY_MANWA_COOKIES, "")
            } else {
                store.putState(KEY_MANWA_COOKIES, SecretStore.encrypt(text, secretKey))
            }
        }
    }

    /** 读回 cookie：兼容旧版本存的明文（读到就顺手改成密文）。 */
    internal fun restoreManwaCookies() {
        val raw = runCatching { store.getState(KEY_MANWA_COOKIES) }.getOrNull().orEmpty()
        if (raw.isBlank()) return
        val plain = runCatching { SecretStore.decrypt(raw, secretKey) }.getOrNull()
        if (plain != null) {
            manwaCookies.restore(plain)
        } else {
            // 旧版本明文存的 cookie：照常恢复，再就地加密写回
            manwaCookies.restore(raw)
            persistManwaCookies(raw)
        }
    }

    /** 测试用：读当前内存里的漫蛙 cookie 值。 */
    internal fun manwaCookieValueForTest(name: String): String? = manwaCookies.value(name)

    /** 当前登录的漫蛙账号（null = 未登录）。 */
    var manwaUser by mutableStateOf<ManwaUser?>(null)
        private set

    /** 是否已登录漫蛙。 */
    val manwaLoggedIn: Boolean get() = manwaUser != null

    /** 正在登录/登出，避免重复点击。 */
    var manwaAccountBusy by mutableStateOf(false)
        private set

    /** 最近一次签到结果（积分 / 连续天数 / 签到日历）；null = 本机还没有记录。 */
    var manwaWelfare by mutableStateOf<ManwaWelfareData?>(null)
        private set

    /** 最近一次签到时的本地日期（`yyyy-MM-dd`），用来判断"今天签没签"。 */
    var manwaSignDate by mutableStateOf("")
        private set

    var manwaSigning by mutableStateOf(false)
        private set

    /** 今天是否已签到（以本机日期为准，站点日历只做展示）。 */
    val manwaSignedToday: Boolean get() = manwaSignDate == todayIso()

    /** 当前内容源（持久化在 app_state.content_source，实际存在 [link]）。 */
    var source: ContentSource
        get() = link.selected
        private set(value) { link.selected = value }

    // ---------- 源状态转发（UI/测试沿用 AppState 入口，实现都在 SourceSession） ----------
    fun isSourceEnabled(target: ContentSource): Boolean = link.isSourceEnabled(target)

    fun enabledNetworkSources(): List<ContentSource> = link.enabledNetworkSources()

    fun probeHistoryOf(line: String): Long? = link.probeHistoryOf(line)

    fun orderedByHistory(pool: List<String>): List<String> = link.orderedByHistory(pool)

    fun recordProbeHistory(line: String, millis: Long) = link.recordProbeHistory(line, millis)

    fun clearProbeHistory() = link.clearProbeHistory()

    fun fastProbeCacheFresh(now: Long = clock()): Boolean = link.fastProbeCacheFresh(now)

    fun fastProbeCacheRemaining(now: Long = clock()): Long = link.fastProbeCacheRemaining(now)

    fun imageProbesFor(platform: String): List<ImageHostProbe> = link.imageProbesFor(platform)

    fun refreshImageHostGroups() = link.refreshImageHostGroups()

    private fun markFullProbeDone() = link.markFullProbeDone()

    /** 当前源是否已经有可用连接（本地/插件源由 AppState 判断）。 */
    private fun hasLiveClient(target: ContentSource): Boolean = when (target) {
        ContentSource.PLUGIN -> activePlugin != null
        ContentSource.LOCAL -> true
        else -> link.hasLiveClient(target)
    }

    /** 切源/关闭平台时清掉当前源相关的运行态（不影响书架、设置）。 */
    private fun clearSourceRuntime() {
        resetListState()
        link.clearRuntime()
    }

    /**
     * 测一组图源并记录明细，返回最快的一个。
     *
     * 之前只用 `pickImageHost`，失败时什么都看不到，设置页就只剩「未测速」。
     */
    private suspend fun probeImageHostsFor(platform: String, hosts: List<String>): Pair<String, Long>? {
        if (hosts.isEmpty()) return null
        val results = probeSafely({ platformProber.probeImageHosts(hosts, 3_000) }, emptyList())
        if (results.isEmpty()) return null
        link.putImageProbes(platform, results.map { (host, ms) -> ImageHostProbe(platform, host, ms) })
        val best = results.filter { it.second != null }.minByOrNull { it.second ?: Long.MAX_VALUE }
        return best?.let { (host, ms) -> host to (ms ?: 0L) }
    }

    /** 当前 JM 线路：正在用时是实际线路，否则是测速缓存。 */
    val currentJmLine: String get() = link.currentLine(ContentSource.JM)

    /** 当前 PicACG 线路。 */
    val currentPicacgLine: String get() = link.currentLine(ContentSource.PICACG)

    /** 小说会话的壳层回调：导航、提示、错误、书架刷新都接回 AppState。 */
    private val novelHost = object : NovelHost {
        override fun libraryStore(): LibraryStore = store
        override fun notify(message: String) = showNotice(message)
        override fun currentError(): String? = error
        override fun reportError(message: String?) { error = message }
        override fun currentScreen(): Screen = screen
        override fun replaceScreen(screen: Screen) { this@AppState.screen = screen }
        override fun navigateTo(screen: Screen) = go(screen)
        override fun reloadLibrary() = refreshLibrary()
        override fun searchBoxText(): String = searchBoxText
        override fun setSearchBoxText(text: String) { searchBoxText = text }
        override fun recordSearchHistory(keyword: String) = this@AppState.recordSearchHistory(keyword)
        override fun isOnShelf(mangaId: String): Boolean = this@AppState.isOnShelf(mangaId)
        override fun removeFromShelf(mangaId: String) = this@AppState.removeFromShelf(mangaId)
        override fun setAppMode(mode: AppMode) { this@AppState.appMode = mode }
        override fun backgroundScope(): kotlinx.coroutines.CoroutineScope = this@AppState.backgroundScope
    }

    /** 小说模式的会话状态与动作（与漫画状态分开管理）。 */
    val novel: NovelSession = NovelSession().also { it.host = novelHost }

    var screen by mutableStateOf<Screen>(Screen.Browse)
        private set

    /** 状态栏文字（启动、选线路、加载章节时显示）。 */
    var status by mutableStateOf("")

    var error by mutableStateOf<String?>(null)

    /** 当前选中的接口线路，显示在顶栏（实际存在 [link]）。 */
    var line: String?
        get() = link.line
        private set(value) { link.line = value }

    var rank by mutableStateOf<List<Manga>>(emptyList())
        private set

    /** 当前已加载到第几页（1 基）；0 表示还没加载。 */
    var rankPage by mutableStateOf(0)
        private set
    var rankHasMore by mutableStateOf(true)
        private set

    /** 搜索关键词（加载更多时复用）。 */
    var lastKeyword by mutableStateOf("")
        private set
    var searchPage by mutableStateOf(0)
        private set
    var searchHasMore by mutableStateOf(true)
        private set

    /** 搜索页状态筛选（仅内存态）：空串=全部，其余「连载」/「完结」。 */
    var searchEndFilter by mutableStateOf("")
        private set

    /** 搜索页排序（仅内存态）。 */
    var searchSort by mutableStateOf(SearchSort.DEFAULT)
        private set

    /** 正在追加下一页（与首次加载区分，避免整屏被 loading 遮住）。 */
    var loadingMore by mutableStateOf(false)
        private set

    var results by mutableStateOf<List<Manga>>(emptyList())
        private set

    /** 应用筛选/排序后的搜索结果；分页和空态判断仍以未过滤的 [results] 为准。 */
    val visibleSearchResults: List<Manga>
        get() = filterAndSortSearchResults(
            results,
            // 无状态数据的源隐藏状态筛选，避免旧筛选项把结果过滤成 0 条死路
            if (hasSearchStateData(results)) searchEndFilter else "",
            searchSort,
        )

    fun switchSearchEndFilter(value: String) {
        val normalized = when (value.trim()) {
            "连载", "完结" -> value.trim()
            else -> ""
        }
        searchEndFilter = if (hasSearchStateData(results)) normalized else ""
        pruneBrowseSelectionToVisible()
    }

    fun switchSearchSort(value: SearchSort) {
        searchSort = value
        pruneBrowseSelectionToVisible()
    }

    /** 是否有耗时操作在进行（启动探测、搜索、开章节）。 */
    var busy by mutableStateOf(false)

    /**
     * 是否显示全屏 loading 遮罩。
     *
     * 浏览/搜索页的列表自己有内联「加载中…」，再叠一层全屏遮罩就是两个重复的加载提示；
     * 所以列表页交给列表自己显示，遮罩只用于连接线路、打开章节这类整屏阻塞操作。
     */
    val showBlockingOverlay: Boolean
        get() = busy && screen != Screen.Browse && screen != Screen.Search

    // ---------- 书架 ----------
    var shelfItems by mutableStateOf<List<ShelfItem>>(emptyList())
        private set
    var recentItems by mutableStateOf<List<ShelfItem>>(emptyList())
        private set

    /** 漫画/小说各自的返回栈：切模式不会串。 */
    private val comicBackStack = mutableStateListOf<Screen>()
    private val novelBackStack = mutableStateListOf<Screen>()

    private fun isNovelScreen(screen: Screen): Boolean = when (screen) {
        Screen.NovelBrowse, Screen.NovelShelf, Screen.NovelHistory, Screen.NovelCache, is Screen.NovelDetail, is Screen.NovelReader -> true
        else -> false
    }

    /**
     * 页面归属的模式；null 表示"两种模式共用"（书架/历史/设置）。
     *
     * 共用页不能反过来改 appMode，否则小说菜单点开书架会跳回漫画模式。
     */
    private fun modeOfScreen(screen: Screen): AppMode? = when (screen) {
        Screen.NovelBrowse, Screen.NovelShelf, Screen.NovelHistory, Screen.NovelCache,
        is Screen.NovelDetail, is Screen.NovelReader -> AppMode.NOVEL
        Screen.Browse, is Screen.Detail, is Screen.Reader, Screen.Downloads,
        is Screen.Search, Screen.GlobalResults, Screen.Extensions,
        -> AppMode.COMIC
        else -> null
    }

    private fun stackForNovel(): MutableList<Screen> =
        if (appMode == AppMode.NOVEL) novelBackStack else comicBackStack

    val canGoBack: Boolean get() = stackForNovel().isNotEmpty()

    /** 各源已建立的客户端（实际存在 [link]，这里保留短名方便调用）。 */
    private var session: ResilientManwa?
        get() = link.manwa
        set(value) { link.manwa = value }
    private var jm: JmApi?
        get() = link.jm
        set(value) { link.jm = value }
    private var picacg: PicacgApi?
        get() = link.picacg
        set(value) { link.picacg = value }
    private var picacgToken: String? = null

    /** 章节 id -> (漫画 id, 话序号)，PicACG 的图片接口需要序号。 */
    private val picacgChapterIndex = mutableMapOf<String, Pair<String, Int>>()
    private var jmImageHost: String
        get() = link.jmImageHost
        set(value) { link.jmImageHost = value }
    private var booted: Boolean
        get() = link.booted
        set(value) { link.booted = value }

    /** 启动流程是否已完成（界面用它决定是否还显示"正在连接线路"）。 */
    val isBooted: Boolean get() = booted

    private companion object {
        /** 启动时固定进入的源：每次打开都是漫蛙。 */
        val START_SOURCE = ContentSource.MANWA

        /** 启动时固定进入「分类」模式（不是排行榜）。 */
        val START_MANWA_MODE = ManwaMode.CLASSES

        /** 启动时的性向：2 = 一般向。 */
        const val START_MANWA_GENDER = 2

        const val KEY_LAST_LINE = "last_line"
        const val KEY_LAST_LINE2 = "last_line_jm"
        const val KEY_LAST_LINE3 = "last_line_picacg"
        const val KEY_READER_MODE = "reader_mode"
        const val KEY_PINNED_LINE = "pinned_line"


        /** 哔咔图源候选（按手机端实测耗时排序，测速从这里挑）。 */
        const val KEY_CONTENT_SOURCE = "content_source"
        const val KEY_BROWSE_TABS = "browse_tabs"
        const val KEY_SHELF_SORT = "shelf_sort"
        const val KEY_SHELF_DISPLAY = "shelf_display"
        const val KEY_SHELF_HIDDEN = "shelf_hidden_ids"
        const val KEY_SHELF_HIDE_PWD = "shelf_hide_pwd"
        const val KEY_THEME = "theme_mode"
        const val KEY_ACCENT = "theme_accent"
        const val KEY_FROSTED = "window_frosted"
        const val KEY_BACKGROUND_IMAGE = "background_image"
        const val KEY_BACKGROUND_DIM = "background_dim"
        const val KEY_CUSTOM_ACCENT = "theme_custom_accent"
        const val KEY_SEARCH_HISTORY = "search_history"
        const val KEY_SEARCH_HISTORY_NOVEL = "search_history_novel"
        const val KEY_SEARCH_HISTORY_MIGRATED = "search_history_migrated"
        const val KEY_PROXY = "proxy_url"
        const val KEY_GRID_COLUMNS = "grid_columns"
        const val KEY_VIEW_MODE = "view_mode"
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
        const val KEY_NOVEL_FONT = "novel_font_size"
        const val KEY_NOVEL_RULES = "novel_rules"
        const val KEY_NOVEL_BOOKMARKS = "novel_bookmarks"
        const val KEY_DOWNLOAD_CONCURRENCY = "download_concurrency"
        const val KEY_NOVEL_CACHE_CONCURRENCY = "novel_cache_concurrency"
        const val KEY_NOVEL_CACHE_AUTO_RESUME = "novel_cache_auto_resume"
        const val KEY_WINDOW_PRESET = "window_preset"
        const val KEY_EXTENSION_LANGS = "extension_langs"
        const val KEY_PENDING_EXTENSION_DELS = "pending_extension_dels"
        const val KEY_BOOKMARKS = "comic_bookmarks"
        const val KEY_CHAPTER_READ = "chapter_read"
        const val KEY_CHAPTER_TITLES = "chapter_titles"
        const val KEY_NOVEL_PROGRESS = "novel_progress"
        const val KEY_NOVEL_SOURCE = "novel_source_index"
        const val KEY_READER_BRIGHTNESS = "reader_brightness"
        const val KEY_READER_CROP = "reader_crop"
        const val KEY_READER_PRELOAD = "reader_preload_chapter"
        const val KEY_READER_PRELOAD_NEXT = "reader_preload_next"
        const val KEY_READER_PRELOAD_CONCURRENCY = "reader_preload_concurrency"
        const val KEY_READER_PRELOAD_PAGES = "reader_preload_next_pages"
        const val KEY_READER_AUTO_SCROLL_SPEED = "reader_auto_scroll_speed"
        const val KEY_READER_ZOOM = "reader_zoom"
        const val KEY_READER_FILTER = "reader_filter"
        const val KEY_READER_PAGE_ANIMATION = "reader_page_animation"
        const val KEY_READER_TAP_LEFT = "reader_tap_left"
        const val KEY_READER_TAP_CENTER = "reader_tap_center"
        const val KEY_READER_TAP_RIGHT = "reader_tap_right"
        const val KEY_NOVEL_LINE_HEIGHT = "novel_line_height"
        const val KEY_NOVEL_MARGIN = "novel_margin"
        const val KEY_NOVEL_THEME = "novel_theme"
        const val KEY_NOVEL_SERIF = "novel_serif"
        const val KEY_AUTO_UPDATE_HOURS = "auto_update_hours"
        const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        const val KEY_TITLE_PLACE = "grid_title_place"
        const val KEY_TITLE_FULL = "grid_title_full"
        const val KEY_LOCAL_ROOT = "local_root"
        const val KEY_ACTIVE_PLUGIN = "active_plugin"
        const val KEY_DOUBLE_PAGE = "reader_double_page"
        const val KEY_RTL = "reader_rtl"
        const val KEY_PICACG_TOKEN = "picacg_token"
        const val KEY_MANWA_COOKIES = "manwa_cookies"
        const val KEY_MANWA_USER = "manwa_user"
        const val KEY_MANWA_WELFARE = "manwa_welfare"
        const val KEY_MANWA_SIGN_DATE = "manwa_sign_date"
        const val KEY_PICACG_EMAIL = "picacg_email"
        const val KEY_PICACG_PASSWORD = "picacg_password"     // AES-GCM 加密后的密文
        const val KEY_PICACG_REMEMBER = "picacg_remember"
        const val KEY_PICACG_AUTOLOGIN = "picacg_autologin"
        const val KEY_WIN_X = "window_x"
        const val KEY_WIN_Y = "window_y"
        const val KEY_WIN_W = "window_w"
        const val KEY_WIN_H = "window_h"
        const val KEY_WIN_MAX = "window_max"
    }

    /** 漫蛙浏览模式：排行榜 / 分类。 */
    var manwaMode by mutableStateOf(START_MANWA_MODE)
        private set

    /** 漫蛙分类筛选。 */
    var manwaGender by mutableStateOf(START_MANWA_GENDER)
        private set
    var manwaArea by mutableStateOf(0)
        private set
    var manwaEnd by mutableStateOf(0)
        private set
    var manwaOrder by mutableStateOf(0)
        private set
    /** 已选标签（多选，顺序即选择顺序）。 */
    var manwaTags by mutableStateOf<List<String>>(emptyList())
        private set

    /** JM 浏览模式。 */
    var jmMode by mutableStateOf(JmBrowseMode.PROMOTE)
        private set

    /** JM 分类排序（mr=最新 / mv=总排行 / mv_m=月排行 / mv_w=周排行 / mv_t=日排行 / mp=最多图片 / tf=最多喜欢）。 */
    var jmOrder by mutableStateOf("mr")
        private set

    /** 连载模式下的星期（1=周一 … 7=周日）。 */
    var jmDay by mutableStateOf(java.time.LocalDate.now().dayOfWeek.value)
        private set

    /** 周更模式下的期号列表与当前期号。 */
    var jmWeeks by mutableStateOf<List<JmWeekIssue>>(emptyList())
        private set

    var jmWeekId by mutableStateOf("")
        private set

    /** JM 分类 slug；空串表示首页推荐（/promote）。 */
    var jmCategory by mutableStateOf("")
        private set

    /** PicACG 是否已登录（有 token 即为已登录）。 */
    val picacgLoggedIn: Boolean get() = !picacgToken.isNullOrBlank()

    /** 设置页显示的 PicACG 账号。 */
    var picacgEmail by mutableStateOf("")

    /** 记住密码（密文存本机）。 */
    var rememberPicacgPassword by mutableStateOf(false)
        private set

    /** 启动时自动登录（依赖"记住密码"）。 */
    var autoLoginPicacg by mutableStateOf(false)
        private set
    /** 「测试连接」的结果，直接显示在设置页按钮下方。 */
    var picacgTestResult by mutableStateOf("")
        private set

    /** 当前使用的 PicACG 线路（和漫蛙的 line 分开记）。 */
    /** 当前使用的 PicACG 线路（和漫蛙的 line 分开记；实际存在 [link]）。 */
    private var picacgHost: String?
        get() = link.picacgHost
        set(value) { link.picacgHost = value }

    /** PicACG 分类（首次进入哔咔源时加载）。 */
    var picacgCategories by mutableStateOf<List<com.zycomic.app.net.PicacgCategory>>(emptyList())
        private set

    /** 当前选中的分类 id；空串表示「全部」。 */
    var picacgCategory by mutableStateOf("")
        private set

    /** 当前内容源，持久化在 app_state.content_source。 */

    /** 三个网络平台是否启用；关闭后不参与启动测速，也不出现在浏览/全局搜索里。 */




    /** 浏览页可配置标签页；持久化在 app_state.browse_tabs。 */
    var browseTabs by mutableStateOf(defaultBrowseTabs())
        private set

    /** 当前选中的标签页；null 表示用户用源切换条临时切到了某个源。 */
    var activeBrowseTabId by mutableStateOf<String?>(DEFAULT_BROWSE_TAB_ID)
        private set

    val activeBrowseTab: BrowseTab?
        get() = browseTabs.firstOrNull { it.id == activeBrowseTabId }

    /** 宇总排行当前平台/子榜与数据。 */
    var yuzongPlatformId by mutableStateOf("BILIBILI")
        private set

    var yuzongSubId by mutableStateOf("1")
        private set

    var yuzongItems by mutableStateOf<List<PlatformRankItem>>(emptyList())
        private set

    var yuzongLoading by mutableStateOf(false)
        private set

    var yuzongError by mutableStateOf<String?>(null)
        private set

    val yuzongPlatform: PlatformMeta
        get() = PlatformCatalog.byId(yuzongPlatformId)

    /** 禁漫号跳转/随机本正在请求，避免重复点击。 */
    var jmJumpBusy by mutableStateOf(false)
        private set

    private var jmPromoteSectionsCache: List<JmPromoteSection> = emptyList()
    private var jmPromoteSectionsAt = 0L
    private var lastRandomJmAlbumId: String? = null

    /** 配置里的全部线路（设置页展示用）。 */

    /** JM 线路（配置里的 lines2）。 */

    /** 用户固定的线路；null 表示自动选最快。 */
    var pinnedLine by mutableStateOf<String?>(null)
        private set

    /** 当前线路配置版本（设置页展示）。 */
    var configVersion by mutableStateOf(0)
        private set

    /** 配置里本版本不认识的顶层字段（例如以后新增的 `lines4`），设置页据此提示。 */
    var configUnknownFields by mutableStateOf<List<String>>(emptyList())
        private set

    /** 配置是否来自 jar 内置快照（可能过期）。 */
    var configIsBundled by mutableStateOf(false)
        private set

    /**
     * 远端配置的发布时间（`doh.json` 的 `updated_at`），原样保存不做格式假设。
     * 内置快照走本地资源，可能没有该字段，此时为空白。
     */
    var configUpdatedAt by mutableStateOf("")
        private set

    /**
     * 本地用户副本的落盘时间（`%APPDATA%\ZYComic\doh.json` 的修改时间）。
     *
     * 与 [configUpdatedAt] 分开：前者是配置作者发布的时刻，后者是这台机器实际取到配置的时刻。
     * 内置快照没有本地副本，此时为空白。
     */
    var configFetchedAt by mutableStateOf("")
        private set

    /** 配置状态一句话摘要，供设置页与启动页复用。 */
    val configStatusText: String
        get() {
            val source = if (configIsBundled) "内置快照" else "远端"
            // 只留日期，ISO 时间戳（带时区与秒）会把整行撑爆
            val published = configUpdatedAt.substringBefore('T').ifBlank { configUpdatedAt }
            val parts = mutableListOf("v$configVersion", source)
            published.takeIf { it.isNotBlank() }?.let { parts += "发布于 $it" }
            configFetchedAt.takeIf { it.isNotBlank() }?.let { parts += "本地 $it" }
            return parts.joinToString(" · ")
        }

    /** 换源：候选结果与加载状态。 */
    var migrationCandidates by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var migrationSearching by mutableStateOf(false)
        private set
    var migrationTarget by mutableStateOf<ContentSource?>(null)
        private set

    /** 已加载的 JVM 插件。 */
    var plugins by mutableStateOf<List<PluginLoader.Loaded>>(emptyList())
        private set
    var pluginErrors by mutableStateOf<List<PluginLoader.Failure>>(emptyList())
        private set

    /** 当前使用的插件 id（持久化）。 */
    var activePluginId by mutableStateOf("")
        private set

    /** 当前插件源实现，未加载/未选中时为 null。 */
    val activePlugin: DesktopSource?
        get() = plugins.firstOrNull { it.source.id == activePluginId }?.source

    /** 更新检查：进行中 / 有新章节的书 id / 上次结果说明。 */
    var updateChecking by mutableStateOf(false)
        private set
    var updatedManga by mutableStateOf<Set<String>>(emptySet())
        private set
    var updateSummary by mutableStateOf("")
        private set

    /** 跨源搜索结果。 */
    var globalResults by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    /** 顶栏搜索框的内容（搜索/作者搜索会同步过去，界面永远和结果一致）。 */
    var searchBoxText by mutableStateOf("")
        private set

    fun updateSearchBoxText(text: String) {
        searchBoxText = text
    }

    /** 非空表示这次结果是「作者搜索」，界面会显示作者横幅并可按作者过滤。 */
    var authorSearchTarget by mutableStateOf("")
        private set

    /** 全局搜索的分源状态说明（哪个源为什么没结果）。 */
    var globalNotes by mutableStateOf<List<String>>(emptyList())
        private set
    var globalLoading by mutableStateOf(false)
        private set
    var globalKeyword by mutableStateOf("")
        private set

    /** 从全局搜索进入详情时临时覆盖来源；回到浏览/书架时清空。 */
    var overrideSource by mutableStateOf<ContentSource?>(null)
        private set

    /** 当前实际生效的来源。 */
    private fun activeSource(): ContentSource = overrideSource ?: source

    /** 内容源 → 数据库里的来源标识。 */
    private fun sourceTag(target: ContentSource): String = when (target) {
        ContentSource.JM -> "jm"
        ContentSource.PICACG -> "picacg"
        ContentSource.LOCAL -> "local"
        ContentSource.PLUGIN -> "plugin"
        ContentSource.MANWA -> "manwa"
    }

    /** 本地库根目录（空表示没设置）。 */
    var localRoot by mutableStateOf("")
        private set

    /** 本地库扫描结果。 */
    var localItems by mutableStateOf<List<Manga>>(emptyList())
        private set

    /** 书架排序与显示方式。 */
    var shelfSort by mutableStateOf(ShelfSort.ADDED)
        private set
    var shelfDisplay by mutableStateOf(ShelfDisplay.LIST)
        private set

    /** 分页模式下是否双页并排。 */
    var doublePage by mutableStateOf(false)

    /** 沉浸模式：隐藏阅读器顶栏。 */
    var readerImmersive by mutableStateOf(false)
        private set

    fun switchReaderImmersive(enabled: Boolean) {
        readerImmersive = enabled
    }

    /** 阅读亮度（0..100，100=不压暗）。 */
    var readerBrightness by mutableStateOf(100)
        private set

    fun switchReaderBrightness(value: Int) {
        readerBrightness = value.coerceIn(20, 100)
        runCatching { store.putState(KEY_READER_BRIGHTNESS, readerBrightness.toString()) }
    }

    /** 裁边：把图片从 Fit 改成 Crop，切掉白边。 */
    var readerCropBorders by mutableStateOf(false)
        private set

    /** 阅读时预加载整章图片（只下字节进磁盘缓存，不解码）。 */
    var readerPreloadChapter by mutableStateOf(true)
        private set

    /** 读到本章末尾时顺带预热下一话前几页。 */
    var readerPreloadNextChapter by mutableStateOf(true)
        private set

    fun switchReaderPreload(enabled: Boolean) {
        readerPreloadChapter = enabled
        runCatching { store.putState(KEY_READER_PRELOAD, if (enabled) "1" else "0") }
    }

    fun switchReaderPreloadNext(enabled: Boolean) {
        readerPreloadNextChapter = enabled
        runCatching { store.putState(KEY_READER_PRELOAD_NEXT, if (enabled) "1" else "0") }
    }

    /** 整章预取的并发数（1..6）。 */
    var readerPrefetchConcurrency by mutableStateOf(READER_PREFETCH_CONCURRENCY_DEFAULT)
        private set

    fun switchReaderPrefetchConcurrency(value: Int) {
        readerPrefetchConcurrency = value.coerceIn(
            READER_PREFETCH_CONCURRENCY_MIN,
            READER_PREFETCH_CONCURRENCY_MAX,
        )
        runCatching { store.putState(KEY_READER_PRELOAD_CONCURRENCY, readerPrefetchConcurrency.toString()) }
    }

    /** 条漫自动滚动速度档（1..5，默认 3）；开关本身不持久化。 */
    var readerAutoScrollSpeed by mutableStateOf(AUTO_SCROLL_SPEED_DEFAULT)
        private set

    fun switchReaderAutoScrollSpeed(speed: Int) {
        readerAutoScrollSpeed = clampAutoScrollSpeed(speed)
        runCatching { store.putState(KEY_READER_AUTO_SCROLL_SPEED, readerAutoScrollSpeed.toString()) }
    }

    /** 下一话预热页数（3..30）。 */
    var nextChapterPrefetchPages by mutableStateOf(NEXT_PREFETCH_PAGES_DEFAULT)
        private set

    fun switchNextChapterPrefetchPages(value: Int) {
        nextChapterPrefetchPages = value.coerceIn(NEXT_PREFETCH_PAGES_MIN, NEXT_PREFETCH_PAGES_MAX)
        runCatching { store.putState(KEY_READER_PRELOAD_PAGES, nextChapterPrefetchPages.toString()) }
    }

    fun switchReaderCrop(enabled: Boolean) {
        readerCropBorders = enabled
        runCatching { store.putState(KEY_READER_CROP, if (enabled) "1" else "0") }
    }

    /**
     * 阅读缩放：1.0 原尺寸；<1 让图片变窄（条漫一屏看得更多）；>1 放大。
     *
     * 按 5% 一档对齐并持久化，这样「连续阅读时想小一点」只需要设一次，
     * 换话/重启后仍是这个缩放，不用每章重新调。
     */
    var readerZoom by mutableStateOf(READER_ZOOM_DEFAULT)
        private set

    fun switchReaderZoom(value: Float) {
        val clamped = value.coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
        val rounded = (kotlin.math.round(clamped * 20f) / 20f).coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
        if (rounded == readerZoom) return
        readerZoom = rounded
        runCatching { store.putState(KEY_READER_ZOOM, rounded.toString()) }
    }

    fun zoomReaderBy(delta: Float) = switchReaderZoom(readerZoom + delta)

    fun resetReaderZoom() = switchReaderZoom(READER_ZOOM_DEFAULT)

    /** 阅读滤镜：原图 / 黑白 / 反色。 */
    var readerFilter by mutableStateOf(ReaderFilter.NORMAL)
        private set

    fun switchReaderFilter(filter: ReaderFilter) {
        readerFilter = filter
        runCatching { store.putState(KEY_READER_FILTER, filter.name) }
    }

    /** 顶栏滤镜按钮用：原图 → 黑白 → 反色 → 原图。 */
    fun cycleReaderFilter() {
        val items = ReaderFilter.entries
        switchReaderFilter(items[(items.indexOf(readerFilter) + 1) % items.size])
    }

    /** 分页模式翻页是否带动画（关掉后键盘/点击翻页是瞬切，翻得快时更干脆）。 */
    var readerPageAnimation by mutableStateOf(true)
        private set

    fun switchReaderPageAnimation(enabled: Boolean) {
        readerPageAnimation = enabled
        runCatching { store.putState(KEY_READER_PAGE_ANIMATION, if (enabled) "1" else "0") }
    }

    /** 分页模式点击区动作：默认保持 左=上一页 / 中=无 / 右=下一页。 */
    internal var readerTapLeft by mutableStateOf(TapZoneAction.PREV)
        private set
    internal var readerTapCenter by mutableStateOf(TapZoneAction.NONE)
        private set
    internal var readerTapRight by mutableStateOf(TapZoneAction.NEXT)
        private set

    internal fun switchReaderTapLeft(action: TapZoneAction) {
        readerTapLeft = action
        runCatching { store.putState(KEY_READER_TAP_LEFT, action.name) }
    }

    internal fun switchReaderTapCenter(action: TapZoneAction) {
        readerTapCenter = action
        runCatching { store.putState(KEY_READER_TAP_CENTER, action.name) }
    }

    internal fun switchReaderTapRight(action: TapZoneAction) {
        readerTapRight = action
        runCatching { store.putState(KEY_READER_TAP_RIGHT, action.name) }
    }

    /**
     * 保存阅读器当前页图片到本地。
     *
     * 默认落到「图片\CFComic\<书名>\<章节>_<页码>.<扩展名>」；[dir] 可覆盖（测试用）。
     * 返回保存后的完整路径；取不到图或写盘失败返回 null。
     */
    suspend fun saveReaderPage(
        reader: Screen.Reader,
        pageIndex: Int,
        dir: java.nio.file.Path = defaultReaderSaveDir(),
    ): String? {
        val url = reader.pages.getOrNull(pageIndex) ?: return null
        val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (url.startsWith("file:")) {
                runCatching { java.nio.file.Files.readAllBytes(java.nio.file.Path.of(java.net.URI(url))) }.getOrNull()
            } else {
                com.zycomic.app.desktop.ui.ImageDiskCache.read(url)
                    ?: com.zycomic.app.desktop.ui.fetchImageBytes(url)
            }
        } ?: return null
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val folder = dir.resolve(safeFileName(reader.mangaTitle))
                java.nio.file.Files.createDirectories(folder)
                val file = folder.resolve("${safeFileName(reader.chapterName)}_${pageIndex + 1}${imageExtOf(bytes)}")
                java.nio.file.Files.write(file, bytes)
                file.toString()
            }.getOrNull()
        }
    }

    /** 待处理的阅读器命令（窗口层按键 → ReaderScreen）。 */
    /** 后台任务作用域（定时检查更新等）。 */
    private val backgroundScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )

    /** 自动检查更新间隔（小时）；0 表示关闭。 */
    var autoUpdateHours by mutableStateOf(0)
        private set

    /** 上次检查更新的时间戳。 */
    var lastUpdateCheckAt by mutableStateOf(0L)
        private set

    fun switchAutoUpdate(hours: Int) {
        autoUpdateHours = hours.coerceIn(0, 24)
        runCatching { store.putState(KEY_AUTO_UPDATE_HOURS, autoUpdateHours.toString()) }
    }

    // ==================== 小说 ====================

    /** 每个模式最后停留的页面：切回来时自动跳回。 */
    private var lastComicScreen: Screen = Screen.Browse
    private var lastNovelScreen: Screen = Screen.NovelBrowse

    /** 当前主模式（标题栏 Comic / Novel 切换）。 */
    var appMode by mutableStateOf(AppMode.COMIC)
        private set

    /** 书架页当前看的是漫画书架还是小说书架（两者共用 Screen.Shelf）。 */
    var shelfMode by mutableStateOf(AppMode.COMIC)

    /** 从 URL 导入书源的进度/结果。 */

    /** 书源测试结果（小说设置页显示）。 */


    /** 切换漫画/小说模式：小说进搜索页，漫画回浏览页。 */
    fun switchAppMode(mode: AppMode) {
        if (mode == appMode) return
        error = null
        // 先记住当前模式停留的页面，再切到另一个模式上次的页面
        rememberModeScreen()
        appMode = mode
        val target = if (mode == AppMode.NOVEL) lastNovelScreen else lastComicScreen
        // 目标页必须属于要切换的模式，否则回各自首页（防止把小说书架带到漫画模式）
        val safe = when (mode) {
            AppMode.NOVEL ->
                if (isNovelScreen(target) || target == Screen.Settings) target else Screen.NovelBrowse
            AppMode.COMIC ->
                if (!isNovelScreen(target)) target else Screen.Browse
        }
        // 重启后小说正文没缓存，直接进阅读器会是空白：回搜索页
        this.screen = if (safe is Screen.NovelReader && novel.content.isBlank()) Screen.NovelBrowse else safe
    }

    /** 已安装的书源规则（内置笔趣阁 + 用户导入）。 */

    /** 当前书源（规则驱动）。 */
    val novelSource: com.zycomic.app.novel.NovelSource get() = novel.source


    /** 内置书源（笔趣阁 + 打包的推荐源）排在前面，用户导入的排后面。 */
    private fun mergePresetRules(stored: List<com.zycomic.app.novel.NovelRule>): List<com.zycomic.app.novel.NovelRule> {
        val presets = loadPresetRules()
        val names = presets.map { it.name }.toSet()
        return presets + stored.filterNot { it.name in names }
    }

    /** 读取打包在资源里的推荐书源（第三方源可能失效，可在列表里切换/删除）。 */
    private fun loadPresetRules(): List<com.zycomic.app.novel.NovelRule> {
        val builtin = com.zycomic.app.novel.BUILTIN_BQG_RULE.copy(builtin = true)
        val extra = runCatching {
            val stream = javaClass.getResourceAsStream("/novel_sources_presets.json")
                ?: return@runCatching emptyList()
            val text = stream.bufferedReader().use { it.readText() }
            com.zycomic.app.novel.NovelRuleJson.decodeFromString<List<com.zycomic.app.novel.NovelRule>>(text)
        }.getOrDefault(emptyList())
        return listOf(builtin) + extra.map { it.copy(builtin = true) }
    }



    /** 按 mangaId 找书名：书架/历史/本地库/下载元信息依次兜底。 */
    fun mangaTitleOf(mangaId: String): String {
        apply {
            shelfItems.firstOrNull { it.mangaId == mangaId }?.title?.takeIf { it.isNotBlank() }?.let { return it }
            recentItems.firstOrNull { it.mangaId == mangaId }?.title?.takeIf { it.isNotBlank() }?.let { return it }
            localItems.firstOrNull { it.id == mangaId }?.name?.takeIf { it.isNotBlank() }?.let { return it }
            rank.firstOrNull { it.id == mangaId }?.name?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    // ==================== 漫画已读章节 ====================

    /** mangaId → 已读章节 id 集合。 */
    var chapterReadMap by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set

    fun isChapterRead(mangaId: String, chapterId: String): Boolean =
        chapterReadMap[mangaId]?.contains(chapterId) == true

    fun markChapterRead(mangaId: String, chapterId: String) {
        if (mangaId.isBlank() || chapterId.isBlank()) return
        if (isChapterRead(mangaId, chapterId)) return
        val current = chapterReadMap[mangaId].orEmpty()
        chapterReadMap = chapterReadMap + (mangaId to (current + chapterId))
        persistChapterRead()
    }

    fun toggleChapterRead(mangaId: String, chapterId: String) {
        val current = chapterReadMap[mangaId].orEmpty()
        chapterReadMap = if (chapterId in current) {
            chapterReadMap + (mangaId to (current - chapterId))
        } else {
            chapterReadMap + (mangaId to (current + chapterId))
        }
        persistChapterRead()
    }

    private fun persistChapterRead() {
        runCatching {
            store.putState(KEY_CHAPTER_READ, com.zycomic.app.novel.NovelRuleJson.encodeToString(chapterReadMap))
        }
    }

    // ==================== 章节标题人工覆写 ====================

    /** "mangaId|chapterId" → 用户改过的标题（用于纠正「把卷命名成话」这类脏数据）。 */
    var chapterTitleOverrides by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    private fun overrideKey(mangaId: String, chapterId: String) = "$mangaId|$chapterId"

    fun chapterTitleOverride(mangaId: String, chapterId: String): String? =
        chapterTitleOverrides[overrideKey(mangaId, chapterId)]

    fun setChapterTitleOverride(mangaId: String, chapterId: String, title: String) {
        if (mangaId.isBlank() || chapterId.isBlank()) return
        val key = overrideKey(mangaId, chapterId)
        chapterTitleOverrides = if (title.isBlank()) {
            chapterTitleOverrides - key
        } else {
            chapterTitleOverrides + (key to title.trim())
        }
        runCatching {
            store.putState(
                KEY_CHAPTER_TITLES,
                com.zycomic.app.novel.NovelRuleJson.encodeToString(chapterTitleOverrides),
            )
        }
        showNotice(if (title.isBlank()) "已恢复原始标题" else "已改为「${title.trim()}」")
    }

    // ==================== 漫画书签 / 笔记 ====================

    var bookmarks by mutableStateOf<List<Bookmark>>(emptyList())
        private set

    fun bookmarkFor(mangaId: String, chapterId: String, page: Int): Bookmark? =
        bookmarks.firstOrNull { it.mangaId == mangaId && it.chapterId == chapterId && it.page == page }

    fun toggleBookmark(reader: Screen.Reader, page: Int): Boolean {
        val existing = bookmarkFor(reader.mangaId, reader.chapterId, page)
        if (existing != null) {
            bookmarks = bookmarks.filterNot { it.id == existing.id }
            persistBookmarks()
            showNotice("已取消书签")
            return false
        }
        val bookmark = Bookmark(
            id = "${reader.mangaId}_${reader.chapterId}_$page",
            mangaId = reader.mangaId,
            mangaTitle = reader.mangaTitle,
            coverUrl = reader.coverUrl,
            chapterId = reader.chapterId,
            chapterName = reader.chapterName,
            page = page,
            createdAt = System.currentTimeMillis(),
        )
        bookmarks = listOf(bookmark) + bookmarks
        persistBookmarks()
        showNotice("已加书签：${reader.chapterName} p.${page + 1}")
        return true
    }

    fun updateBookmarkNote(id: String, note: String) {
        bookmarks = bookmarks.map { if (it.id == id) it.copy(note = note) else it }
        persistBookmarks()
    }

    fun removeBookmark(id: String) {
        bookmarks = bookmarks.filterNot { it.id == id }
        persistBookmarks()
    }

    private fun persistBookmarks() {
        runCatching { store.putState(KEY_BOOKMARKS, com.zycomic.app.novel.NovelRuleJson.encodeToString(bookmarks)) }
    }

    /** 从书签跳到阅读器对应章节/页。 */
    suspend fun openBookmark(bookmark: Bookmark) {
        openChapter(
            mangaId = bookmark.mangaId,
            mangaTitle = bookmark.mangaTitle,
            coverUrl = bookmark.coverUrl,
            chapterId = bookmark.chapterId,
            chapterName = bookmark.chapterName,
            startPage = bookmark.page,
        )
    }

    // ==================== 小说阅读进度 ====================






    // ==================== 小说书签 ====================








    // ==================== 小说离线缓存 ====================


    /** 缓存变化计数：书架卡片据此刷新「已缓存」显示。 */

    /** 因限流暂停后，是否在后台自动续传。 */

    /** 上次缓存是否因限流中断（用于后台续传）。 */


    /** 已缓存的章节下标（目录里标「已缓存」）。 */


    /** 缓存进度数值（进度条用，避免每次重组都去扫磁盘）。 */

    /** 缓存整本时同时抓几章（默认 4）。 */










    /** 浏览页（推荐/分类）列表。 */
    /** 浏览页空态提示（书源不支持浏览等）。 */

    /** 当前书源的分类。 */
    val novelCategories: List<com.zycomic.app.novel.NovelCategory>
        get() = (novelSource as? com.zycomic.app.novel.BrowsableNovelSource)?.categories.orEmpty()


    /** 小说阅读字号（sp）。 */

    /** 行高倍数。 */

    /** 左右页边距（dp）。 */

    /** 背景主题。 */

    /** 是否用宋体（否则黑体）。 */

    /** 打开同名章节时要恢复的滚动比例（0f..1f）。 */











    /** 阅读器里上一章/下一章。 */


    /** 当前章节可用的备用图源（图片 404/超时时换域名重试）。 */
    var readerImageHosts by mutableStateOf<List<String>>(emptyList())
        private set

    var readerCommand by mutableStateOf<ReaderCommandEvent?>(null)
        private set

    private var readerCommandSeq = 0

    fun sendReaderCommand(command: ReaderCommand) {
        readerCommandSeq++
        readerCommand = ReaderCommandEvent(command, readerCommandSeq)
    }

    fun consumeReaderCommand() {
        readerCommand = null
    }

    /** 分页模式是否为从右到左（日漫方向）。 */
    var rtl by mutableStateOf(false)
        private set

    /** 主题。 */
    var themeMode by mutableStateOf(ThemeMode.DARK)


    /** 强调色（主色）。 */
    var accentTheme by mutableStateOf(AccentTheme.PINK)
        private set
    /** 每排显示几个；0 表示按窗口宽度自适应。 */

    /** 磨砂（亚克力）背景；仅 Windows 生效，失败自动忽略。 */
    var frostedGlass by mutableStateOf(false)
        private set


    /** 自定义背景图（本地路径）；空串表示不用。 */
    var backgroundImage by mutableStateOf("")
        private set
    /** 自定义强调色（#RRGGBB）；非空时优先于预设。 */

    /** 背景蒙版强度（0~100）：越高背景越暗、文字越清楚。 */
    var backgroundDim by mutableStateOf(55)
        private set

    fun switchBackgroundDim(value: Int) {
        val clamped = value.coerceIn(0, 100)
        if (clamped == backgroundDim) return
        backgroundDim = clamped
        runCatching { store.putState(KEY_BACKGROUND_DIM, clamped.toString()) }
    }

    /** 自增触发重新截取磨砂背景（窗口移动后手动刷新）。 */

    /** 界面里点「退出」时置 true，由 Main 负责真正退出。 */
    var exitRequested by mutableStateOf(false)
        private set

    /** 自增触发把窗口拉到前台（托盘菜单用）。 */
    var windowFocusTick by mutableStateOf(0)
        private set

    /** 自增触发把窗口位置重置到屏幕左上角（托盘菜单没法显示中文，放到应用内菜单）。 */
    var windowResetTick by mutableStateOf(0)

    /** 上次选择的窗口预设：custom / phone / big。 */
    var windowPreset by mutableStateOf("custom")
        private set

    /** 手机比例窗口请求计数。 */
    var windowPhoneTick by mutableStateOf(0)
        private set

    fun requestPhoneWindow() {
        windowPhoneTick++
        windowPreset = "phone"
        runCatching { store.putState(KEY_WINDOW_PRESET, "phone") }
        showNotice("已切换为手机比例窗口（若当前没变化，重启后生效）")
    }

    fun requestResetWindow() {
        windowResetTick++
        windowPreset = "big"
        runCatching { store.putState(KEY_WINDOW_PRESET, "big") }
        showNotice("已恢复大窗口（若当前没变化，重启后生效）")
    }

    /** 用户手动改过窗口大小后，预设失效，按 custom 恢复。 */
    fun markWindowCustom() {
        if (windowPreset != "custom") {
            windowPreset = "custom"
            runCatching { store.putState(KEY_WINDOW_PRESET, "custom") }
        }
    }

    fun requestFocusWindow() {
        windowFocusTick++
    }

    fun requestExit() {
        exitRequested = true
    }
    var frostedRefreshTick by mutableStateOf(0)
        private set

    fun refreshFrostedBackdrop() {
        frostedRefreshTick++
    }

    /** 系统级模糊是否真的生效（Win11 材质/亚克力）；false 时用应用内磨砂兜底。 */
    var osBlurActive by mutableStateOf(false)
        private set

    fun updateOsBlurActive(active: Boolean) {
        osBlurActive = active
    }
    var customAccent by mutableStateOf("")
        private set
    var gridColumns by mutableStateOf(0)


    /** 网格 / 列表显示。 */
    var viewMode by mutableStateOf(ViewMode.GRID)
        private set
    /** 书名显示位置。 */
    var titlePlace by mutableStateOf(GridTitlePlace.BELOW)

    /** 手动指定图源：漫蛙。 */
    fun selectManwaImage(host: String) {
        val value = host.trim()
        if (value.isEmpty()) return
        link.planManwaImage = value
        manwaImageHost = value
        runCatching { store.putState(KEY_PLAN_MANWA_IMAGE, value) }
        showNotice("漫蛙图源已切换：$value")
    }

    /** 手动指定图源：JM。 */
    fun selectJmImage(host: String) {
        val value = host.trim()
        if (value.isEmpty()) return
        link.planJmImage = value
        jmImageHost = value
        runCatching { store.putState(KEY_PLAN_JM_IMAGE, value) }
        showNotice("JM 图源已切换：$value")
    }

    /** 手动指定图源：哔咔。 */
    fun selectPicacgImage(host: String) {
        val value = host.trim()
        if (value.isEmpty()) return
        link.planPicacgImage = value
        link.picacgImageHost = value
        runCatching { store.putState(KEY_PLAN_PICACG_IMAGE, value) }
        showNotice("哔咔图源已切换：$value")
    }

    /** 书名是否完整显示（否则最多两行 + 省略号）。 */
    var titleFull by mutableStateOf(false)
        private set

    /** 设置页的一次性提示（如"已导出"）。 */
    var notice by mutableStateOf("")
        private set

    fun showNotice(message: String) {
        notice = message
    }

    /** 清掉提示文字（提示条关闭时用）。 */
    fun clearNotice() {
        notice = ""
    }

    /** 漫画搜索历史（最近在前，最多 20 条）。 */
    var comicSearchHistory by mutableStateOf<List<String>>(emptyList())
        private set

    /** 小说搜索历史，和漫画完全分开。 */

    /** 当前模式对应的搜索历史（顶栏搜索框用）。 */
    val searchHistory: List<String>
        get() = if (appMode == AppMode.NOVEL) novel.searchHistory else comicSearchHistory

    /** 全局代理地址（空串表示直连）。 */
    var proxyUrl by mutableStateOf("")
        private set

    /** 扩展商店的索引（懒加载）。 */
    var extensions by mutableStateOf<List<com.zycomic.app.ext.ExtensionEntry>>(emptyList())
        private set

    var extensionsLoading by mutableStateOf(false)
        private set

    var extensionsError by mutableStateOf("")
        private set

    /** 已安装扩展的包名关键词，用来显示「已安装 / 可更新」。 */
    var installedExtensionKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 已安装扩展的本地版本号（包名关键词 → 版本），按版本号比较决定按钮写「更新」还是「重装」。 */
    var installedExtensionVersions by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** 同时下载的章节数（1..8）。 */
    var downloadConcurrency by mutableStateOf(2)
        private set

    fun switchDownloadConcurrency(value: Int) {
        downloadConcurrency = value.coerceIn(1, 8)
        downloads.setConcurrency(downloadConcurrency)
        runCatching { store.putState(KEY_DOWNLOAD_CONCURRENCY, downloadConcurrency.toString()) }
        showNotice("下载并发：$downloadConcurrency 章")
    }

    /** 待弹出的系统通知（下载完成等）；Main 消费后清空。 */
    var osNotice by mutableStateOf<String?>(null)
        private set

    fun clearOsNotice() {
        osNotice = null
    }

    /** 正在安装的包名（按钮显示进度用）。 */
    var installingExtension by mutableStateOf("")
        private set

    /** 自增触发顶栏搜索框聚焦（Ctrl+F 用）。 */
    var searchFocusTick by mutableStateOf(0)
        private set

    fun requestSearchFocus() {
        searchFocusTick++
    }

    /**
     * Ctrl+R：刷新当前页内容。
     *
     * 浏览页重新加载、搜索页重跑关键词、小说浏览页重新拉列表；阅读器/详情页不打断阅读。
     */
    fun requestRefresh() {
        val current = screen
        backgroundScope.launch {
            when (current) {
                Screen.Browse -> refreshBrowse()
                Screen.Search -> if (lastKeyword.isNotBlank()) search(lastKeyword) else refreshBrowse()
                Screen.NovelBrowse -> novel.loadNovelBrowse(novel.browseUrl, novel.browseTitle)
                else -> Unit
            }
        }
    }

    /**
     * 历史版本共用一份搜索历史，导致小说搜索词混进漫画列表。
     * 这里做一次性迁移：能匹配到小说书架/小说书签标题的条目挪到小说历史。
     */
    private fun migrateMixedSearchHistory() {
        val done = runCatching { store.getState(KEY_SEARCH_HISTORY_MIGRATED) }.getOrNull() == "1"
        if (done) return
        runCatching {
            val novelTitles = buildList {
                store.shelf().filter { it.source.equals("novel", ignoreCase = true) }
                    .forEach { add(it.title) }
                novel.bookmarks.forEach { add(it.mangaTitle) }
            }.filter { it.isNotBlank() }.distinct()
            if (novelTitles.isEmpty()) {
                store.putState(KEY_SEARCH_HISTORY_MIGRATED, "1")
                return@runCatching
            }
            val moved = comicSearchHistory.filter { entry ->
                novelTitles.any { title -> title.contains(entry) || entry.contains(title) }
            }
            if (moved.isNotEmpty()) {
                comicSearchHistory = comicSearchHistory - moved.toSet()
                novel.searchHistory = (moved + novel.searchHistory).distinct().take(SEARCH_HISTORY_LIMIT)
                store.putState(KEY_SEARCH_HISTORY, comicSearchHistory.joinToString("\n"))
                store.putState(KEY_SEARCH_HISTORY_NOVEL, novel.searchHistory.joinToString("\n"))
            }
            store.putState(KEY_SEARCH_HISTORY_MIGRATED, "1")
        }
    }

    private fun loadSearchHistory() {
        comicSearchHistory = readHistory(KEY_SEARCH_HISTORY)
        novel.searchHistory = readHistory(KEY_SEARCH_HISTORY_NOVEL)
    }

    private fun readHistory(key: String): List<String> = runCatching { store.getState(key) }.getOrNull()
        ?.split("\n")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.take(SEARCH_HISTORY_LIMIT)
        ?: emptyList()

    private fun persistSearchHistory(list: List<String>) {
        val key = if (appMode == AppMode.NOVEL) KEY_SEARCH_HISTORY_NOVEL else KEY_SEARCH_HISTORY
        runCatching { store.putState(key, list.joinToString("\n")) }
    }

    /** 记录一次搜索（去重后放最前，只写当前模式）。 */
    fun recordSearchHistory(keyword: String) {
        val current = searchHistory
        val next = pushSearchHistory(current, keyword, SEARCH_HISTORY_LIMIT)
        if (next == current) return
        if (appMode == AppMode.NOVEL) novel.searchHistory = next else comicSearchHistory = next
        persistSearchHistory(next)
    }

    fun removeSearchHistory(keyword: String) {
        val current = searchHistory
        val next = current - keyword
        if (next == current) return
        if (appMode == AppMode.NOVEL) novel.searchHistory = next else comicSearchHistory = next
        persistSearchHistory(next)
    }

    fun clearSearchHistory() {
        if (searchHistory.isEmpty()) return
        if (appMode == AppMode.NOVEL) novel.searchHistory = emptyList() else comicSearchHistory = emptyList()
        persistSearchHistory(emptyList())
    }
    /** 阅读统计。 */
    var readStats by mutableStateOf(ReadStats())
        private set

    /** 书架分类。 */
    var categories by mutableStateOf<List<com.zycomic.app.storage.ShelfCategory>>(emptyList())
        private set

    /** 当前筛选的分类；null = 全部，0 = 未分类。 */
    var selectedCategory by mutableStateOf<Long?>(null)
        private set

    /** 设置页的存储统计。 */
    var stats by mutableStateOf(StorageStats())
        private set

    /**
     * 书架里「隐藏」的漫画 id（隐身显示）。
     *
     * 隐藏的书仍在书架原位，但封面不下载、书名与进度都显示成占位；
     * 要看到真名必须输入隐藏口令（重启后重新上锁）。
     */
    var hiddenShelfIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 本次会话是否已解锁隐藏（重启后回到锁定）。 */
    var shelfHideUnlocked by mutableStateOf(false)
        private set

    /** 是否已设置隐藏口令（口令用本机密钥加密后落库）。 */
    var hasShelfHidePassword by mutableStateOf(false)
        private set

    /** 待隐藏的漫画 id：还没设口令时挂起，等弹「设置隐藏口令」框（设好后自动隐藏）。 */
    var pendingHideIds by mutableStateOf<List<String>?>(null)
        private set

    /** 是否要弹「输入隐藏口令」框（任何页面点到被隐藏的书都会走这里）。 */
    var shelfHideUnlockPrompt by mutableStateOf(false)
        private set

    /** 阅读模式，持久化在 app_state.reader_mode。 */
    var readerMode by mutableStateOf(ReaderMode.WEBTOON)
        private set

    var extensionLanguagePrefs by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    init {
        link.attach(store, clock, ::showNotice)
        restoreManwaAccount()
        refreshLibrary()
        maybeAutoSignIn()
        shelfSort = when (runCatching { store.getState(KEY_SHELF_SORT) }.getOrNull()) {
            "last_read" -> ShelfSort.LAST_READ
            "title" -> ShelfSort.TITLE
            else -> ShelfSort.ADDED
        }
        shelfDisplay = if (runCatching { store.getState(KEY_SHELF_DISPLAY) }.getOrNull() == "grid") {
            ShelfDisplay.GRID
        } else {
            ShelfDisplay.LIST
        }
        hiddenShelfIds = runCatching {
            store.getState(KEY_SHELF_HIDDEN)?.let { raw ->
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<Set<String>>(raw)
            }
        }.getOrNull().orEmpty()
        hasShelfHidePassword = storedShelfHidePassword() != null
        localRoot = runCatching { store.getState(KEY_LOCAL_ROOT) }.getOrNull().orEmpty()
        activePluginId = runCatching { store.getState(KEY_ACTIVE_PLUGIN) }.getOrNull().orEmpty()
        runCatching { applyPendingExtensions() }
        runCatching { reloadPlugins() }
        doublePage = runCatching { store.getState(KEY_DOUBLE_PAGE) }.getOrNull() == "1"
        rtl = runCatching { store.getState(KEY_RTL) }.getOrNull() == "1"
        gridColumns = runCatching { store.getState(KEY_GRID_COLUMNS)?.toIntOrNull() }.getOrNull()
            ?.coerceIn(0, 12) ?: 0
        viewMode = if (runCatching { store.getState(KEY_VIEW_MODE) }.getOrNull() == "list") ViewMode.LIST else ViewMode.GRID
        link.planManwa = runCatching { store.getState(KEY_PLAN_MANWA) }.getOrNull().orEmpty()
        link.planJm = runCatching { store.getState(KEY_PLAN_JM) }.getOrNull().orEmpty()
        link.planPicacg = runCatching { store.getState(KEY_PLAN_PICACG) }.getOrNull().orEmpty()
        link.planManwaImage = runCatching { store.getState(KEY_PLAN_MANWA_IMAGE) }.getOrNull().orEmpty()
        link.loadProbeHistory(store)
        novel.loadFrom(store)
        novel.rules = mergePresetRules(novel.rules)
        novel.activeRuleIndex = novel.activeRuleIndex
            .coerceIn(0, (novel.rules.size - 1).coerceAtLeast(0))
        windowPreset = runCatching { store.getState(KEY_WINDOW_PRESET) }.getOrNull().orEmpty().ifBlank { "custom" }
        extensionLanguagePrefs = runCatching {
            store.getState(KEY_EXTENSION_LANGS).orEmpty()
                .split("\n")
                .mapNotNull { line ->
                    val k = line.substringBefore('=').trim().lowercase()
                    val v = line.substringAfter('=', "").trim()
                    if (k.isBlank() || v.isBlank()) null else k to v
                }
                .toMap()
        }.getOrDefault(emptyMap())
        chapterTitleOverrides = runCatching {
            store.getState(KEY_CHAPTER_TITLES)?.let { raw ->
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<Map<String, String>>(raw)
            }
        }.getOrNull().orEmpty()
        chapterReadMap = runCatching {
            store.getState(KEY_CHAPTER_READ)?.let { raw ->
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<Map<String, Set<String>>>(raw)
            }
        }.getOrNull().orEmpty()
        bookmarks = runCatching {
            store.getState(KEY_BOOKMARKS)?.let { raw ->
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<List<Bookmark>>(raw)
            }
        }.getOrNull().orEmpty()
        downloadConcurrency = runCatching { store.getState(KEY_DOWNLOAD_CONCURRENCY)?.toIntOrNull() }
            .getOrNull()?.coerceIn(1, 8) ?: 2
        downloads.setConcurrency(downloadConcurrency)
        novel.cacheConcurrency = runCatching { store.getState(KEY_NOVEL_CACHE_CONCURRENCY)?.toIntOrNull() }
            .getOrNull()?.coerceIn(1, 8) ?: 2
        novel.cacheAutoResume = runCatching { store.getState(KEY_NOVEL_CACHE_AUTO_RESUME) }.getOrNull() != "0"
        readerBrightness = runCatching { store.getState(KEY_READER_BRIGHTNESS)?.toIntOrNull() }.getOrNull()?.coerceIn(20, 100) ?: 100
        readerCropBorders = runCatching { store.getState(KEY_READER_CROP) }.getOrNull() == "1"
        readerPreloadChapter = runCatching { store.getState(KEY_READER_PRELOAD) }.getOrNull() != "0"
        readerPreloadNextChapter = runCatching { store.getState(KEY_READER_PRELOAD_NEXT) }.getOrNull() != "0"
        readerPrefetchConcurrency = runCatching { store.getState(KEY_READER_PRELOAD_CONCURRENCY)?.toIntOrNull() }
            .getOrNull()?.coerceIn(READER_PREFETCH_CONCURRENCY_MIN, READER_PREFETCH_CONCURRENCY_MAX)
            ?: READER_PREFETCH_CONCURRENCY_DEFAULT
        // 数字越界按夹取处理，非数字/读取失败回退默认档
        readerAutoScrollSpeed = runCatching { store.getState(KEY_READER_AUTO_SCROLL_SPEED)?.toIntOrNull() }
            .getOrNull()?.let { clampAutoScrollSpeed(it) }
            ?: AUTO_SCROLL_SPEED_DEFAULT
        nextChapterPrefetchPages = runCatching { store.getState(KEY_READER_PRELOAD_PAGES)?.toIntOrNull() }
            .getOrNull()?.coerceIn(NEXT_PREFETCH_PAGES_MIN, NEXT_PREFETCH_PAGES_MAX)
            ?: NEXT_PREFETCH_PAGES_DEFAULT
        readerZoom = runCatching { store.getState(KEY_READER_ZOOM)?.toFloatOrNull() }.getOrNull()
            ?.takeIf { !it.isNaN() }
            ?.coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
            ?: READER_ZOOM_DEFAULT
        readerFilter = runCatching {
            ReaderFilter.valueOf(store.getState(KEY_READER_FILTER).orEmpty())
        }.getOrDefault(ReaderFilter.NORMAL)
        readerPageAnimation = runCatching { store.getState(KEY_READER_PAGE_ANIMATION) }.getOrNull() != "0"
        readerTapLeft = runCatching { store.getState(KEY_READER_TAP_LEFT) }.getOrNull()
            ?.let { raw -> runCatching { TapZoneAction.valueOf(raw) }.getOrNull() }
            ?: TapZoneAction.PREV
        readerTapCenter = runCatching { store.getState(KEY_READER_TAP_CENTER) }.getOrNull()
            ?.let { raw -> runCatching { TapZoneAction.valueOf(raw) }.getOrNull() }
            ?: TapZoneAction.NONE
        readerTapRight = runCatching { store.getState(KEY_READER_TAP_RIGHT) }.getOrNull()
            ?.let { raw -> runCatching { TapZoneAction.valueOf(raw) }.getOrNull() }
            ?: TapZoneAction.NEXT
        autoUpdateHours = runCatching { store.getState(KEY_AUTO_UPDATE_HOURS)?.toIntOrNull() }.getOrNull() ?: 0
        lastUpdateCheckAt = runCatching { store.getState(KEY_LAST_UPDATE_CHECK)?.toLongOrNull() }.getOrNull() ?: 0L
        // 图片磁盘缓存：启动时清理过期/超量文件
        runCatching { com.zycomic.app.desktop.ui.ImageDiskCache.trim() }
        // 小说缓存限流后自动续传：每 5 分钟试一次
        backgroundScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5 * 60 * 1000L)
                if (novel.cacheAutoResume && novel.cacheRateLimited && !novel.cacheRunning && novel.info != null) {
                    runCatching { novel.cacheWholeNovel() }
                }
            }
        }

        // 定时检查更新：每 10 分钟看一眼是否到点
        backgroundScope.launch {
            while (true) {
                kotlinx.coroutines.delay(10 * 60 * 1000L)
                val hours = autoUpdateHours
                if (hours <= 0) continue
                val elapsed = System.currentTimeMillis() - lastUpdateCheckAt
                if (elapsed >= hours * 3_600_000L) {
                    runCatching { checkUpdates() }
                }
            }
        }
        link.planJmImage = runCatching { store.getState(KEY_PLAN_JM_IMAGE) }.getOrNull().orEmpty()
        // 哔咔图源优先用配置里的 sources3；没有配置才用内置默认域名
        link.planPicacgImage = runCatching { store.getState(KEY_PLAN_PICACG_IMAGE) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: PICACG_IMAGE_HOST
        link.picacgImageHost = link.planPicacgImage
        maybeRefreshConfigInBackground()
        titlePlace = when (runCatching { store.getState(KEY_TITLE_PLACE) }.getOrNull()) {
            "overlay" -> GridTitlePlace.OVERLAY
            "hidden" -> GridTitlePlace.HIDDEN
            else -> GridTitlePlace.BELOW
        }
        titleFull = runCatching { store.getState(KEY_TITLE_FULL) }.getOrNull() == "1"
        accentTheme = runCatching { store.getState(KEY_ACCENT) }.getOrNull()?.let { runCatching { AccentTheme.valueOf(it.uppercase()) }.getOrNull() } ?: AccentTheme.PINK
        frostedGlass = runCatching { store.getState(KEY_FROSTED) }.getOrNull() == "1"
        backgroundImage = runCatching { store.getState(KEY_BACKGROUND_IMAGE) }.getOrNull().orEmpty()
        backgroundDim = runCatching { store.getState(KEY_BACKGROUND_DIM)?.toIntOrNull() }.getOrNull() ?: 55
        customAccent = runCatching { store.getState(KEY_CUSTOM_ACCENT) }.getOrNull().orEmpty()
        themeMode = if (runCatching { store.getState(KEY_THEME) }.getOrNull() == "light") {
            ThemeMode.LIGHT
        } else {
            ThemeMode.DARK
        }
        picacgToken = storedPicacgToken()
        picacgEmail = runCatching { store.getState(KEY_PICACG_EMAIL) }.getOrNull().orEmpty()
        loadSearchHistory()
        migrateMixedSearchHistory()
        proxyUrl = runCatching { store.getState(KEY_PROXY) }.getOrNull().orEmpty()
        com.zycomic.app.net.NetProxy.url = proxyUrl
        runCatching { com.zycomic.app.apk.PluginProxyBridge.set(proxyUrl) }
        rememberPicacgPassword = runCatching { store.getState(KEY_PICACG_REMEMBER) }.getOrNull() == "1"
        autoLoginPicacg = runCatching { store.getState(KEY_PICACG_AUTOLOGIN) }.getOrNull() == "1"
        // 平台开关：默认全开；老库没有这些 key 时按启用处理。
        link.loadSwitches(store)
        // 坏数据/全部关闭时至少保留漫蛙
        if (!link.manwaEnabled && !link.jmEnabled && !link.picacgEnabled) link.manwaEnabled = true

        // 需求：每次启动默认回到「漫蛙 · 一般向 · 分类」；
        // 如果用户在启动设置里关掉了漫蛙，则落到第一个启用的平台。
        source = when {
            link.manwaEnabled -> START_SOURCE
            link.jmEnabled -> ContentSource.JM
            else -> ContentSource.PICACG
        }
        manwaMode = START_MANWA_MODE
        manwaGender = START_MANWA_GENDER
        manwaTags = emptyList()
        loadBrowseTabs()
        ensurePicacgCategories()
        link.refreshImageHostGroups()
        readerMode = runCatching { store.getState(KEY_READER_MODE) }.getOrNull()
            ?.let { if (it == "paged") ReaderMode.PAGED else ReaderMode.WEBTOON }
            ?: ReaderMode.WEBTOON

        // 下载完成时给系统通知（托盘气泡）用：记录新完成的任务，由 Main 负责弹出
        downloadScope.launch {
            val notified = mutableSetOf<String>()
            downloads.tasks.collect { list ->
                list.filter { it.state == com.zycomic.app.download.DownloadState.DONE }
                    .filter { notified.add(it.chapterId) }
                    .forEach { task ->
                        osNotice = "《${task.chapterName}》下载完成"
                    }
            }
        }
    }

    /** 上次关闭时的窗口位置与大小；读不到就用默认值。 */
    val windowBounds: WindowBounds
        get() {
            fun read(key: String): Int? = runCatching { store.getState(key)?.toIntOrNull() }.getOrNull()
            return WindowBounds(
                x = read(KEY_WIN_X) ?: -1,
                y = read(KEY_WIN_Y) ?: -1,
                width = read(KEY_WIN_W) ?: 1280,
                height = read(KEY_WIN_H) ?: 880,
                maximized = runCatching { store.getState(KEY_WIN_MAX) == "1" }.getOrDefault(false),
            )
        }

    /** 关闭窗口时保存几何，下次启动恢复。 */
    fun saveWindowBounds(x: Int, y: Int, width: Int, height: Int, maximized: Boolean) {
        runCatching {
            store.putState(KEY_WIN_X, x.toString())
            store.putState(KEY_WIN_Y, y.toString())
            store.putState(KEY_WIN_W, width.coerceAtLeast(640).toString())
            store.putState(KEY_WIN_H, height.coerceAtLeast(480).toString())
            store.putState(KEY_WIN_MAX, if (maximized) "1" else "0")
        }
    }
    fun switchShelfSort(sort: ShelfSort) {
        shelfSort = sort
        runCatching {
            store.putState(
                KEY_SHELF_SORT,
                when (sort) {
                    ShelfSort.LAST_READ -> "last_read"
                    ShelfSort.TITLE -> "title"
                    ShelfSort.ADDED -> "added"
                },
            )
        }
        refreshLibrary()
    }

    fun switchShelfDisplay(display: ShelfDisplay) {
        shelfDisplay = display
        runCatching { store.putState(KEY_SHELF_DISPLAY, if (display == ShelfDisplay.GRID) "grid" else "list") }
    }

    fun switchDoublePage() {
        doublePage = !doublePage
        runCatching { store.putState(KEY_DOUBLE_PAGE, if (doublePage) "1" else "0") }
    }

    fun switchRtl() {
        rtl = !rtl
        runCatching { store.putState(KEY_RTL, if (rtl) "1" else "0") }
    }
    /** 每排几个（0 = 自适应）。 */
    /** 切换网格/列表。 */
    fun switchViewMode(mode: ViewMode) {
        if (mode == viewMode) return
        viewMode = mode
        runCatching { store.putState(KEY_VIEW_MODE, if (mode == ViewMode.LIST) "list" else "grid") }
    }

    fun switchGridColumns(count: Int) {
        val value = count.coerceIn(0, 12)
        if (value == gridColumns) return
        gridColumns = value
        runCatching { store.putState(KEY_GRID_COLUMNS, value.toString()) }
    }

    fun switchTitlePlace(place: GridTitlePlace) {
        if (place == titlePlace) return
        titlePlace = place
        runCatching {
            store.putState(
                KEY_TITLE_PLACE,
                when (place) {
                    GridTitlePlace.OVERLAY -> "overlay"
                    GridTitlePlace.HIDDEN -> "hidden"
                    GridTitlePlace.BELOW -> "below"
                },
            )
        }
    }

    fun switchTitleFull(full: Boolean) {
        if (full == titleFull) return
        titleFull = full
        runCatching { store.putState(KEY_TITLE_FULL, if (full) "1" else "0") }
    }

    /** 切换强调色。 */

    /** 开关磨砂背景（Windows 亚克力）。 */

    /** 设置/清除自定义背景图（传空串清除）。 */
    fun switchBackgroundImage(path: String) {
        val value = path.trim()
        backgroundImage = value
        runCatching { store.putState(KEY_BACKGROUND_IMAGE, value) }
    }
    fun switchFrostedGlass(enabled: Boolean) {
        if (enabled == frostedGlass) return
        frostedGlass = enabled
        runCatching { store.putState(KEY_FROSTED, if (enabled) "1" else "0") }
    }

    /** 自定义强调色；传空串表示回到预设。 */
    fun switchCustomAccent(hex: String) {
        val value = hex.trim()
        customAccent = value
        runCatching { store.putState(KEY_CUSTOM_ACCENT, value) }
    }
    fun switchAccent(accent: AccentTheme) {
        if (accent == accentTheme) return
        accentTheme = accent
        runCatching { store.putState(KEY_ACCENT, accent.name.lowercase()) }
    }

    fun switchTheme(mode: ThemeMode) {
        themeMode = mode
        runCatching { store.putState(KEY_THEME, if (mode == ThemeMode.LIGHT) "light" else "dark") }
    }

    /** 导出备份文本（调用方负责写文件）。 */
    fun exportBackupText(): String = store.exportBackup()

    /** 导入备份文本，返回条目数。 */
    fun importBackupText(text: String): Int {
        val count = store.importBackup(text)
        refreshLibrary()
        return count
    }

    fun switchReaderMode(mode: ReaderMode) {
        readerMode = mode
        runCatching { store.putState(KEY_READER_MODE, if (mode == ReaderMode.PAGED) "paged" else "webtoon") }
    }

    // ==================== 启动 ====================

    /**
     * 启动测速：只测启用的平台。
     *
     * 24 小时内的快测缓存命中时直接沿用计划线路；否则完整探测并更新缓存。
     * `link.prepareGeneration` 变化会让旧一轮在下一个检查点退出。
     */
    suspend fun prepareRoutes() {
        if (link.preparingRoutes || link.routesReady) return
        link.preparingRoutes = true
        val generation = link.prepareGeneration
        val forceFull = link.forceFullProbe
        link.forceFullProbe = false
        fun cancelled() = generation != link.prepareGeneration

        try {
            val config = routeConfigLoader()
            if (config != null) {
                link.applyPools(config)
                applyConfigMeta(config)
                // 沿用测速选中的 JM 图源；没有才退回配置第一条
                jmImageHost = link.planJmImage.ifBlank { config.sources2.firstOrNull().orEmpty() }
            }
            val manwaPool = link.availableLines
            val jmPool = link.availableLines2
            if (cancelled()) return

            link.routeSteps = STARTUP_PLATFORMS.map { platform ->
                if (isSourceEnabled(platform.source)) PlatformProbe.pending(platform.label)
                else PlatformProbe.disabled(platform.label)
            }

            val enabled = enabledNetworkSources()
            if (enabled.isEmpty()) return

            if (!forceFull && fastProbeCacheFresh(clock())) {
                link.lastProbeWasCached = true
                link.routeSteps = STARTUP_PLATFORMS.map { platform ->
                    if (!isSourceEnabled(platform.source)) {
                        PlatformProbe.disabled(platform.label)
                    } else {
                        val plan = link.planOf(platform.source)
                        PlatformProbe.cached(
                            name = platform.label,
                            picked = plan,
                            image = link.imagePlanOf(platform.source),
                            pickedMs = probeHistoryOf(plan) ?: 0L,
                        )
                    }
                }
                return
            }
            link.lastProbeWasCached = false

            // 漫蛙：只测真正像 API 线路的候选，图源单独测速
            if (isSourceEnabled(ContentSource.MANWA)) {
                if (cancelled()) return
                link.setRouteStep(ContentSource.MANWA, PlatformProbe.pending("漫蛙").copy(note = "测速中…"))
                val results = probeSafely({ platformProber.probeManwa(manwaPool, 6_000) }, emptyList())
                if (cancelled()) return
                val best = results.filter { it.ok }.minByOrNull { it.millis }
                val image = probeImageHostsFor("漫蛙", link.manwaImageCandidates)
                if (best != null) {
                    link.planManwa = best.line
                    runCatching { store.putState(KEY_PLAN_MANWA, best.line) }
                    recordProbeHistory(best.line, best.millis)
                }
                if (image != null) {
                    link.planManwaImage = image.first
                    runCatching { store.putState(KEY_PLAN_MANWA_IMAGE, image.first) }
                }
                link.setRouteStep(
                    ContentSource.MANWA,
                    summarize(
                        name = "漫蛙",
                        results = results,
                        previous = link.planManwa,
                        image = image?.first.orEmpty(),
                        imageFallback = link.planManwaImage,
                    ).copy(total = manwaPool.size, note = probeNote(results, link.planManwa)),
                )
            }

            // JM：/setting 轻量，按历史优先最多测 JM_PROBE_LIMIT 条
            if (isSourceEnabled(ContentSource.JM)) {
                if (cancelled()) return
                link.setRouteStep(ContentSource.JM, PlatformProbe.pending("JM").copy(note = "测速中…"))
                if (jmImageHost.isBlank()) {
                    link.setRouteStep(
                        ContentSource.JM,
                        PlatformProbe(name = "JM", done = true, error = "配置里没有 JM 图源（sources2）"),
                    )
                } else {
                    val candidates = orderedByHistory(jmPool).take(JM_PROBE_LIMIT)
                    val results = probeSafely(
                        { platformProber.probeJm(candidates, jmImageHost, 5_000) },
                        emptyList(),
                    )
                    if (cancelled()) return
                    val best = results.filter { it.ok }.minByOrNull { it.millis }
                    val image = probeImageHostsFor("JM", link.jmImageCandidates)
                    if (best != null) {
                        link.planJm = best.line
                        runCatching { store.putState(KEY_PLAN_JM, best.line) }
                        recordProbeHistory(best.line, best.millis)
                    }
                    if (image != null) {
                        link.planJmImage = image.first
                        runCatching { store.putState(KEY_PLAN_JM_IMAGE, image.first) }
                    }
                    link.setRouteStep(
                        ContentSource.JM,
                        summarize(
                            name = "JM",
                            results = results,
                            previous = link.planJm,
                            image = image?.first.orEmpty(),
                            imageFallback = link.planJmImage,
                        ).copy(total = jmPool.size, note = probeNote(results, link.planJm)),
                    )
                }
            }

            // 哔咔：内置线路池 + 图源候选
            if (isSourceEnabled(ContentSource.PICACG)) {
                if (cancelled()) return
                link.setRouteStep(ContentSource.PICACG, PlatformProbe.pending("哔咔").copy(note = "测速中…"))
                val results = probeSafely({ platformProber.probePicacg(link.picacgLines, 4_000) }, emptyList())
                if (cancelled()) return
                val best = results.filter { it.ok }.minByOrNull { it.millis }
                val image = probeImageHostsFor("哔咔", link.picacgImageCandidates)
                if (best != null) {
                    link.planPicacg = best.line
                    runCatching { store.putState(KEY_PLAN_PICACG, best.line) }
                    recordProbeHistory(best.line, best.millis)
                }
                if (image != null) {
                    link.planPicacgImage = image.first
                    runCatching { store.putState(KEY_PLAN_PICACG_IMAGE, image.first) }
                }
                link.setRouteStep(
                    ContentSource.PICACG,
                    summarize(
                        name = "哔咔",
                        results = results,
                        previous = link.planPicacg,
                        image = image?.first.orEmpty(),
                        imageFallback = link.planPicacgImage,
                    ).copy(total = link.picacgLines.size, note = probeNote(results, link.planPicacg)),
                )
            }

            // 测速选中的图源要立刻进图源池的顺序里（换域名/改写裸 IP 都按它优先）
            if (!cancelled()) link.refreshImageHostGroups()
            if (!cancelled()) markFullProbeDone()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            this.error = "启动测速失败：${error.message ?: error::class.simpleName}"
        } finally {
            if (generation == link.prepareGeneration) {
                link.preparingRoutes = false
                link.routesReady = true
            }
        }
    }

    /**
     * 重置测速轮次，StartupScreen 的 LaunchedEffect 会自动启动新一轮。
     *
     * @param forceFull true = 手动“重新完整测速”，忽略 24 小时快测缓存；
     *                  false = 平台开关变化，允许未变化的平台继续用缓存。
     */
    suspend fun reprobeRoutes(forceFull: Boolean = false) {
        // 已排队的“完整测速”不会被随后的平台开关降级成快测
        link.forceFullProbe = link.forceFullProbe || forceFull
        link.prepareGeneration++
        link.preparingRoutes = false
        link.routesReady = false
        link.lastProbeWasCached = false
        link.routeSteps = STARTUP_PLATFORMS.map { platform ->
            if (isSourceEnabled(platform.source)) PlatformProbe.pending(platform.label)
            else PlatformProbe.disabled(platform.label)
        }
    }

    private suspend fun <T> probeSafely(block: suspend () -> T, fallback: T): T =
        try {
            block()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            fallback
        }

    /**
     * 引导当前源。
     *
     * 只做壳层的事：读配置、刷线路池、清错误、置 busy。至于「这个源该怎么连」
     * （选哪条线路、要不要探测、要不要登录）由各源自己的 [SourceApi.connect] 决定，
     * 这里不再出现 `if (source == ContentSource.X)`。
     */
    suspend fun bootstrap() {
        if (booted) return
        if (source.isNetworkSource() && !isSourceEnabled(source)) {
            val fallback = enabledNetworkSources().firstOrNull()
            if (fallback == null) {
                error = "所有平台都已关闭：请至少启用一个"
                booted = true
                return
            }
            source = fallback
        }
        busy = true
        error = null
        try {
            autoLoginPicacgIfNeeded()
            status = "读取线路配置…"
            val config = RouteConfigLoader.load()
            link.applyPools(config)
            applyConfigMeta(config)
            currentSourceApi.connect(config)?.let { failure -> error = failure; return }
            booted = true
        } catch (e: Throwable) {
            // 注意：协程内部可能抛 Error（不是 Exception），这里一并兜住，避免弹系统错误框
            error = "启动失败：${e.message ?: e::class.simpleName}"
        } finally {
            busy = false
            status = ""
        }
    }

    /**
     * 检查当前源是否已连上。
     * 之前这些地方是 `?: return` 静默返回，用户点了没反应也没提示（启动失败最容易撞到）。
     */


    /**
     * 按需初始化 JM 客户端（不切换当前源）。
     *
     * 线路顺序：配置里的 lines2 → 内置备用线路。
     */
    /**
     * 按需建立漫蛙会话（不切换当前源）。
     *
     * 全局搜索/宇总跳转时当前源可能是 JM，不能靠 `bootstrap()`——它只会连当前源。
     * 线路用测速结果优先，`ResilientManwa` 内部自带逐条换线。
     */
    private suspend fun ensureManwaSession(): Boolean {
        if (session != null) return true
        if (link.availableLines.isEmpty()) {
            runCatching { routeConfigLoader() }.getOrNull()?.let { link.applyPools(it) }
        }
        val pool = link.availableLines
        if (pool.isEmpty()) return false
        val initial = link.planManwa.takeIf { it.isNotBlank() && it in pool } ?: orderedByHistory(pool).firstOrNull() ?: return false
        val client = ResilientManwa(
            lines = pool,
            initialLine = initial,
            onLineChange = { switched ->
                line = switched
                runCatching { store.putState(KEY_LAST_LINE, switched) }
            },
            cookieJar = manwaCookies,
        )
        val ok = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { client.call { it.rank(0, 1) } }
        }.isSuccess
        if (!ok) return false
        session = client
        line = client.currentLine
        link.planManwa = client.currentLine
        runCatching { store.putState(KEY_PLAN_MANWA, client.currentLine) }
        return true
    }

    private suspend fun ensureJmClient(): Boolean {
        if (jm != null) return true
        val host = jmImageHost.takeIf { it.isNotBlank() } ?: runCatching {
            RouteConfigLoader.load().sources2.firstOrNull().orEmpty()
        }.getOrDefault("")
        if (host.isBlank()) return false
        jmImageHost = host

        // 先试测速选中的线路，再按历史顺序试少量候选：
        // 20 条全试一遍会卡几十秒，全局搜索会以为“卡死”。
        val last = runCatching { store.getState(KEY_LAST_LINE2) }.getOrNull()?.takeIf { it.isNotBlank() }
        val lines = (listOfNotNull(link.planJm.takeIf { it.isNotBlank() }) +
            orderedByHistory(routeCandidates(last, link.availableLines2)))
            .distinct()
            .take(ENSURE_CLIENT_TRIES)
        for (candidate in lines) {
            val probe = JmApi({ candidate }, { host }, JmClients.api(6_000))
            if (runCatching { probe.setting() }.isSuccess) {
                jm = JmApi({ candidate }, { host })
                link.planJm = candidate
                runCatching { store.putState(KEY_LAST_LINE2, candidate) }
                return true
            }
        }
        return false
    }

    /** 按需初始化 PicACG 客户端（已登录才有意义）。 */
    private suspend fun ensurePicacgClient(): Boolean {
        if (picacg != null) return true
        val token = picacgToken?.takeIf { it.isNotBlank() } ?: return false
        val lastHost = runCatching { store.getState(KEY_LAST_LINE3) }.getOrNull()?.takeIf { it.isNotBlank() }
        val hosts = (listOfNotNull(link.planPicacg.takeIf { it.isNotBlank() }) +
            routeCandidates(lastHost, link.picacgLines))
            .distinct()
            .take(ENSURE_CLIENT_TRIES)
        for (candidate in hosts) {
            val probe = PicacgApi(baseUrl = { candidate }, token = { token }, client = PicacgClients.api())
            if (runCatching { probe.browse(1) }.isSuccess) {
                picacgHost = candidate
                runCatching { store.putState(KEY_LAST_LINE3, candidate) }
                picacg = PicacgApi(
                    baseUrl = { candidate },
                    token = { token },
                    imageHost = { link.picacgImageHost },
                )
                return true
            }
        }
        return false
    }
    private fun requireClient(): Boolean {
        val target = activeSource()
        val ready = if (target == ContentSource.PLUGIN) activePlugin != null else hasLiveClient(target)
        if (!ready) {
            error = "尚未连接到内容源：请检查网络，或到「设置」里换一条线路"
        }
        return ready
    }

    /**
     * 确保某个源已有可用连接。
     *
     * 全局搜索可能从 JM 跳到漫蛙的条目：这时不能只切 UI 上的来源，
     * 还得把这个源自己的客户端连上，否则详情/章节会打到错误的源上。
     */
    private suspend fun ensureSourceReady(target: ContentSource): Boolean = when (target) {
        ContentSource.LOCAL -> true
        ContentSource.PLUGIN -> {
            if (plugins.isEmpty()) reloadPlugins()
            activePlugin != null
        }
        ContentSource.MANWA -> ensureManwaSession()
        ContentSource.JM -> ensureJmClient()
        ContentSource.PICACG -> {
            autoLoginPicacgIfNeeded()
            ensurePicacgClient()
        }
    }
    /** 上次静默测速时间，避免抖动时反复全量测速。 */
    private var lastSilentProbeAt = 0L

    /**
     * 静默重测漫蛙线路：不切回启动界面、不重置 link.routesReady。
     * 返回是否成功选中并连上一条新线路。
     */
    private suspend fun silentReprobeManwa(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!force && now - lastSilentProbeAt < 10_000L) return false
        lastSilentProbeAt = now
        val pool = orderedByHistory(link.availableLines).take(24)
        if (pool.isEmpty()) return false
        status = "线路抖动，正在重新测速…"
        val probe = runCatching { RouteSelector.pickFastest(pool, 5_000) }.getOrNull()
        status = ""
        if (probe == null) return false
        link.planManwa = probe.line
        runCatching { store.putState(KEY_PLAN_MANWA, probe.line) }
        recordProbeHistory(probe.line, probe.millis)
        connect(probe.line)
        runCatching { store.putState(KEY_LAST_LINE, probe.line) }
        return true
    }

    /** 漫蛙请求：线路层已重试 3 次；仍失败时静默重测一次再重试。 */
    private suspend fun <T> manwaCall(block: suspend (com.zycomic.app.net.ManwaApi) -> T): T {
        val first = session ?: error("尚未连接内容源：请检查网络，或到「设置」里换一条线路")
        return try {
            first.call(block)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            silentReprobeManwa(force = true)
            val retry = session
            if (retry == null || retry === first) throw error
            retry.call(block)
        }
    }

    /** JM 请求：失败换一条 JM 线路重试一次。 */
    private suspend fun <T> jmCall(block: suspend (com.zycomic.app.net.JmApi) -> T): T {
        val first = jm ?: error("JM 尚未连接")
        return try {
            block(first)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            val alternative = orderedByHistory(link.availableLines2)
                .firstOrNull { it != link.planJm && it.isNotBlank() } ?: throw error
            val rebuilt = com.zycomic.app.net.JmApi({ alternative }, { jmImageHost }, com.zycomic.app.net.JmClients.api(10_000))
            jm = rebuilt
            link.planJm = alternative
            runCatching { store.putState(KEY_PLAN_JM, alternative) }
            block(rebuilt)
        }
    }

    /** 网络类错误（抖动、断连、超时）值得重新测速后重试。 */
    private fun isNetworkFailure(error: Throwable?): Boolean {
        if (error == null) return false
        val text = (error.message ?: "") + " " + error::class.simpleName.orEmpty()
        return listOf("reset", "timeout", "timed out", "Connection", "Broken pipe", "EOF", "unreachable")
            .any { text.contains(it, ignoreCase = true) }
    }

    // ==================== 内容源适配器 ====================
    //
    // 五个源各自实现 SourceApi，AppState 只认接口，不再写 if (source == ...) 分支。
    // 新增一个源 = 新增一个 adapter + 注册到 sourceApiOf()，其余方法零改动。

    private val sourceApis: Map<ContentSource, SourceApi> by lazy {
        mapOf(
            ContentSource.MANWA to ManwaSourceApi(),
            ContentSource.JM to JmSourceApi(),
            ContentSource.PICACG to PicacgSourceApi(),
            ContentSource.LOCAL to LocalSourceApi(),
            ContentSource.PLUGIN to PluginSourceApi(),
        )
    }

    private fun sourceApiOf(target: ContentSource): SourceApi = sourceApis[target] ?: sourceApis.getValue(ContentSource.MANWA)

    /** 测试用：拿到某个源的接口实现。 */
    internal fun apiForTest(target: ContentSource): SourceApi = sourceApiOf(target)

    /** 测试用：当前生效的来源（含全局搜索的临时覆盖）。 */
    internal fun currentSourceIdForTest(): ContentSource = currentSourceApi.id

    /** 测试用：直接设置来源覆盖，模拟全局搜索跳转。 */
    internal fun overrideSourceForTest(target: ContentSource?): ContentSource? {
        overrideSource = target
        return overrideSource
    }

    /** 测试用：读取来源覆盖（null = 没有覆盖）。 */
    internal fun overrideValueForTest(): ContentSource? = overrideSource

    /** 测试用：注入「配置里出现了未知字段」的状态。 */
    internal fun configUnknownFieldsForTest(fields: List<String>) {
        configUnknownFields = fields
    }

    /** 测试用：直接注入漫蛙登录态与签到结果（真实登录要联网）。 */
    internal fun manwaStateForTest(
        user: com.zycomic.app.net.ManwaUser?,
        welfare: ManwaWelfareData? = null,
        signDate: String = "",
    ) {
        manwaUser = user
        manwaWelfare = welfare
        manwaSignDate = signDate
    }

    /** 当前源的动作集合。 */
    private val currentSourceApi: SourceApi get() = sourceApiOf(activeSource())

    /** 章节标题覆盖（用户改过章节名时用修改后的）。 */
    private fun applyChapterOverrides(mangaId: String, list: List<Chapter>): List<Chapter> = list.map { ch ->
        val custom = chapterTitleOverride(mangaId, ch.id)
        if (custom.isNullOrBlank()) ch else ch.copy(name = custom)
    }

    private fun noSession(): SourceException =
        SourceException("尚未连接到内容源：请检查网络，或到「设置」里换一条线路")

    /** 漫蛙：分类/排行榜、搜索、详情、章节、取图。 */
    private inner class ManwaSourceApi : SourceApi {
        override val id = ContentSource.MANWA

        override suspend fun connect(config: com.zycomic.app.net.RemoteRouteConfig): String? {
            val manwaPool = link.availableLines
            pinnedLine = runCatching { store.getState(KEY_PINNED_LINE) }.getOrNull()?.takeIf { it.isNotBlank() }
            // 启动测速已经把最优线路算好了（link.planManwa 缓存），这里直接用；
            // 只有缓存为空（测速全失败）时才现场测一次。
            val pinned = pinnedLine
            var fastest = if (pinned != null) {
                val probe = RouteSelector.probe(listOf(pinned), 4_000).firstOrNull()
                if (probe?.ok == true) {
                    status = "使用固定线路…"
                    probe
                } else {
                    status = "固定线路不可用，自动选最快…"
                    showNotice("固定线路不可用（${pinned.removePrefix("https://")}），已临时自动切换")
                    RouteSelector.pickFastest(manwaPool, 6_000)
                }
            } else {
                val cached = link.planManwa.takeIf { it.isNotBlank() }
                if (cached != null) {
                    status = "使用测速结果…"
                    com.zycomic.app.net.LineProbe(cached, true, 0, "")
                } else {
                    status = "自动选最快线路（${manwaPool.size} 条）…"
                    RouteSelector.pickFastest(manwaPool, 6_000)
                }
            }
            // 缓存线路失效：清掉缓存并重测一次
            if (fastest == null && link.planManwa.isNotBlank()) {
                showNotice("缓存线路已失效，正在重新测速…")
                link.planManwa = ""
                runCatching { store.putState(KEY_PLAN_MANWA, "") }
                fastest = RouteSelector.pickFastest(manwaPool, 6_000)
                if (fastest != null) {
                    link.planManwa = fastest.line
                    runCatching { store.putState(KEY_PLAN_MANWA, fastest.line) }
                }
            }
            val chosen = fastest ?: return "所有线路都不可用。请检查网络，或在设置里点「重新测速全部线路」。"
            connect(chosen.line)
            runCatching { store.putState(KEY_LAST_LINE, chosen.line) }
            status = "加载排行榜…"
            loadRank()
            return null
        }

        override suspend fun browse(page: Int, type: Int): SourcePage {
            val session = session ?: throw noSession()
            if (manwaMode == ManwaMode.CLASSES) {
                val gender = manwaGender
                val area = manwaArea
                val end = manwaEnd
                val order = manwaOrder
                val tag = com.zycomic.app.net.ManwaTags.toQuery(manwaTags)
                var response = runCatching { session.call { it.classes(page, gender, tag, area, end, st = order) } }
                if (response.isFailure && isNetworkFailure(response.exceptionOrNull())) {
                    // 线路抖了：静默重测后重试一次（不切启动界面）
                    silentReprobeManwa()
                    val retrySession = session
                    if (retrySession != null) {
                        response = runCatching { retrySession.call { it.classes(page, gender, tag, area, end, st = order) } }
                    }
                }
                val result = response.getOrElse {
                    throw SourceException("分类加载失败：${it.message ?: it::class.simpleName}")
                }
                val items = result.data?.list.orEmpty().distinctBy { it.id }
                return SourcePage(items, items.isNotEmpty())
            }
            val response = runCatching { manwaCall { it.rank(type, page) } }
                .getOrElse { throw SourceException("排行榜加载失败：${it.message ?: it::class.simpleName}") }
            val list = response.data?.list.orEmpty().distinctBy { it.id }
            return SourcePage(list, list.isNotEmpty())
        }

        override suspend fun search(keyword: String, page: Int): SourcePage {
            if (keyword.isBlank()) return SourcePage(emptyList(), false)
            session ?: throw noSession()
            val response = runCatching { manwaCall { it.search(keyword, page) } }
                .getOrElse { throw SourceException("搜索失败：${it.message ?: it::class.simpleName}") }
            val list = response.data?.list.orEmpty().distinctBy { it.id }
            val hint = if (list.isEmpty() && page == 1) "「$keyword」在漫蛙没有结果，试试顶栏的「全局」" else null
            return SourcePage(list, list.isNotEmpty(), hint)
        }

        override suspend fun detail(manga: Manga, requireChapters: Boolean): Manga? {
            if (session == null) return null
            val found = runCatching { manwaCall { it.detail(manga.id) } }.getOrNull()?.data ?: return null
            if (requireChapters && found.chapterList.isEmpty()) return null
            return found.copy(chapterList = normalizedChapters(applyChapterOverrides(manga.id, found.chapterList)))
        }

        override suspend fun chapters(mangaId: String): List<Chapter> {
            if (session == null) return emptyList()
            return runCatching { manwaCall { it.detail(mangaId) } }
                .getOrNull()
                ?.data
                ?.chapterList
                .orEmpty()
        }

        override suspend fun pages(manga: Manga, chapter: Chapter): SourceChapterPages {
            if (session == null) return SourceChapterPages(emptyList())
            val content = runCatching { manwaCall { it.chapters(chapter.id) } }.getOrNull()?.data
                ?: return SourceChapterPages(emptyList())
            val host = resolveManwaImageHost(content)
            // 记录本章可用的备用图源：图片 404/超时时换域名重试
            readerImageHosts = buildList {
                listOfNotNull(host).forEach { add(it) }
                content.currentImgDomain?.takeIf { it.isNotBlank() }?.let { add(it) }
                content.imgDomains?.let { addAll(it) }
            }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            // 站点的 prev/next 没有时会给 0 / 空串，别把它当成合法章节
            fun neighborId(raw: String?): String? =
                raw?.trim()?.takeIf { it.isNotBlank() && it != "0" && it != chapter.id }
            return SourceChapterPages(
                urls = ChapterUrls.pages(content, host),
                chapterName = content.name,
                prevChapterId = neighborId(content.prev),
                nextChapterId = neighborId(content.next),
            )
        }
    }

    /** 禁漫：推荐/分类/连载/周更、搜索、详情、章节、取图。 */
    private inner class JmSourceApi : SourceApi {
        override val id = ContentSource.JM

        override suspend fun connect(config: com.zycomic.app.net.RemoteRouteConfig): String? {
            val jmPool = link.availableLines2
            // JM 源：线路与图源都来自配置的 lines2 / sources2
            jmImageHost = link.planJmImage.ifBlank { config.sources2.firstOrNull().orEmpty() }
            if (jmImageHost.isBlank()) return "配置里没有 JM 图源域名（sources2）"

            // 优先用启动测速缓存；失效才现场重新测（命中 2 条即停）
            suspend fun probeJmBest(): String? {
                val probes = mutableListOf<Pair<String, Long>>()
                for (candidate in jmPool.take(JM_PROBE_LIMIT)) {
                    val started = System.currentTimeMillis()
                    val ok = runCatching {
                        JmApi({ candidate }, { jmImageHost }, JmClients.api(4_000)).setting()
                    }.isSuccess
                    if (ok) {
                        probes += candidate to (System.currentTimeMillis() - started)
                        if (probes.size >= 2) break
                    }
                }
                return probes.minByOrNull { it.second }?.first
            }

            status = if (link.planJm.isNotBlank()) "使用测速结果…" else "自动选最快 JM 线路（${jmPool.size} 条）…"
            var jmChosen: String? = link.planJm.takeIf { it.isNotBlank() } ?: probeJmBest()
            if (jmChosen == null && link.planJm.isNotBlank()) {
                // 缓存失效：清掉缓存重测一次
                link.planJm = ""
                runCatching { store.putState(KEY_PLAN_JM, "") }
                showNotice("JM 缓存线路失效，正在重新测速…")
                status = "重新测速 JM（${jmPool.size} 条）…"
                jmChosen = probeJmBest()
                if (jmChosen != null) link.setPlan(ContentSource.JM, jmChosen)
            }
            val chosen = jmChosen ?: return "所有 JM 线路都不可用（已重新测速仍失败）"
            line = chosen
            jm = JmApi({ chosen }, { jmImageHost })
            runCatching { store.putState(KEY_LAST_LINE2, chosen) }
            booted = true
            // 必须主动加载一次：否则切到 JM 后浏览页是空的，要点一下分类才有内容
            status = "加载 JM 推荐…"
            loadRank()
            return null
        }

        override suspend fun browse(page: Int, type: Int): SourcePage {
            val client = jm ?: throw noSession()
            val items = runCatching {
                when (jmMode) {
                    JmBrowseMode.PROMOTE -> client.promote(page)
                    JmBrowseMode.CATEGORY -> client.categories(page, jmCategory.ifBlank { "doujin" }, jmOrder)
                    JmBrowseMode.SERIALIZATION -> client.serialization(page, jmDay)
                    JmBrowseMode.WEEK -> {
                        // 从标签页恢复时可能只有「周更」模式、没有期号：先补一次期号列表
                        val id = jmWeekId.ifBlank {
                            if (jmWeeks.isEmpty()) {
                                jmWeeks = runCatching { client.weeks() }.getOrDefault(emptyList())
                            }
                            jmWeeks.firstOrNull()?.id.orEmpty().also { jmWeekId = it }
                        }
                        client.weekFilter(page, id)
                    }
                }
            }.getOrElse { throw SourceException("JM 浏览加载失败：${it.message ?: it::class.simpleName}") }
            val mapped = items.map { item ->
                Manga(id = item.id, name = item.name, author = item.author, picx = client.coverUrl(item.id))
            }.distinctBy { it.id }
            return SourcePage(mapped, items.isNotEmpty())
        }

        override suspend fun search(keyword: String, page: Int): SourcePage {
            if (keyword.isBlank()) return SourcePage(emptyList(), false)
            val client = jm ?: throw noSession()
            val items = runCatching { jmSearchWithFallback(client, keyword, page) }
                .getOrElse { throw SourceException("JM 搜索失败：${it.message ?: it::class.simpleName}") }
            val mapped = items.map { item ->
                Manga(id = item.id, name = item.name, author = item.author, picx = client.coverUrl(item.id))
            }.distinctBy { it.id }
            return SourcePage(mapped, items.isNotEmpty())
        }

        override suspend fun detail(manga: Manga, requireChapters: Boolean): Manga? {
            val client = jm ?: return null
            val album = runCatching { client.album(manga.id) }.getOrNull() ?: return null
            // JM 对已下架/不存在的作品会返回占位专辑，名字就是那句提示
            if (album.name.contains("不存在") || album.name.contains("下架")) return null
            if (requireChapters && album.chapters.isEmpty()) return null
            return Manga(
                id = album.id,
                name = album.name,
                author = album.author,
                text = album.description,
                picx = client.coverUrl(album.id),
                tags = album.tags.map { tag -> TagItem(name = tag) },
                chapterList = normalizedChapters(applyChapterOverrides(manga.id, album.chapters.map { chapter ->
                    Chapter(id = chapter.id, name = chapter.name, sort = chapter.sort)
                })),
            )
        }

        override suspend fun chapters(mangaId: String): List<Chapter> {
            val client = jm ?: return emptyList()
            return runCatching { client.album(mangaId) }.getOrNull()
                ?.chapters
                ?.map { Chapter(id = it.id, name = it.name, sort = it.sort) }
                .orEmpty()
        }

        override suspend fun pages(manga: Manga, chapter: Chapter): SourceChapterPages {
            val client = jm ?: return SourceChapterPages(emptyList())
            val urls = runCatching { client.chapterImages(chapter.id) }.getOrDefault(emptyList())
            readerImageHosts = listOfNotNull(jmImageHost.takeIf { it.isNotBlank() }) +
                link.jmImageCandidates.map { it.trim().removePrefix("https://").removePrefix("http://") }
            return SourceChapterPages(urls)
        }
    }

    /** 哔咔：排行榜/分类、搜索、详情、章节、取图（需要登录）。 */
    private inner class PicacgSourceApi : SourceApi {
        override val id = ContentSource.PICACG

        override suspend fun connect(config: com.zycomic.app.net.RemoteRouteConfig): String? {
            // 线路固定为内置池，逐条探测
            status = if (link.planPicacg.isNotBlank()) "使用测速结果…" else "探测 PicACG 线路（${link.picacgLines.size} 条）…"
            // 探测只判断「服务器有没有响应」，不用假账号走登录接口：
            // 登录接口对无效账号也会返回错误 JSON，容易被误判成不可用。
            val chosen = if (link.planPicacg.isNotBlank()) {
                link.planPicacg
            } else {
                val picacgProbes = mutableListOf<Pair<String, Long>>()
                for (candidate in link.picacgLines) {
                    val started = System.currentTimeMillis()
                    val reachable = runCatching {
                        PicacgApi(
                            baseUrl = { candidate },
                            token = { "" },
                            imageHost = { link.picacgImageHost },
                            client = PicacgClients.api(callTimeoutMs = 4_000),
                        ).probe()
                    }.getOrDefault(false)
                    if (reachable) picacgProbes += candidate to (System.currentTimeMillis() - started)
                }
                picacgProbes.minByOrNull { it.second }?.first
            } ?: return "所有 PicACG 线路都不可用（${link.picacgLines.size} 条都探测失败）：检查网络或稍后再试"

            line = chosen
            runCatching { store.putState(KEY_LAST_LINE3, chosen) }
            // 写回测速缓存：下次进哔咔直接用，不再重测
            if (link.planPicacg != chosen) link.setPlan(ContentSource.PICACG, chosen)
            picacg = PicacgApi(baseUrl = { chosen }, token = { picacgToken }, imageHost = { link.picacgImageHost })
            booted = true
            // token 可能已过期：先试一次浏览，失败且开了自动登录就重登
            if (picacgLoggedIn) {
                val tokenOk = runCatching { picacg!!.browse(1) }.isSuccess
                if (!tokenOk) autoLoginPicacgIfNeeded(force = true)
            }
            if (picacgCategories.isEmpty()) ensurePicacgCategories()
            if (!picacgLoggedIn) return "PicACG 需要先登录：请到「设置」里填写账号"
            status = "加载 PicACG 列表…"
            loadRank()
            return null
        }

        override suspend fun browse(page: Int, type: Int): SourcePage {
            val client = picacg ?: throw SourceException("PicACG 尚未初始化，请到设置里登录")
            if (!picacgLoggedIn) throw SourceException("PicACG 需要先登录：请到「设置」里填写账号")
            val comics = runCatching {
                client.browse(page = page, sort = "dd", category = picacgCategory.ifBlank { null })
            }.getOrElse {
                throw SourceException("PicACG 浏览失败：${it.message ?: it::class.simpleName}（可在设置里点「测试连接」查看详情）")
            }
            val mapped = comics.map(::toPicacgManga).distinctBy { it.id }
            return SourcePage(mapped, comics.isNotEmpty())
        }

        override suspend fun search(keyword: String, page: Int): SourcePage {
            if (keyword.isBlank()) return SourcePage(emptyList(), false)
            val client = picacg ?: throw SourceException("PicACG 尚未初始化，请到设置里登录")
            if (!picacgLoggedIn) throw SourceException("PicACG 需要先登录：请到「设置」里填写账号")
            val comics = runCatching { client.search(keyword, page) }.getOrElse {
                throw SourceException("PicACG 搜索失败：${it.message ?: it::class.simpleName}")
            }
            val mapped = comics.map(::toPicacgManga).distinctBy { it.id }
            return SourcePage(mapped, comics.isNotEmpty())
        }

        override suspend fun detail(manga: Manga, requireChapters: Boolean): Manga? {
            val client = picacg ?: return null
            val comic = runCatching { client.detail(manga.id) }.getOrNull() ?: return null
            if (requireChapters && comic.episodes.isEmpty()) return null
            comic.episodes.forEach { ep -> picacgChapterIndex[ep.id] = comic.id to ep.order }
            return toPicacgManga(comic).copy(
                chapterList = normalizedChapters(applyChapterOverrides(manga.id, comic.episodes.map { ep ->
                    Chapter(id = ep.id, name = ep.title, sort = ep.order)
                })),
            )
        }

        override suspend fun chapters(mangaId: String): List<Chapter> {
            val client = picacg ?: return emptyList()
            return runCatching { client.detail(mangaId) }.getOrNull()
                ?.episodes
                ?.map { ep ->
                    picacgChapterIndex[ep.id] = mangaId to ep.order
                    Chapter(id = ep.id, name = ep.title, sort = ep.order)
                }
                .orEmpty()
        }

        override suspend fun pages(manga: Manga, chapter: Chapter): SourceChapterPages {
            val client = picacg ?: return SourceChapterPages(emptyList())
            val target = resolvePicacgChapter(manga.id, chapter.id)
                ?: throw SourceException("找不到该章节对应的序号，无法取图")
            val urls = runCatching { client.pages(target.first, target.second) }.getOrDefault(emptyList())
            readerImageHosts = listOf(link.picacgImageHost) + link.picacgImageCandidates
            return SourceChapterPages(urls)
        }
    }

    /** 本地漫画：一次给全，不联网。 */
    private inner class LocalSourceApi : SourceApi {
        override val id = ContentSource.LOCAL

        override val supportsDownload: Boolean get() = false

        override suspend fun connect(config: com.zycomic.app.net.RemoteRouteConfig): String? {
            rescanLocal()
            booted = true
            return if (localRoot.isBlank()) "还没有选择本地目录：请到「设置」里选择漫画文件夹" else null
        }

        override suspend fun refreshOffline(): Boolean {
            rescanLocal()
            return true
        }

        override suspend fun browse(page: Int, type: Int): SourcePage {
            if (localItems.isEmpty()) rescanLocal()
            val hint = if (localRoot.isBlank()) "还没有选择本地目录：请到「设置」里选择漫画文件夹" else null
            return SourcePage(localItems, false, hint)
        }

        override suspend fun search(keyword: String, page: Int): SourcePage {
            if (keyword.isBlank()) return SourcePage(emptyList(), false)
            return SourcePage(localItems.filter { it.name.contains(keyword, ignoreCase = true) }, false)
        }

        override suspend fun detail(manga: Manga, requireChapters: Boolean): Manga? =
            localItems.firstOrNull { it.id == manga.id }?.copy(chapterList = localChapters(manga.id))

        override suspend fun chapters(mangaId: String): List<Chapter> = localChapters(mangaId)

        override suspend fun pages(manga: Manga, chapter: Chapter): SourceChapterPages {
            readerImageHosts = emptyList()
            return SourceChapterPages(localPages(manga.id))
        }
    }

    /** JVM 插件源（把 keiyoushi 扩展包一层）。 */
    private inner class PluginSourceApi : SourceApi {
        override val id = ContentSource.PLUGIN

        override suspend fun connect(config: com.zycomic.app.net.RemoteRouteConfig): String? {
            if (plugins.isEmpty()) reloadPlugins()
            if (activePlugin == null) {
                booted = true
                return "没有可用的插件源：把 jar 放进插件目录后到设置里重新加载"
            }
            booted = true
            loadRank()
            return null
        }

        override suspend fun refreshOffline(): Boolean {
            reloadPlugins()
            resetListState()
            loadRank()
            return true
        }

        private fun plugin(): com.zycomic.app.plugin.DesktopSource =
            activePlugin ?: throw SourceException("没有可用的插件源：把 jar 放进插件目录后到设置里重新加载")

        override suspend fun browse(page: Int, type: Int): SourcePage {
            val plugin = plugin()
            val items = runCatching { plugin.browse(page) }.getOrElse {
                throw SourceException(
                    "插件浏览失败：${it.message ?: it::class.simpleName}" +
                        "（该源服务器可能被屏蔽，可到 设置 → 网络 配置代理后重试）",
                )
            }
            return SourcePage(items.map(::toPluginManga).distinctBy { it.id }, items.isNotEmpty())
        }

        override suspend fun search(keyword: String, page: Int): SourcePage {
            if (keyword.isBlank()) return SourcePage(emptyList(), false)
            val plugin = plugin()
            val items = runCatching { plugin.search(keyword, page) }.getOrDefault(emptyList())
            return SourcePage(items.map(::toPluginManga).distinctBy { it.id }, false)
        }

        override suspend fun detail(manga: Manga, requireChapters: Boolean): Manga? {
            val plugin = activePlugin ?: return null
            val found = runCatching { plugin.detail(manga.id) }.getOrNull() ?: return null
            val chapters = runCatching { plugin.chapters(manga.id) }.getOrDefault(emptyList())
            return toPluginManga(found).copy(
                chapterList = normalizedChapters(applyChapterOverrides(manga.id, chapters.map {
                    Chapter(id = it.id, name = it.name, sort = it.order)
                })),
            )
        }

        override suspend fun chapters(mangaId: String): List<Chapter> {
            val plugin = activePlugin ?: return emptyList()
            return runCatching { plugin.chapters(mangaId) }
                .getOrDefault(emptyList())
                .map { Chapter(id = it.id, name = it.name, sort = it.order) }
        }

        override suspend fun pages(manga: Manga, chapter: Chapter): SourceChapterPages {
            val plugin = plugin()
            val outcome = runCatching { plugin.pages(chapter.id) }
            val urls = outcome.getOrDefault(emptyList())
            if (urls.isEmpty()) {
                val detail = outcome.exceptionOrNull()?.let { "${it::class.simpleName}: ${it.message}" }
                throw SourceException(
                    if (detail != null) {
                        "插件取图失败（${plugin.name}）：$detail"
                    } else {
                        "插件返回 0 张图片（${plugin.name}）：该章节可能是 VIP/付费章节，或插件需要登录"
                    },
                )
            }
            return SourceChapterPages(urls)
        }
    }

    // ==================== 列表 ====================

    /**
     * 加载浏览页一页。
     *
     * 不再按源分支：所有源都通过 [SourceApi.browse] 给出一页结果，
     * 这里只负责翻页状态、loading 与错误提示。
     *
     * @param type 0 人气 / 1 新番 / 2 完结（仅漫蛙排行榜使用）
     * @param loadMore 追加下一页而不是重载
     */
    suspend fun loadRank(type: Int = 0, loadMore: Boolean = false) {
        // 浏览列表永远属于「当前源」：全局搜索留下的来源覆盖在这里必须失效
        clearOverrideSource()
        val api = currentSourceApi
        if (loadMore) loadingMore = true else busy = true
        error = null
        try {
            val page = if (loadMore) rankPage + 1 else 1
            val result = api.browse(page, type)
            rank = if (loadMore) {
                (rank + result.items).distinctBy { it.id }
            } else {
                result.items.distinctBy { it.id }
            }
            rankPage = page
            rankHasMore = result.hasMore
            result.error?.takeIf { it.isNotBlank() }?.let { error = it }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            error = e.message ?: "加载失败：${e::class.simpleName}"
        } finally {
            busy = false
            loadingMore = false
        }
    }
    /**
     * 按作者搜索：跨源（漫蛙/JM/哔咔）查这个作者名。
     *
     * 之前是「按当前源普通搜索」，作者只在 JM 有、当前源是漫蛙时就搜不到，
     * 看起来像"点了没反应"。现在明确走全局搜索，并在结果页标注是作者搜索。
     */
    suspend fun searchAuthor(author: String) {
        val keyword = author.trim()
        if (keyword.isEmpty()) return
        globalSearch(keyword, author = keyword)
    }

    /**
     * 搜索一页。
     *
     * 不再按源分支：所有源都通过 [SourceApi.search] 返回一页结果，
     * 这里统一处理历史、翻页、空结果提示与页面跳转。
     */
    suspend fun search(keyword: String, loadMore: Boolean = false) {
        clearOverrideSource()
        if (keyword.isNotBlank() && !loadMore) {
            recordSearchHistory(keyword)
            searchBoxText = keyword
            // 新词沿用旧筛选会直接得到 0 条，多选也是上一批结果里的 id
            searchEndFilter = ""
            searchSort = SearchSort.DEFAULT
            browseSelection = emptySet()
        }
        if (keyword.isBlank()) return
        val api = currentSourceApi
        if (loadMore) loadingMore = true else busy = true
        error = null
        try {
            val page = if (loadMore) searchPage + 1 else 1
            val result = api.search(keyword, page)
            results = if (loadMore) {
                (results + result.items).distinctBy { it.id }
            } else {
                result.items.distinctBy { it.id }
            }
            lastKeyword = keyword
            searchPage = page
            searchHasMore = result.hasMore
            result.error?.takeIf { it.isNotBlank() }?.let { error = it }
            if (screen !is Screen.Search) go(Screen.Search)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            error = e.message ?: "搜索失败：${e::class.simpleName}"
        } finally {
            busy = false
            loadingMore = false
        }
    }

    /** 测试用：直接注入搜索结果，避免联网。 */
    internal fun setSearchResultsForTest(
        items: List<Manga>,
        hasMore: Boolean = false,
        keyword: String = "测试",
        loadingMore: Boolean = false,
    ) {
        results = items
        searchHasMore = hasMore
        lastKeyword = keyword
        this.loadingMore = loadingMore
        if (screen != Screen.Search) root(Screen.Search)
        pruneBrowseSelectionToVisible()
    }

    /**
     * JM 搜索兜底：默认按站点索引搜；没结果时再按作者、标签各试一次。
     *
     * 镜像站的索引不全，某些作者名（如 VOing）在 site 模式下 total=0，
     * 但 author 模式有时能命中。
     */
    private suspend fun jmSearchWithFallback(
        client: JmApi,
        keyword: String,
        page: Int,
        preferredType: String? = null,
    ): List<com.zycomic.app.net.JmListItem> {
        if (preferredType != null) {
            val typed = runCatching { client.search(keyword, page, preferredType) }.getOrNull().orEmpty()
            if (typed.isNotEmpty()) return typed
        }
        val primary = runCatching { client.search(keyword, page) }.getOrNull().orEmpty()
        if (primary.isNotEmpty()) return primary
        for (type in listOf("author", "tag")) {
            val alt = runCatching { client.search(keyword, page, type) }.getOrNull().orEmpty()
            if (alt.isNotEmpty()) return alt
        }
        return emptyList()
    }

    /** 本次会话选中的漫蛙图源域名。 */
    private var manwaImageHost: String? = null

    /** 设置页「重新探测图源」：清掉缓存，下次打开章节时重新选。 */
    var imageHostInfo by mutableStateOf("")
        private set

    fun resetImageHost() {
        manwaImageHost = null
        imageHostInfo = "已清除图源缓存，下次打开章节会重新探测"
    }
    /** 挑一个能连上的图源域名；全挂时退回推荐域名（由 [ChapterUrls] 兜底）。 */
    private suspend fun resolveManwaImageHost(manifest: ChapterContent): String? {
        manwaImageHost?.let { return it }
        val candidates = buildList {
            if (manifest.currentImgDomain.isNotBlank()) add(manifest.currentImgDomain)
            addAll(manifest.imgDomains)
        }
        val picked = ImageHostPicker.pick(candidates)
        if (picked != null) {
            manwaImageHost = picked
            imageHostInfo = "当前图源：$picked"
        }
        return picked
    }
    /** PicACG 的图片接口需要「漫画 id + 话序号」，章节 id 本身不够。 */
    private suspend fun resolvePicacgChapter(mangaId: String, chapterId: String): Pair<String, Int>? {
        picacgChapterIndex[chapterId]?.let { return it }
        val client = picacg ?: return null
        val detail = runCatching { client.detail(mangaId) }.getOrNull() ?: return null
        detail.episodes.forEach { ep -> picacgChapterIndex[ep.id] = detail.id to ep.order }
        return picacgChapterIndex[chapterId]
    }

    /** PicACG 封面：`https://<图源域名>/static/<path>`，path 可能自带 `static/` 前缀。 */
    private fun picacgCoverUrl(path: String): String {
        val value = path.trim()
        if (value.isEmpty()) return ""
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        return "https://$link.picacgImageHost/static/${value.trimStart('/').removePrefix("static/")}"
    }

    private fun toPicacgManga(comic: PicacgComic): Manga = Manga(
        id = comic.id,
        name = comic.title,
        author = comic.author,
        text = comic.description,
        picx = picacgCoverUrl(comic.coverPath),
        tags = comic.categories.map { TagItem(name = it) },
        state = if (comic.finished) "完结" else "连载",
        end = if (comic.finished) "完结" else "连载",
        hits = comic.totalViews,
    )

    /** PicACG 登录：成功后保存 token 与账号，并重新引导。 */
    // 注意：init 里就会读 token，比这里的字段初始化更早，所以不能用 lazy 委托
    private var cachedSecretKey: ByteArray? = null
    private val secretKey: ByteArray
        get() = cachedSecretKey ?: secretKeyProvider().also { cachedSecretKey = it }

    /** 保存（或清除）PicACG 密码；null 表示清除。 */
    private fun savePicacgPassword(plain: String?) {
        runCatching {
            if (plain.isNullOrEmpty()) {
                store.putState(KEY_PICACG_PASSWORD, "")
            } else {
                store.putState(KEY_PICACG_PASSWORD, SecretStore.encrypt(plain, secretKey))
            }
        }
    }

    /** 取出已保存的密码；没有或解不开返回 null。 */
    private fun storedPicacgPassword(): String? {
        val blob = runCatching { store.getState(KEY_PICACG_PASSWORD) }.getOrNull().orEmpty()
        if (blob.isBlank()) return null
        return SecretStore.decrypt(blob, secretKey)
    }

    /** 是否已保存密码（界面用来决定"自动登录"能不能开）。 */
    val hasStoredPicacgPassword: Boolean get() = storedPicacgPassword() != null

    // ==================== 漫蛙账号 ====================

    /** 启动时恢复漫蛙登录态（cookie + 缓存的用户资料 + 上次签到记录）。 */
    private fun restoreManwaAccount() {
        restoreManwaCookies()
        manwaUser = runCatching {
            store.getState(KEY_MANWA_USER)?.takeIf { it.isNotBlank() }?.let {
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<ManwaUser>(it)
            }
        }.getOrNull()
        manwaWelfare = runCatching {
            store.getState(KEY_MANWA_WELFARE)?.takeIf { it.isNotBlank() }?.let {
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<ManwaWelfareData>(it)
            }
        }.getOrNull()
        manwaSignDate = runCatching { store.getState(KEY_MANWA_SIGN_DATE) }.getOrNull().orEmpty()
    }

    private fun persistManwaWelfare() {
        runCatching {
            val data = manwaWelfare
            if (data == null) {
                store.putState(KEY_MANWA_WELFARE, "")
            } else {
                store.putState(KEY_MANWA_WELFARE, com.zycomic.app.novel.NovelRuleJson.encodeToString(data))
            }
            store.putState(KEY_MANWA_SIGN_DATE, manwaSignDate)
        }
    }

    private fun todayIso(): String = java.time.LocalDate.now().toString()

    private fun persistManwaUser() {
        runCatching {
            if (manwaUser == null) {
                store.putState(KEY_MANWA_USER, "")
            } else {
                store.putState(KEY_MANWA_USER, com.zycomic.app.novel.NovelRuleJson.encodeToString(manwaUser!!))
            }
        }
    }

    /**
     * 登录漫蛙。
     *
     * 站点会话靠 cookie（登录后服务端下发 `uid`），所以成功后立刻拉一次 `/users/info` 确认身份，
     * 并把资料缓存到本地——下次启动先显示登录态，再由 [refreshManwaUser] 后台校验。
     */
    suspend fun loginManwa(username: String, password: String): String? {
        val user = username.trim()
        if (user.isBlank() || password.isEmpty()) return "请填写账号和密码"
        if (manwaAccountBusy) return "正在处理，请稍候"
        manwaAccountBusy = true
        error = null
        status = "登录漫蛙…"
        try {
            if (!ensureManwaSession()) return "漫蛙线路不可用，请先到「线路与测速」重新测速"
            val logged = runCatching {
                manwaCall { api ->
                    val account = api.login(user, password)
                    // 登录成功后 cookie 已写入 jar，再确认一次身份
                    val info = api.userInfo()
                    info ?: account
                }
            }.getOrElse { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                return "登录失败：${e.message ?: e::class.simpleName}"
            }
            if (logged.uid.isBlank()) return "登录成功但没拿到账号信息，请稍后重试"
            manwaUser = logged
            persistManwaUser()
            showNotice("已登录漫蛙：${logged.displayName}")
            // 登录顺手补签当天（站点没有单独的签到入口）
            if (!manwaSignedToday) backgroundScope.launch { runCatching { signInManwa(quiet = true) } }
            return null
        } finally {
            manwaAccountBusy = false
            status = ""
        }
    }

    /** 退出漫蛙登录：先让服务端清会话，再清本地 cookie 与资料。 */
    suspend fun logoutManwa() {
        if (manwaAccountBusy) return
        manwaAccountBusy = true
        try {
            runCatching { manwaCall { it.logout() } }
            manwaCookies.clear()
            runCatching { store.putState(KEY_MANWA_COOKIES, "") }
            manwaUser = null
            persistManwaUser()
            // 签到记录属于上一个账号，别留给下一个
            manwaWelfare = null
            manwaSignDate = ""
            persistManwaWelfare()
            showNotice("已退出漫蛙登录")
        } finally {
            manwaAccountBusy = false
        }
    }

    // ==================== 漫蛙收藏同步 ====================

    /** 收藏同步进度/结果（设置页显示）。 */
    var manwaSyncResult by mutableStateOf("")
        private set

    var manwaSyncing by mutableStateOf(false)
        private set

    /**
     * 把站点收藏导入本地书架。
     *
     * 只做「拉回来」，不删除本地已有条目：站点是权威列表，本地可能还有别处来源的书。
     * 已存在（同 mangaId）的跳过，所以可以反复点。
     *
     * @return 新增数量；出错返回 -1（原因写在 [manwaSyncResult]）
     */
    suspend fun importManwaFavorites(maxPages: Int = 3): Int {
        if (!manwaLoggedIn) {
            manwaSyncResult = "请先登录漫蛙账号"
            return -1
        }
        if (manwaSyncing) return 0
        manwaSyncing = true
        manwaSyncResult = "正在同步收藏…"
        try {
            if (!ensureManwaSession()) {
                manwaSyncResult = "漫蛙线路不可用，请先到「线路与测速」重新测速"
                return -1
            }
            var added = 0
            var scanned = 0
            for (page in 1..maxPages) {
                val rows = runCatching { manwaCall { it.favorites(page) } }.getOrElse { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    manwaSyncResult = "同步失败：${e.message ?: e::class.simpleName}"
                    return -1
                }
                if (rows.isEmpty()) break
                rows.forEach { row ->
                    if (row.bookId.isBlank()) return@forEach
                    scanned++
                    if (isOnShelf(row.bookId)) return@forEach
                    store.addToShelf(
                        com.zycomic.app.storage.ShelfItem(
                            mangaId = row.bookId,
                            title = row.bookName,
                            coverUrl = row.bookImg,
                            source = sourceTag(ContentSource.MANWA),
                            knownChapters = 0,
                        ),
                    )
                    added++
                }
                if (rows.size < 20) break
            }
            refreshLibrary()
            manwaSyncResult = if (added == 0) {
                "站点收藏 $scanned 部，本地书架已全部包含"
            } else {
                "已导入 $added 部（站点收藏共 $scanned 部）"
            }
            showNotice(manwaSyncResult)
            return added
        } finally {
            manwaSyncing = false
        }
    }

    /**
     * 把本地书架上的漫蛙漫画同步成站点收藏（单向 add）。
     *
     * 用于「桌面加的书也想在手机上看」；失败逐条收集，不中断整体。
     */
    suspend fun pushManwaFavorites(): Int {
        if (!manwaLoggedIn) {
            manwaSyncResult = "请先登录漫蛙账号"
            return -1
        }
        if (manwaSyncing) return 0
        manwaSyncing = true
        manwaSyncResult = "正在上传书架…"
        try {
            if (!ensureManwaSession()) {
                manwaSyncResult = "漫蛙线路不可用，请先到「线路与测速」重新测速"
                return -1
            }
            val targets = shelfItems.filter { it.source.startsWith("manwa", ignoreCase = true) }
            var ok = 0
            var fail = 0
            targets.forEach { item ->
                val result = runCatching { manwaCall { it.setFavorite(item.mangaId, add = true) } }
                if (result.isSuccess) ok++ else fail++
            }
            manwaSyncResult = buildString {
                append("已上传 $ok 部到站点收藏")
                if (fail > 0) append("，失败 $fail 部")
            }
            showNotice(manwaSyncResult)
            return ok
        } finally {
            manwaSyncing = false
        }
    }

    /**
     * 签到（漫蛙的签到就是调一次 `api/users/welfare`）。
     *
     * @param quiet true = 不弹提示（启动时自动签到用）
     * @return true = 签到成功
     */
    suspend fun signInManwa(quiet: Boolean = false): Boolean {
        if (!manwaLoggedIn) {
            if (!quiet) manwaSyncResult = "请先登录漫蛙账号"
            return false
        }
        if (manwaSigning) return false
        manwaSigning = true
        if (!quiet) manwaSyncResult = "正在签到…"
        try {
            if (!ensureManwaSession()) {
                if (!quiet) manwaSyncResult = "漫蛙线路不可用，请先到「线路与测速」重新测速"
                return false
            }
            val data = runCatching { manwaCall { it.welfare() } }.getOrElse { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (!quiet) manwaSyncResult = "签到失败：${e.message ?: e::class.simpleName}"
                return false
            }
            manwaWelfare = data
            manwaSignDate = todayIso()
            persistManwaWelfare()
            // 积分以签到返回为准，顺带把账号卡片上的数字刷新掉
            if (data.point > 0) {
                manwaUser = manwaUser?.copy(point = data.point)
                persistManwaUser()
            }
            val message = "签到成功：积分 ${data.point} · 连续 ${data.consecutiveSign} 天"
            manwaSyncResult = message
            if (!quiet) showNotice(message)
            return true
        } finally {
            manwaSigning = false
        }
    }

    /** 启动时若今天还没签到，就在后台静默补签一次（失败不影响使用）。 */
    private fun maybeAutoSignIn() {
        if (!manwaLoggedIn || manwaSignedToday) return
        backgroundScope.launch {
            kotlinx.coroutines.delay(3_000)
            runCatching { signInManwa(quiet = true) }
        }
    }

    /**
     * 把站点阅读历史导入本地"继续阅读"。
     *
     * 本地已有记录（哪怕只是打开过详情页）一律不覆盖——本地进度更准；
     * 导入的条目没有章节 id / 页码，点开先到详情页选章节。
     *
     * @return 新增数量；出错返回 -1（原因写在 [manwaSyncResult]）
     */
    suspend fun importManwaHistory(maxPages: Int = 3): Int {
        if (!manwaLoggedIn) {
            manwaSyncResult = "请先登录漫蛙账号"
            return -1
        }
        if (manwaSyncing) return 0
        manwaSyncing = true
        manwaSyncResult = "正在同步历史…"
        try {
            if (!ensureManwaSession()) {
                manwaSyncResult = "漫蛙线路不可用，请先到「线路与测速」重新测速"
                return -1
            }
            var added = 0
            var scanned = 0
            for (page in 1..maxPages) {
                val rows = runCatching { manwaCall { it.history(page) } }.getOrElse { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    manwaSyncResult = "同步失败：${e.message ?: e::class.simpleName}"
                    return -1
                }
                if (rows.isEmpty()) break
                rows.forEach { row ->
                    if (row.bookId.isBlank()) return@forEach
                    scanned++
                    if (store.get(row.bookId) != null) return@forEach
                    runCatching {
                        store.recordProgress(
                            mangaId = row.bookId,
                            title = row.bookName,
                            coverUrl = row.bookImg,
                            chapterId = "",
                            chapterName = row.chapterName,
                            page = 0,
                            total = 0,
                            source = sourceTag(ContentSource.MANWA),
                        )
                    }.onSuccess { added++ }
                }
                if (rows.size < 20) break
            }
            refreshLibrary()
            manwaSyncResult = if (added == 0) {
                "站点历史 $scanned 条，本地都已存在"
            } else {
                "已导入 $added 条历史（站点共 $scanned 条）"
            }
            showNotice(manwaSyncResult)
            return added
        } finally {
            manwaSyncing = false
        }
    }

    /**
     * 校验当前会话是否还有效（设置页「刷新账号」用）。
     *
     * @return true = 已登录且服务端认可
     */
    suspend fun refreshManwaUser(): Boolean {
        if (!manwaLoggedIn) {
            showNotice("还没有登录漫蛙")
            return false
        }
        manwaAccountBusy = true
        try {
            val fresh = runCatching { manwaCall { it.userInfo() } }.getOrNull()
            return if (fresh != null && fresh.uid.isNotBlank()) {
                manwaUser = fresh
                persistManwaUser()
                showNotice("账号状态正常：${fresh.displayName}")
                true
            } else {
                // 会话失效：清掉本地登录态，避免界面一直显示"已登录"
                manwaCookies.clear()
                runCatching { store.putState(KEY_MANWA_COOKIES, "") }
                manwaUser = null
                persistManwaUser()
                manwaWelfare = null
                manwaSignDate = ""
                persistManwaWelfare()
                showNotice("登录已过期，请重新登录")
                false
            }
        } finally {
            manwaAccountBusy = false
        }
    }

    /**
     * 保存（或清除）PicACG token：与密码一样用 AES-GCM 加密落盘。
     *
     * 之前 token 明文存在 `app_state.picacg_token`，用任何 SQLite 工具打开库就能拿走登录态。
     */
    private fun savePicacgToken(token: String?) {
        runCatching {
            if (token.isNullOrBlank()) {
                store.putState(KEY_PICACG_TOKEN, "")
            } else {
                store.putState(KEY_PICACG_TOKEN, SecretStore.encrypt(token, secretKey))
            }
        }
    }

    /** 取出已保存的 token；老版本明文值会自动加密迁移。 */
    private fun storedPicacgToken(): String? {
        val raw = runCatching { store.getState(KEY_PICACG_TOKEN) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return null
        val decrypted = SecretStore.decrypt(raw, secretKey)
        if (decrypted != null) return decrypted
        // 解密失败说明是旧版明文 token：按明文用，并顺手加密写回
        runCatching { savePicacgToken(raw) }
        return raw
    }

    fun switchRememberPicacgPassword(remember: Boolean) {
        rememberPicacgPassword = remember
        runCatching { store.putState(KEY_PICACG_REMEMBER, if (remember) "1" else "0") }
        if (!remember) {
            // 关掉记住密码时一并清掉密文，并强制关闭自动登录
            savePicacgPassword(null)
            switchAutoLoginPicacg(false)
        }
    }

    fun switchAutoLoginPicacg(auto: Boolean) {
        if (auto && !hasStoredPicacgPassword) {
            showNotice("请先勾选「记住密码」并登录一次，才能开启自动登录")
            return
        }
        autoLoginPicacg = auto
        runCatching { store.putState(KEY_PICACG_AUTOLOGIN, if (auto) "1" else "0") }
    }

    /**
     * 启动时自动登录 PicACG。
     *
     * 仅在「开启自动登录 + 已保存密码 + 当前没有 token」时尝试；任一条件不满足直接跳过。
     */
    private suspend fun autoLoginPicacgIfNeeded(force: Boolean = false) {
        if (!autoLoginPicacg) return
        if (picacgLoggedIn && !force) return
        if (force) picacgToken = null
        val email = picacgEmail.trim()
        val password = storedPicacgPassword()
        if (email.isEmpty() || password.isNullOrEmpty()) return

        status = "自动登录 PicACG…"
        for (host in link.picacgLines) {
            val client = PicacgApi(baseUrl = { host }, token = { null }, imageHost = { link.picacgImageHost })
            val token = runCatching { client.login(email, password) }.getOrNull() ?: continue
            picacgToken = token

            savePicacgToken(token)
            picacg = PicacgApi(baseUrl = { host }, token = { token }, imageHost = { link.picacgImageHost })
            runCatching { store.putState(KEY_LAST_LINE3, host) }
            return
        }
        showNotice("PicACG 自动登录失败，请手动重新登录")
    }
    /**
     * 准备哔咔分类。
     *
     * 分类值是**主题标题**（见 [PicacgThemes]），不是 `/categories` 的 `_id`，
     * 所以不需要联网；同时把历史遗留的 id 值清掉，避免一直显示「没有内容」。
     */
    fun ensurePicacgCategories() {
        if (picacgCategories.isEmpty()) {
            picacgCategories = PicacgThemes.titles.map {
                com.zycomic.app.net.PicacgCategory(id = it, title = it)
            }
        }
        if (!PicacgThemes.isValid(picacgCategory)) picacgCategory = ""
    }

    /** 切换哔咔分类并重新加载。 */
    suspend fun selectPicacgCategory(id: String) {
        if (id == picacgCategory) return
        picacgCategory = id
        syncActiveBrowseTab()
        reloadRank()
    }

    /**
     * 应用代理设置并重建所有客户端。
     *
     * 地址支持 `host:port`、`http://host:port`、`socks5://host:port`；空串表示直连。
     */
    /** 扩展目录（APK/JAR 都放这里）。 */
    fun extensionsDir(): java.nio.file.Path = com.zycomic.app.apk.ApkExtensionLoader.defaultDir()

    /**
     * 应用重启后落地 pending\ 里的扩展。
     *
     * Windows 上正在被 classloader 使用的 jar 无法覆盖，所以安装/更新一律先写 pending\，
     * 下次启动（还没装载任何扩展时）再替换；同包名的旧版本一并清掉。
     */
    private fun applyPendingExtensions() {
        val dir = extensionsDir()
        // 先处理「卸载待删」：被 classloader 占用的 jar 只能下次启动删
        runCatching {
            val pendingDels = store.getState(KEY_PENDING_EXTENSION_DELS).orEmpty()
                .split("\n").filter { it.isNotBlank() }
            if (pendingDels.isNotEmpty()) {
                pendingDels.forEach { name ->
                    runCatching { java.nio.file.Files.deleteIfExists(dir.resolve(name)) }
                    runCatching { java.nio.file.Files.deleteIfExists(com.zycomic.app.plugin.PluginLoader.defaultDir().resolve(name)) }
                }
                store.putState(KEY_PENDING_EXTENSION_DELS, "")
            }
        }
        // 更新留下的旧版本：同 key 只保留最新的一个
        runCatching {
            val files = com.zycomic.app.ext.ExtensionMarket.installedFiles(dir)
            files.groupBy { com.zycomic.app.ext.ExtensionMarket.installedKey(it.fileName.toString()).orEmpty().lowercase() }
                .values
                .filter { it.size > 1 }
                .forEach { group ->
                    group.sortedByDescending { f -> runCatching { java.nio.file.Files.getLastModifiedTime(f).toMillis() }.getOrDefault(0L) }
                        .drop(1)
                        .forEach { old -> runCatching { java.nio.file.Files.deleteIfExists(old) } }
                }
        }
        val pending = dir.resolve("pending")
        if (!java.nio.file.Files.isDirectory(pending)) return
        val files = runCatching { java.nio.file.Files.list(pending).use { it.toList() } }.getOrDefault(emptyList())
        files.forEach { file ->
            val name = file.fileName.toString()
            if (name.endsWith(".part")) {
                runCatching { java.nio.file.Files.deleteIfExists(file) }
                return@forEach
            }
            if (!name.endsWith(".jar") && !name.endsWith(".apk")) return@forEach
            runCatching {
                val key = com.zycomic.app.ext.ExtensionMarket.installedKey(name)
                com.zycomic.app.ext.ExtensionMarket.installedFiles(dir).forEach { old ->
                    if (com.zycomic.app.ext.ExtensionMarket.installedKey(old.fileName.toString()) == key) {
                        java.nio.file.Files.deleteIfExists(old)
                    }
                }
                java.nio.file.Files.move(
                    file,
                    dir.resolve(name),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
        }
    }

    /** 已安装扩展的图标地址：优先用索引里的 iconUrl，否则按文件名推出 keiyoushi 图标路径。 */
    fun extensionIconUrl(fileName: String): String {
        val lower = fileName.lowercase()
        if (!lower.endsWith(".jar") && !lower.endsWith(".apk")) return ""
        val base = fileName.dropLast(4)
        val key = base.substringBeforeLast("-v", base)
            .replace(Regex("-\\d{10,}$"), "")
            .substringAfterLast('.')
            .lowercase()
        extensions.firstOrNull { it.pkg.substringAfterLast('.').lowercase() == key }
            ?.iconUrl?.takeIf { it.isNotBlank() }
            ?.let { return it }
        // tachiyomi-zh.yiqiqimanhua-v1.6.1 → src/zh/yiqiqimanhua/...
        val match = Regex("^tachiyomi-([a-z]{2,3}(?:-[a-z]+)?)\\.([a-z0-9]+)", RegexOption.IGNORE_CASE).find(base)
        if (match != null) {
            val lang = match.groupValues[1]
            val pkg = match.groupValues[2]
            return "https://gcore.jsdelivr.net/gh/keiyoushi/extensions-source@main/src/$lang/$pkg/res/mipmap-xhdpi/ic_launcher.png"
        }
        return ""
    }

    /** 卸载一个已加载的插件/扩展文件（设置页每个源后面的「卸载」）。 */
    fun uninstallPluginFile(fileName: String) {
        var deleted = false
        val dirs = listOf(
            com.zycomic.app.plugin.PluginLoader.defaultDir(),
            extensionsDir(),
        )
        dirs.forEach { dir ->
            val file = dir.resolve(fileName)
            if (java.nio.file.Files.exists(file)) {
                val ok = runCatching { java.nio.file.Files.deleteIfExists(file) }.getOrDefault(false)
                if (ok) {
                    deleted = true
                } else {
                    val existing = runCatching { store.getState(KEY_PENDING_EXTENSION_DELS) }.getOrNull().orEmpty()
                    val merged = (existing.split("\n") + fileName).filter { it.isNotBlank() }.distinct()
                    runCatching { store.putState(KEY_PENDING_EXTENSION_DELS, merged.joinToString("\n")) }
                }
            }
        }
        // 先从列表里移除，界面立刻有反馈；再后台重载
        plugins = plugins.filterNot { it.jar == fileName }
        refreshInstalledExtensions()
        runCatching { reloadPlugins() }
        showNotice(if (deleted) "已卸载 $fileName" else "已登记卸载 $fileName，重启应用后彻底删除")
    }

    /** 每个扩展选定的语言（包名关键词 → 语言），未选就是全部。 */

    private fun persistExtensionLanguages() {
        runCatching {
            store.putState(
                KEY_EXTENSION_LANGS,
                extensionLanguagePrefs.entries.joinToString("\n") { "${it.key}=${it.value}" },
            )
        }
    }

    fun setExtensionLanguage(key: String, language: String) {
        val fixed = key.lowercase()
        if (fixed.isBlank()) return
        extensionLanguagePrefs = if (language.isBlank() || language == "all") {
            extensionLanguagePrefs - fixed
        } else {
            extensionLanguagePrefs + (fixed to language)
        }
        persistExtensionLanguages()
        reloadPlugins()
        showNotice(if (language.isBlank() || language == "all") "已改为加载全部语言" else "已设为只加载 $language 源")
    }

    /** 某个扩展文件选定的语言（没选返回空）。 */
    fun extensionLanguageOf(fileName: String): String =
        com.zycomic.app.ext.ExtensionMarket.installedKey(fileName)?.let { extensionLanguagePrefs[it] }.orEmpty()

    /** 刷新「已安装」标记（下载/删除后调用）。 */
    fun refreshInstalledExtensions() {
        installedExtensionKeys = com.zycomic.app.ext.ExtensionMarket.installedKeys(extensionsDir())
        installedExtensionVersions = runCatching {
            com.zycomic.app.ext.ExtensionMarket.installedFiles(extensionsDir())
                .mapNotNull { file ->
                    val name = file.fileName.toString()
                    val key = com.zycomic.app.ext.ExtensionMarket.installedKey(name) ?: return@mapNotNull null
                    val version = com.zycomic.app.ext.ExtensionMarket.installedVersion(name) ?: return@mapNotNull null
                    key to version
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    /** 拉取扩展索引；已拉过就直接刷新本地已装状态。 */
    suspend fun loadExtensions(force: Boolean = false) {
        refreshInstalledExtensions()
        if (extensions.isNotEmpty() && !force) return
        extensionsLoading = true
        extensionsError = ""
        runCatching { com.zycomic.app.ext.ExtensionMarket.fetchIndex() }
            .onSuccess { list ->
                extensions = list.sortedBy { it.name.lowercase() }
                if (list.isEmpty()) extensionsError = "索引为空：仓库结构可能变了"
            }
            .onFailure { extensionsError = "扩展索引加载失败：${it.message ?: it::class.simpleName}（可配置代理后重试）" }
        extensionsLoading = false
    }

    /** 安装/更新一个扩展：下载到扩展目录并重新加载插件源。 */
    suspend fun installExtension(entry: com.zycomic.app.ext.ExtensionEntry) {
        if (installingExtension.isNotBlank()) return
        installingExtension = entry.pkg
        try {
            runCatching { com.zycomic.app.ext.ExtensionMarket.download(entry, extensionsDir()) }
                .onSuccess {
                    // 新文件名不会覆盖正在使用的旧 jar，可以直接重新加载，无需重启
                    refreshInstalledExtensions()
                    reloadPlugins()
                    showNotice("已安装 ${entry.name} ${entry.version}（立即生效）")
                }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "安装失败：${it.message ?: it::class.simpleName}" }
        } finally {
            installingExtension = ""
        }
    }

    /** 卸载：删掉扩展目录里对应的文件。 */
    fun uninstallExtension(entry: com.zycomic.app.ext.ExtensionEntry) {
        val key = entry.pkg.substringAfterLast('.').lowercase()
        val removed = runCatching {
            com.zycomic.app.ext.ExtensionMarket.installedFiles(extensionsDir()).count { file ->
                val name = file.fileName.toString().lowercase()
                if (name.contains(key)) {
                    java.nio.file.Files.deleteIfExists(file)
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(0)
        refreshInstalledExtensions()
        if (removed > 0) {
            showNotice("已删除 ${entry.name}，重启后彻底生效")
            reloadPlugins()
        } else {
            // 文件可能正被 classloader 占用：登记下来，下次启动再删
            val names = com.zycomic.app.ext.ExtensionMarket.installedFiles(extensionsDir())
                .map { it.fileName.toString() }
                .filter { it.lowercase().contains(key) }
            if (names.isNotEmpty()) {
                val existing = runCatching { store.getState(KEY_PENDING_EXTENSION_DELS) }.getOrNull().orEmpty()
                val merged = (existing.split("\n") + names).filter { it.isNotBlank() }.distinct()
                runCatching { store.putState(KEY_PENDING_EXTENSION_DELS, merged.joinToString("\n")) }
                showNotice("已登记卸载 ${entry.name}，重启应用后彻底删除")
            } else {
                showNotice("没找到 ${entry.name} 的安装文件")
            }
        }
    }

    suspend fun applyProxy(raw: String) {
        val text = raw.trim()
        if (!com.zycomic.app.net.NetProxy.isValid(text)) {
            showNotice("代理地址格式不对：$text（示例 127.0.0.1:7890 或 socks5://127.0.0.1:1080）")
            return
        }
        proxyUrl = text
        com.zycomic.app.net.NetProxy.url = text
        runCatching { com.zycomic.app.apk.PluginProxyBridge.set(text) }
        runCatching { store.putState(KEY_PROXY, text) }

        // 客户端是创建时读取代理的，改完要重建：重置会话后重新 bootstrap
        session = null
        jm = null
        picacg = null
        booted = false
        showNotice(if (text.isEmpty()) "已关闭代理（直连）" else "已启用代理：$text")
        bootstrap()
    }

    suspend fun testPicacgConnection() {
        picacgTestResult = "测试中…"
        if (!picacgLoggedIn) {
            picacgTestResult = "尚未登录：请先输入账号密码并点「登录」"
            return
        }
        try {
            if (picacg == null) ensurePicacgClient()
            val client = picacg
            if (client == null) {
                picacgTestResult = "所有线路都连不上（已尝试 ${link.picacgLines.size} 条）"
                return
            }
            val host = (picacgHost ?: line).orEmpty().removePrefix("https://").removePrefix("http://")
            runCatching { client.browse(page = 1, sort = "dd") }
                .onSuccess { list ->
                    picacgTestResult = if (list.isEmpty()) {
                        "连接正常（$host），但首页返回 0 条"
                    } else {
                        "连接正常（$host）：首页 ${list.size} 条"
                    }
                }
                .onFailure {
                    val detail = it.message?.takeIf { m -> m.isNotBlank() } ?: it::class.simpleName.orEmpty()
                    picacgTestResult = "连接失败：$detail"
                }
        } finally {
            status = ""
        }
    }

    suspend fun loginPicacg(email: String, password: String) {
        val client = picacg ?: run {
            error = "PicACG 线路尚未就绪，请返回浏览页重试"
            return
        }
        busy = true
        error = null
        status = "登录 PicACG…"
        try {
            val token = client.login(email.trim(), password)
            picacgToken = token
            picacgEmail = email.trim()
            savePicacgToken(token)
            runCatching { store.putState(KEY_PICACG_EMAIL, email.trim()) }
            savePicacgPassword(if (rememberPicacgPassword) password else null)
            booted = false
            bootstrap()
        } catch (e: Exception) {
            error = "PicACG 登录失败：${e.message ?: e::class.simpleName}"
        } finally {
            busy = false
            status = ""
        }
    }

    /** 退出 PicACG 登录。 */
    fun logoutPicacg() {
        picacgToken = null
        picacgEmail = ""
        runCatching {
            savePicacgToken(null)
            store.putState(KEY_PICACG_EMAIL, "")
        }
        if (link.isActive(ContentSource.PICACG)) {
            rank = emptyList()
            error = "已退出 PicACG 登录"
        }
    }
    /** 切换 JM 分类（空串 = 首页推荐），立即重载第一页。 */
    suspend fun selectJmCategory(slug: String) {
        if (jmCategory == slug) return
        jmCategory = slug
        syncActiveBrowseTab()
        rank = emptyList()
        rankPage = 0
        rankHasMore = true
        loadRank()
    }
    private fun toPluginManga(item: PluginManga): Manga = Manga(
        id = item.id,
        name = item.name,
        author = item.author,
        picx = item.coverUrl,
        text = item.description,
    )
    /** 重新扫描插件目录并加载。 */
    fun reloadPlugins() {
        val result = PluginLoader.load()
        val apkLoaded = mutableListOf<PluginLoader.Loaded>()
        val apkFailures = mutableListOf<PluginLoader.Failure>()

        // APK 扩展：转换 DEX → 加载 → 适配成 DesktopSource，和 JAR 插件并列
        runCatching {
            val (sources, failures) = com.zycomic.app.apk.ApkExtensionLoader.loadDesktopSources(
                dir = com.zycomic.app.apk.ApkExtensionLoader.defaultDir(),
                workDir = com.zycomic.app.apk.ApkExtensionLoader.defaultWorkDir(),
                parent = com.zycomic.app.apk.ApkExtensionLoader::class.java.classLoader,
            )
            sources.forEach { (source, apkName) ->
                val key = com.zycomic.app.ext.ExtensionMarket.installedKey(apkName)
                val want = key?.let { extensionLanguagePrefs[it] }.orEmpty()
                val lang = runCatching { source.language }.getOrDefault("")
                val keep = want.isBlank() || lang.isBlank() || lang.equals(want, ignoreCase = true)
                if (keep) apkLoaded += PluginLoader.Loaded(source, apkName)
            }
            failures.forEach { apkFailures += PluginLoader.Failure(it.apk, it.reason) }
        }.onFailure { e ->
            apkFailures += PluginLoader.Failure("apk", e.message ?: e::class.simpleName.orEmpty())
        }

        // 卸载后文件可能还删不掉（被占用），先把它们从可用列表里排掉
        val pendingDeletes = runCatching { store.getState(KEY_PENDING_EXTENSION_DELS) }.getOrNull().orEmpty()
            .split("\n").filter { it.isNotBlank() }.toSet()
        val visible = apkLoaded.filterNot { it.jar in pendingDeletes }

        plugins = result.loaded + visible
        pluginErrors = result.failures + apkFailures
        if (plugins.none { it.source.id == activePluginId }) {
            activePluginId = plugins.firstOrNull()?.source?.id.orEmpty()
            runCatching { store.putState(KEY_ACTIVE_PLUGIN, activePluginId) }
        }
    }

    /** 选择使用哪个插件源。 */
    suspend fun selectPlugin(id: String) {
        activePluginId = id
        runCatching { store.putState(KEY_ACTIVE_PLUGIN, id) }
        reloadRank()
    }
    /** 设置本地库目录并扫描。 */
    fun useLocalRoot(path: String) {
        localRoot = path
        runCatching { store.putState(KEY_LOCAL_ROOT, path) }
        rescanLocal()
    }

    /** 拖放进来的文件/文件夹：TXT/EPUB 当小说，CBZ/ZIP/CBR 和图片目录当本地漫画。 */
    suspend fun importDroppedPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        var comics = 0
        var novels = 0
        var skipped = 0
        for (raw in paths) {
            val path = runCatching { java.nio.file.Path.of(raw) }.getOrNull()
            if (path == null) {
                skipped++
                continue
            }
            val fileName = path.fileName?.toString().orEmpty()
            val lower = fileName.lowercase()
            when {
                java.nio.file.Files.isDirectory(path) -> {
                    val entries = runCatching { com.zycomic.app.local.LocalLibrary.scan(path) }.getOrDefault(emptyList())
                    if (entries.isEmpty()) skipped++ else {
                        useLocalRoot(raw)
                        comics += entries.size
                    }
                }
                lower.endsWith(".epub") -> {
                    novel.importEpub(raw)
                    novels++
                }
                lower.endsWith(".txt") -> {
                    novel.importTxt(raw)
                    novels++
                }
                lower.endsWith(".cbz") || lower.endsWith(".zip") || lower.endsWith(".cbr") -> {
                    runCatching {
                        val root = localLibraryRoot()
                        java.nio.file.Files.createDirectories(root)
                        val dest = root.resolve(fileName)
                        if (!java.nio.file.Files.exists(dest)) {
                            java.nio.file.Files.copy(path, dest)
                        }
                        if (localRoot.isBlank()) {
                            localRoot = root.toString()
                            runCatching { store.putState(KEY_LOCAL_ROOT, localRoot) }
                        }
                        rescanLocal()
                        comics++
                    }.onFailure { skipped++ }
                }
                else -> skipped++
            }
        }
        showNotice(
            "拖入完成：漫画 $comics 本，小说 $novels 本" +
                if (skipped > 0) "，跳过 $skipped 个" else "",
        )
    }

    private fun localLibraryRoot(): java.nio.file.Path {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) {
            java.nio.file.Path.of(appData, "ZYComic")
        } else {
            java.nio.file.Path.of(System.getProperty("user.home"), ".zycomic")
        }
        return base.resolve("library")
    }

    /** 重新扫描本地库。 */
    fun rescanLocal() {
        if (localRoot.isBlank()) {
            localItems = emptyList()
            return
        }
        val root = java.nio.file.Path.of(localRoot)
        localItems = LocalLibrary.scan(root).map { entry ->
            Manga(
                id = entry.path,
                name = entry.title,
                author = "本地 · ${entry.pageCount} 页",
                picx = LocalLibrary.cover(entry.path, localCacheDir()) ?: "",
                text = "本地文件：${entry.path}",
            )
        }
        rank = localItems
        rankHasMore = false
    }

    private fun localCacheDir(): java.nio.file.Path {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) java.nio.file.Path.of(appData, "ZYComic") else java.nio.file.Path.of(System.getProperty("user.home"), ".zycomic")
        return base.resolve("localcache")
    }

    /** 本地漫画只有一话，章节 id 与漫画 id 相同。 */
    private fun localChapters(mangaId: String): List<Chapter> =
        listOf(Chapter(id = mangaId, name = "全部页面", sort = 1))

    private fun localPages(mangaId: String): List<String> =
        LocalLibrary.pages(mangaId, localCacheDir())
    /** 切换漫蛙浏览模式（排行榜 / 分类）。 */
    suspend fun selectManwaMode(mode: ManwaMode) {
        if (manwaMode == mode) return
        manwaMode = mode
        syncActiveBrowseTab()
        reloadRank()
    }

    /** 更新漫蛙分类筛选；相同值不触发重载。 */
    suspend fun updateManwaFilter(gender: Int? = null, area: Int? = null, end: Int? = null, order: Int? = null) {
        var changed = false
        if (gender != null && gender != manwaGender) { manwaGender = gender; changed = true }
        if (area != null && area != manwaArea) { manwaArea = area; changed = true }
        if (end != null && end != manwaEnd) { manwaEnd = end; changed = true }
        if (order != null && order != manwaOrder) { manwaOrder = order; changed = true }
        if (changed) {
            syncActiveBrowseTab()
            reloadRank()
        }
    }

    /** 切换一个标签（多选）。 */
    suspend fun toggleManwaTag(tag: String) {
        if (tag.isBlank()) return
        manwaTags = if (manwaTags.contains(tag)) manwaTags - tag else manwaTags + tag
        syncActiveBrowseTab()
        reloadRank()
    }

    /** 整体设置已选标签（「更多标签」面板确认时调用）。 */
    suspend fun setManwaTags(tags: List<String>) {
        val next = tags.filter { it.isNotBlank() }.distinct()
        if (next == manwaTags) return
        manwaTags = next
        syncActiveBrowseTab()
        reloadRank()
    }

    /**
     * 跳到「某个标签」的分类页：详情页点标签时用。
     *
     * 会切回漫蛙源、切到分类模式、把选中标签设为这一个，然后回到浏览页刷新。
     */
    /**
     * 点详情页标签：按**当前源**决定去哪儿。
     *
     * 之前固定走漫蛙分类，JM 的标签点了会跳漫蛙，属于串源 bug。
     */
    suspend fun openTag(label: String) {
        val tag = label.trim()
        if (tag.isEmpty()) return
        val current = activeSource()
        if (current.isNetworkSource() && !isSourceEnabled(current)) {
            showNotice("${platformLabel(current)}已在启动设置中关闭，请先启用")
            return
        }
        when (current) {
            ContentSource.MANWA -> openManwaTag(tag)
            ContentSource.JM -> {
                if (!link.isActive(ContentSource.JM)) switchSource(ContentSource.JM)
                val client = jm ?: return
                val list = runCatching { jmSearchWithFallback(client, tag, 1, preferredType = "tag") }
                    .getOrNull().orEmpty()
                results = list.map { item ->
                    Manga(id = item.id, name = item.name, author = item.author, picx = client.coverUrl(item.id))
                }
                lastKeyword = tag
                searchPage = 1
                searchHasMore = false
                searchBoxText = tag
                if (results.isEmpty()) error = "JM 里没有标签「$tag」的作品"
                go(Screen.Search)
            }
            // 哔咔不支持按标签检索：退化成全局搜索，让用户自己挑
            else -> globalSearch(tag)
        }
    }

    suspend fun openManwaTag(tag: String) {
        val name = tag.trim()
        if (name.isEmpty()) return
        if (!isSourceEnabled(ContentSource.MANWA)) {
            showNotice("漫蛙已在启动设置中关闭，请先启用")
            return
        }
        if (!link.isActive(ContentSource.MANWA)) {
            switchSource(ContentSource.MANWA)
        }
        manwaMode = ManwaMode.CLASSES
        manwaTags = listOf(name)
        root(Screen.Browse)
        reloadRank()
    }

    /** 清空标签筛选。 */
    suspend fun clearManwaTags() {
        if (manwaTags.isEmpty()) return
        manwaTags = emptyList()
        reloadRank()
    }
    /** 切换 JM 浏览模式，立即重载。周更模式会先拉期号列表。 */
    suspend fun selectJmMode(mode: JmBrowseMode) {
        if (jmMode == mode) return
        jmMode = mode
        if (mode == JmBrowseMode.WEEK) {
            val client = jm ?: return
            if (jmWeeks.isEmpty()) {
                jmWeeks = runCatching { client.weeks() }.getOrDefault(emptyList())
                if (jmWeekId.isBlank()) jmWeekId = jmWeeks.firstOrNull()?.id.orEmpty()
            }
        }
        syncActiveBrowseTab()
        reloadRank()
    }

    /** 切换 JM 分类的排序，立即重载。 */
    suspend fun selectJmOrder(order: String) {
        if (jmOrder == order) return
        jmOrder = order
        syncActiveBrowseTab()
        reloadRank()
    }
    /** 切换连载的星期。 */
    suspend fun selectJmDay(day: Int) {
        if (jmDay == day.coerceIn(1, 7)) return
        jmDay = day.coerceIn(1, 7)
        syncActiveBrowseTab()
        reloadRank()
    }

    /** 切换周更期号。 */
    suspend fun selectJmWeek(weekId: String) {
        if (jmWeekId == weekId) return
        jmWeekId = weekId
        syncActiveBrowseTab()
        reloadRank()
    }

    private suspend fun reloadRank() {
        rank = emptyList()
        rankPage = 0
        rankHasMore = true
        loadRank()
    }
    /**
     * 检查书架更新：逐本按它的来源重新取详情，比较章节数。
     *
     * 串行是有意的——同时打几个源的详情接口容易被限流；书架规模通常在几十本以内。
     */
    suspend fun checkUpdates(silent: Boolean = false) {
        if (updateChecking) return
        updateChecking = true
        lastUpdateCheckAt = System.currentTimeMillis()
        runCatching { store.putState(KEY_LAST_UPDATE_CHECK, lastUpdateCheckAt.toString()) }
        updateSummary = ""
        val found = mutableSetOf<String>()
        try {
            val items = store.shelf()
            var checked = 0
            var skipped = 0
            for (item in items) {
                val itemSource = runCatching { ContentSource.valueOf(item.source.uppercase()) }.getOrDefault(ContentSource.MANWA)
                if (itemSource == ContentSource.LOCAL) {
                    skipped++
                    continue
                }
                overrideSource = itemSource
                val detail = runCatching { detailOf(Manga(id = item.mangaId, name = item.title)) }.getOrNull()
                checked++
                if (detail != null) {
                    val count = detail.chapterList.size
                    if (count > item.knownChapters && item.knownChapters > 0) {
                        found += item.mangaId
                    }
                    if (count > 0) store.setKnownChapters(item.mangaId, count)
                }
            }
            overrideSource = null
            updatedManga = found
            if (found.isNotEmpty() && !silent) {
                osNotice = "书架有 ${found.size} 本漫画更新了"
            }
            updateSummary = when {
                checked == 0 -> "没有可检查的书（本地漫画跳过）"
                found.isEmpty() -> "已检查 $checked 本，没有新章节"
                else -> "已检查 $checked 本，${found.size} 本有新章节"
            } + if (skipped > 0) "（跳过本地 $skipped 本）" else ""
            refreshLibrary()
        } finally {
            overrideSource = null
            updateChecking = false
        }
    }

    /** 重新计算书架分类后刷新（供更新后调用）。 */
    fun markAllRead() {
        updatedManga = emptySet()
    }
    /**
     * 换源：在目标源里按标题搜索候选。
     *
     * 只查网络源——本地/插件源的 id 与网络源不通用，迁过去没有意义。
     */
    suspend fun searchForMigration(title: String, target: ContentSource) {
        if (target == ContentSource.LOCAL || target == ContentSource.PLUGIN) return
        if (target.isNetworkSource() && !isSourceEnabled(target)) {
            showNotice("${platformLabel(target)}已在启动设置中关闭，请先启用")
            return
        }
        // 目标源的客户端可能还没创建（比如这次没切到 JM），先按需初始化，
        // 否则搜索永远是 0 条结果，看起来像"换源没反应"。
        when (target) {
            ContentSource.JM -> ensureJmClient()
            ContentSource.PICACG -> ensurePicacgClient()
            else -> Unit
        }
        val query = title.trim()
        if (query.isEmpty()) return
        migrationTarget = target
        migrationSearching = true
        migrationCandidates = emptyList()
        error = null
        try {
            val hits = mutableListOf<SearchHit>()
            when (target) {
                ContentSource.MANWA -> {
                    if (session != null) {
                        runCatching { session!!.call { it.search(query, 1) } }
                            .getOrNull()?.data?.list?.take(20)?.forEach { hits += SearchHit(it, ContentSource.MANWA) }
                    }
                }
                ContentSource.JM -> {
                    val client = jm
                    if (client != null) {
                        val queries = listOf(query, cleanedMigrationTitle(query)).distinct()
                        for (q in queries) {
                            val found = runCatching { jmSearchWithFallback(client, q, 1) }.getOrNull().orEmpty()
                            if (found.isNotEmpty()) {
                                found.take(20).forEach { item ->
                                    hits += SearchHit(
                                        Manga(id = item.id, name = item.name, author = item.author, picx = client.coverUrl(item.id)),
                                        ContentSource.JM,
                                    )
                                }
                                break
                            }
                        }
                    }
                }
                ContentSource.PICACG -> {
                    if (!picacgLoggedIn) {
                        error = "哔咔需要先登录才能搜索"
                    } else {
                        val client = picacg
                        if (client != null) {
                            val queries = listOf(query, cleanedMigrationTitle(query)).distinct()
                            for (q in queries) {
                                val found = runCatching { client.search(q, 1) }.getOrNull().orEmpty()
                                if (found.isNotEmpty()) {
                                    found.take(20).forEach { hits += SearchHit(toPicacgManga(it), ContentSource.PICACG) }
                                    break
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
            migrationCandidates = hits
            if (hits.isEmpty()) error = "在目标源里没有找到「$query」"
        } finally {
            migrationSearching = false
        }
    }

    /**
     * 换源搜索时把标题「清洗」一下：去掉方括号内容、分卷后缀等。
     *
     * JM 的搜索按作品名匹配，带 `[作者]`、`【汉化】` 这类装饰会搜不到。
     */
    private fun cleanedMigrationTitle(raw: String): String =
        raw.replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("【[^】]*】"), "")
            .replace(Regex("（[^）]*）"), "")
            .replace(Regex("\\([^)]*\\)"), "")
            .replace(Regex("\\s*-\\s*第?\\d+.*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** 测试用：把私有清洗函数暴露出来。 */
    fun cleanedMigrationTitleForTest(raw: String): String = cleanedMigrationTitle(raw)

    /**
     * 执行迁移：把书架条目换成目标源的条目。
     *
     * 保留"是否在书架"和分类，但不保留阅读进度——两边的章节 id 体系不同，强行映射只会错位。
     */
    fun applyMigration(oldMangaId: String, hit: SearchHit) {
        val old = store.get(oldMangaId)
        store.forget(oldMangaId)
        store.addToShelf(
            ShelfItem(
                mangaId = hit.manga.id,
                title = hit.manga.name,
                coverUrl = hit.manga.picx,
                author = hit.manga.author,
                onShelf = old?.onShelf ?: false,
                source = hit.source.name.lowercase(),
                categoryId = old?.categoryId ?: 0L,
            ),
        )
        migrationCandidates = emptyList()
        migrationTarget = null
        refreshLibrary()
        showNotice("已迁移到 ${hit.source.name}：${hit.manga.name}")
    }

    /** 迁移后直接切到目标源并打开新条目，省去用户再点一次。 */
    suspend fun openMigrated(hit: SearchHit) {
        if (!link.isActive(hit.source)) switchSource(hit.source)
        go(Screen.Detail(hit.manga))
    }
    /** 跨源搜索：并发查三个网络源 + 本地库，结果带来源标签。 */
    /**
     * 跨源搜索：立即跳转到结果页，各源结果**分批**填进来。
     *
     * 之前是等三个源全跑完才跳转，JM 线路探测 + 搜索要好几秒，用户就感觉"点了没反应"。
     */
    suspend fun globalSearch(keyword: String, author: String? = null) {
        val query = keyword.trim()
        if (query.isEmpty()) return
        recordSearchHistory(query)
        searchBoxText = query
        authorSearchTarget = author?.trim().orEmpty()
        globalKeyword = query
        globalResults = emptyList()
        globalNotes = emptyList()
        globalLoading = true
        error = null

        // 先跳转：结果页立刻出现，后续结果实时刷新
        if (screen !is Screen.GlobalResults) go(Screen.GlobalResults)

        val hits = java.util.Collections.synchronizedList(mutableListOf<SearchHit>())
        val notes = java.util.concurrent.ConcurrentHashMap<String, String>()
        fun publish() {
            val ordered = listOf("本地", "漫蛙", "JM", "哔咔", "插件").mapNotNull { notes[it] }
            globalNotes = ordered
            globalResults = synchronized(hits) { hits.toList() }
        }

        // 本地结果不联网，先显示
        localItems.filter { it.name.contains(query, ignoreCase = true) }.take(30).forEach {
            hits += SearchHit(it, ContentSource.LOCAL)
        }
        notes["本地"] = "本地：${hits.size} 条"
        publish()

        try {
            kotlinx.coroutines.coroutineScope {
                if (!isSourceEnabled(ContentSource.MANWA)) {
                    notes["漫蛙"] = "漫蛙：已关闭"
                    publish()
                } else {
                    launch {
                        // 连接可能被「重新测速/刷新配置」清掉：先重连一次，否则一律显示 0 条
                        if (session == null) {
                            runCatching { ensureManwaSession() }
                        }
                        var count = 0
                        val client = session
                        if (client != null) {
                            runCatching { client.call { it.search(query, 1) } }
                                .getOrNull()?.data?.list?.take(30)?.forEach {
                                    count++
                                    hits += SearchHit(it, ContentSource.MANWA)
                                }
                        }
                        notes["漫蛙"] = if (client == null) "漫蛙：未连接" else "漫蛙：$count 条"
                        publish()
                    }
                }
                if (!isSourceEnabled(ContentSource.JM)) {
                    notes["JM"] = "JM：已关闭"
                    publish()
                } else {
                    launch {
                        val ready = runCatching {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ensureJmClient() }
                        }.getOrDefault(false)
                        val client = jm
                        if (client == null) {
                            notes["JM"] = if (ready) "JM：已连接但没搜到" else "JM：线路不可用"
                            publish()
                            return@launch
                        }
                        val list = runCatching { jmSearchWithFallback(client, query, 1) }.getOrNull().orEmpty().take(30)
                        list.forEach { item ->
                            hits += SearchHit(
                                Manga(id = item.id, name = item.name, author = item.author, picx = client.coverUrl(item.id)),
                                ContentSource.JM,
                            )
                        }
                        notes["JM"] = "JM：${list.size} 条"
                        publish()
                    }
                }
                if (!isSourceEnabled(ContentSource.PICACG)) {
                    notes["哔咔"] = "哔咔：已关闭"
                    publish()
                } else {
                    launch {
                        if (!picacgLoggedIn) {
                            notes["哔咔"] = "哔咔：未登录"
                            publish()
                            return@launch
                        }
                        val ready = runCatching {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ensurePicacgClient() }
                        }.getOrDefault(false)
                        val client = picacg
                        if (client == null) {
                            notes["哔咔"] = if (ready) "哔咔：已连接但没搜到" else "哔咔：线路不可用"
                            publish()
                            return@launch
                        }
                        val list = runCatching { client.search(query, 1) }.getOrNull().orEmpty().take(30)
                        list.forEach { hits += SearchHit(toPicacgManga(it), ContentSource.PICACG) }
                        notes["哔咔"] = "哔咔：${list.size} 条"
                        publish()
                    }
                }
                launch {
                    // 已加载的插件源也一起搜（每个源限 10 条、15 秒超时，避免拖慢整体）
                    if (plugins.isEmpty()) {
                        notes["插件"] = "插件：未安装"
                        publish()
                        return@launch
                    }
                    var count = 0
                    plugins.forEach { loaded ->
                        val result = runCatching {
                            kotlinx.coroutines.withTimeoutOrNull(15_000) {
                                loaded.source.search(query, 1)
                            }
                        }.getOrNull().orEmpty().take(10)
                        result.forEach { item ->
                            count++
                            hits += SearchHit(
                                manga = Manga(
                                    id = item.id,
                                    name = item.name,
                                    author = item.author,
                                    picx = item.coverUrl,
                                ),
                                source = ContentSource.PLUGIN,
                                pluginId = loaded.source.id,
                            )
                        }
                    }
                    notes["插件"] = "插件：$count 条（${plugins.size} 个源）"
                    publish()
                }
            }
            if (hits.isEmpty()) error = "所有来源都没有找到「$query」"
        } finally {
            globalLoading = false
        }
    }

    /**
     * 打开一条全局搜索结果：切到它的来源再进详情。
     *
     * 之前只设了 `overrideSource` 就跳详情，但详情/章节都走 `currentSourceApi`（当时用的是
     * 当前源），所以在 JM 里点漫蛙的结果会拿漫蛙的 id 去打 JM 接口——看起来就是「跳到了别的源」。
     * 现在同时做三件事：设覆盖来源、把那个源连上、再进详情。
     */
    suspend fun openGlobalHit(hit: SearchHit) {
        if (hit.source.isNetworkSource() && !isSourceEnabled(hit.source)) {
            showNotice("${platformLabel(hit.source)}已在启动设置中关闭，请先启用")
            return
        }
        if (hit.source == ContentSource.PLUGIN && hit.pluginId.isNotBlank()) {
            activePluginId = hit.pluginId
            runCatching { store.putState(KEY_ACTIVE_PLUGIN, hit.pluginId) }
        }
        overrideSource = hit.source
        if (!hasLiveClient(hit.source) && hit.source != ContentSource.PLUGIN) {
            busy = true
            status = "连接 ${platformLabel(hit.source)}…"
            try {
                if (!ensureSourceReady(hit.source)) {
                    overrideSource = null
                    error = "${platformLabel(hit.source)}线路不可用，暂时打不开这条结果"
                    return
                }
            } finally {
                busy = false
                status = ""
            }
        }
        go(Screen.Detail(hit.manga))
    }

    /** 离开详情/阅读器回到列表时清除来源覆盖。 */
    fun clearOverrideSource() {
        overrideSource = null
    }

    /** 回到列表类页面（浏览/搜索/书架/历史/下载/设置）时，来源覆盖必须失效。 */
    private fun isListScreen(target: Screen): Boolean = when (target) {
        Screen.Browse, Screen.Search, Screen.GlobalResults, Screen.Shelf, Screen.History,
        Screen.Downloads, Screen.Bookmarks, Screen.Settings, Screen.Extensions,
        Screen.NovelBrowse, Screen.NovelShelf, Screen.NovelHistory, Screen.NovelCache,
        -> true
        else -> false
    }
    /** PicACG 搜索。 */
    private suspend fun picacgSearch(keyword: String, loadMore: Boolean) {
        val client = picacg ?: return
        if (keyword.isBlank()) return
        if (!picacgLoggedIn) {
            error = "PicACG 需要先登录：请到「设置」里填写账号"
            return
        }
        if (loadMore) loadingMore = true else busy = true
        error = null
        try {
            val page = if (loadMore) searchPage + 1 else 1
            runCatching { client.search(keyword, page) }
                .onSuccess { comics ->
                    val mapped = comics.map(::toPicacgManga)
                    results = if (loadMore) {
                        (results + mapped).distinctBy { it.id }
                    } else {
                        mapped.distinctBy { it.id }
                    }
                    lastKeyword = keyword
                    searchPage = page
                    searchHasMore = comics.isNotEmpty()
                    if (screen !is Screen.Search) go(Screen.Search)
                }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "PicACG 搜索失败：${it.message ?: it::class.simpleName}" }
        } finally {
            busy = false
            loadingMore = false
        }
    }
    /** 手动指定 JM 线路：写入缓存，若正在用 JM 就立刻生效。 */
    suspend fun selectJmLine(target: String) = selectLine(ContentSource.JM, target)

    /** 手动指定 PicACG 线路。 */
    suspend fun selectPicacgLine(target: String) = selectLine(ContentSource.PICACG, target)

    /**
     * 手动指定某条线路。
     *
     * JM / 哔咔的「写缓存 + 正在用时立刻重建客户端」逻辑本来一模一样，合并成一处，
     * 新增平台只需要在这里加一个分支。
     */
    private suspend fun selectLine(target: ContentSource, raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        link.setPlan(target, value)
        if (link.selected == target) {
            when (target) {
                ContentSource.JM -> {
                    jmImageHost = jmImageHost.ifBlank {
                        runCatching { RouteConfigLoader.load().sources2.firstOrNull() }.getOrNull().orEmpty()
                    }
                    line = value
                    jm = JmApi({ value }, { jmImageHost })
                }
                ContentSource.PICACG -> {
                    line = value
                    picacgHost = value
                    picacg = PicacgApi(
                        baseUrl = { value },
                        token = { picacgToken },
                        imageHost = { link.picacgImageHost },
                    )
                }
                else -> return
            }
            booted = true
            loadRank()
        }
        showNotice("${platformLabel(target)}线路已切换：${value.removePrefix("https://")}")
    }
    /**
     * 从全局搜索跳到某个源的完整搜索结果。
     *
     * 切源用的是启动测速缓存（不重测），然后在该源上执行同一个关键词。
     */
    suspend fun openSourceSearch(target: ContentSource, keyword: String) {
        if (keyword.isBlank()) return
        if (target.isNetworkSource() && !isSourceEnabled(target)) {
            showNotice("${platformLabel(target)}已在启动设置中关闭，请先启用")
            return
        }
        searchBoxText = keyword
        if (!link.isActive(target)) switchSource(target)
        search(keyword)
    }
    /** 切换内容源：清空当前列表并按新源重新引导。 */
    suspend fun switchSource(target: ContentSource) {
        clearOverrideSource()
        if (target.isNetworkSource() && !isSourceEnabled(target)) {
            showNotice("${platformLabel(target)}已在启动设置中关闭，请先启用")
            return
        }
        if (link.isActive(target)) {
            if (!booted) bootstrap()
            return
        }
        // 手动用源切换条切源时，退回到“无标签页”状态，避免 Tab 高亮和内容对不上
        if (activeBrowseTabId != null) {
            syncActiveBrowseTab()
            activeBrowseTabId = null
        }
        source = target
        runCatching {
            store.putState(
                KEY_CONTENT_SOURCE,
                when (target) {
                    ContentSource.JM -> "jm"
                    ContentSource.PICACG -> "picacg"
                    ContentSource.LOCAL -> "local"
                    ContentSource.PLUGIN -> "plugin"
                    ContentSource.MANWA -> "manwa"
                },
            )
        }
        // 切源只重置列表，保留已建立的连接：每次切源都清客户端会重新握手/测速，非常慢
        resetListState()
        line = when (target) {
            ContentSource.MANWA -> link.planManwa.takeIf { it.isNotBlank() } ?: line
            ContentSource.JM -> link.planJm.takeIf { it.isNotBlank() } ?: line
            ContentSource.PICACG -> link.planPicacg.takeIf { it.isNotBlank() } ?: line
            else -> line
        }
        if (hasLiveClient(target)) {
            booted = true
            if (target == ContentSource.PICACG) ensurePicacgCategories()
            loadRank()
        } else {
            booted = false
            bootstrap()
        }
    }

    /**
     * 启用/关闭网络平台。
     *
     * 至少保留一个；关闭当前平台会切到第一个仍启用的平台。
     * 启动页阶段会立刻重跑测速（旧一轮通过 link.prepareGeneration 取消）。
     */
    suspend fun setSourceEnabled(target: ContentSource, enabled: Boolean): Boolean {
        if (!target.isNetworkSource()) return false
        if (enabled == isSourceEnabled(target)) return true
        if (!enabled && enabledNetworkSources().size <= 1) {
            showNotice("至少保留一个平台")
            return false
        }
        if (!link.setEnabled(target, enabled)) return false

        if (!enabled && overrideSource == target) overrideSource = null
        // 活动标签页属于被关闭的平台时，取消高亮，避免“Tab 选中但内容是别的源”
        if (!enabled && activeBrowseTab?.source == target) activeBrowseTabId = null
        if (!enabled && link.isActive(target)) {
            val fallback = enabledNetworkSources().firstOrNull() ?: ContentSource.MANWA
            source = fallback
            clearSourceRuntime()
            if (link.routesReady) bootstrap() else reprobeRoutes()
        } else if (!link.routesReady) {
            // 启动页正在选平台：立即按新集合重跑；StartupScreen 的 LaunchedEffect 会接手
            reprobeRoutes()
        }
        return true
    }

    /** 只清列表状态，保留已建立的连接（切源时用，避免每次切源都重新握手）。 */
    private fun resetListState() {
        rank = emptyList()
        results = emptyList()
        rankPage = 0
        searchPage = 0
        rankHasMore = true
        searchHasMore = true
        error = null
    }





    // ==================== 浏览标签页 / 宇总排行 ====================

    private fun loadBrowseTabs() {
        val saved = runCatching {
            store.getState(KEY_BROWSE_TABS)?.let { BrowseTabsJson.decodeFromString<List<BrowseTab>>(it) }
        }.getOrNull()
        val tabs = if (saved.isNullOrEmpty()) {
            defaultBrowseTabs().toMutableList()
        } else {
            saved.toMutableList()
        }
        if (tabs.none { it.id == DEFAULT_BROWSE_TAB_ID }) {
            tabs.add(0, defaultBrowseTabs().first { it.id == DEFAULT_BROWSE_TAB_ID })
        }
        browseTabs = tabs.distinctBy { it.id }
        // 启动仍固定“漫蛙 · 一般向”，不恢复上次 Tab（与既有启动默认视图保持一致）
        activeBrowseTabId = DEFAULT_BROWSE_TAB_ID
        if (saved == null || browseTabs.size != saved.size) saveBrowseTabs()
    }

    private fun saveBrowseTabs() {
        runCatching { store.putState(KEY_BROWSE_TABS, BrowseTabsJson.encodeToString(browseTabs)) }
    }

    /** 把当前筛选状态写回活动标签页（切 Tab / 手动切源前调用）。 */
    fun syncActiveBrowseTab() {
        val id = activeBrowseTabId ?: return
        val current = browseTabs.firstOrNull { it.id == id } ?: return
        val updated = captureBrowseTab(current)
        if (updated == current) return
        browseTabs = browseTabs.map { if (it.id == id) updated else it }
        saveBrowseTabs()
    }

    private fun captureBrowseTab(tab: BrowseTab): BrowseTab = when (tab.pageType) {
        BrowsePageType.MANWA_CLASSES -> tab.copy(
            manwaGender = manwaGender,
            manwaArea = manwaArea,
            manwaEnd = manwaEnd,
            manwaOrder = manwaOrder,
            manwaTags = manwaTags,
        )
        BrowsePageType.MANWA_RANK -> tab
        BrowsePageType.JM_PROMOTE -> tab
        BrowsePageType.JM_CATEGORY -> tab.copy(jmCategory = jmCategory, jmOrder = jmOrder)
        BrowsePageType.JM_SERIALIZATION -> tab.copy(jmDay = jmDay)
        BrowsePageType.JM_WEEK -> tab.copy(jmWeekId = jmWeekId)
        BrowsePageType.PICACG_RANK, BrowsePageType.PICACG_CATEGORY -> tab.copy(picacgCategory = picacgCategory)
        BrowsePageType.YUZONG_RANK -> tab.copy(
            yuzongPlatformId = yuzongPlatformId,
            yuzongSubId = yuzongSubId,
        )
    }

    /** 切换浏览标签页；会先把当前筛选存回旧 Tab，再应用新 Tab。 */
    suspend fun selectBrowseTab(id: String) {
        val target = browseTabs.firstOrNull { it.id == id } ?: return
        if (target.id == activeBrowseTabId) {
            if (target.pageType == BrowsePageType.YUZONG_RANK) loadYuzong(force = true)
            return
        }
        syncActiveBrowseTab()
        activeBrowseTabId = target.id
        applyBrowseTab(target)
    }

    /** 新增标签页并立即切过去。 */
    suspend fun addBrowseTab(pageType: BrowsePageType, name: String? = null) {
        val id = "custom_${System.nanoTime()}"
        val tab = newBrowseTab(
            id = id,
            pageType = pageType,
            name = name?.trim().takeUnless { it.isNullOrBlank() } ?: defaultBrowseTabName(pageType),
        )
        browseTabs = browseTabs + tab
        saveBrowseTabs()
        activeBrowseTabId = tab.id
        applyBrowseTab(tab)
    }

    /** 删除标签页；默认「漫蛙 · 一般向」保留，且至少保留一个。 */
    suspend fun deleteBrowseTab(id: String) {
        if (id == DEFAULT_BROWSE_TAB_ID) {
            showNotice("默认的「漫蛙 · 一般向」标签不能删除")
            return
        }
        if (browseTabs.size <= 1) {
            showNotice("至少保留一个标签页")
            return
        }
        val wasActive = id == activeBrowseTabId
        browseTabs = browseTabs.filterNot { it.id == id }
        saveBrowseTabs()
        if (wasActive) {
            val fallback = browseTabs.first()
            activeBrowseTabId = fallback.id
            applyBrowseTab(fallback)
        }
    }

    fun renameBrowseTab(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        browseTabs = browseTabs.map { if (it.id == id) it.copy(name = trimmed) else it }
        saveBrowseTabs()
    }

    fun moveBrowseTab(id: String, delta: Int) {
        val index = browseTabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, browseTabs.lastIndex)
        if (target == index) return
        val list = browseTabs.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        browseTabs = list
        saveBrowseTabs()
    }

    private suspend fun applyBrowseTab(tab: BrowseTab) {
        if (screen != Screen.Browse) root(Screen.Browse)
        if (tab.pageType == BrowsePageType.YUZONG_RANK) {
            yuzongPlatformId = tab.yuzongPlatformId
            yuzongSubId = tab.yuzongSubId
            activeBrowseTabId = tab.id
            loadYuzong(force = true)
            return
        }
        val targetSource = tab.source ?: return
        if (!isSourceEnabled(targetSource)) {
            showNotice("${platformLabel(targetSource)}已在启动设置中关闭，请先启用")
            activeBrowseTabId = null
            return
        }
        when (tab.pageType) {
            BrowsePageType.MANWA_CLASSES -> {
                manwaMode = ManwaMode.CLASSES
                manwaGender = tab.manwaGender
                manwaArea = tab.manwaArea
                manwaEnd = tab.manwaEnd
                manwaOrder = tab.manwaOrder
                manwaTags = tab.manwaTags
            }
            BrowsePageType.MANWA_RANK -> {
                manwaMode = ManwaMode.RANK
                manwaTags = emptyList()
            }
            BrowsePageType.JM_PROMOTE,
            BrowsePageType.JM_CATEGORY,
            BrowsePageType.JM_SERIALIZATION,
            BrowsePageType.JM_WEEK,
            -> {
                jmMode = when (tab.pageType) {
                    BrowsePageType.JM_PROMOTE -> JmBrowseMode.PROMOTE
                    BrowsePageType.JM_CATEGORY -> JmBrowseMode.CATEGORY
                    BrowsePageType.JM_SERIALIZATION -> JmBrowseMode.SERIALIZATION
                    else -> JmBrowseMode.WEEK
                }
                if (tab.pageType == BrowsePageType.JM_CATEGORY) {
                    jmCategory = tab.jmCategory
                    jmOrder = tab.jmOrder
                }
                if (tab.pageType == BrowsePageType.JM_SERIALIZATION) jmDay = tab.jmDay.coerceIn(1, 7)
                if (tab.pageType == BrowsePageType.JM_WEEK) jmWeekId = tab.jmWeekId
            }
            BrowsePageType.PICACG_RANK -> picacgCategory = ""
            // 老版本存的是分类 id，现在接口只认标题：无效就回到「全部」
            BrowsePageType.PICACG_CATEGORY -> picacgCategory = tab.picacgCategory.takeIf { PicacgThemes.isValid(it) }.orEmpty()
            BrowsePageType.YUZONG_RANK -> Unit
        }
        ensureBrowseSource(targetSource)
        activeBrowseTabId = tab.id
    }

    private suspend fun ensureBrowseSource(target: ContentSource) {
        if (!link.isActive(target)) {
            switchSource(target)
            return
        }
        // 同一个源：保留连接，按新筛选重新加载
        resetListState()
        if (!booted || !hasLiveClient(target)) {
            clearSourceRuntime()
            bootstrap()
        } else {
            loadRank()
        }
    }

    // ==================== 宇总排行 ====================

    suspend fun selectYuzongPlatform(id: String) {
        val platform = PlatformCatalog.byId(id)
        val changed = yuzongPlatformId != platform.id.id
        yuzongPlatformId = platform.id.id
        if (changed || !platform.isValidSub(yuzongSubId)) yuzongSubId = platform.defaultSub
        syncActiveBrowseTab()
        loadYuzong(force = true)
    }

    suspend fun selectYuzongSub(id: String) {
        val platform = yuzongPlatform
        if (!platform.isValidSub(id)) return
        if (yuzongSubId == id) return
        yuzongSubId = id
        syncActiveBrowseTab()
        loadYuzong(force = true)
    }

    suspend fun loadYuzong(force: Boolean = false) {
        if (yuzongLoading) return
        if (!force && yuzongItems.isNotEmpty()) return
        val platform = yuzongPlatform
        val sub = if (platform.isValidSub(yuzongSubId)) yuzongSubId else platform.defaultSub
        yuzongSubId = sub
        yuzongLoading = true
        yuzongError = null
        try {
            yuzongItems = rankFetcher(platform, sub)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            yuzongError = e.message ?: e::class.simpleName ?: "加载失败"
        } finally {
            yuzongLoading = false
        }
    }

    /** 刷新当前浏览页；宇总榜单强制重新抓取，连接丢了就重连。 */
    suspend fun refreshBrowse() {
        clearOverrideSource()
        if (activeBrowseTab?.pageType == BrowsePageType.YUZONG_RANK) {
            loadYuzong(force = true)
            return
        }
        if (currentSourceApi.refreshOffline()) return
        resetListState()
        if (!booted || !hasLiveClient(source)) {
            clearSourceRuntime()
            bootstrap()
        } else {
            loadRank()
        }
    }

    /** 按禁漫号打开详情；返回 false 表示输入无效或 JM 不可用。 */
    suspend fun openJmAlbumId(input: String): Boolean {
        val id = JmAlbumJump.albumId(input)
        if (id == null) {
            showNotice("禁漫号必须是正整数")
            return false
        }
        if (!link.jmEnabled) {
            showNotice("JM 已在启动设置中关闭，请先启用")
            return false
        }
        clearNotice()
        error = null
        jmJumpBusy = true
        try {
            if (!link.isActive(ContentSource.JM)) switchSource(ContentSource.JM) else if (!booted) bootstrap()
            if (!ensureJmClient()) {
                error = "JM 线路不可用，无法打开禁漫号 $id"
                return false
            }
            go(Screen.Detail(Manga(id = id, name = "JM #$id")))
            return true
        } finally {
            jmJumpBusy = false
        }
    }

    /**
     * 随机本：从 `/promote` 的「连载更新」板块里抽一本，避免连续抽到同一本。
     * 推荐数据缓存 5 分钟，失败不写缓存。
     */
    suspend fun openRandomJmAlbum(): Boolean {
        if (!link.jmEnabled) {
            showNotice("JM 已在启动设置中关闭，请先启用")
            return false
        }
        clearNotice()
        error = null
        jmJumpBusy = true
        try {
            if (!link.isActive(ContentSource.JM)) switchSource(ContentSource.JM) else if (!booted) bootstrap()
            if (!ensureJmClient()) {
                error = "JM 线路不可用，无法抽取随机本"
                return false
            }
            val client = jm ?: return false
            val now = System.currentTimeMillis()
            val cached = jmPromoteSectionsCache
            val sections = if (cached.isNotEmpty() && now - jmPromoteSectionsAt < 5 * 60 * 1000L) {
                cached
            } else {
                runCatching { client.promoteSections() }
                    .onFailure {
                        if (it !is kotlinx.coroutines.CancellationException) {
                            error = "JM 推荐加载失败：${it.message ?: it::class.simpleName}"
                        }
                    }
                    .getOrElse { return false }
                    .also {
                        jmPromoteSectionsCache = it
                        jmPromoteSectionsAt = now
                    }
            }
            val pool = sections.firstOrNull { it.id == JmAlbumJump.SERIES_UPDATE_SECTION_ID }?.items
                ?.takeIf { it.isNotEmpty() }
                ?: sections.firstOrNull { it.items.isNotEmpty() }?.items
                ?: emptyList()
            val id = JmAlbumJump.choose(pool.map { it.id }, lastRandomJmAlbumId)
            if (id == null) {
                showNotice("随机池为空，请稍后再试")
                return false
            }
            lastRandomJmAlbumId = id
            go(Screen.Detail(Manga(id = id, name = "JM #$id")))
            return true
        } finally {
            jmJumpBusy = false
        }
    }

    /**
     * 打开宇总榜单条目：先按标题做全局搜索；只有一个命中时直接进详情，
     * 多个命中留在全局结果页让用户选，零命中给出提示。
     */
    suspend fun openYuzongItem(item: PlatformRankItem) {
        globalSearch(item.title)
        // 官方标题常带「（第2季）」「~xxx~」这类装饰，直接用会搜不到：再用清洗后的标题试一次
        if (globalResults.isEmpty()) {
            val cleaned = cleanedMigrationTitle(item.title)
            if (cleaned.isNotBlank() && !cleaned.equals(item.title.trim(), ignoreCase = true)) {
                globalSearch(cleaned)
            }
        }
        val hits = globalResults
        when {
            hits.size == 1 -> go(Screen.Detail(hits.first().manga))
            hits.isEmpty() -> showNotice("在已启用图源里没有找到「${item.title}」")
        }
    }

    // ==================== 详情与章节 ====================

    /**
     * 拉详情。`requireChapters=true` 用于「探测某个源是否有这本书」：
     * JM 对已下架作品会返回一个名为「漫画不存在或已下架」的占位专辑，必须当成失败。
     */
    /**
     * 章节号：标题解析优先（支持中文数字/全角），解析不到才退回源给的 sort。
     *
     * 之前 sort 优先，JM/部分插件的 sort 是站点自己的顺序，
     * 会把「第11话」插到「第119话」和「第120话」之间。
     */
    private fun chapterOrderKey(chapter: Chapter): Double =
        ChapterNumber.parse(chapter.name)
            ?: chapter.sort.takeIf { it > 0 }?.toDouble()
            ?: 1e9

    /**
     * 统一顺序：先按「版本前缀」分组（原版 / 全彩版 / 单行本…），组内按章节号升序。
     *
     * 同一部漫画把不同版本混在一个目录时，章节号会重叠（都从第1话开始），
     * 不分组就会交错。阅读器上一话/下一话也走这个顺序。
     */
    private fun normalizedChapters(list: List<Chapter>): List<Chapter> = list
        .map { it to ChapterParser.parse(it.name) }
        .sortedWith(
            compareBy(
                { ChapterEdition.rank(it.second.edition) },
                { it.second.edition },
                { it.second.order },
                { it.first.name },
            ),
        )
        .map { it.first }

    /**
     * 拉详情（含章节）。
     *
     * 不再按源分支：由各源 [SourceApi.detail] 实现。
     * `requireChapters=true` 用于「探测某个源是否有这本书」：
     * JM 对已下架作品会返回名为「漫画不存在或已下架」的占位专辑，实现里必须当成失败。
     */
    suspend fun detailOf(manga: Manga, requireChapters: Boolean = false): Manga? =
        runCatching { currentSourceApi.detail(manga, requireChapters) }
            .getOrNull()
            ?.also { rememberChapters(manga.id, it.chapterList) }
    /** 打开阅读器（从详情页）。 */
    suspend fun openReader(manga: Manga, chapter: Chapter, startPage: Int = 0) = openChapter(
        mangaId = manga.id,
        mangaTitle = manga.name,
        coverUrl = ChapterUrls.cover(manga).orEmpty(),
        chapterId = chapter.id,
        chapterName = chapter.name,
        startPage = startPage,
        chapterList = manga.chapterList,
    )

    /** 打开阅读器（从书架/历史恢复）。 */
    suspend fun resume(item: ShelfItem) = openChapter(
        mangaId = item.mangaId,
        mangaTitle = item.title,
        coverUrl = item.coverUrl,
        chapterId = item.lastChapterId,
        chapterName = item.lastChapterName,
        startPage = item.lastPage,
    )

    /** 打开已下载章节（离线）。 */
    suspend fun openDownloaded(meta: ChapterMeta) = openChapter(
        mangaId = meta.mangaId,
        mangaTitle = meta.mangaTitle,
        coverUrl = "",
        chapterId = meta.chapterId,
        chapterName = meta.chapterName,
        startPage = 0,
    )

    /**
     * 拉章节内容 -> 拼图片 URL -> 跳转阅读器。
     *
     * **离线优先**：本地已完整下载时直接用 `file://` 路径，不联网、也不需要再解密
     * （下载时已解密落盘）。
     */
    suspend fun openChapter(
        mangaId: String,
        mangaTitle: String,
        coverUrl: String,
        chapterId: String,
        chapterName: String,
        startPage: Int = 0,
        chapterList: List<Chapter> = emptyList(),
    ) {
        if (chapterId.isBlank()) {
            error = "没有可继续的章节，请重新打开该漫画选择章节"
            return
        }
        busy = true
        error = null
        status = "加载章节：$chapterName"
        try {
            // 已下载的章节直接读本地；否则交给当前源实现（不再按源分支）
            val local = downloads.localPages(mangaId, chapterId)
            var effectiveName = chapterName
            var prevId: String? = null
            var nextId: String? = null
            val pages: List<String>

            if (local.isNotEmpty()) {
                pages = local.map { it.toUri().toString() }
                readerImageHosts = emptyList()
            } else {
                val fetched = pagesForTest?.invoke(chapterId)
                    ?: currentSourceApi.pages(Manga(id = mangaId, name = mangaTitle, picx = coverUrl), Chapter(id = chapterId, name = chapterName))
                pages = fetched.urls
                effectiveName = effectiveName.ifBlank { fetched.chapterName }
                prevId = fetched.prevChapterId
                nextId = fetched.nextChapterId
            }

            // 这次手上有目录就缓存下来：阅读器里翻话时不必再拉一遍
            rememberChapters(mangaId, chapterList)
            // 有些源（JM）的章节接口不给相邻章节 id：按目录顺序兜底，否则没有上一话/下一话
            if (prevId == null || nextId == null) {
                val (prev, nextOne) = runCatching { neighborChapterIds(mangaId, chapterId, chapterList) }
                    .getOrDefault(null to null)
                prevId = prevId ?: prev
                nextId = nextId ?: nextOne
            }

            if (pages.isEmpty()) {
                error = "该章节没有可用图片（可能是 VIP 章节）"
                return
            }

            val next = Screen.Reader(
                mangaId = mangaId,
                mangaTitle = mangaTitle,
                coverUrl = coverUrl,
                chapterId = chapterId,
                chapterName = effectiveName,
                pages = pages,
                startPage = startPage.coerceIn(0, pages.lastIndex),
                prevChapterId = prevId,
                nextChapterId = nextId,
            )

            markChapterRead(mangaId, chapterId)
            // 阅读器内翻话时不入返回栈，避免栈里堆一串 Reader
            if (screen is Screen.Reader) {
                this.screen = next
            } else {
                go(next)
            }
        } finally {
            busy = false
            status = ""
        }
    }

    /** 测试用：替换「取某章页表」，避免预热测试真的去连站点。 */
    internal var peekPagesForTest: (suspend (String) -> List<String>)? = null

    /**
     * 取某章的图片列表，但**不切界面**（预取下一话用）。
     *
     * 已下载的章节直接给本地 `file://` 路径；否则走当前源实现。
     * 失败返回空列表——预热是附加动作，不能影响阅读。
     */
    suspend fun peekChapterPages(
        mangaId: String,
        mangaTitle: String,
        coverUrl: String,
        chapterId: String,
    ): List<String> {
        if (chapterId.isBlank()) return emptyList()
        peekPagesForTest?.let { return it(chapterId) }
        val local = downloads.localPages(mangaId, chapterId)
        if (local.isNotEmpty()) return local.map { it.toUri().toString() }
        return runCatching {
            currentSourceApi.pages(
                Manga(id = mangaId, name = mangaTitle, picx = coverUrl),
                Chapter(id = chapterId, name = ""),
            ).urls
        }.getOrDefault(emptyList())
    }

    /**
     * 取某本漫画的章节列表（阅读器目录用）；不再按源分支。
     *
     * 顺序统一走 [normalizedChapters]，与详情页、阅读器上一话/下一话保持一致。
     */
    suspend fun chaptersOf(mangaId: String): List<Chapter> {
        val raw = chaptersForTest?.invoke(mangaId)
            ?: runCatching { currentSourceApi.chapters(mangaId) }.getOrDefault(emptyList())
        val list = normalizedChapters(raw)
        rememberChapters(mangaId, list)
        return list
    }

    /** 测试用：替换「取章节列表」，避免上一话/下一话的兜底真的去连站点。 */
    internal var chaptersForTest: (suspend (String) -> List<Chapter>)? = null

    /** 测试用：替换「取某章页表」，最接近「JM 的章节接口不给 prev/next」这种源的行为。 */
    internal var pagesForTest: (suspend (String) -> SourceChapterPages)? = null

    /** 目录缓存：`源标签|书 id` → (时间, 章节列表)。 */
    private val chapterCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Chapter>>>()

    /** 目录缓存有效期：翻话/换模式都会用到，太短等于没缓存。 */
    private val chapterCacheTtlMs = 5 * 60 * 1000L

    private fun chapterCacheKey(mangaId: String): String = "${sourceTag(source)}|$mangaId"

    private fun rememberChapters(mangaId: String, list: List<Chapter>) {
        if (mangaId.isBlank() || list.isEmpty()) return
        chapterCache[chapterCacheKey(mangaId)] = System.currentTimeMillis() to list
    }

    private fun cachedChapters(mangaId: String): List<Chapter> {
        val entry = chapterCache[chapterCacheKey(mangaId)] ?: return emptyList()
        if (System.currentTimeMillis() - entry.first > chapterCacheTtlMs) {
            chapterCache.remove(chapterCacheKey(mangaId))
            return emptyList()
        }
        return entry.second
    }

    /**
     * 上一话 / 下一话的兜底：源接口没给相邻章节 id 时按目录顺序算。
     *
     * 漫蛙的章节接口会带 `prev/next`，JM 的接口**从不给**，所以从详情页点进来、
     * 从书架续读都看不到「上一话/下一话」按钮（顺带让下一话预热也失效）。
     * [known] 是调用方手上已有的目录（详情页/阅读器目录），为空时用缓存的，再没有才请求一次。
     */
    internal suspend fun neighborChapterIds(
        mangaId: String,
        chapterId: String,
        known: List<Chapter> = emptyList(),
    ): Pair<String?, String?> {
        val list = known.ifEmpty { cachedChapters(mangaId).ifEmpty { chaptersOf(mangaId) } }
        val index = list.indexOfFirst { it.id == chapterId }
        if (index < 0) return null to null
        return list.getOrNull(index - 1)?.id to list.getOrNull(index + 1)?.id
    }
    // ==================== 下载 ====================

    /** 下载整章（先拉章节内容拿图片列表，再入队）。 */
    suspend fun downloadChapter(manga: Manga, chapter: Chapter) {
        if (downloads.isDownloaded(manga.id, chapter.id)) {
            error = "「${chapter.name}」已经下载过了"
            return
        }
        if (!currentSourceApi.supportsDownload) {
            error = "本地漫画不需要下载"
            return
        }
        if (!requireClient()) return
        busy = true
        error = null
        status = "准备下载：${chapter.name}"
        try {
            // 取图逻辑与阅读器共用同一个实现，避免两处写法不一致（哔咔序号、JM 图床等）
            val pages = runCatching { currentSourceApi.pages(manga, chapter).urls }
                .getOrElse {
                    error = it.message ?: "取图失败：${it::class.simpleName}"
                    return
                }
            if (pages.isEmpty()) {
                error = "该章节没有可用图片，无法下载"
                return
            }
            downloads.enqueue(
                mangaId = manga.id,
                mangaTitle = manga.name,
                chapterId = chapter.id,
                chapterName = chapter.name,
                pages = pages,
            )
        } finally {
            busy = false
            status = ""
        }
    }

    // ==================== 设置 ====================

    private fun connect(target: String) {
        line = target
        session = ResilientManwa(
            lines = link.availableLines.ifEmpty { listOf(target) },
            initialLine = target,
            onLineChange = { switched ->
                line = switched
                runCatching { store.putState(KEY_LAST_LINE, switched) }
            },
            cookieJar = manwaCookies,
        )
    }

    /** 固定使用某条线路（持久化）。 */
    fun pinLine(target: String) {
        pinnedLine = target
        connect(target)
        error = null
        runCatching { store.putState(KEY_PINNED_LINE, target) }
    }

    /** 改为自动选最快：清掉固定线路并立即重新探测。 */
    suspend fun autoSelectLine() {
        pinnedLine = null
        runCatching { store.putState(KEY_PINNED_LINE, "") }
        val config = runCatching { RouteConfigLoader.load() }.getOrNull() ?: return
        link.applyPools(config)
        val manwaPool = link.availableLines
        status = "重新探测线路…"
        try {
            val fastest = RouteSelector.pickFastest(manwaPool, 6_000)
            if (fastest == null) {
                error = "所有线路都不可用"
                return
            }
            connect(fastest.line)
            runCatching { store.putState(KEY_LAST_LINE, fastest.line) }
        } finally {
            busy = false
            status = ""
        }
    }

    /** 配置检查结果（开发者工具里显示）。 */
    var configCheckResult by mutableStateOf("")
        private set

    /**
     * 记录配置来源的版本与时间信息。
     *
     * 三处读配置的地方（启动测速、bootstrap、刷新/检查更新）都走这里，
     * 避免像以前那样各写各的、漏更新某个字段。
     *
     * @param fromRemote true 表示刚从远端下载并写入本地副本；false 表示按加载顺序取到的现有配置。
     */
    private fun applyConfigMeta(config: com.zycomic.app.net.RemoteRouteConfig, fromRemote: Boolean = false) {
        configVersion = config.version
        configUpdatedAt = config.updated_at.trim()
        configUnknownFields = config.unknownFields
        // 刷新成功即视为「本地副本」，与是否检测到版本变化无关
        configIsBundled = if (fromRemote) false else RouteConfigLoader.isUsingBundled()
        // 内置快照没有本地副本文件，此时不显示取值时间
        configFetchedAt = if (configIsBundled) {
            ""
        } else {
            runCatching {
                val path = RouteConfigLoader.userConfigPath()
                if (!java.nio.file.Files.exists(path)) return@runCatching ""
                val at = java.nio.file.Files.getLastModifiedTime(path).toInstant()
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(java.time.ZoneId.systemDefault())
                    .format(at)
            }.getOrDefault("")
        }
    }

    /**
     * 启动后（以及之后每 6 小时）比对一次远程配置：版本变新就落地，并刷新设置页里的线路/图源数量。
     *
     * 以前只有手动点「获取配置并重新测速」才会更新，导致设置页长期显示旧配置。
     * 这里不动现有连接、也不重测——只换池子和版本号，下一轮测速/重连自然用新值。
     */
    private fun maybeRefreshConfigInBackground() {
        backgroundScope.launch {
            // 让启动测速先跑起来，别和它抢网络
            kotlinx.coroutines.delay(4_000)
            while (true) {
                if (!reprobeBusy && !link.preparingRoutes) {
                    // 以「本地副本 / 内置快照」的版本为基准，比 configVersion 状态更可靠（启动早期可能还是 0）
                    val local = runCatching { routeConfigLoader() }.getOrNull()
                    val baseVersion = local?.version ?: configVersion
                    val fetched = runCatching { RouteConfigLoader.fetchRemote() }.getOrNull()
                    if (fetched != null && fetched.first.version > baseVersion) {
                        val (remote, text) = fetched
                        runCatching { RouteConfigLoader.saveUserCopy(text) }
                        link.applyPools(remote)
                        applyConfigMeta(remote, fromRemote = true)
                        if (jmImageHost.isBlank()) jmImageHost = remote.sources2.firstOrNull().orEmpty()
                        configCheckResult = "配置已自动更新到 v${remote.version}（漫蛙 ${link.availableLines.size} 条线路 · " +
                            "${link.manwaImageCandidates.size} 个图源；可用「重新测速线路与图源」让新线路生效）"
                        showNotice("线路配置已更新到 v${remote.version}")
                    }
                }
                kotlinx.coroutines.delay(6 * 3_600_000L)
            }
        }
    }

    /** 设置页「重新测速 / 获取配置」进行中的状态。 */
    var reprobeBusy by mutableStateOf(false)
        private set

    var reprobeMessage by mutableStateOf("")
        private set

    /**
     * 设置页触发的原地测速：重新加载配置 → 逐平台测线路与图源 → 用新结果重连当前源。
     *
     * 之前这里走的是 `reprobeRoutes()` + `prepareRoutes()`，会把 `link.routesReady` 置回 false，
     * 界面立刻切回启动页并销毁设置页的协程，测速被自己取消——所以看起来“配置没更新/测速没反应”。
     * 现在不碰 `link.routesReady`，测完直接在当前界面重连。
     *
     * @param fromRemote true 表示先从远端拉配置（失败时继续用当前配置）。
     * @param reconnect 测完是否用新结果重连当前源；测试里关掉，避免真的发网络请求。
     */
    suspend fun reprobeFromSettings(fromRemote: Boolean = false, reconnect: Boolean = true) {
        if (reprobeBusy) return
        reprobeBusy = true
        error = null
        try {
            // 配置切换前后各记一份数量，用来在界面上明确告诉用户「哪里变了」
            val before = ConfigSnapshot(
                version = configVersion,
                manwaLines = link.availableLines.size,
                jmLines = link.availableLines2.size,
                manwaImages = link.manwaImageCandidates.size,
                jmImages = link.jmImageCandidates.size,
            )

            var remoteApplied = false
            val config = if (fromRemote) {
                reprobeMessage = "获取远程配置…"
                val fetched = runCatching { RouteConfigLoader.refreshFromRemote() }
                    .onFailure {
                        configCheckResult = "获取配置失败：${it.message ?: it::class.simpleName}"
                        showNotice("获取配置失败，继续使用当前配置")
                    }
                    .getOrNull()
                if (fetched != null) remoteApplied = true
                fetched ?: routeConfigLoader()
            } else {
                reprobeMessage = "读取线路配置…"
                routeConfigLoader()
            }

            if (config != null) {
                link.applyPools(config)
                applyConfigMeta(config, fromRemote = remoteApplied)
                if (jmImageHost.isBlank()) jmImageHost = config.sources2.firstOrNull().orEmpty()
            }

            if (fromRemote) {
                val after = ConfigSnapshot(
                    version = configVersion,
                    manwaLines = link.availableLines.size,
                    jmLines = link.availableLines2.size,
                    manwaImages = link.manwaImageCandidates.size,
                    jmImages = link.jmImageCandidates.size,
                )
                configCheckResult = describeConfigChange(before, after)
            }

            // 逐平台测速：线路与图源分开测，结果同时写回启动页状态，启动页不会显示旧数据
            if (isSourceEnabled(ContentSource.MANWA)) {
                reprobeMessage = "漫蛙：测速 ${manwaProbeTargets(link.availableLines).size}/${link.availableLines.size} 条线路…"
                link.setRouteStep(ContentSource.MANWA, PlatformProbe.pending("漫蛙").copy(note = "测速中…"))
                val results = probeSafely(
                    { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { platformProber.probeManwa(link.availableLines, 6_000) } },
                    emptyList(),
                )
                val best = results.filter { it.ok }.minByOrNull { it.millis }
                val image = probeImageHostsFor("漫蛙", link.manwaImageCandidates)
                if (best != null) {
                    link.planManwa = best.line
                    runCatching { store.putState(KEY_PLAN_MANWA, best.line) }
                    recordProbeHistory(best.line, best.millis)
                }
                if (image != null) {
                    link.planManwaImage = image.first
                    manwaImageHost = image.first
                    runCatching { store.putState(KEY_PLAN_MANWA_IMAGE, image.first) }
                }
                link.setRouteStep(
                    ContentSource.MANWA,
                    summarize(
                        name = "漫蛙",
                        results = results,
                        previous = link.planManwa,
                        image = image?.first.orEmpty(),
                        imageFallback = link.planManwaImage,
                    ).copy(total = link.availableLines.size, note = probeNote(results, link.planManwa)),
                )
            }

            if (isSourceEnabled(ContentSource.JM)) {
                reprobeMessage = "JM：测速 ${link.availableLines2.size} 条线路…"
                link.setRouteStep(ContentSource.JM, PlatformProbe.pending("JM").copy(note = "测速中…"))
                if (jmImageHost.isBlank()) {
                    link.setRouteStep(
                        ContentSource.JM,
                        PlatformProbe(name = "JM", done = true, error = "配置里没有 JM 图源（sources2）"),
                    )
                } else {
                    val candidates = orderedByHistory(link.availableLines2).take(JM_PROBE_LIMIT)
                    val results = probeSafely(
                        { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { platformProber.probeJm(candidates, jmImageHost, 5_000) } },
                        emptyList(),
                    )
                    val best = results.filter { it.ok }.minByOrNull { it.millis }
                    val image = probeImageHostsFor("JM", link.jmImageCandidates)
                    if (best != null) {
                        link.planJm = best.line
                        runCatching { store.putState(KEY_PLAN_JM, best.line) }
                        recordProbeHistory(best.line, best.millis)
                    }
                    if (image != null) {
                        link.planJmImage = image.first
                        jmImageHost = image.first
                        runCatching { store.putState(KEY_PLAN_JM_IMAGE, image.first) }
                    }
                    link.setRouteStep(
                        ContentSource.JM,
                        summarize(
                            name = "JM",
                            results = results,
                            previous = link.planJm,
                            image = image?.first.orEmpty(),
                            imageFallback = link.planJmImage,
                        ).copy(total = link.availableLines2.size, note = probeNote(results, link.planJm)),
                    )
                }
            }

            if (isSourceEnabled(ContentSource.PICACG)) {
                reprobeMessage = "哔咔：测速 ${link.picacgLines.size} 条线路…"
                link.setRouteStep(ContentSource.PICACG, PlatformProbe.pending("哔咔").copy(note = "测速中…"))
                val results = probeSafely(
                    { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { platformProber.probePicacg(link.picacgLines, 4_000) } },
                    emptyList(),
                )
                val best = results.filter { it.ok }.minByOrNull { it.millis }
                val image = probeImageHostsFor("哔咔", link.picacgImageCandidates)
                if (best != null) {
                    link.planPicacg = best.line
                    runCatching { store.putState(KEY_PLAN_PICACG, best.line) }
                    recordProbeHistory(best.line, best.millis)
                }
                if (image != null) {
                    link.planPicacgImage = image.first
                    link.picacgImageHost = image.first
                    runCatching { store.putState(KEY_PLAN_PICACG_IMAGE, image.first) }
                }
                link.setRouteStep(
                    ContentSource.PICACG,
                    summarize(
                        name = "哔咔",
                        results = results,
                        previous = link.planPicacg,
                        image = image?.first.orEmpty(),
                        imageFallback = link.planPicacgImage,
                    ).copy(total = link.picacgLines.size, note = probeNote(results, link.planPicacg)),
                )
            }

            link.refreshImageHostGroups()
            markFullProbeDone()

            if (reconnect) {
                // 用新线路/图源重连当前源，否则界面还是旧连接（看起来“配置没生效”）
                reprobeMessage = "重新连接当前平台…"
                clearSourceRuntime()
                bootstrap()
                reprobeMessage = "已完成"
                showNotice("线路与图源已更新：漫蛙 ${link.planManwa.ifBlank { "未选中" }}")
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            reprobeMessage = "测速失败：${e.message ?: e::class.simpleName}"
            showNotice("重新测速失败：${e.message ?: e::class.simpleName}")
        } finally {
            reprobeBusy = false
        }
    }

    /** 兼容旧调用：检查更新 = 拉远端配置 + 重新测速。 */
    suspend fun checkConfigUpdate() {
        reprobeFromSettings(fromRemote = true)
    }

    /**
     * 导出诊断日志：配置版本、线路/图源状态、测速历史、最近的错误与 crash.log。
     * 返回生成的文件路径。
     */
    fun exportDiagnostics(): String {
        val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home")
        val dir = java.nio.file.Path.of(appData, "ZYComic")
        runCatching { java.nio.file.Files.createDirectories(dir) }
        val stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .format(java.time.LocalDateTime.now())
        val file = dir.resolve("diagnostics-$stamp.txt")
        val text = buildString {
            appendLine("=== CFComic 诊断日志 ===")
            appendLine("生成时间: " + java.time.LocalDateTime.now())
            appendLine("系统: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})")
            appendLine("Java: ${System.getProperty("java.version")} · ${System.getProperty("java.vendor")}")
            appendLine("数据目录: $dir")
            appendLine()
            appendLine("--- 配置 ---")
            appendLine("配置版本: v$configVersion（内置=$configIsBundled）")
            appendLine("漫蛙: 线路 ${link.availableLines.size} 条 / 图源 ${link.manwaImageCandidates.size} 个 / 当前线路 ${link.planManwa.ifBlank { "未选择" }}")
            appendLine("JM: 线路 ${link.availableLines2.size} 条 / 图源 ${link.jmImageCandidates.size} 个 / 当前线路 ${link.planJm.ifBlank { "未选择" }}")
            appendLine("哔咔: 线路 ${link.picacgLines.size} 条 / 图源 ${link.picacgImageCandidates.size} 个 / 当前线路 ${link.planPicacg.ifBlank { "未选择" }}")
            appendLine("哔咔: 当前线路 ${link.planPicacg.ifBlank { "未选择" }}")
            appendLine("漫蛙图源: ${link.planManwaImage.ifBlank { "未选择" }}（${link.manwaImageCandidates.size} 个候选）")
            appendLine("JM 图源: ${jmImageHost.ifBlank { "未选择" }}（${link.jmImageCandidates.size} 个候选）")
            appendLine("哔咔图源: ${link.picacgImageHost.ifBlank { "未选择" }}")
            appendLine()
            appendLine("--- 测速历史（前 15）---")
            link.probeHistorySnapshot().entries
                .sortedBy { it.value }
                .take(15)
                .forEach { entry -> appendLine("${entry.key}  ${entry.value}ms") }
            appendLine()
            appendLine("--- 状态 ---")
            appendLine("当前模式: ${appMode.name} · 当前页面: ${screen::class.simpleName}")
            appendLine("书签: 漫画 ${bookmarks.size} 条 / 小说 ${novel.bookmarks.size} 条")
            appendLine("已读章节记录: ${chapterReadMap.values.sumOf { it.size }} 条")
            appendLine("下载: ${downloads.downloadedChapters().size} 章已下载")
            appendLine("扩展: ${installedExtensionKeys.size} 个已安装")
            appendLine("最近错误: ${error?.takeIf { it.isNotBlank() } ?: "无"}")
            appendLine("最近提示: ${notice.ifBlank { "无" }}")
            appendLine()
            appendLine("--- crash.log ---")
            val crash = dir.resolve("crash.log")
            if (java.nio.file.Files.exists(crash)) {
                appendLine(runCatching {
                    java.nio.file.Files.readAllBytes(crash).toString(Charsets.UTF_8).takeLast(8000)
                }.getOrDefault("(读取失败)"))
            } else {
                appendLine("(没有崩溃日志)")
            }
        }
        runCatching { java.nio.file.Files.write(file, text.toByteArray()) }
        return file.toString()
    }

    /**
     * 从远程刷新线路配置并重新引导。
     * 打包版首次启动用的是 jar 内置快照，线路可能过期，靠这个手动更新。
     */
    suspend fun refreshConfig() {
        reprobeFromSettings(fromRemote = true)
    }
    /** 重新下载一个失败的任务（重新取页再入队）。 */
    suspend fun retryDownload(task: com.zycomic.app.download.DownloadTask) {
        downloads.cancel(task.chapterId)
        downloadChapter(
            manga = Manga(id = task.mangaId, name = task.mangaTitle),
            chapter = Chapter(id = task.chapterId, name = task.chapterName),
        )
    }
    fun refreshStats() {
        val downloaded = downloads.downloadedChapters()
        stats = StorageStats(
            shelf = shelfItems.size,
            history = recentItems.size,
            downloadChapters = downloaded.size,
            downloadBytes = downloaded.sumOf { it.bytes },
        )
    }

    /** 切换书架分类筛选（null=全部）。 */
    fun selectCategory(id: Long?) {
        selectedCategory = id
        refreshLibrary()
    }

    /** 新建分类并立即选中。 */
    fun createCategory(name: String): Boolean {
        val id = store.createCategory(name) ?: return false
        categories = store.categories()
        selectCategory(id)
        return true
    }

    /** 删除分类（书回到未分类）。 */
    fun deleteCategory(id: Long) {
        store.deleteCategory(id)
        categories = store.categories()
        if (selectedCategory == id) selectedCategory = null
        refreshLibrary()
    }

    /** 把一本书归到某个分类（0 = 未分类）。 */
    fun assignCategory(mangaId: String, categoryId: Long) {
        store.setCategory(mangaId, categoryId)
        refreshLibrary()
    }
    /** 历史列表（按最近阅读倒序）。 */
    var historyItems by mutableStateOf<List<com.zycomic.app.storage.ShelfItem>>(emptyList())
        private set

    /** 按当前模式过滤：漫画模式排除小说，小说模式只留小说。 */
    val shelfItemsForMode: List<com.zycomic.app.storage.ShelfItem>
        get() = if (appMode == AppMode.NOVEL) {
            shelfItems.filter { it.source.equals("novel", ignoreCase = true) }
        } else {
            shelfItems.filterNot { it.source.equals("novel", ignoreCase = true) }
        }

    val historyItemsForMode: List<com.zycomic.app.storage.ShelfItem>
        get() = if (appMode == AppMode.NOVEL) {
            historyItems.filter { it.source.startsWith("novel", ignoreCase = true) }
        } else {
            historyItems.filterNot { it.source.startsWith("novel", ignoreCase = true) }
        }

    /** 删除单条历史（书架上的条目只是去掉历史进度，不影响收藏）。 */
    fun removeHistoryItem(mangaId: String) {
        // 书架上的书只清进度，不能把收藏一起删了
        val onShelf = runCatching { store.get(mangaId)?.onShelf }.getOrNull() == true
        runCatching { if (onShelf) store.clearProgressOnly(mangaId) else store.forget(mangaId) }
        refreshHistory()
        refreshLibrary()
        showNotice("已删除这条历史")
    }

    /** 重新读取历史。进入历史页时调用。 */
    fun refreshHistory() {
        historyItems = runCatching { store.recent(200) }.getOrDefault(emptyList())
    }

    /**
     * 打开一条历史记录。
     *
     * 先按记录里的来源切到对应源（漫蛙 / JM / 哔咔 / 本地 / 插件），再进详情页——
     * 否则 JM 的漫画在漫蛙源下打开会查不到。
     */
    /** 书架点封面：和历史上一样，先找能打开该作品的源，再进详情页。 */
    suspend fun openShelfItem(item: com.zycomic.app.storage.ShelfItem) = openHistoryItem(item)

    suspend fun openHistoryItem(item: com.zycomic.app.storage.ShelfItem) {
        // 小说走独立链路（source = novel 或 novel|规则名），不要按漫画的源去探测
        if (item.source.startsWith("novel", ignoreCase = true)) {
            val wantedRule = item.source.substringAfter('|', "").trim()
            val info = com.zycomic.app.novel.NovelInfo(
                url = item.mangaId,
                title = item.title.ifBlank { "小说" },
                author = item.author,
                cover = item.coverUrl,
            )
            // 优先用书架里记录的源；没有记录或已删除，就按顺序试所有书源
            val host = runCatching { java.net.URI(item.mangaId).host.orEmpty() }.getOrDefault("")
            val order = buildList {
                // 1. 书名页域名与书源 baseUrls 匹配的优先（几乎立刻命中）
                // 2. 其次是书架里记录的规则
                // 3. 最后再逐个试
                if (host.isNotBlank()) {
                    novel.rules.indices.filter { i ->
                        novel.rules[i].baseUrls.any { it.contains(host, ignoreCase = true) }
                    }.forEach { add(it) }
                }
                val matched = novel.rules.indexOfFirst { it.name.equals(wantedRule, ignoreCase = true) }
                if (matched >= 0) add(matched)
                novel.rules.indices.forEach { if (it !in this) add(it) }
            }
            novel.info = info
            busy = true
            status = "正在找这本书对应的书源…"
            novel.chapters = emptyList()
            try {
                for (index in order) {
                    val rule = novel.rules.getOrNull(index) ?: continue
                    status = "尝试书源：${rule.name}"
                    val chapters = runCatching {
                        com.zycomic.app.novel.RuleNovelSource(rule).chapters(item.mangaId)
                    }.getOrDefault(emptyList())
                    if (chapters.isNotEmpty()) {
                        novel.selectNovelRule(index)
                        if (item.source != "novel|${rule.name}") {
                            store.setSource(item.mangaId, "novel|${rule.name}")
                        }
                        novel.chapters = chapters
                        go(Screen.NovelDetail(info))
                        return
                    }
                }
                // 都取不到章节：仍然进详情页，并明确告诉用户原因
                error = "这本书在本地所有书源里都取不到目录，可能源站改版或被限流；可以到小说搜索里搜同名书"
                go(Screen.NovelDetail(info))
                return
            } finally {
                busy = false
                status = ""
            }
        }
        val manga = Manga(
            id = item.mangaId,
            name = item.title.ifBlank { item.mangaId },
            picx = item.coverUrl,
            author = item.author,
        )
        val preferred = sourceForHistoryTag(item.source)

        // 老版本的历史没有写 source（默认 manwa），JM/哔咔的记录会打不开。
        // 这里按「首选源 → 其他源」依次探测，能打开哪个就用哪个，并把正确来源写回数据库。
        val candidates = buildList {
            add(preferred)
            ContentSource.entries.forEach { if (it != preferred) add(it) }
        }.filter { usableSource(it) }

        for (candidate in candidates) {
            if (source != candidate) switchSource(candidate)
            val found = runCatching { detailOf(manga, requireChapters = true) }.getOrNull()
            if (found != null) {
                if (item.source != sourceTag(candidate)) {
                    store.setSource(item.mangaId, sourceTag(candidate))
                }
                go(Screen.Detail(manga))
                refreshHistory()
                return
            }
        }
        // 都打不开就按原样进详情页，让用户看到错误
        if (source != preferred && usableSource(preferred)) switchSource(preferred)
        go(Screen.Detail(manga))
    }

    /**
     * 右键「继续阅读」：直接打开上次读到的章节，不经过详情页。
     *
     * 记录来自别的源时会先切到那个源，并确认这本书在该源能打开；都不行再退回「打开详情」。
     */
    suspend fun resumeHistoryItem(item: ShelfItem) {
        if (item.lastChapterId.isBlank()) {
            showNotice("还没有阅读进度，先进详情页选章节")
            openHistoryItem(item)
            return
        }
        val preferred = sourceForHistoryTag(item.source)
        val candidates = buildList {
            add(preferred)
            ContentSource.entries.forEach { if (it != preferred) add(it) }
        }.filter { usableSource(it) }

        for (candidate in candidates) {
            // 记录就是当前源且标签一致：不用探测，直接续读
            val sameSource = candidate == source &&
                (item.source.equals(sourceTag(candidate), ignoreCase = true) ||
                    item.source.equals(candidate.name.lowercase(), ignoreCase = true))
            if (!sameSource) {
                runCatching { if (source != candidate) switchSource(candidate) }
                if (currentSourceApi.id != candidate) continue
                val found = runCatching {
                    detailOf(Manga(id = item.mangaId, name = item.title, picx = item.coverUrl))
                }.getOrNull()
                if (found == null) continue
            }
            resume(item)
            return
        }
        showNotice("没能定位到这本书的来源，正在打开详情")
        openHistoryItem(item)
    }

    /** 列表滚动位置：key → 第一项序号（切走再回来恢复，不必每次滚回顶部）。 */
    private val listScrollIndex = mutableMapOf<String, Int>()

    fun scrollIndexOf(key: String): Int = listScrollIndex[key] ?: 0

    fun rememberScrollIndex(key: String, index: Int) {
        listScrollIndex[key] = index.coerceAtLeast(0)
    }

    /** 命令面板（Ctrl+K）开关。 */
    var showCommandPalette by mutableStateOf(false)
        private set

    fun toggleCommandPalette() {
        showCommandPalette = !showCommandPalette
    }

    fun closeCommandPalette() {
        showCommandPalette = false
    }

    /** 这个源当前是否可用（避免为没登录/没插件的源做无意义探测）。 */
    private fun usableSource(target: ContentSource): Boolean = when (target) {
        ContentSource.MANWA -> true
        ContentSource.JM -> true
        ContentSource.PICACG -> picacgLoggedIn
        ContentSource.LOCAL -> localRoot.isNotBlank()
        ContentSource.PLUGIN -> activePlugin != null
    }

    fun clearHistory() {
        val removed = store.clearHistory()
        refreshLibrary()
        refreshStats()
        error = if (removed > 0) null else "没有可清空的历史"
    }

    fun clearDownloads() {
        val removed = downloads.deleteAll()
        invalidateDownloads()
        refreshStats()
        error = if (removed > 0) null else "没有已下载的章节"
    }
    // ==================== 书架 ====================

    /** 阅读器内翻到上一话/下一话：先落当前进度，再打开目标章节（失败会回填 error）。 */
    suspend fun openAdjacentChapter(reader: Screen.Reader, targetChapterId: String, currentPage: Int) {
        recordProgress(reader, currentPage)
        openChapter(
            mangaId = reader.mangaId,
            mangaTitle = reader.mangaTitle,
            coverUrl = reader.coverUrl,
            chapterId = targetChapterId,
            chapterName = "",
            startPage = 0,
        )
    }
    fun refreshLibrary() {
        categories = store.categories()
        val comicShelf = store.shelf(ContentKindValue.COMIC)
        val base = selectedCategory?.let { id -> comicShelf.filter { it.categoryId == id } } ?: comicShelf
        shelfItems = when (shelfSort) {
            ShelfSort.ADDED -> base.sortedByDescending { it.addedAt }
            ShelfSort.LAST_READ -> base.sortedByDescending { it.lastReadAt }
            ShelfSort.TITLE -> base.sortedBy { it.title.lowercase() }
        }
        // 小说书架/历史完全独立，不走漫画的分类、排序、筛选
        novel.shelfItems = store.shelf(ContentKindValue.NOVEL)
            .sortedByDescending { maxOf(it.addedAt, it.lastReadAt) }
        recentItems = store.recent(ContentKindValue.COMIC, 400)
        novel.recentItems = store.recent(ContentKindValue.NOVEL, 400)
            .filter { !it.onShelf }
            .sortedByDescending { it.lastReadAt }
        readStats = store.readStats()
    }




    fun isOnShelf(mangaId: String): Boolean =
        shelfItems.any { it.mangaId == mangaId } || runCatching { store.get(mangaId)?.onShelf }.getOrNull() == true

    fun addToShelf(manga: Manga) {
        store.addToShelf(
            ShelfItem(
                mangaId = manga.id,
                source = activeSource().name.lowercase(),
                knownChapters = manga.chapterList.size,
                title = manga.name,
                coverUrl = ChapterUrls.cover(manga).orEmpty(),
                author = manga.author,
            ),
        )
        refreshLibrary()
        if (activeSource() == ContentSource.MANWA) syncManwaFavorite(manga.id, add = true)
    }

    /**
     * 本地书架变化后同步站点收藏（漫蛙已登录时才做）。
     *
     * 附加动作：线路不通/未登录/失败都静默跳过，绝不回滚本地书架。
     */
    private fun syncManwaFavorite(mangaId: String, add: Boolean) {
        if (!manwaLoggedIn || mangaId.isBlank()) return
        backgroundScope.launch {
            try {
                if (!ensureManwaSession()) return@launch
                manwaCall { it.setFavorite(mangaId, add) }
                manwaSyncResult = if (add) "已同步到站点收藏" else "已从站点取消收藏"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 站点同步失败不影响本地书架
            }
        }
    }

    private fun isManwaShelfItem(mangaId: String): Boolean =
        store.get(mangaId)?.source.equals(sourceTag(ContentSource.MANWA), ignoreCase = true)

    // ==================== 浏览页多选 ====================

    /** 浏览页多选模式开关（长按不好用，桌面端用显式按钮）。 */
    var browseSelectionMode by mutableStateOf(false)
        private set

    /** 已选中的漫画 id。 */
    var browseSelection by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 批量下载是否在跑（按钮据此禁用）。 */
    var browseBatchBusy by mutableStateOf(false)
        private set

    var browseBatchStatus by mutableStateOf("")
        private set

    fun toggleBrowseSelectionMode() {
        browseSelectionMode = !browseSelectionMode
        if (!browseSelectionMode) browseSelection = emptySet()
    }

    fun toggleBrowseSelection(id: String) {
        browseSelection = if (id in browseSelection) browseSelection - id else browseSelection + id
    }

    fun clearBrowseSelection() {
        browseSelection = emptySet()
    }

    /** 多选只作用于当前可见集：搜索页按筛选/排序后的结果，浏览页按 rank。 */
    private fun currentBrowseList(): List<Manga> =
        if (screen == Screen.Search) visibleSearchResults else rank

    /** 当前列表里被选中的漫画（按列表顺序）。 */
    fun selectedBrowseMangas(): List<Manga> =
        currentBrowseList().filter { it.id in browseSelection }

    /** 筛选/排序或结果替换后，已选 id 可能已不在可见集里：裁掉避免计数与动作不一致。 */
    private fun pruneBrowseSelectionToVisible() {
        // 浏览页沿用 rank 的原语义，只裁剪搜索页
        if (screen != Screen.Search || browseSelection.isEmpty()) return
        val visibleIds = visibleSearchResults.map { it.id }.toSet()
        if (browseSelection.any { it !in visibleIds }) {
            browseSelection = browseSelection.filterTo(mutableSetOf()) { it in visibleIds }
        }
    }

    fun selectAllBrowse() {
        val visibleIds = currentBrowseList().map { it.id }.toSet()
        val allVisibleSelected = visibleIds.isNotEmpty() && visibleIds.all { it in browseSelection }
        // 搜索页与书架/历史一致：已全选时再点就是取消全选；浏览页保持只全选的原行为
        browseSelection = if (screen == Screen.Search && allVisibleSelected) emptySet() else visibleIds
    }

    /** 当前列表（浏览页 / 搜索结果）的条目数：多选条据此显示「全选 / 取消全选」。 */
    fun visibleBrowseCount(): Int = currentBrowseList().size

    /** 批量加入书架；返回新增数量（已在书架的会跳过）。 */
    fun addBrowseSelectionToShelf(): Int = addMangasToShelf(selectedBrowseMangas())

    /** 批量加入书架（纯逻辑，便于离线测试）。 */
    fun addMangasToShelf(targets: List<Manga>): Int {
        if (targets.isEmpty()) return 0
        var added = 0
        val addedIds = mutableListOf<String>()
        targets.forEach { manga ->
            if (store.get(manga.id)?.onShelf == true) return@forEach
            store.addToShelf(
                ShelfItem(
                    mangaId = manga.id,
                    source = activeSource().name.lowercase(),
                    knownChapters = manga.chapterList.size,
                    title = manga.name,
                    coverUrl = ChapterUrls.cover(manga).orEmpty(),
                    author = manga.author,
                ),
            )
            addedIds += manga.id
            added++
        }
        refreshLibrary()
        if (activeSource() == ContentSource.MANWA) {
            addedIds.forEach { syncManwaFavorite(it, add = true) }
        }
        showNotice(if (added == 0) "选中的 ${targets.size} 本都已在书架" else "已加入书架：$added 本")
        return added
    }

    /**
     * 批量下载：把选中漫画的**全部章节**入队。
     *
     * 首次进入会先拉一次详情拿章节（列表里没有章节信息），
     * 进度通过 [browseBatchStatus] 显示；单本失败不影响其它。
     */
    suspend fun downloadBrowseSelection() {
        val targets = selectedBrowseMangas()
        if (targets.isEmpty()) return
        if (browseBatchBusy) return
        browseBatchBusy = true
        var ok = 0
        var failed = 0
        try {
            targets.forEachIndexed { index, manga ->
                browseBatchStatus = "下载排队 ${index + 1}/${targets.size}：${manga.name}"
                val detail = runCatching { detailOf(manga) }.getOrNull()
                val chapters = detail?.chapterList.orEmpty()
                if (chapters.isEmpty()) {
                    failed++
                    return@forEachIndexed
                }
                chapters.forEach { chapter ->
                    runCatching { downloadChapter(detail ?: manga, chapter) }
                }
                ok++
            }
            browseBatchStatus = "已排队 $ok 本" + if (failed > 0) "，失败 $failed 本" else ""
            showNotice(browseBatchStatus)
        } finally {
            browseBatchBusy = false
        }
    }

    fun removeFromShelf(mangaId: String) {
        val wasManwa = isManwaShelfItem(mangaId)
        store.removeFromShelf(mangaId)
        forgetHidden(mangaId)
        refreshLibrary()
        if (wasManwa) syncManwaFavorite(mangaId, add = false)
    }

    // ==================== 书架隐藏（隐身） ====================

    /** 这本书在书架上是否被「隐藏」。 */
    fun isShelfHidden(mangaId: String): Boolean = mangaId in hiddenShelfIds

    /**
     * 这本书现在是否要显示成占位（隐藏了 + 本会话还没解锁）。
     *
     * 没设口令却存在隐藏条目（数据被外部改过）时也当遮住处理，不能漏出书名。
     */
    fun isShelfMasked(mangaId: String): Boolean = isShelfHidden(mangaId) && !shelfHideUnlocked

    /** 当前需要遮住的漫画 id 集合（历史页等列表页用它判断要不要遮）。 */
    val maskedShelfIds: Set<String>
        get() = if (shelfHideUnlocked) emptySet() else hiddenShelfIds

    /** 书架上被隐藏的本数（漫画 + 小说）。 */
    val hiddenShelfCount: Int
        get() {
            if (hiddenShelfIds.isEmpty()) return 0
            val ids = (shelfItems + novel.shelfItems).map { it.mangaId }.toSet()
            return hiddenShelfIds.count { it in ids }
        }

    /** 隐藏这几本（隐身显示）。没设口令也能隐藏：设置页会提示先设口令。 */
    fun hideShelfItems(mangaIds: List<String>) {
        val ids = mangaIds.filter { it.isNotBlank() }
        if (ids.isEmpty()) return
        hiddenShelfIds = hiddenShelfIds + ids
        persistHiddenShelf()
        showNotice("已隐藏 ${ids.size} 本（书名与封面已遮住）")
    }

    /**
     * 请求隐藏：还没设口令就像挂起，等界面弹「设置隐藏口令」框设好后再落（见 [confirmPendingHide]）。
     *
     * 书架、历史、浏览页的所有隐藏入口都走这里，保证「第一次隐藏必须先设口令」。
     */
    fun requestHideShelfItems(mangaIds: List<String>) {
        val ids = mangaIds.filter { it.isNotBlank() }
        if (ids.isEmpty()) return
        if (!hasShelfHidePassword) {
            pendingHideIds = ids
            return
        }
        hideShelfItems(ids)
    }

    /** 口令框关掉：设好了就把挂起的隐藏落下去，取消就什么也不做。 */
    fun confirmPendingHide() {
        val ids = pendingHideIds ?: return
        pendingHideIds = null
        if (hasShelfHidePassword) hideShelfItems(ids)
    }

    fun cancelPendingHide() {
        pendingHideIds = null
    }

    /** 点到了被隐藏的书（书架/历史/浏览）：弹口令框。 */
    fun requestShelfHideUnlock() {
        shelfHideUnlockPrompt = true
    }

    fun dismissShelfHideUnlock() {
        shelfHideUnlockPrompt = false
    }

    /**
     * 浏览页右键「隐藏」：不在书架的先加进书架，再标记隐藏。
     *
     * 这样「隐藏」之后在书架里能看到这条（占位状态），不会变成一条谁都找不到的记录。
     */
    fun requestHideManga(manga: Manga) {
        val added = addShelfItemSilently(manga)
        if (added) refreshLibrary()
        requestHideShelfItems(listOf(manga.id))
    }

    /** 浏览页多选「隐藏」：不在书架的先批量加入书架，再一起隐藏。 */
    fun hideBrowseSelection(): Int {
        val targets = selectedBrowseMangas()
        if (targets.isEmpty()) return 0
        var added = false
        targets.forEach { if (addShelfItemSilently(it)) added = true }
        if (added) refreshLibrary()
        clearBrowseSelection()
        requestHideShelfItems(targets.map { it.id })
        return targets.size
    }

    /** 加书架（不刷新、不提示）；返回是否新增。 */
    private fun addShelfItemSilently(manga: Manga): Boolean {
        if (store.get(manga.id)?.onShelf == true) return false
        store.addToShelf(
            ShelfItem(
                mangaId = manga.id,
                source = activeSource().name.lowercase(),
                knownChapters = manga.chapterList.size,
                title = manga.name,
                coverUrl = ChapterUrls.cover(manga).orEmpty(),
                author = manga.author,
            ),
        )
        return true
    }

    /** 取消隐藏（已解锁或从菜单里直接点）。 */
    fun unhideShelfItems(mangaIds: List<String>) {
        val ids = mangaIds.toSet()
        if (ids.isEmpty()) return
        hiddenShelfIds = hiddenShelfIds - ids
        persistHiddenShelf()
        showNotice("已取消隐藏 ${ids.size} 本")
    }

    /**
     * 请求取消隐藏：还锁着（有口令 + 没解锁）就先弹口令框，不能绕过口令点一下就露出来。
     *
     * 书架多选、历史右键与多选都走这里。
     */
    fun requestUnhideShelfItems(mangaIds: List<String>) {
        val ids = mangaIds.filter { it.isNotBlank() }
        if (ids.isEmpty()) return
        if (shelfHideUnlocked || !hasShelfHidePassword || ids.none { isShelfMasked(it) }) {
            unhideShelfItems(ids)
        } else {
            requestShelfHideUnlock()
        }
    }

    private fun forgetHidden(mangaId: String) {
        if (mangaId in hiddenShelfIds) {
            hiddenShelfIds = hiddenShelfIds - mangaId
            persistHiddenShelf()
        }
    }

    private fun persistHiddenShelf() {
        runCatching { store.putState(KEY_SHELF_HIDDEN, com.zycomic.app.novel.NovelRuleJson.encodeToString(hiddenShelfIds)) }
    }

    /** 已保存的隐藏口令（解密后）；没有则 null。 */
    private fun storedShelfHidePassword(): String? {
        val blob = runCatching { store.getState(KEY_SHELF_HIDE_PWD) }.getOrNull().orEmpty()
        if (blob.isBlank()) return null
        return SecretStore.decrypt(blob, secretKey)
    }

    /**
     * 设置（或修改）隐藏口令。已有口令时必须先给对 [old]。
     *
     * @return 错误文案，null 表示成功
     */
    fun setShelfHidePassword(fresh: String, old: String? = null): String? {
        val pwd = fresh.trim()
        if (pwd.length < 4) return "口令至少 4 位"
        val saved = storedShelfHidePassword()
        if (saved != null && saved != old?.trim()) return "原口令不对"
        runCatching { store.putState(KEY_SHELF_HIDE_PWD, SecretStore.encrypt(pwd, secretKey)) }
        hasShelfHidePassword = true
        // 刚设完口令先上锁：马上能看到遮挡效果
        shelfHideUnlocked = false
        showNotice(if (saved == null) "已设置隐藏口令" else "已修改隐藏口令并重新上锁")
        return null
    }

    /** 清除隐藏口令（同时取消全部隐藏，否则隐藏的书就再没保护了）。 */
    fun clearShelfHidePassword(old: String? = null): String? {
        val saved = storedShelfHidePassword()
        if (saved != null && saved != old?.trim()) return "原口令不对"
        runCatching { store.putState(KEY_SHELF_HIDE_PWD, "") }
        hasShelfHidePassword = false
        shelfHideUnlocked = false
        hiddenShelfIds = emptySet()
        persistHiddenShelf()
        showNotice("已清除隐藏口令，隐藏的书已全部显示")
        return null
    }

    /** 输入口令解锁（只对本次会话有效）。返回错误文案，null 表示成功。 */
    fun unlockShelfHide(input: String): String? {
        val saved = storedShelfHidePassword()
        if (saved == null) {
            shelfHideUnlocked = true
            return null
        }
        if (input.trim() != saved) return "口令不对"
        shelfHideUnlocked = true
        return null
    }

    /** 重新上锁（隐藏的书马上又变回占位）。 */
    fun lockShelfHide() {
        shelfHideUnlocked = false
    }

    /** 批量：移动到分类。 */
    fun assignCategoryMany(mangaIds: List<String>, categoryId: Long) {
        mangaIds.forEach { runCatching { store.setCategory(it, categoryId) } }
        refreshLibrary()
        showNotice("已移动 ${mangaIds.size} 本到分类")
    }

    /** 批量：移出书架（保留历史）。 */
    fun removeFromShelfMany(mangaIds: List<String>) {
        val manwaIds = mangaIds.filter { isManwaShelfItem(it) }
        mangaIds.forEach { runCatching { store.removeFromShelf(it) } }
        mangaIds.forEach { forgetHidden(it) }
        refreshLibrary()
        manwaIds.forEach { syncManwaFavorite(it, add = false) }
        showNotice("已移出书架 ${mangaIds.size} 本")
    }

    /** 批量：标记已读（把进度推到最后一页）。 */
    fun markReadMany(mangaIds: List<String>) {
        mangaIds.forEach { id ->
            val item = store.get(id) ?: return@forEach
            runCatching {
                store.recordProgress(
                    mangaId = item.mangaId,
                    title = item.title,
                    coverUrl = item.coverUrl,
                    chapterId = item.lastChapterId,
                    chapterName = item.lastChapterName,
                    page = item.lastPageTotal.coerceAtLeast(1),
                    total = item.lastPageTotal.coerceAtLeast(1),
                    source = item.source,
                )
            }
            updatedManga = updatedManga - id
        }
        refreshLibrary()
        showNotice("已标记已读 ${mangaIds.size} 本")
    }

    fun toggleShelf(manga: Manga) {
        if (isOnShelf(manga.id)) removeFromShelf(manga.id) else addToShelf(manga)
    }

    /** 记录阅读进度（由阅读器滚动时调用，调用方负责防抖）。 */
    suspend fun recordProgress(reader: Screen.Reader, page: Int) {
        // 落盘放 IO；withContext 返回后回到调用方（Compose 主线程）再刷新状态
        withContext(Dispatchers.IO) {
            store.recordProgress(
                mangaId = reader.mangaId,
                title = reader.mangaTitle,
                coverUrl = reader.coverUrl,
                chapterId = reader.chapterId,
                chapterName = reader.chapterName,
                page = page,
                total = reader.pages.size,
                source = sourceTag(activeSource()),
            )
        }
        refreshLibrary()
    }

    // ==================== 导航 ====================

    fun go(screen: Screen) {
        error = null
        rememberModeScreen()
        // 回到列表类页面时，全局搜索临时指定的来源要失效，否则浏览/搜索会拿错源的接口
        if (isListScreen(screen)) clearOverrideSource()
        // 入栈到「当前页面所属模式」的栈；跨模式导航（如历史里点小说）先切模式
        if (isNovelScreen(this.screen)) novelBackStack.add(this.screen) else comicBackStack.add(this.screen)
        this.screen = screen
        // 只有明确归属某个模式的页面才切换模式；书架/历史/设置是共用页，保持当前模式
        modeOfScreen(screen)?.let { appMode = it }
    }

    /** 记录当前页面属于哪个模式，供切换时恢复。 */
    private fun rememberModeScreen() {
        val current = this.screen
        val belongsToNovel = isNovelScreen(current) ||
            (modeOfScreen(current) == null && appMode == AppMode.NOVEL)
        if (belongsToNovel) lastNovelScreen = current else lastComicScreen = current
    }

    /** 切到顶层页（顶栏标签用），清空返回栈。 */
    fun root(screen: Screen) {
        error = null
        rememberModeScreen()
        clearOverrideSource()
        // 清「当前模式」的栈：共用页（书架/历史/设置）不会把模式弄混
        stackForNovel().clear()
        this.screen = screen
        modeOfScreen(screen)?.let { appMode = it }
    }

    fun back() {
        val stack = stackForNovel()
        val previous = if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else null
        val target = previous ?: if (appMode == AppMode.NOVEL) Screen.NovelBrowse else Screen.Browse
        if (isListScreen(target)) clearOverrideSource()
        this.screen = target
    }
}
/** 历史/书架记录里的来源标签 → 内容源。 */
fun sourceForHistoryTag(tag: String): ContentSource = when (tag.lowercase()) {
    "jm" -> ContentSource.JM
    "picacg" -> ContentSource.PICACG
    "local" -> ContentSource.LOCAL
    "plugin" -> ContentSource.PLUGIN
    else -> ContentSource.MANWA
}
/** 线路候选顺序：上次成功的线路优先，其余按配置顺序，去重。 */
fun routeCandidates(last: String?, configured: List<String>): List<String> =
    (listOfNotNull(last?.trim()?.takeIf { it.isNotEmpty() }) + configured.map { it.trim() })
        .filter { it.isNotEmpty() }
        .distinct()

/** 内容源的短标签（数据库来源字段、界面 source 条共用）。 */
fun ContentSource.tag(): String = when (this) {
    ContentSource.JM -> "jm"
    ContentSource.PICACG -> "picacg"
    ContentSource.LOCAL -> "local"
    ContentSource.PLUGIN -> "plugin"
    ContentSource.MANWA -> "manwa"
}

/** 三个需要启动测速的网络平台；本地/插件不参与。 */
fun ContentSource.isNetworkSource(): Boolean =
    this == ContentSource.MANWA || this == ContentSource.JM || this == ContentSource.PICACG
/** 搜索历史最多保留多少条。 */
const val SEARCH_HISTORY_LIMIT = 20

/**
 * 阅读缩放范围与步进：<1 图片变窄居中（连续阅读想一屏多看几张），>1 放大。
 * 放在顶层而不是 AppState 的私有 companion 里，阅读器界面也要用。
 */
const val READER_ZOOM_MIN = 0.5f
const val READER_ZOOM_MAX = 3f
const val READER_ZOOM_STEP = 0.1f
const val READER_ZOOM_DEFAULT = 1f

/** 整章预取并发数范围：太小追不上阅读速度，太大容易被图源限流。 */
const val READER_PREFETCH_CONCURRENCY_MIN = 1
const val READER_PREFETCH_CONCURRENCY_MAX = 6
const val READER_PREFETCH_CONCURRENCY_DEFAULT = 3

/** 下一话预热页数范围。 */
const val NEXT_PREFETCH_PAGES_MIN = 3
const val NEXT_PREFETCH_PAGES_MAX = 30
const val NEXT_PREFETCH_PAGES_DEFAULT = 10

/** 保存图片的默认目录：`<用户目录>\Pictures\CFComic`。 */
internal fun defaultReaderSaveDir(): java.nio.file.Path {
    val base = System.getenv("USERPROFILE")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
    return java.nio.file.Path.of(base, "Pictures", "CFComic")
}

/** 把文件名里不能用的字符换掉（书/章节名常带 / : ? * 等）。 */
internal fun safeFileName(raw: String): String =
    raw.trim()
        .map { c -> if (c.isLetterOrDigit() || c in " -_()[]·.") c else '_' }
        .joinToString("")
        .take(80)
        .ifBlank { "未命名" }

/** 按魔数猜图片扩展名；认不出就按 .jpg 存。 */
internal fun imageExtOf(bytes: ByteArray): String = when {
    bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> ".png"
    bytes.size >= 4 && bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() -> ".gif"
    bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[8] == 0x57.toByte() -> ".webp"
    else -> ".jpg"
}

/** JM 启动时最多串行探测多少条线路（完整池可能二三十条，全试太慢）。 */
const val JM_PROBE_LIMIT = 12

/** 搜索/跳转时按需建立客户端最多试几条 JM 线路（每次 6 秒，太多会卡住界面）。 */
const val ENSURE_CLIENT_TRIES = 4

/** 配置刷新前后的线路/图源数量快照（只用于界面提示）。 */
data class ConfigSnapshot(
    val version: Int,
    val manwaLines: Int,
    val jmLines: Int,
    val manwaImages: Int,
    val jmImages: Int,
)

/**
 * 生成「配置变化」的一行说明。
 *
 * 之前只显示版本号，用户看不出线路/图源到底有没有变；这里把四个数量都列出来，
 * 没变化时也明确说「无变化」，避免继续怀疑配置没生效。
 */
fun describeConfigChange(before: ConfigSnapshot, after: ConfigSnapshot): String {
    val parts = buildList {
        if (after.version != before.version) add("v${before.version} → v${after.version}")
        if (after.manwaLines != before.manwaLines) add("漫蛙线路 ${before.manwaLines} → ${after.manwaLines}")
        if (after.jmLines != before.jmLines) add("JM 线路 ${before.jmLines} → ${after.jmLines}")
        if (after.manwaImages != before.manwaImages) add("漫蛙图源 ${before.manwaImages} → ${after.manwaImages}")
        if (after.jmImages != before.jmImages) add("JM 图源 ${before.jmImages} → ${after.jmImages}")
    }
    return if (parts.isEmpty()) {
        "配置无变化（v${after.version}）：漫蛙 ${after.manwaLines} 条线路 / ${after.manwaImages} 个图源，" +
            "JM ${after.jmLines} 条线路 / ${after.jmImages} 个图源"
    } else {
        "配置已更新：" + parts.joinToString("，")
    }
}

/**
 * 把一次搜索放进历史：去重、最近的排最前、超长截断。
 *
 * 纯函数，方便单测（`AppState` 本身要碰数据库）。
 */
fun pushSearchHistory(current: List<String>, keyword: String, limit: Int = SEARCH_HISTORY_LIMIT): List<String> {
    val trimmed = keyword.trim()
    if (trimmed.isEmpty()) return current
    return (listOf(trimmed) + current.filterNot { it.equals(trimmed, ignoreCase = true) })
        .take(limit.coerceAtLeast(1))
}

/** 解析自定义主色（`#RRGGBB` 或 `RRGGBB`）；非法返回 null。 */
fun parseAccentHex(raw: String): Long? {
    val text = raw.trim().removePrefix("#")
    if (text.length != 6) return null
    return text.toLongOrNull(16)
}
