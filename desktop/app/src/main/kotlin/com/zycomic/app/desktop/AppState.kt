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
import com.zycomic.app.net.JmApi
import com.zycomic.app.net.JmClients
import com.zycomic.app.net.JmWeekIssue
import com.zycomic.app.net.PicacgApi
import com.zycomic.app.net.PicacgClients
import com.zycomic.app.net.PicacgComic
import com.zycomic.app.net.PicacgException
import com.zycomic.app.net.PicacgHosts
import com.zycomic.app.net.ResilientManwa
import com.zycomic.app.security.SecretStore
import com.zycomic.app.net.RouteConfigLoader
import com.zycomic.app.net.RouteSelector
import com.zycomic.app.reader.ChapterUrls
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ReadStats
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 阅读模式。
 * - WEBTOON：条漫，竖向连续滚动（这个 App 的默认内容形态）；
 * - PAGED：单页，左右翻页（横版/整页内容更合适）。
 */
enum class ReaderMode { WEBTOON, PAGED }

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
/** 启动测速里一个源的进度。 */
data class RouteStep(
    val name: String,
    val status: String,
    val detail: String = "",
    val done: Boolean = false,
)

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
) {

    /** 下载队列。UI 直接 collect 它的 tasks。 */
    val downloads: DownloadManager = DownloadManager(downloadStore, downloadScope)

    var screen by mutableStateOf<Screen>(Screen.Browse)
        private set

    /** 状态栏文字（启动、选线路、加载章节时显示）。 */
    var status by mutableStateOf("")

    var error by mutableStateOf<String?>(null)

    /** 当前选中的接口线路，显示在顶栏。 */
    var line by mutableStateOf<String?>(null)
        private set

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

    /** 正在追加下一页（与首次加载区分，避免整屏被 loading 遮住）。 */
    var loadingMore by mutableStateOf(false)
        private set

    var results by mutableStateOf<List<Manga>>(emptyList())
        private set

    /** 是否有耗时操作在进行（启动探测、搜索、开章节）。 */
    var busy by mutableStateOf(false)

    // ---------- 书架 ----------
    var shelfItems by mutableStateOf<List<ShelfItem>>(emptyList())
        private set
    var recentItems by mutableStateOf<List<ShelfItem>>(emptyList())
        private set
    /** 小说书架（和漫画完全分开）。 */
    var novelShelfItems by mutableStateOf<List<ShelfItem>>(emptyList())
        private set
    /** 小说历史（未加入书架的小说阅读记录）。 */
    var novelRecentItems by mutableStateOf<List<ShelfItem>>(emptyList())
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

    private var session: ResilientManwa? = null
    private var jm: JmApi? = null
    private var picacg: PicacgApi? = null
    private var picacgToken: String? = null

    /** 章节 id -> (漫画 id, 话序号)，PicACG 的图片接口需要序号。 */
    private val picacgChapterIndex = mutableMapOf<String, Pair<String, Int>>()
    private var jmImageHost: String = ""
    private var booted = false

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

        /** PicACG 图片/封面用的内容域名（取自 Android 端 imageHosts 第一个）。 */
        const val PICACG_IMAGE_HOST = "storage-b.go2778.com"

        /** 哔咔图源候选（测速从这里挑）。 */
        val PICACG_IMAGE_CANDIDATES = listOf(
            "storage-b.go2778.com",
            "storage-b.safedatapl.com",
            "storage1.picacomic.com",
        )
        const val KEY_CONTENT_SOURCE = "content_source"
        const val KEY_SHELF_SORT = "shelf_sort"
        const val KEY_SHELF_DISPLAY = "shelf_display"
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
    private var picacgHost: String? = null

    /** PicACG 分类（首次进入哔咔源时加载）。 */
    var picacgCategories by mutableStateOf<List<com.zycomic.app.net.PicacgCategory>>(emptyList())
        private set

    /** 当前选中的分类 id；空串表示「全部」。 */
    var picacgCategory by mutableStateOf("")
        private set

    /** 当前内容源，持久化在 app_state.content_source。 */
    var source by mutableStateOf(ContentSource.MANWA)
        private set

    /** 配置里的全部线路（设置页展示用）。 */
    var availableLines by mutableStateOf<List<String>>(emptyList())

    /** JM 线路（配置里的 lines2）。 */
    var availableLines2 by mutableStateOf<List<String>>(emptyList())
        private set

    /** 用户固定的线路；null 表示自动选最快。 */
    var pinnedLine by mutableStateOf<String?>(null)
        private set

    /** 当前线路配置版本（设置页展示）。 */
    var configVersion by mutableStateOf(0)
        private set

    /** 配置是否来自 jar 内置快照（可能过期）。 */
    var configIsBundled by mutableStateOf(false)
        private set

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

    fun switchReaderCrop(enabled: Boolean) {
        readerCropBorders = enabled
        runCatching { store.putState(KEY_READER_CROP, if (enabled) "1" else "0") }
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
    var novelImporting by mutableStateOf(false)
        private set
    var novelImportResult by mutableStateOf("")
        private set

    /** 书源测试结果（小说设置页显示）。 */
    var novelTestResult by mutableStateOf("")
        private set

    /** 测一下书源是否可用：搜索固定关键词。 */
    suspend fun testNovelSource() {
        novelTestResult = "测试中…"
        novelTestResult = runCatching {
            val hits = novelSource.search("斗破苍穹")
            if (hits.isEmpty()) "连接正常，但没搜到结果（可能被反爬）" else "连接正常：搜到 ${hits.size} 条"
        }.getOrElse { "连接失败：${it.message ?: it::class.simpleName}" }
    }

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
        this.screen = if (safe is Screen.NovelReader && novelContent.isBlank()) Screen.NovelBrowse else safe
    }

    /** 已安装的书源规则（内置笔趣阁 + 用户导入）。 */
    var novelRules by mutableStateOf<List<com.zycomic.app.novel.NovelRule>>(emptyList())
        private set

    /** 当前选中的书源下标。 */
    var activeNovelRuleIndex by mutableStateOf(0)
        private set

    /** 当前书源（规则驱动）。 */
    val novelSource: com.zycomic.app.novel.NovelSource
        get() = com.zycomic.app.novel.RuleNovelSource(
            novelRules.getOrElse(activeNovelRuleIndex) { com.zycomic.app.novel.BUILTIN_BQG_RULE },
        )

    /** 按书的 URL 选源：本地 TXT 走文件解析，其余走当前在线书源（外挂离线缓存）。 */
    fun sourceForUrl(url: String): com.zycomic.app.novel.NovelSource =
        if (com.zycomic.app.novel.TxtNovelSource.isTxtUrl(url)) {
            com.zycomic.app.novel.TxtNovelSource(com.zycomic.app.novel.TxtNovelSource.pathOf(url))
        } else if (com.zycomic.app.novel.EpubNovelSource.isEpubUrl(url)) {
            com.zycomic.app.novel.EpubNovelSource(com.zycomic.app.novel.EpubNovelSource.pathOf(url))
        } else {
            com.zycomic.app.novel.CachedNovelSource(novelSource, url.substringBefore('#'))
        }

    fun selectNovelRule(index: Int) {
        if (index !in novelRules.indices) return
        val changed = index != activeNovelRuleIndex
        activeNovelRuleIndex = index
        runCatching { store.putState(KEY_NOVEL_SOURCE, index.toString()) }
        if (changed) {
            // 切源后旧列表/结果都是上一个源的，必须清掉重拉，否则会看到空白或混源
            novelBrowseItems = emptyList()
            novelResults = emptyList()
            novelBrowseHint = ""
            novelBrowseTitle = "推荐"
            backgroundScope.launch { loadNovelBrowse() }
        }
    }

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

    /**
     * 导入书源；返回错误信息（null = 成功）。
     *
     * 两种格式都吃：本项目规则（name/baseUrls/...）和「阅读/Legado」书源
     * （bookSourceName/ruleSearch/...）。
     */
    fun addNovelRule(json: String): String? {
        val raw = json.trim()

        // 先按本项目格式试
        val own = runCatching {
            com.zycomic.app.novel.NovelRuleJson.decodeFromString<com.zycomic.app.novel.NovelRule>(raw)
        }.getOrNull()
        if (own != null && own.baseUrls.isNotEmpty()) {
            return addRuleInternal(own.copy(builtin = false))
        }

        // 再按 Legado 格式试
        val converted = com.zycomic.app.novel.LegadoConverter.convertMany(raw)
        if (converted.isEmpty()) return "JSON 解析失败：既不是本项目规则，也不是 Legado 书源"
        val ok = converted.mapNotNull { it.rule }
        if (ok.isEmpty()) {
            val reason = converted.firstOrNull()?.warnings?.joinToString("；").orEmpty()
            return "这个书源无法转换：$reason"
        }
        val errors = mutableListOf<String>()
        ok.forEach { rule ->
            addRuleInternal(rule)?.let { errors += it }
        }
        val warnings = converted.flatMap { it.warnings }.distinct()
        if (warnings.isNotEmpty()) {
            showNotice("已导入 ${ok.size} 个书源；部分规则不支持：" + warnings.take(3).joinToString("；"))
        } else {
            showNotice("已导入 ${ok.size} 个 Legado 书源")
        }
        return null
    }

    /** 从 URL 导入（支持 GitHub raw / jsDelivr / 普通链接，数组与单个都行）。 */
    suspend fun importNovelRulesFromUrl(url: String): String? {
        if (url.isBlank()) return "请填写书源地址"
        novelImporting = true
        novelImportResult = "下载中…"
        try {
            val json = runCatching { com.zycomic.app.novel.NovelSourceFetcher.fetch(url) }
                .getOrElse {
                    novelImportResult = "下载失败：${it.message ?: it::class.simpleName}"
                    return novelImportResult
                }
            novelImportResult = "已下载 ${json.length / 1024} KB，解析中…"
            val before = novelRules.size
            val error = addNovelRule(json)
            val added = novelRules.size - before
            novelImportResult = if (error != null) {
                error
            } else {
                "导入完成：新增 $added 个书源（共 ${novelRules.size} 个）"
            }
            return error
        } finally {
            novelImporting = false
        }
    }

    private fun addRuleInternal(rule: com.zycomic.app.novel.NovelRule): String? {
        if (rule.name.isBlank()) return "书源缺少 name"
        if (rule.baseUrls.isEmpty()) return "书源缺少 baseUrls"
        if (novelRules.any { it.name == rule.name }) return "已存在同名书源：${rule.name}"
        novelRules = novelRules + rule
        persistNovelRules()
        return null
    }

    fun removeNovelRule(index: Int) {
        val rule = novelRules.getOrNull(index) ?: return
        if (rule.builtin) return
        novelRules = novelRules.filterIndexed { i, _ -> i != index }
        activeNovelRuleIndex = activeNovelRuleIndex.coerceIn(0, (novelRules.size - 1).coerceAtLeast(0))
        persistNovelRules()
    }

    private fun persistNovelRules() {
        runCatching {
            store.putState(KEY_NOVEL_RULES, com.zycomic.app.novel.NovelRuleJson.encodeToString(novelRules))
            store.putState(KEY_NOVEL_SOURCE, activeNovelRuleIndex.toString())
        }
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

    var novelProgressMap by mutableStateOf<Map<String, NovelProgress>>(emptyMap())
        private set

    private fun persistNovelProgress() {
        runCatching {
            store.putState(KEY_NOVEL_PROGRESS, com.zycomic.app.novel.NovelRuleJson.encodeToString(novelProgressMap))
        }
    }

    private fun saveNovelProgress(index: Int, percent: Int) {
        val info = novelInfo ?: return
        val chapter = novelChapters.getOrNull(index) ?: return
        novelProgressMap = novelProgressMap + (
            info.url to NovelProgress(
                chapterIndex = index,
                chapterUrl = chapter.url,
                chapterName = chapter.title,
                percent = percent.coerceIn(0, 100),
                updatedAt = System.currentTimeMillis(),
            )
            )
        persistNovelProgress()
    }

    /** 书签/详情页用：返回 (章节下标, 章节内百分比)。 */
    fun novelSavedProgress(bookUrl: String): Pair<Int, Int>? {
        novelProgressMap[bookUrl]?.let { return it.chapterIndex to it.percent }
        // 兼容旧数据：历史表里 chapterId 能对上就用它
        val saved = runCatching { store.get(bookUrl) }.getOrNull() ?: return null
        if (!saved.source.equals("novel", ignoreCase = true)) return null
        val index = novelChapters.indexOfFirst { it.url == saved.lastChapterId }
        if (index < 0) return null
        val percent = saved.lastPage.coerceIn(0, 100)
        // 自愈：把历史表里的进度迁到独立进度表，下次不依赖章节列表反查
        runCatching {
            novelProgressMap = novelProgressMap + (
                bookUrl to NovelProgress(
                    chapterIndex = index,
                    chapterUrl = saved.lastChapterId,
                    chapterName = saved.lastChapterName,
                    percent = percent,
                    updatedAt = System.currentTimeMillis(),
                )
                )
            persistNovelProgress()
        }
        return index to percent
    }


    // ==================== 小说书签 ====================

    var novelBookmarks by mutableStateOf<List<Bookmark>>(emptyList())
        private set

    fun novelBookmarkFor(bookUrl: String, chapterUrl: String): Bookmark? =
        novelBookmarks.firstOrNull { it.mangaId == bookUrl && it.chapterId == chapterUrl }

    fun toggleNovelBookmark(reader: Screen.NovelReader): Boolean {
        val chapter = reader.chapters.getOrNull(reader.index) ?: return false
        val existing = novelBookmarkFor(reader.info.url, chapter.url)
        if (existing != null) {
            novelBookmarks = novelBookmarks.filterNot { it.id == existing.id }
            persistNovelBookmarks()
            showNotice("已取消小说书签")
            return false
        }
        val bookmark = Bookmark(
            id = "novel_${reader.info.url}_${chapter.url}".hashCode().toString() + "_" + reader.index,
            mangaId = reader.info.url,
            mangaTitle = reader.info.title,
            coverUrl = reader.info.cover,
            chapterId = chapter.url,
            chapterName = chapter.title,
            page = reader.index,
            createdAt = System.currentTimeMillis(),
        )
        novelBookmarks = listOf(bookmark) + novelBookmarks
        persistNovelBookmarks()
        showNotice("已加小说书签：${chapter.title}")
        return true
    }

    fun updateNovelBookmarkNote(id: String, note: String) {
        novelBookmarks = novelBookmarks.map { if (it.id == id) it.copy(note = note) else it }
        persistNovelBookmarks()
    }

    fun removeNovelBookmark(id: String) {
        novelBookmarks = novelBookmarks.filterNot { it.id == id }
        persistNovelBookmarks()
    }

    private fun persistNovelBookmarks() {
        runCatching {
            store.putState(KEY_NOVEL_BOOKMARKS, com.zycomic.app.novel.NovelRuleJson.encodeToString(novelBookmarks))
        }
    }

    /** 从小说书签跳到对应章节。 */
    suspend fun openNovelBookmark(bookmark: Bookmark) {
        val source = sourceForUrl(bookmark.mangaId)
        val info = com.zycomic.app.novel.NovelInfo(
            url = bookmark.mangaId,
            title = bookmark.mangaTitle,
            cover = bookmark.coverUrl,
        )
        novelInfo = info
        val chapters = runCatching { source.chapters(bookmark.mangaId) }.getOrElse { novelChapters }
        novelChapters = chapters
        val index = chapters.indexOfFirst { it.url == bookmark.chapterId }.takeIf { it >= 0 }
            ?: bookmark.page.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        if (chapters.isEmpty()) {
            showNotice("目录加载失败，无法跳转")
            return
        }
        openNovelChapter(index)
    }

    // ==================== 小说离线缓存 ====================

    var novelCacheRunning by mutableStateOf(false)
        private set
    var novelCacheProgress by mutableStateOf("")
        private set
    var novelCacheCanceled by mutableStateOf(false)
        private set

    /** 缓存变化计数：书架卡片据此刷新「已缓存」显示。 */
    var novelCacheVersion by mutableStateOf(0)
        private set

    /** 因限流暂停后，是否在后台自动续传。 */
    var novelCacheAutoResume by mutableStateOf(true)
        private set

    /** 上次缓存是否因限流中断（用于后台续传）。 */
    var novelCacheRateLimited by mutableStateOf(false)
        private set

    fun switchNovelCacheAutoResume(enabled: Boolean) {
        novelCacheAutoResume = enabled
        runCatching { store.putState(KEY_NOVEL_CACHE_AUTO_RESUME, if (enabled) "1" else "0") }
    }

    /** 已缓存的章节下标（目录里标「已缓存」）。 */
    var novelCachedIndexes by mutableStateOf<Set<Int>>(emptySet())
        private set

    fun refreshNovelCachedIndexes() {
        val info = novelInfo ?: return
        novelCachedIndexes = runCatching {
            com.zycomic.app.novel.NovelCache.cachedIndexes(info.url.substringBefore('#'))
        }.getOrDefault(emptySet())
        novelCacheVersion++
    }

    /** 缓存进度数值（进度条用，避免每次重组都去扫磁盘）。 */
    var novelCacheDone by mutableStateOf(0)
        private set
    var novelCacheFailed by mutableStateOf(0)
        private set
    var novelCacheTotal by mutableStateOf(0)
        private set

    /** 缓存整本时同时抓几章（默认 4）。 */
    var novelCacheConcurrency by mutableStateOf(2)
        private set

    fun switchNovelCacheConcurrency(value: Int) {
        novelCacheConcurrency = value.coerceIn(1, 8)
        runCatching { store.putState(KEY_NOVEL_CACHE_CONCURRENCY, novelCacheConcurrency.toString()) }
        showNotice("缓存并发：$novelCacheConcurrency 章")
    }

    /** 当前这本书已缓存多少章。 */
    fun novelCachedCount(bookUrl: String): Int =
        com.zycomic.app.novel.NovelCache.cachedCount(bookUrl)

    /** 缓存整本（逐章抓取正文写盘），已缓存的章会跳过。 */
    suspend fun cacheWholeNovel() {
        val info = novelInfo ?: return
        if (novelCacheRunning) return
        if (com.zycomic.app.novel.TxtNovelSource.isTxtUrl(info.url)) {
            showNotice("本地 TXT 本来就在磁盘上，不需要缓存")
            return
        }
        if (novelChapters.isEmpty()) {
            showNotice("目录还没加载好")
            return
        }
        novelCacheRunning = true
        novelCacheCanceled = false
        val bookUrl = info.url.substringBefore('#')
        val chapters = novelChapters.toList()
        val total = chapters.size
        val completed = java.util.concurrent.atomic.AtomicInteger(0)
        val failed = java.util.concurrent.atomic.AtomicInteger(0)
        val source = novelSource
        try {
            // 先写入目录，断网后也能看到章节
            com.zycomic.app.novel.NovelCache.writeMeta(
                com.zycomic.app.novel.NovelCacheMeta(
                    bookUrl = bookUrl,
                    title = info.title,
                    author = info.author,
                    cover = info.cover,
                    sourceName = source.name,
                    chapters = chapters.map { com.zycomic.app.novel.CachedChapter(it.title, it.url) },
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            novelCacheDone = 0
            novelCacheFailed = 0
            novelCacheTotal = total

            // 多章并发；空白正文视为被限流，退避重试两次
            val parallel = novelCacheConcurrency
            val gate = kotlinx.coroutines.sync.Semaphore(parallel)
            val failedIndexes = java.util.concurrent.CopyOnWriteArrayList<Int>()
            // 连续失败太多说明被站点限流了：立刻停，别把整本都白跑一遍
            val failureStreak = java.util.concurrent.atomic.AtomicInteger(0)
            val rateLimited = java.util.concurrent.atomic.AtomicBoolean(false)
            kotlinx.coroutines.coroutineScope {
                chapters.forEachIndexed { index, chapter ->
                    launch(kotlinx.coroutines.Dispatchers.IO) {
                        gate.withPermit {
                            if (novelCacheCanceled || rateLimited.get()) return@withPermit
                            if (com.zycomic.app.novel.NovelCache.readChapter(bookUrl, index) != null) {
                                val doneNow = completed.incrementAndGet()
                                novelCacheDone = doneNow
                                return@withPermit
                            }
                            novelCacheProgress = "缓存 ${index + 1}/$total：${chapter.title}"
                            var text = ""
                            var attempt = 0
                            while (attempt < 3 && text.isBlank() && !novelCacheCanceled) {
                                if (attempt > 0) kotlinx.coroutines.delay(400L * attempt)
                                text = runCatching { source.content(chapter.url) }.getOrDefault("")
                                attempt++
                            }
                            if (text.isBlank() && !novelCacheCanceled) {
                                // 本源拿不到：试试其他书源的同名章节
                                val fallback = runCatching { chapterFromOtherSources(index, chapter.title) }.getOrNull()
                                if (fallback != null) text = fallback.second
                            }
                            val written = text.isNotBlank() &&
                                com.zycomic.app.novel.NovelCache.writeChapter(bookUrl, index, text)
                            if (written) {
                                failureStreak.set(0)
                                val doneNow = completed.incrementAndGet()
                                novelCacheDone = doneNow
                            } else {
                                failedIndexes += index
                                val badNow = failed.incrementAndGet()
                                novelCacheFailed = badNow
                                if (failureStreak.incrementAndGet() >= 12) {
                                    rateLimited.set(true)
                                    novelCacheRateLimited = true
                                    novelCacheProgress = if (novelCacheAutoResume) {
                                        "站点限流：已暂停，将在后台自动续传"
                                    } else {
                                        "站点限流：已暂停，稍后可点「继续缓存」接着下"
                                    }
                                }
                            }
                            // 轻微间隔，降低被限流概率
                            kotlinx.coroutines.delay(220)
                        }
                    }
                }
            }
            // 第一轮失败的（多为限流空白页）串行补抓，通常能补齐
            if (failedIndexes.isNotEmpty() && !novelCacheCanceled && !rateLimited.get()) {
                val retry = failedIndexes.toList()
                retry.forEachIndexed { order, index ->
                    if (novelCacheCanceled || rateLimited.get()) return@forEachIndexed
                    val chapter = chapters.getOrNull(index) ?: return@forEachIndexed
                    novelCacheProgress = "补抓 ${order + 1}/${retry.size}：${chapter.title}"
                    kotlinx.coroutines.delay(500)
                    var text = ""
                    var attempt = 0
                    while (attempt < 3 && text.isBlank()) {
                        if (attempt > 0) kotlinx.coroutines.delay(800L * attempt)
                        text = runCatching { source.content(chapter.url) }.getOrDefault("")
                        attempt++
                    }
                    if (text.isNotBlank() && com.zycomic.app.novel.NovelCache.writeChapter(bookUrl, index, text)) {
                        val doneNow = completed.incrementAndGet()
                        novelCacheDone = doneNow
                        failed.decrementAndGet()
                        novelCacheFailed = failed.get()
                    }
                }
            }

            val done = completed.get()
            val bad = failed.get()
            novelCacheProgress = when {
                novelCacheCanceled -> "已取消（完成 $done/$total）"
                rateLimited.get() -> "站点限流，已暂停：完成 $done/$total。稍后点「继续缓存」接着下"
                bad > 0 -> "已完成 $done 章，失败 $bad 章（再点一次可补抓）"
                else -> "已完成 $done 章"
            }
            val finished = !novelCacheCanceled && !rateLimited.get() && bad == 0
            if (finished) {
                osNotice = "《${info.title}》缓存完成：$done 章"
            }
        } finally {
            novelCacheRunning = false
            refreshNovelCachedIndexes()
        }
    }

    /** 取消整本缓存（已在跑的章节会自然结束）。 */
    fun cancelNovelCache() {
        novelCacheCanceled = true
        novelCacheProgress = "正在停止…"
    }

    /** 从小说缓存页打开一本已缓存的书。 */
    fun openCachedNovel(meta: com.zycomic.app.novel.NovelCacheMeta) {
        val info = com.zycomic.app.novel.NovelInfo(
            url = meta.bookUrl,
            title = meta.title,
            author = meta.author,
            cover = meta.cover,
        )
        novelInfo = info
        novelChapters = meta.chapters.map { com.zycomic.app.novel.NovelChapter(it.title, it.url) }
        go(Screen.NovelDetail(info))
    }

    /** 删除一本书的全部缓存。 */
    fun deleteCachedNovel(meta: com.zycomic.app.novel.NovelCacheMeta) {
        com.zycomic.app.novel.NovelCache.clearBook(meta.bookUrl)
        refreshNovelCachedIndexes()
        showNotice("已删除《${meta.title}》的缓存")
    }

    /** 小说缓存页：把一本缓存书导出为 TXT。 */
    fun exportCachedNovel(meta: com.zycomic.app.novel.NovelCacheMeta) {
        openCachedNovel(meta)
        exportNovelTxt(info = novelInfo ?: return)
    }

    /** 把已缓存的小说章节合并导出为 UTF-8 的 txt 文件。 */
    fun exportNovelTxt(info: com.zycomic.app.novel.NovelInfo) {
        val indexes = com.zycomic.app.novel.NovelCache.cachedIndexes(info.url)
        if (indexes.isEmpty()) {
            showNotice("这本书还没有缓存章节，先在详情页点「缓存全本」")
            return
        }
        val chapters = novelChapters.ifEmpty {
            com.zycomic.app.novel.NovelCache.readMeta(info.url)?.chapters?.map {
                com.zycomic.app.novel.NovelChapter(it.title, it.url)
            }.orEmpty()
        }
        val builder = StringBuilder()
        builder.append(info.title).append('\n')
        if (info.author.isNotBlank()) builder.append("作者：").append(info.author).append('\n')
        builder.append('\n')
        var exported = 0
        chapters.forEachIndexed { index, chapter ->
            if (index !in indexes) return@forEachIndexed
            val text = com.zycomic.app.novel.NovelCache.readChapter(info.url, index) ?: return@forEachIndexed
            builder.append(chapter.title).append('\n').append('\n')
            builder.append(text.trim()).append('\n').append('\n')
            exported++
        }
        if (exported == 0) {
            showNotice("缓存内容读取失败，已缓存 ${indexes.size} 章但都读不出来")
            return
        }
        val chooser = javax.swing.JFileChooser().apply {
            dialogTitle = "导出小说为 TXT"
            selectedFile = java.io.File("${info.title}.txt")
        }
        if (chooser.showSaveDialog(null) != javax.swing.JFileChooser.APPROVE_OPTION) return
        val target = chooser.selectedFile
        runCatching {
            target.writeText(builder.toString(), Charsets.UTF_8)
        }.onSuccess {
            showNotice("已导出 $exported 章到 ${target.name}")
        }.onFailure {
            showNotice("导出失败：${it.message ?: it::class.simpleName}")
        }
    }
    fun clearNovelCache() {
        val info = novelInfo ?: return
        com.zycomic.app.novel.NovelCache.clearBook(info.url.substringBefore('#'))
        novelCacheProgress = "缓存已清除"
        refreshNovelCachedIndexes()
    }

    /** 本地文件导入：按扩展名分发到 TXT / EPUB。 */
    suspend fun importLocalNovel(path: String) {
        val lower = path.lowercase()
        when {
            lower.endsWith(".epub") -> importEpub(path)
            else -> importTxt(path)
        }
    }

    /** 导入本地 EPUB：解析 spine 后直接进详情页。 */
    suspend fun importEpub(path: String) {
        val bookUrl = com.zycomic.app.novel.EpubNovelSource.bookUrl(path)
        val source = com.zycomic.app.novel.EpubNovelSource(path)
        val info = runCatching { source.detail(bookUrl) }.getOrElse {
            error = "打不开这个 EPUB：${it.message ?: "文件损坏或不是标准 EPUB"}"
            return
        }
        novelInfo = info
        novelChapters = runCatching { source.chapters(bookUrl) }.getOrDefault(emptyList())
        if (novelChapters.isEmpty()) {
            error = "这个 EPUB 里没解析出章节（可能是纯图片或加密电子书）"
            return
        }
        appMode = AppMode.NOVEL
        go(Screen.NovelDetail(info))
        refreshNovelCachedIndexes()
        showNotice("已导入 EPUB：${info.title}（${novelChapters.size} 章）")
    }

    /** 导入本地 TXT：解析章节后直接进详情页。 */
    suspend fun importTxt(path: String) {
        val bookUrl = com.zycomic.app.novel.TxtNovelSource.bookUrl(path)
        val source = com.zycomic.app.novel.TxtNovelSource(path)
        val info = runCatching { source.detail(bookUrl) }.getOrElse {
            error = "打不开这个 TXT：${it.message ?: "编码或路径有问题"}"
            return
        }
        novelInfo = info
        novelChapters = runCatching { source.chapters(bookUrl) }.getOrDefault(emptyList())
        if (novelChapters.isEmpty()) {
            error = "这个 TXT 里没解析出任何章节"
            return
        }
        appMode = AppMode.NOVEL
        go(Screen.NovelDetail(info))
        showNotice("已导入：${info.title}（${novelChapters.size} 章）")
    }

    var novelResults by mutableStateOf<List<com.zycomic.app.novel.NovelHit>>(emptyList())
        private set

    /** 浏览页（推荐/分类）列表。 */
    var novelBrowseItems by mutableStateOf<List<com.zycomic.app.novel.NovelHit>>(emptyList())
        private set
    var novelBrowseTitle by mutableStateOf("推荐")
    /** 浏览页空态提示（书源不支持浏览等）。 */
    var novelBrowseHint by mutableStateOf("")
        private set
    var novelBrowseUrl by mutableStateOf("")
        private set
    var novelBrowseLoading by mutableStateOf(false)
        private set

    /** 当前书源的分类。 */
    val novelCategories: List<com.zycomic.app.novel.NovelCategory>
        get() = (novelSource as? com.zycomic.app.novel.BrowsableNovelSource)?.categories.orEmpty()

    /** 加载推荐 / 分类列表。 */
    suspend fun loadNovelBrowse(url: String = "", title: String = "推荐") {
        novelBrowseLoading = true
        error = null
        novelBrowseUrl = url
        novelBrowseTitle = title
        novelResults = emptyList()
        try {
            val source = novelSource as? com.zycomic.app.novel.BrowsableNovelSource
            if (source == null) {
                novelBrowseHint = "当前书源没有配置浏览页，用顶部搜索框搜书名"
            } else {
                novelBrowseHint = ""
            }
            novelBrowseItems = if (source == null) {
                emptyList()
            } else {
                try {
                    source.browse(url)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    // 页面离开导致的取消：不要弹「加载失败」
                    throw cancel
                } catch (e: Exception) {
                    error = "加载失败：${e.message ?: e::class.simpleName}"
                    emptyList()
                }
            }
        } finally {
            novelBrowseLoading = false
        }
    }
    var novelLoading by mutableStateOf(false)
        private set
    var novelInfo by mutableStateOf<com.zycomic.app.novel.NovelInfo?>(null)
        private set
    var novelChapters by mutableStateOf<List<com.zycomic.app.novel.NovelChapter>>(emptyList())
        private set
    var novelContent by mutableStateOf("")
        private set
    var novelContentLoading by mutableStateOf(false)
        private set
    var novelChapterIndex by mutableStateOf(0)
        private set

    /** 小说阅读字号（sp）。 */
    var novelFontSize by mutableStateOf(18)
        private set

    /** 行高倍数。 */
    var novelLineHeight by mutableStateOf(1.8f)
        private set

    /** 左右页边距（dp）。 */
    var novelMargin by mutableStateOf(48)
        private set

    /** 背景主题。 */
    var novelTheme by mutableStateOf(NovelTheme.PAPER)
        private set

    /** 是否用宋体（否则黑体）。 */
    var novelSerif by mutableStateOf(true)
        private set

    /** 打开同名章节时要恢复的滚动比例（0f..1f）。 */
    var novelResumeFraction by mutableStateOf(0f)
        private set

    fun switchNovelLineHeight(value: Float) {
        novelLineHeight = value.coerceIn(1.2f, 2.6f)
        runCatching { store.putState(KEY_NOVEL_LINE_HEIGHT, novelLineHeight.toString()) }
    }

    fun switchNovelMargin(value: Int) {
        novelMargin = value.coerceIn(8, 80)
        runCatching { store.putState(KEY_NOVEL_MARGIN, novelMargin.toString()) }
    }

    fun switchNovelTheme(theme: NovelTheme) {
        novelTheme = theme
        runCatching { store.putState(KEY_NOVEL_THEME, theme.name.lowercase()) }
    }

    fun switchNovelSerif(serif: Boolean) {
        novelSerif = serif
        runCatching { store.putState(KEY_NOVEL_SERIF, if (serif) "1" else "0") }
    }

    /** 保存当前章节内的阅读比例（0f..1f）。 */
    fun saveNovelFraction(fraction: Float) {
        val info = novelInfo ?: return
        val chapter = novelChapters.getOrNull(novelChapterIndex) ?: return
        val percent = (fraction.coerceIn(0f, 1f) * 100).toInt()
        runCatching { saveNovelProgress(novelChapterIndex, percent) }
        runCatching {
            store.recordProgress(
                mangaId = info.url,
                title = info.title,
                coverUrl = info.cover,
                chapterId = chapter.url,
                chapterName = chapter.title,
                page = percent,
                total = 100,
                source = "novel",
            )
        }
    }

    fun switchNovelFontSize(delta: Int) {
        novelFontSize = (novelFontSize + delta).coerceIn(12, 32)
        runCatching { store.putState(KEY_NOVEL_FONT, novelFontSize.toString()) }
    }

    /** 小说加入/移出书架（复用同一张表，source = novel）。 */
    fun toggleShelfNovel(info: com.zycomic.app.novel.NovelInfo) {
        if (isOnShelf(info.url)) {
            removeFromShelf(info.url)
            return
        }
        val ruleName = novelRules.getOrNull(activeNovelRuleIndex)?.name.orEmpty()
        store.addToShelf(
            com.zycomic.app.storage.ShelfItem(
                mangaId = info.url,
                title = info.title,
                coverUrl = info.cover,
                author = info.author,
                source = if (ruleName.isBlank()) "novel" else "novel|$ruleName",
            ),
        )
        refreshLibrary()
        showNotice("已加入书架：${info.title}")
    }

    /** 搜索小说。 */
    suspend fun searchNovels(keyword: String) {
        val query = keyword.trim()
        if (query.isEmpty()) return
        recordSearchHistory(query)
        searchBoxText = query
        novelLoading = true
        error = null
        novelResults = emptyList()
        try {
            var hits = runCatching { novelSource.search(query) }.getOrDefault(emptyList())
            var usedRule = novelRules.getOrNull(activeNovelRuleIndex)?.name.orEmpty()
            if (hits.isEmpty()) {
                // 当前源搜不到就自动换其他源再试（很多源会限流或改版）
                for (index in novelRules.indices) {
                    if (index == activeNovelRuleIndex) continue
                    val candidate = runCatching {
                        com.zycomic.app.novel.RuleNovelSource(novelRules[index]).search(query)
                    }.getOrDefault(emptyList())
                    if (candidate.isNotEmpty()) {
                        hits = candidate
                        usedRule = novelRules[index].name
                        activeNovelRuleIndex = index
                        runCatching { store.putState(KEY_NOVEL_SOURCE, index.toString()) }
                        showNotice("当前书源没结果，已自动切到「$usedRule」")
                        break
                    }
                }
            }
            novelResults = hits
            if (novelResults.isEmpty()) error = "所有书源都没搜到「$query」，可以到设置里导入更多书源"
            if (screen !is Screen.NovelBrowse) go(Screen.NovelBrowse)
        } finally {
            novelLoading = false
        }
    }

    /** 打开小说详情（拉简介 + 目录）。 */
    suspend fun openNovel(hit: com.zycomic.app.novel.NovelHit) {
        novelLoading = true
        error = null
        try {
            val info = runCatching { sourceForUrl(hit.url).detail(hit.url) }.getOrNull()
            if (info == null) {
                error = "小说详情加载失败：${hit.title}"
                return
            }
            val merged = info.copy(
                title = info.title.ifBlank { hit.title },
                author = info.author.ifBlank { hit.author },
                url = hit.url,
            )
            novelInfo = merged
            novelChapters = runCatching { novelSource.chapters(hit.url) }.getOrDefault(emptyList())
            if (novelChapters.isEmpty()) error = "没有解析到目录：页面结构可能变了"
            go(Screen.NovelDetail(merged))
        } finally {
            novelLoading = false
        }
    }

    /**
     * 跨源兜底：当前书源这一章正文空白（常见于限流）时，
     * 去其他在线书源搜同名书，找同名章节拿正文。
     */
    private suspend fun chapterFromOtherSources(index: Int, chapterTitle: String): Pair<String, String>? {
        val title = novelInfo?.title?.trim().orEmpty()
        if (title.isBlank()) return null
        val normalizedTarget = normalizeChapterTitle(chapterTitle)
        novelRules.forEachIndexed { ruleIndex, rule ->
            if (ruleIndex == activeNovelRuleIndex) return@forEachIndexed
            if (rule.baseUrls.isEmpty()) return@forEachIndexed
            if (rule.name == novelSource.name) return@forEachIndexed
            val source = com.zycomic.app.novel.RuleNovelSource(rule)
            val hits = runCatching { source.search(title) }.getOrDefault(emptyList())
            val hit = hits.firstOrNull { sameTitle(it.title, title) } ?: return@forEachIndexed
            val chapters = runCatching { source.chapters(hit.url) }.getOrDefault(emptyList())
            if (chapters.isEmpty()) return@forEachIndexed
            val candidate = chapters.getOrNull(index)?.takeIf { sameTitle(normalizeChapterTitle(it.title), normalizedTarget) }
                ?: chapters.firstOrNull { sameTitle(normalizeChapterTitle(it.title), normalizedTarget) }
                ?: return@forEachIndexed
            val text = runCatching { source.content(candidate.url) }.getOrDefault("")
            if (text.isNotBlank()) return rule.name to text
        }
        return null
    }

    private fun normalizeChapterTitle(raw: String): String =
        raw.replace(Regex("[\\s\\u3000:：,，.。!！?？·\\-—()（）\\[\\]【】]"), "").lowercase()

    private fun sameTitle(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.contains(b) || b.contains(a)
    }


    /** 打开某一章（拉正文并进入阅读器）。 */
    suspend fun openNovelChapter(index: Int) {
        val info = novelInfo ?: return
        val chapter = novelChapters.getOrNull(index) ?: return
        novelContentLoading = true
        error = null
        try {
            var text = runCatching { sourceForUrl(info.url).content(chapter.url) }.getOrDefault("")
            if (text.isBlank()) {
                // 本源限流/失败：试试其他书源的同名章节
                val fallback = runCatching { chapterFromOtherSources(index, chapter.title) }.getOrNull()
                if (fallback != null) {
                    text = fallback.second
                    showNotice("本章正文来自「${fallback.first}」")
                }
            }
            if (text.isBlank()) {
                error = "正文是空的：站点可能限流，稍后再试或换个书源"
                return
            }
            novelChapterIndex = index
            novelContent = text
            // 同一章再次打开时，恢复上次的滚动比例（page 存的是章节内百分比）
            val saved = runCatching { store.get(info.url) }.getOrNull()
            novelResumeFraction = if (saved != null && saved.lastChapterId == chapter.url) {
                (saved.lastPage / 100f).coerceIn(0f, 1f)
            } else {
                0f
            }
            saveNovelProgress(index, (novelResumeFraction * 100f).toInt())
            // 阅读器内换章不入返回栈：否则返回键会一章节一章节往回退
            if (screen is Screen.NovelReader) {
                this.screen = Screen.NovelReader(info, novelChapters, index)
            } else {
                go(Screen.NovelReader(info, novelChapters, index))
            }
            // 记进度：复用书架/历史表，source = novel
            runCatching {
                store.recordProgress(
                    mangaId = info.url,
                    title = info.title,
                    coverUrl = info.cover,
                    chapterId = chapter.url,
                    chapterName = chapter.title,
                    // 章节内百分比（0..100），不是章节序号
                    page = (novelResumeFraction * 100f).toInt().coerceIn(0, 100),
                    total = 100,
                    source = "novel|${novelSource.name}".takeIf { novelSource.name.isNotBlank() } ?: "novel",
                )
            }
            refreshLibrary()
        } finally {
            novelContentLoading = false
        }
    }

    /** 阅读器里上一章/下一章。 */
    /** 目录显示顺序（按章节号升序，含中文数字）；元素保留原始下标，缓存/进度仍按原下标。 */
    fun novelOrderedIndexes(): List<Int> =
        novelChapters.indices.sortedWith(
            compareBy({ ChapterNumber.sortKey(novelChapters[it].title) }, { novelChapters[it].title }),
        )

    /** 按目录顺序切上一章/下一章（有些书源的原始顺序是乱的）。 */
    suspend fun novelStep(delta: Int) {
        val order = novelOrderedIndexes()
        val currentUrl = novelChapters.getOrNull(novelChapterIndex)?.url.orEmpty()
        val pos = order.indexOfFirst { novelChapters[it].url == currentUrl }
        val nextPos = if (pos >= 0) pos + delta else delta
        val target = order.getOrNull(nextPos)
        if (target == null) {
            showNotice(if (delta > 0) "已经是最后一章" else "已经是第一章")
            return
        }
        openNovelChapter(target)
    }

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

    /** 启动测速结果：每个源当前缓存的最佳线路。 */
    var planManwa by mutableStateOf("")
        private set
    var planJm by mutableStateOf("")
        private set
    var planPicacg by mutableStateOf("")
        private set

    /** 测速选出的图源域名（和线路分开：线路管 API，图源管图片）。 */
    var planManwaImage by mutableStateOf("")
        private set
    var planJmImage by mutableStateOf("")
        private set
    var planPicacgImage by mutableStateOf("")
        private set

    /** 线路池拆分计数（和手机端展示一致：API 线路 / 备用域名 / 内置兜底）。 */
    var manwaApiCount by mutableStateOf(0)
        private set
    var manwaBackupCount by mutableStateOf(0)
        private set
    var jmApiCount by mutableStateOf(0)
        private set
    var jmBackupCount by mutableStateOf(0)
        private set

    /** 图源候选列表（设置页展示/点选用）。 */
    var manwaImageCandidates by mutableStateOf<List<String>>(emptyList())
        private set
    var jmImageCandidates by mutableStateOf<List<String>>(emptyList())
        private set

    /** 哔咔图源候选（内置常量池）。 */
    val picacgImageCandidates: List<String> get() = PICACG_IMAGE_CANDIDATES

    /** 手动指定图源：漫蛙。 */
    fun selectManwaImage(host: String) {
        val value = host.trim()
        if (value.isEmpty()) return
        planManwaImage = value
        manwaImageHost = value
        runCatching { store.putState(KEY_PLAN_MANWA_IMAGE, value) }
        showNotice("漫蛙图源已切换：$value")
    }

    /** 手动指定图源：JM。 */
    fun selectJmImage(host: String) {
        val value = host.trim()
        if (value.isEmpty()) return
        planJmImage = value
        jmImageHost = value
        runCatching { store.putState(KEY_PLAN_JM_IMAGE, value) }
        showNotice("JM 图源已切换：$value")
    }

    /** 手动指定图源：哔咔。 */
    fun selectPicacgImage(host: String) {
        val value = host.trim()
        if (value.isEmpty()) return
        planPicacgImage = value
        picacgImageHost = value
        runCatching { store.putState(KEY_PLAN_PICACG_IMAGE, value) }
        showNotice("哔咔图源已切换：$value")
    }

    /** 线路历史耗时（line -> 最近一次毫秒），下次测速优先测历史快的。 */
    private val probeHistory = mutableMapOf<String, Long>()

    /** 有多少条线路有历史记录（界面显示用）。 */
    var probeHistoryCount by mutableStateOf(0)
        private set

    /** 取某条线路的历史耗时；没有返回 null。 */
    fun probeHistoryOf(line: String): Long? = probeHistory[line.trim()]

    /** 按历史耗时排序：历史快的排前面，没测过的排最后。 */
    fun orderedByHistory(pool: List<String>): List<String> =
        pool.sortedBy { probeHistory[it.trim()] ?: Long.MAX_VALUE }

    /** 记录一条线路的耗时。 */
    fun recordProbeHistory(line: String, millis: Long) {
        if (millis <= 0 || millis >= Long.MAX_VALUE) return
        val key = line.trim()
        if (key.isEmpty()) return
        probeHistory[key] = millis
        probeHistoryCount = probeHistory.size
        runCatching {
            store.putState(KEY_PROBE_HISTORY, probeHistory.entries.joinToString("\n") { "${it.key}=${it.value}" })
        }
    }

    /** 清空测速历史。 */
    fun clearProbeHistory() {
        probeHistory.clear()
        probeHistoryCount = 0
        runCatching { store.putState(KEY_PROBE_HISTORY, "") }
        showNotice("测速历史已清空")
    }

    private fun loadProbeHistory() {
        runCatching { store.getState(KEY_PROBE_HISTORY) }.getOrNull()?.let { raw ->
            raw.split("\n").forEach { row ->
                val idx = row.lastIndexOf('=')
                if (idx > 0) {
                    val line = row.substring(0, idx).trim()
                    val ms = row.substring(idx + 1).trim().toLongOrNull()
                    if (line.isNotEmpty() && ms != null) probeHistory[line] = ms
                }
            }
        }
        probeHistoryCount = probeHistory.size
    }

    /** 当前实际使用的哔咔图源域名。 */
    var picacgImageHost by mutableStateOf(PICACG_IMAGE_HOST)
        private set

    /** 启动测速界面用的进度列表；空表示还没开始。 */
    var routeSteps by mutableStateOf<List<RouteStep>>(emptyList())
        private set

    /** 测速是否已经完成（完成后才进入主界面）。 */
    var routesReady by mutableStateOf(false)
        private set

    /** 测速中标记，避免重复触发。 */
    var preparingRoutes by mutableStateOf(false)
        private set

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
    var novelSearchHistory by mutableStateOf<List<String>>(emptyList())
        private set

    /** 当前模式对应的搜索历史（顶栏搜索框用）。 */
    val searchHistory: List<String>
        get() = if (appMode == AppMode.NOVEL) novelSearchHistory else comicSearchHistory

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

    /** 同时下载的章节数（1..8）。 */
    var downloadConcurrency by mutableStateOf(2)
        private set

    fun switchDownloadConcurrency(value: Int) {
        downloadConcurrency = value.coerceIn(1, 8)
        downloads.setConcurrency(downloadConcurrency)
        novelCacheConcurrency = runCatching { store.getState(KEY_NOVEL_CACHE_CONCURRENCY)?.toIntOrNull() }
            .getOrNull()?.coerceIn(1, 8) ?: 2
        novelCacheAutoResume = runCatching { store.getState(KEY_NOVEL_CACHE_AUTO_RESUME) }.getOrNull() != "0"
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
                novelBookmarks.forEach { add(it.mangaTitle) }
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
                novelSearchHistory = (moved + novelSearchHistory).distinct().take(SEARCH_HISTORY_LIMIT)
                store.putState(KEY_SEARCH_HISTORY, comicSearchHistory.joinToString("\n"))
                store.putState(KEY_SEARCH_HISTORY_NOVEL, novelSearchHistory.joinToString("\n"))
            }
            store.putState(KEY_SEARCH_HISTORY_MIGRATED, "1")
        }
    }

    private fun loadSearchHistory() {
        comicSearchHistory = readHistory(KEY_SEARCH_HISTORY)
        novelSearchHistory = readHistory(KEY_SEARCH_HISTORY_NOVEL)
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
        if (appMode == AppMode.NOVEL) novelSearchHistory = next else comicSearchHistory = next
        persistSearchHistory(next)
    }

    fun removeSearchHistory(keyword: String) {
        val current = searchHistory
        val next = current - keyword
        if (next == current) return
        if (appMode == AppMode.NOVEL) novelSearchHistory = next else comicSearchHistory = next
        persistSearchHistory(next)
    }

    fun clearSearchHistory() {
        if (searchHistory.isEmpty()) return
        if (appMode == AppMode.NOVEL) novelSearchHistory = emptyList() else comicSearchHistory = emptyList()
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

    /** 阅读模式，持久化在 app_state.reader_mode。 */
    var readerMode by mutableStateOf(ReaderMode.WEBTOON)
        private set

    var extensionLanguagePrefs by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    init {
        refreshLibrary()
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
        localRoot = runCatching { store.getState(KEY_LOCAL_ROOT) }.getOrNull().orEmpty()
        activePluginId = runCatching { store.getState(KEY_ACTIVE_PLUGIN) }.getOrNull().orEmpty()
        runCatching { applyPendingExtensions() }
        runCatching { reloadPlugins() }
        doublePage = runCatching { store.getState(KEY_DOUBLE_PAGE) }.getOrNull() == "1"
        rtl = runCatching { store.getState(KEY_RTL) }.getOrNull() == "1"
        gridColumns = runCatching { store.getState(KEY_GRID_COLUMNS)?.toIntOrNull() }.getOrNull()
            ?.coerceIn(0, 12) ?: 0
        viewMode = if (runCatching { store.getState(KEY_VIEW_MODE) }.getOrNull() == "list") ViewMode.LIST else ViewMode.GRID
        planManwa = runCatching { store.getState(KEY_PLAN_MANWA) }.getOrNull().orEmpty()
        planJm = runCatching { store.getState(KEY_PLAN_JM) }.getOrNull().orEmpty()
        planPicacg = runCatching { store.getState(KEY_PLAN_PICACG) }.getOrNull().orEmpty()
        planManwaImage = runCatching { store.getState(KEY_PLAN_MANWA_IMAGE) }.getOrNull().orEmpty()
        loadProbeHistory()
        novelRules = mergePresetRules(
            runCatching {
                store.getState(KEY_NOVEL_RULES)?.let { raw ->
                    com.zycomic.app.novel.NovelRuleJson.decodeFromString<List<com.zycomic.app.novel.NovelRule>>(raw)
                }
            }.getOrNull().orEmpty(),
        )
        activeNovelRuleIndex = runCatching { store.getState(KEY_NOVEL_SOURCE)?.toIntOrNull() }.getOrNull()
            ?.coerceIn(0, (novelRules.size - 1).coerceAtLeast(0)) ?: 0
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
        novelProgressMap = runCatching {
            store.getState(KEY_NOVEL_PROGRESS)?.let { raw ->
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<Map<String, NovelProgress>>(raw)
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
        novelCacheConcurrency = runCatching { store.getState(KEY_NOVEL_CACHE_CONCURRENCY)?.toIntOrNull() }
            .getOrNull()?.coerceIn(1, 8) ?: 2
        novelCacheAutoResume = runCatching { store.getState(KEY_NOVEL_CACHE_AUTO_RESUME) }.getOrNull() != "0"
        novelBookmarks = runCatching {
            store.getState(KEY_NOVEL_BOOKMARKS)?.let { raw ->
                com.zycomic.app.novel.NovelRuleJson.decodeFromString<List<Bookmark>>(raw)
            }
        }.getOrNull().orEmpty()
        novelFontSize = runCatching { store.getState(KEY_NOVEL_FONT)?.toIntOrNull() }.getOrNull()?.coerceIn(12, 32) ?: 18
        readerBrightness = runCatching { store.getState(KEY_READER_BRIGHTNESS)?.toIntOrNull() }.getOrNull()?.coerceIn(20, 100) ?: 100
        readerCropBorders = runCatching { store.getState(KEY_READER_CROP) }.getOrNull() == "1"
        novelLineHeight = runCatching { store.getState(KEY_NOVEL_LINE_HEIGHT)?.toFloatOrNull() }.getOrNull()?.coerceIn(1.2f, 2.6f) ?: 1.8f
        novelMargin = runCatching { store.getState(KEY_NOVEL_MARGIN)?.toIntOrNull() }.getOrNull()?.coerceIn(8, 80) ?: 48
        novelTheme = when (runCatching { store.getState(KEY_NOVEL_THEME) }.getOrNull()) {
            "sepia" -> NovelTheme.SEPIA
            "dark" -> NovelTheme.DARK
            else -> NovelTheme.PAPER
        }
        novelSerif = (runCatching { store.getState(KEY_NOVEL_SERIF) }.getOrNull() ?: "1") == "1"
        autoUpdateHours = runCatching { store.getState(KEY_AUTO_UPDATE_HOURS)?.toIntOrNull() }.getOrNull() ?: 0
        lastUpdateCheckAt = runCatching { store.getState(KEY_LAST_UPDATE_CHECK)?.toLongOrNull() }.getOrNull() ?: 0L
        // 图片磁盘缓存：启动时清理过期/超量文件
        runCatching { com.zycomic.app.desktop.ui.ImageDiskCache.trim() }
        // 小说缓存限流后自动续传：每 5 分钟试一次
        backgroundScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5 * 60 * 1000L)
                if (novelCacheAutoResume && novelCacheRateLimited && !novelCacheRunning && novelInfo != null) {
                    runCatching { cacheWholeNovel() }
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
        planJmImage = runCatching { store.getState(KEY_PLAN_JM_IMAGE) }.getOrNull().orEmpty()
        planPicacgImage = runCatching { store.getState(KEY_PLAN_PICACG_IMAGE) }.getOrNull().orEmpty()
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
        picacgToken = runCatching { store.getState(KEY_PICACG_TOKEN) }.getOrNull()?.takeIf { it.isNotBlank() }
        picacgEmail = runCatching { store.getState(KEY_PICACG_EMAIL) }.getOrNull().orEmpty()
        loadSearchHistory()
        migrateMixedSearchHistory()
        proxyUrl = runCatching { store.getState(KEY_PROXY) }.getOrNull().orEmpty()
        com.zycomic.app.net.NetProxy.url = proxyUrl
        runCatching { com.zycomic.app.apk.PluginProxyBridge.set(proxyUrl) }
        rememberPicacgPassword = runCatching { store.getState(KEY_PICACG_REMEMBER) }.getOrNull() == "1"
        autoLoginPicacg = runCatching { store.getState(KEY_PICACG_AUTOLOGIN) }.getOrNull() == "1"
        // 需求：每次启动都回到「漫蛙 · 一般向 · 分类」。
        // 之前会恢复上次的源，导致切到 JM 后重开还是 JM；这里固定用 START_SOURCE。
        source = START_SOURCE
        manwaMode = START_MANWA_MODE
        manwaGender = START_MANWA_GENDER
        manwaTags = emptyList()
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

    /** 读配置 -> 探测线路 -> 选最快 -> 加载排行榜。重复调用只生效一次。 */
    /**
     * 启动测速：把三个源各自的最佳线路算出来并缓存。
     *
     * 之后启动、切源都用缓存，不再每次现测；只有某条线路失效时才对该源重测。
     */
    suspend fun prepareRoutes() {
        if (preparingRoutes || routesReady) return
        preparingRoutes = true
        routeSteps = listOf(
            RouteStep("漫蛙", "等待…"),
            RouteStep("JM", "等待…"),
            RouteStep("哔咔", "等待…"),
        )
        fun step(index: Int, status: String, detail: String = "", done: Boolean = false) {
            routeSteps = routeSteps.toMutableList().also {
                it[index] = it[index].copy(status = status, detail = detail, done = done)
            }
        }

        try {
            val config = runCatching { RouteConfigLoader.load() }.getOrNull()
            val manwaPool = if (config != null) fullLinePool(config.normalizedLines, config.sources) else availableLines
            val jmPool = if (config != null) fullLinePool(jmLineCandidates(config.normalizedLines2), config.sources2) else availableLines2
            availableLines = manwaPool
            availableLines2 = jmPool
            manwaImageCandidates = config?.sources.orEmpty()
            jmImageCandidates = config?.sources2.orEmpty()
            manwaApiCount = config?.normalizedLines?.size ?: 0
            manwaBackupCount = config?.sources?.size ?: 0
            jmApiCount = config?.normalizedLines2?.size ?: 0
            jmBackupCount = config?.sources2?.size ?: 0
            if (config != null) {
                configVersion = config.version
                configIsBundled = RouteConfigLoader.isUsingBundled()
                jmImageHost = config.sources2.firstOrNull().orEmpty()
            }

            // 漫蛙：并行测速，取最快
            // 先测历史快的（有记录的排前面），命中就不用测剩下上百条
            val manwaOrdered = orderedByHistory(manwaPool)
            val fastLimit = 16
            step(0, "测速中（优先历史 ${minOf(fastLimit, manwaOrdered.size)} 条）…")
            var manwaProbe = runCatching { RouteSelector.pickFastest(manwaOrdered.take(fastLimit), 6_000) }.getOrNull()
            if (manwaProbe == null && manwaOrdered.size > fastLimit) {
                step(0, "测速中（其余 ${manwaOrdered.size - fastLimit} 条）…")
                manwaProbe = runCatching { RouteSelector.pickFastest(manwaOrdered.drop(fastLimit), 6_000) }.getOrNull()
            }
            val manwaBest = manwaProbe?.line
            if (manwaProbe != null) recordProbeHistory(manwaProbe.line, manwaProbe.millis)
            if (manwaBest != null) {
                planManwa = manwaBest
                runCatching { store.putState(KEY_PLAN_MANWA, manwaBest) }
                // 图源单独测速（线路管 API，图源管图片，和手机端一致）
                val imageBest = runCatching { ImageHostPicker.pickFastest(config?.sources.orEmpty(), 3_000) }.getOrNull()
                if (imageBest != null) {
                    // 只记录为「推荐图源」，不自动切换：根路径探测通不代表章节图片能取到
                    planManwaImage = imageBest.first
                    runCatching { store.putState(KEY_PLAN_MANWA_IMAGE, imageBest.first) }
                }
                step(
                    0,
                    "已选最快",
                    manwaBest.removePrefix("https://").removePrefix("http://") +
                        (planManwaImage.takeIf { it.isNotBlank() }?.let { " · 图源 $it" } ?: ""),
                    done = true,
                )
            } else {
                // 探测失败：保留上次能用的线路，别把用户晾成「未选择」
                val previous = planManwa
                if (previous.isNotBlank()) {
                    step(0, "探测失败，沿用上次", previous.removePrefix("https://").removePrefix("http://"), done = true)
                } else {
                    planManwa = ""
                    step(0, "全部不可用", "稍后可在设置里重新测速", done = true)
                }
            }

            // JM：并发探测（/setting 轻量，串行会拖到几十秒），取最快
            step(1, "测速中（${jmPool.size} 条）…")
            var jmBest: Pair<String, Long>? = null
            val jmHost = jmImageHost
            if (jmHost.isNotBlank()) {
                val candidates = orderedByHistory(jmPool).take(JM_PROBE_LIMIT)
                val results: List<Pair<String, Long>> = kotlinx.coroutines.coroutineScope {
                    val scope = this
                    scope.run {
                        candidates.map { candidate ->
                            async(kotlinx.coroutines.Dispatchers.IO) {
                                val started = System.currentTimeMillis()
                                val ok = runCatching {
                                    JmApi({ candidate }, { jmHost }, JmClients.api(5_000)).setting()
                                }.isSuccess
                                candidate to if (ok) System.currentTimeMillis() - started else Long.MAX_VALUE
                            }
                        }.map { it.await() }
                    }
                }
                jmBest = results.filter { it.second != Long.MAX_VALUE }.minByOrNull { it.second }
                jmBest?.let { recordProbeHistory(it.first, it.second) }
            }
            if (jmBest != null) {
                planJm = jmBest.first
                runCatching { store.putState(KEY_PLAN_JM, jmBest.first) }
                val jmImageBest = runCatching { ImageHostPicker.pickFastest(config?.sources2.orEmpty(), 3_000) }.getOrNull()
                if (jmImageBest != null) {
                    planJmImage = jmImageBest.first
                    runCatching { store.putState(KEY_PLAN_JM_IMAGE, jmImageBest.first) }
                }
                step(
                    1,
                    "已选最快",
                    jmBest.first.removePrefix("https://") +
                        (planJmImage.takeIf { it.isNotBlank() }?.let { " · 图源 $it" } ?: ""),
                    done = true,
                )
            } else {
                planJm = ""
                step(1, "全部不可用", "", done = true)
            }

            // 哔咔：两条线路，串行测
            step(2, "测速中（${PicacgHosts.API.size} 条）…")
            val picacgResults: List<Pair<String, Long>> = kotlinx.coroutines.coroutineScope {
                val scope = this
                scope.run {
                    PicacgHosts.API.map { candidate ->
                        async(kotlinx.coroutines.Dispatchers.IO) {
                            val started = System.currentTimeMillis()
                            // /init 必须带签名头（裸请求 400），用 PicacgApi 统一签名
                            val reachable = runCatching {
                                PicacgApi(baseUrl = { candidate }, token = { "" }, imageHost = { picacgImageHost }, client = PicacgClients.api(callTimeoutMs = 4_000)).probe()
                            }.getOrDefault(false)
                            candidate to if (reachable) System.currentTimeMillis() - started else Long.MAX_VALUE
                        }
                    }.map { it.await() }
                }
            }
            val picacgBest = picacgResults.filter { it.second != Long.MAX_VALUE }.minByOrNull { it.second }
            picacgBest?.let { recordProbeHistory(it.first, it.second) }
            if (picacgBest != null) {
                planPicacg = picacgBest.first
                runCatching { store.putState(KEY_PLAN_PICACG, picacgBest.first) }
                val picacgImageBest = runCatching { ImageHostPicker.pickFastest(PICACG_IMAGE_CANDIDATES, 3_000) }.getOrNull()
                if (picacgImageBest != null) {
                    planPicacgImage = picacgImageBest.first
                    runCatching { store.putState(KEY_PLAN_PICACG_IMAGE, picacgImageBest.first) }
                }
                step(
                    2,
                    "已选最快",
                    picacgBest.first.removePrefix("https://") +
                        (planPicacgImage.takeIf { it.isNotBlank() }?.let { " · 图源 $it" } ?: ""),
                    done = true,
                )
            } else {
                planPicacg = ""
                step(2, "全部不可用", "", done = true)
            }
        } finally {
            preparingRoutes = false
            routesReady = true
        }
    }

    /** 手动重新测速（设置页/失效时调用）。 */
    suspend fun reprobeRoutes() {
        routesReady = false
        prepareRoutes()
    }
    suspend fun bootstrap() {
        if (booted) return
        busy = true
        error = null
        try {
            autoLoginPicacgIfNeeded()
            status = "读取线路配置…"
            val config = RouteConfigLoader.load()
            // 与手机端一致：API 线路 + 备用域名（sources/sources2）都算线路池
            val manwaPool = fullLinePool(config.normalizedLines, config.sources)
            val jmPool = fullLinePool(jmLineCandidates(config.normalizedLines2), config.sources2)
            availableLines = manwaPool
            availableLines2 = jmPool
            manwaImageCandidates = config.sources
            jmImageCandidates = config.sources2
            manwaApiCount = config.normalizedLines.size
            manwaBackupCount = config.sources.size
            jmApiCount = config.normalizedLines2.size
            jmBackupCount = config.sources2.size
            configVersion = config.version
            configIsBundled = RouteConfigLoader.isUsingBundled()

            // JM 源：线路与图源都来自配置的 lines2 / sources2
            if (source == ContentSource.JM) {
                jmImageHost = config.sources2.firstOrNull().orEmpty()
                if (jmImageHost.isBlank()) {
                    error = "配置里没有 JM 图源域名（sources2）"
                    return
                }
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

                status = if (planJm.isNotBlank()) "使用测速结果…" else "自动选最快 JM 线路（${jmPool.size} 条）…"
                var jmChosen: String? = planJm.takeIf { it.isNotBlank() } ?: probeJmBest()
                if (jmChosen == null && planJm.isNotBlank()) {
                    // 缓存失效：清掉缓存重测一次
                    planJm = ""
                    runCatching { store.putState(KEY_PLAN_JM, "") }
                    showNotice("JM 缓存线路失效，正在重新测速…")
                    status = "重新测速 JM（${jmPool.size} 条）…"
                    jmChosen = probeJmBest()
                    if (jmChosen != null) {
                        planJm = jmChosen
                        runCatching { store.putState(KEY_PLAN_JM, jmChosen) }
                    }
                }
                val chosen = jmChosen
                if (chosen == null) {
                    error = "所有 JM 线路都不可用（已重新测速仍失败）"
                    return
                }
                line = chosen
                jm = JmApi({ chosen }, { jmImageHost })
                runCatching { store.putState(KEY_LAST_LINE2, chosen) }
                booted = true
                // 必须主动加载一次：否则切到 JM 后浏览页是空的，要点一下分类才有内容
                status = "加载 JM 推荐…"
                loadRank()
                status = ""
                return
            }
            if (source == ContentSource.PLUGIN) {
                if (plugins.isEmpty()) reloadPlugins()
                if (activePlugin == null) {
                    error = "没有可用的插件源：把 jar 放进插件目录后到设置里重新加载"
                    booted = true
                    status = ""
                    return
                }
                booted = true
                loadRank()
                status = ""
                return
            }
            if (source == ContentSource.LOCAL) {
                rescanLocal()
                booted = true
                status = ""
                if (localRoot.isBlank()) error = "还没有选择本地目录：请到「设置」里选择漫画文件夹"
                return
            }

            // PicACG：线路固定为内置池，逐条探测（用一次必然失败的登录判断可达性）
            if (source == ContentSource.PICACG) {
                status = if (planPicacg.isNotBlank()) "使用测速结果…" else "探测 PicACG 线路（${PicacgHosts.API.size} 条）…"
                // 探测只判断"服务器有没有响应"，不用假账号走登录接口：
                // 登录接口对无效账号也会返回错误 JSON，容易被误判成不可用。
                val chosen = if (planPicacg.isNotBlank()) {
                    planPicacg
                } else {
                    val picacgProbes = mutableListOf<Pair<String, Long>>()
                    for (candidate in PicacgHosts.API) {
                        val started = System.currentTimeMillis()
                        val reachable = runCatching {
                            PicacgApi(baseUrl = { candidate }, token = { "" }, imageHost = { picacgImageHost }, client = PicacgClients.api(callTimeoutMs = 4_000)).probe()
                        }.getOrDefault(false)
                        if (reachable) picacgProbes += candidate to (System.currentTimeMillis() - started)
                    }
                    picacgProbes.minByOrNull { it.second }?.first
                }
                if (chosen == null) {
                    error = "所有 PicACG 线路都不可用（${PicacgHosts.API.size} 条都探测失败）：检查网络或稍后再试"
                    return
                }
                line = chosen
                runCatching { store.putState(KEY_LAST_LINE3, chosen) }
                // 写回测速缓存：下次进哔咔直接用，不再重测
                if (planPicacg != chosen) {
                    planPicacg = chosen
                    runCatching { store.putState(KEY_PLAN_PICACG, chosen) }
                }
                picacg = PicacgApi(baseUrl = { chosen }, token = { picacgToken }, imageHost = { picacgImageHost })
                booted = true
                // token 可能已过期：先试一次浏览，失败且开了自动登录就重登
                if (picacgLoggedIn) {
                    val tokenOk = runCatching { picacg!!.browse(1) }.isSuccess
                    if (!tokenOk) autoLoginPicacgIfNeeded(force = true)
                }
                if (picacgCategories.isEmpty()) ensurePicacgCategories()
                if (!picacgLoggedIn) {
                    error = "PicACG 需要先登录：请到「设置」里填写账号"
                    status = ""
                    return
                }
                status = "加载 PicACG 列表…"
                loadRank()
                status = ""
                return
            }
            pinnedLine = runCatching { store.getState(KEY_PINNED_LINE) }.getOrNull()?.takeIf { it.isNotBlank() }

            // 启动测速已经把最优线路算好了（planManwa 缓存），这里直接用；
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
                val cached = planManwa.takeIf { it.isNotBlank() }
                if (cached != null) {
                    status = "使用测速结果…"
                    com.zycomic.app.net.LineProbe(cached, true, 0, "")
                } else {
                    status = "自动选最快线路（${manwaPool.size} 条）…"
                    RouteSelector.pickFastest(manwaPool, 6_000)
                }
            }
            // 缓存线路失效：清掉缓存并重测一次
            if (fastest == null && planManwa.isNotBlank()) {
                showNotice("缓存线路已失效，正在重新测速…")
                planManwa = ""
                runCatching { store.putState(KEY_PLAN_MANWA, "") }
                fastest = RouteSelector.pickFastest(manwaPool, 6_000)
                if (fastest != null) {
                    planManwa = fastest.line
                    runCatching { store.putState(KEY_PLAN_MANWA, fastest.line) }
                }
            }
            if (fastest == null) {
                error = "所有线路都不可用。请检查网络，或在设置里点「重新测速全部线路」。"
                return
            }
            connect(fastest.line)
            runCatching { store.putState(KEY_LAST_LINE, fastest.line) }

            status = "加载排行榜…"
            loadRank()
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
    private suspend fun ensureJmClient(): Boolean {
        if (jm != null) return true
        val host = jmImageHost.takeIf { it.isNotBlank() } ?: runCatching {
            RouteConfigLoader.load().sources2.firstOrNull().orEmpty()
        }.getOrDefault("")
        if (host.isBlank()) return false
        jmImageHost = host

        val last = runCatching { store.getState(KEY_LAST_LINE2) }.getOrNull()?.takeIf { it.isNotBlank() }
        val lines = routeCandidates(last, jmLineCandidates(availableLines2))
        for (candidate in lines) {
            val probe = JmApi({ candidate }, { host }, JmClients.api(8_000))
            if (runCatching { probe.search("test", page = 1) }.isSuccess) {
                jm = JmApi({ candidate }, { host })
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
        for (candidate in routeCandidates(lastHost, PicacgHosts.API)) {
            val probe = PicacgApi(baseUrl = { candidate }, token = { token }, client = PicacgClients.api())
            if (runCatching { probe.browse(1) }.isSuccess) {
                picacgHost = candidate
                runCatching { store.putState(KEY_LAST_LINE3, candidate) }
                picacg = PicacgApi(
                    baseUrl = { candidate },
                    token = { token },
                    imageHost = { picacgImageHost },
                )
                return true
            }
        }
        return false
    }
    private fun requireClient(): Boolean {
        val ready = if (source == ContentSource.JM) jm != null else session != null
        if (!ready) {
            error = "尚未连接到内容源：请检查网络，或到「设置」里换一条线路"
        }
        return ready
    }
    /** 上次静默测速时间，避免抖动时反复全量测速。 */
    private var lastSilentProbeAt = 0L

    /**
     * 静默重测漫蛙线路：不切回启动界面、不重置 routesReady。
     * 返回是否成功选中并连上一条新线路。
     */
    private suspend fun silentReprobeManwa(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!force && now - lastSilentProbeAt < 10_000L) return false
        lastSilentProbeAt = now
        val pool = orderedByHistory(availableLines).take(24)
        if (pool.isEmpty()) return false
        status = "线路抖动，正在重新测速…"
        val probe = runCatching { RouteSelector.pickFastest(pool, 5_000) }.getOrNull()
        status = ""
        if (probe == null) return false
        planManwa = probe.line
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
            val alternative = orderedByHistory(jmLineCandidates(availableLines2))
                .firstOrNull { it != planJm && it.isNotBlank() } ?: throw error
            val rebuilt = com.zycomic.app.net.JmApi({ alternative }, { jmImageHost }, com.zycomic.app.net.JmClients.api(10_000))
            jm = rebuilt
            planJm = alternative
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

    // ==================== 列表 ====================

    /** @param type 0 人气 / 1 新番 / 2 完结；@param loadMore 追加下一页而不是重载 */
    suspend fun loadRank(type: Int = 0, loadMore: Boolean = false) {
        if (source == ContentSource.PLUGIN) {
            val plugin = activePlugin ?: run {
                error = "没有可用的插件源：把 jar 放进插件目录后到设置里重新加载"
                return
            }
            if (loadMore) loadingMore = true else busy = true
            error = null
            try {
                val page = if (loadMore) rankPage + 1 else 1
                runCatching { plugin.browse(page) }
                    .onSuccess { items ->
                        val mapped = items.map(::toPluginManga)
                        rank = if (loadMore) (rank + mapped).distinctBy { it.id } else mapped
                        rankPage = page
                        rankHasMore = items.isNotEmpty()
                    }
                    .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "插件浏览失败：${it.message ?: it::class.simpleName}" +
                        "（该源服务器可能被屏蔽，可到 设置 → 网络 配置代理后重试）" }
            } finally {
                busy = false
                loadingMore = false
            }
            return
        }
        if (source == ContentSource.LOCAL) {
            if (localItems.isEmpty()) rescanLocal()
            rank = localItems
            rankHasMore = false
            if (localRoot.isBlank()) error = "还没有选择本地目录：请到「设置」里选择漫画文件夹"
            return
        }
        if (source == ContentSource.MANWA && manwaMode == ManwaMode.CLASSES) {
            val session = session ?: return
            if (loadMore) loadingMore = true else busy = true
            error = null
            try {
                val page = if (loadMore) rankPage + 1 else 1
                val gender = manwaGender
                val area = manwaArea
                val end = manwaEnd
                val order = manwaOrder
                val tag = com.zycomic.app.net.ManwaTags.toQuery(manwaTags)
                var response = runCatching {
                    session.call { it.classes(page, gender, tag, area, end, st = order) }
                }
                if (response.isFailure && isNetworkFailure(response.exceptionOrNull())) {
                    // 线路抖了：静默重测后重试一次（不切启动界面）
                    silentReprobeManwa()
                    val retrySession = session
                    if (retrySession != null) {
                        response = runCatching {
                            retrySession.call { it.classes(page, gender, tag, area, end, st = order) }
                        }
                    }
                }
                response
                    .onSuccess { result ->
                        val items = result.data?.list.orEmpty()
                        rank = if (loadMore) (rank + items).distinctBy { it.id } else items.distinctBy { it.id }
                        rankPage = page
                        rankHasMore = items.isNotEmpty()
                    }
                    .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "分类加载失败：${it.message ?: it::class.simpleName}" }
            } finally {
                busy = false
                loadingMore = false
            }
            return
        }
        if (source == ContentSource.JM) {
            // JM 的浏览层目前只接了 /promote（首页推荐）与 /categories/filter
            if (!requireClient()) return
            val client = jm ?: return
            if (loadMore) loadingMore = true else busy = true
            error = null
            try {
                val page = if (loadMore) rankPage + 1 else 1
                val mode = jmMode
                val category = jmCategory
                val day = jmDay
                val weekId = jmWeekId
                val order = jmOrder
                runCatching {
                    when (mode) {
                        JmBrowseMode.PROMOTE -> client.promote(page)
                        JmBrowseMode.CATEGORY -> client.categories(page, category.ifBlank { "doujin" }, order)
                        JmBrowseMode.SERIALIZATION -> client.serialization(page, day)
                        JmBrowseMode.WEEK -> client.weekFilter(page, weekId)
                    }
                }
                    .onSuccess { items ->
                        val mapped = items.map { item ->
                            Manga(
                                id = item.id,
                                name = item.name,
                                author = item.author,
                                picx = client.coverUrl(item.id),
                            )
                        }
                        rank = if (loadMore) {
                            (rank + mapped).distinctBy { it.id }
                        } else {
                            mapped.distinctBy { it.id }
                        }
                        rankPage = page
                        rankHasMore = items.isNotEmpty()
                    }
                    .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "JM 浏览加载失败：${it.message ?: it::class.simpleName}" }
            } finally {
                busy = false
                loadingMore = false
            }
            return
        }
        if (source == ContentSource.PICACG) {
            val client = picacg ?: run {
                error = "PicACG 尚未初始化，请到设置里登录"
                return
            }
            if (!picacgLoggedIn) {
                error = "PicACG 需要先登录：请到「设置」里填写账号"
                return
            }
            if (loadMore) loadingMore = true else busy = true
            error = null
            try {
                val page = if (loadMore) rankPage + 1 else 1
                runCatching { client.browse(page = page, sort = "dd", category = picacgCategory.ifBlank { null }) }
                    .onSuccess { comics ->
                        val mapped = comics.map(::toPicacgManga)
                        rank = if (loadMore) (rank + mapped).distinctBy { it.id } else mapped.distinctBy { it.id }
                        rankPage = page
                        rankHasMore = comics.isNotEmpty()
                    }
                    .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "PicACG 浏览失败：${it.message ?: it::class.simpleName}（可在设置里点「测试连接」查看详情）" }
            } finally {
                busy = false
                loadingMore = false
            }
            return
        }
        val session = session ?: return
        if (loadMore) loadingMore = true else busy = true
        error = null
        try {
            val page = if (loadMore) rankPage + 1 else 1
            runCatching { manwaCall { it.rank(type, page) } }
                .onSuccess { response ->
                    val list = response.data?.list.orEmpty()
                    rank = if (loadMore) {
                        (rank + list).distinctBy { it.id }
                    } else {
                        list.distinctBy { it.id }
                    }
                    rankPage = page
                    rankHasMore = list.isNotEmpty()
                }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "排行榜加载失败：${it.message ?: it::class.simpleName}" }
        } finally {
            busy = false
            loadingMore = false
        }
    }

    /**
     * 按作者名搜索作品（详情页点作者时调用）。
     *
     * 复用普通搜索：会切到搜索页并按当前源查询，返回键可以退回详情页。
     */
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

    suspend fun search(keyword: String, loadMore: Boolean = false) {
        if (keyword.isNotBlank() && !loadMore) {
            recordSearchHistory(keyword)
            searchBoxText = keyword
        }
        if (source == ContentSource.JM) {
            jmSearch(keyword, loadMore)
            return
        }
        if (source == ContentSource.PICACG) {
            picacgSearch(keyword, loadMore)
            return
        }
        if (source == ContentSource.PLUGIN) {
            val plugin = activePlugin ?: return
            results = runCatching { plugin.search(keyword, 1).map(::toPluginManga) }.getOrDefault(emptyList())
            lastKeyword = keyword
            searchHasMore = false
            if (screen !is Screen.Search) go(Screen.Search)
            return
        }
        if (source == ContentSource.LOCAL) {
            results = localItems.filter { it.name.contains(keyword, ignoreCase = true) }
            lastKeyword = keyword
            searchHasMore = false
            if (screen !is Screen.Search) go(Screen.Search)
            return
        }
        val session = session ?: return
        if (keyword.isBlank()) return
        if (loadMore) loadingMore = true else busy = true
        error = null
        try {
            val page = if (loadMore) searchPage + 1 else 1
            runCatching { manwaCall { it.search(keyword, page) } }
                .onSuccess { response ->
                    val list = response.data?.list.orEmpty()
                    results = if (loadMore) {
                        (results + list).distinctBy { it.id }
                    } else {
                        list.distinctBy { it.id }
                    }
                    lastKeyword = keyword
                    searchPage = page
                    searchHasMore = list.isNotEmpty()
                    if (list.isEmpty() && page == 1) {
                        error = "「$keyword」在漫蛙没有结果，试试顶栏的「全局」"
                    }
                    if (screen !is Screen.Search) go(Screen.Search)
                }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "搜索失败：${it.message ?: it::class.simpleName}" }
        } finally {
            busy = false
            loadingMore = false
        }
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

    /** JM 搜索：把 [JmListItem] 映射成统一的 [Manga]。 */
    private suspend fun jmSearch(keyword: String, loadMore: Boolean) {
        if (!requireClient()) return
        val client = jm ?: return
        if (keyword.isBlank()) return
        if (loadMore) loadingMore = true else busy = true
        error = null
        try {
            val page = if (loadMore) searchPage + 1 else 1
            runCatching { jmSearchWithFallback(client, keyword, page) }
                .onSuccess { items ->
                    val mapped = items.map { item ->
                        Manga(
                            id = item.id,
                            name = item.name,
                            author = item.author,
                            picx = client.coverUrl(item.id),
                        )
                    }
                    results = if (loadMore) {
                        (results + mapped).distinctBy { it.id }
                    } else {
                        mapped.distinctBy { it.id }
                    }
                    lastKeyword = keyword
                    searchPage = page
                    searchHasMore = items.isNotEmpty()
                    if (screen !is Screen.Search) go(Screen.Search)
                }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "JM 搜索失败：${it.message ?: it::class.simpleName}" }
        } finally {
            busy = false
            loadingMore = false
        }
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
        return "https://$picacgImageHost/static/${value.trimStart('/').removePrefix("static/")}"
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
    private val secretKey: ByteArray by lazy { SecretStore.loadOrCreateKey() }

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
        for (host in PicacgHosts.API) {
            val client = PicacgApi(baseUrl = { host }, token = { null }, imageHost = { picacgImageHost })
            val token = runCatching { client.login(email, password) }.getOrNull() ?: continue
            picacgToken = token
            runCatching { store.putState(KEY_PICACG_TOKEN, token) }
            picacg = PicacgApi(baseUrl = { host }, token = { token }, imageHost = { picacgImageHost })
            runCatching { store.putState(KEY_LAST_LINE3, host) }
            return
        }
        showNotice("PicACG 自动登录失败，请手动重新登录")
    }
    /** 设置页的「测试连接」：把线路、登录态、首页请求各走一遍，把结果告诉用户。 */
    /** 加载哔咔分类（懒加载，失败不影响浏览）。 */
    suspend fun ensurePicacgCategories() {
        if (picacgCategories.isNotEmpty()) return
        val client = picacg ?: return
        runCatching { client.categories() }
            .onSuccess { list ->
                picacgCategories = list
                // 选中的分类如果已不存在就回到「全部」
                if (picacgCategory.isNotBlank() && list.none { it.id == picacgCategory }) {
                    picacgCategory = ""
                }
            }
            .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = "PicACG 分类加载失败：${it.message ?: it::class.simpleName}" }
    }

    /** 切换哔咔分类并重新加载。 */
    suspend fun selectPicacgCategory(id: String) {
        if (id == picacgCategory) return
        picacgCategory = id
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
                picacgTestResult = "所有线路都连不上（已尝试 ${PicacgHosts.API.size} 条）"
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
            runCatching {
                store.putState(KEY_PICACG_TOKEN, token)
                store.putState(KEY_PICACG_EMAIL, email.trim())
            }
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
            store.putState(KEY_PICACG_TOKEN, "")
            store.putState(KEY_PICACG_EMAIL, "")
        }
        if (source == ContentSource.PICACG) {
            rank = emptyList()
            error = "已退出 PicACG 登录"
        }
    }
    /** 切换 JM 分类（空串 = 首页推荐），立即重载第一页。 */
    suspend fun selectJmCategory(slug: String) {
        if (jmCategory == slug) return
        jmCategory = slug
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
                    importEpub(raw)
                    novels++
                }
                lower.endsWith(".txt") -> {
                    importTxt(raw)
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
        if (source == ContentSource.LOCAL) {
            rank = localItems
            rankHasMore = false
        }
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
        reloadRank()
    }

    /** 更新漫蛙分类筛选；相同值不触发重载。 */
    suspend fun updateManwaFilter(gender: Int? = null, area: Int? = null, end: Int? = null, order: Int? = null) {
        var changed = false
        if (gender != null && gender != manwaGender) { manwaGender = gender; changed = true }
        if (area != null && area != manwaArea) { manwaArea = area; changed = true }
        if (end != null && end != manwaEnd) { manwaEnd = end; changed = true }
        if (order != null && order != manwaOrder) { manwaOrder = order; changed = true }
        if (changed) reloadRank()
    }

    /** 切换一个标签（多选）。 */
    suspend fun toggleManwaTag(tag: String) {
        if (tag.isBlank()) return
        manwaTags = if (manwaTags.contains(tag)) manwaTags - tag else manwaTags + tag
        reloadRank()
    }

    /** 整体设置已选标签（「更多标签」面板确认时调用）。 */
    suspend fun setManwaTags(tags: List<String>) {
        val next = tags.filter { it.isNotBlank() }.distinct()
        if (next == manwaTags) return
        manwaTags = next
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
        when (activeSource()) {
            ContentSource.MANWA -> openManwaTag(tag)
            ContentSource.JM -> {
                if (source != ContentSource.JM) switchSource(ContentSource.JM)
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
        if (source != ContentSource.MANWA) {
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
        reloadRank()
    }

    /** 切换 JM 分类的排序，立即重载。 */
    suspend fun selectJmOrder(order: String) {
        if (jmOrder == order) return
        jmOrder = order
        reloadRank()
    }
    /** 切换连载的星期。 */
    suspend fun selectJmDay(day: Int) {
        if (jmDay == day.coerceIn(1, 7)) return
        jmDay = day.coerceIn(1, 7)
        reloadRank()
    }

    /** 切换周更期号。 */
    suspend fun selectJmWeek(weekId: String) {
        if (jmWeekId == weekId) return
        jmWeekId = weekId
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
        if (source != hit.source) switchSource(hit.source)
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
                launch {
                    var count = 0
                    if (session != null) {
                        runCatching { session!!.call { it.search(query, 1) } }
                            .getOrNull()?.data?.list?.take(30)?.forEach {
                                count++
                                hits += SearchHit(it, ContentSource.MANWA)
                            }
                    }
                    notes["漫蛙"] = "漫蛙：$count 条"
                    publish()
                }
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

    /** 打开一条全局搜索结果：切到它的来源再进详情。 */
    fun openGlobalHit(hit: SearchHit) {
        if (hit.source == ContentSource.PLUGIN && hit.pluginId.isNotBlank()) {
            activePluginId = hit.pluginId
            runCatching { store.putState(KEY_ACTIVE_PLUGIN, hit.pluginId) }
        }
        overrideSource = hit.source
        go(Screen.Detail(hit.manga))
    }

    /** 离开详情/阅读器回到列表时清除来源覆盖。 */
    fun clearOverrideSource() {
        overrideSource = null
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
    /** 当前 JM 线路：正在用时是实际线路，否则是测速缓存。 */
    val currentJmLine: String
        get() = (if (source == ContentSource.JM) line else null) ?: planJm

    /** 当前 PicACG 线路。 */
    val currentPicacgLine: String
        get() = (if (source == ContentSource.PICACG) line else null) ?: planPicacg

    /** 手动指定 JM 线路：写入缓存，若正在用 JM 就立刻生效。 */
    suspend fun selectJmLine(target: String) {
        val value = target.trim()
        if (value.isEmpty()) return
        planJm = value
        runCatching { store.putState(KEY_PLAN_JM, value) }
        if (source == ContentSource.JM) {
            jmImageHost = jmImageHost.ifBlank {
                runCatching { RouteConfigLoader.load().sources2.firstOrNull() }.getOrNull().orEmpty()
            }
            line = value
            jm = JmApi({ value }, { jmImageHost })
            booted = true
            loadRank()
        }
        showNotice("JM 线路已切换：${value.removePrefix("https://")}")
    }

    /** 手动指定 PicACG 线路。 */
    suspend fun selectPicacgLine(target: String) {
        val value = target.trim()
        if (value.isEmpty()) return
        planPicacg = value
        runCatching { store.putState(KEY_PLAN_PICACG, value) }
        if (source == ContentSource.PICACG) {
            line = value
            picacgHost = value
            picacg = PicacgApi(
                baseUrl = { value },
                token = { picacgToken },
                imageHost = { picacgImageHost },
            )
            booted = true
            loadRank()
        }
        showNotice("哔咔线路已切换：${value.removePrefix("https://")}")
    }
    /**
     * 从全局搜索跳到某个源的完整搜索结果。
     *
     * 切源用的是启动测速缓存（不重测），然后在该源上执行同一个关键词。
     */
    suspend fun openSourceSearch(target: ContentSource, keyword: String) {
        if (keyword.isBlank()) return
        searchBoxText = keyword
        if (target != source) switchSource(target)
        search(keyword)
    }
    /** 切换内容源：清空当前列表并按新源重新引导。 */
    suspend fun switchSource(target: ContentSource) {
        if (target == source) {
            if (!booted) bootstrap()
            return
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
        rank = emptyList()
        results = emptyList()
        rankPage = 0
        searchPage = 0
        rankHasMore = true
        searchHasMore = true
        session = null
        jm = null
        line = null
        error = null
        booted = false
        bootstrap()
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

    suspend fun detailOf(manga: Manga, requireChapters: Boolean = false): Manga? {
        fun applyOverrides(list: List<Chapter>): List<Chapter> = list.map { ch ->
            val custom = chapterTitleOverride(manga.id, ch.id)
            if (custom.isNullOrBlank()) ch else ch.copy(name = custom)
        }
        if (activeSource() == ContentSource.PLUGIN) {
            val plugin = activePlugin ?: return null
            val found = runCatching { plugin.detail(manga.id) }.getOrNull() ?: return null
            val chapters = runCatching { plugin.chapters(manga.id) }.getOrDefault(emptyList())
            return toPluginManga(found).copy(
                chapterList = normalizedChapters(applyOverrides(chapters.map { Chapter(id = it.id, name = it.name, sort = it.order) })),
            )
        }
        if (activeSource() == ContentSource.LOCAL) {
            return localItems.firstOrNull { it.id == manga.id }?.copy(chapterList = localChapters(manga.id))
        }
        if (activeSource() == ContentSource.PICACG) {
            val client = picacg ?: return null
            return runCatching { client.detail(manga.id) }.getOrNull()?.let { comic ->
                if (requireChapters && comic.episodes.isEmpty()) return@let null
                comic.episodes.forEach { ep -> picacgChapterIndex[ep.id] = comic.id to ep.order }
                toPicacgManga(comic).copy(
                    chapterList = normalizedChapters(applyOverrides(comic.episodes.map { ep ->
                        Chapter(id = ep.id, name = ep.title, sort = ep.order)
                    })),
                )
            }
        }
        if (activeSource() == ContentSource.JM) {
            if (!requireClient()) return null
            val client = jm ?: return null
            return runCatching { client.album(manga.id) }.getOrNull()?.let { album ->
                // JM 对已下架/不存在的作品会返回占位专辑，名字就是那句提示
                val invalidName = album.name.contains("不存在") || album.name.contains("下架")
                if (invalidName) return@let null
                if (requireChapters && album.chapters.isEmpty()) return@let null
                Manga(
                    id = album.id,
                    name = album.name,
                    author = album.author,
                    text = album.description,
                    picx = client.coverUrl(album.id),
                    tags = album.tags.map { tag -> TagItem(name = tag) },
                    chapterList = normalizedChapters(applyOverrides(album.chapters.map { chapter ->
                        Chapter(id = chapter.id, name = chapter.name, sort = chapter.sort)
                    })),
                )
            }
        }
        val session = session ?: return null
        val found = runCatching { manwaCall { it.detail(manga.id) } }.getOrNull()?.data
        if (requireChapters && found != null && found.chapterList.isEmpty()) return null
        return found?.copy(chapterList = normalizedChapters(applyOverrides(found.chapterList)))
    }

    /** 打开阅读器（从详情页）。 */
    suspend fun openReader(manga: Manga, chapter: Chapter, startPage: Int = 0) = openChapter(
        mangaId = manga.id,
        mangaTitle = manga.name,
        coverUrl = ChapterUrls.cover(manga).orEmpty(),
        chapterId = chapter.id,
        chapterName = chapter.name,
        startPage = startPage,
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
    ) {
        if (chapterId.isBlank()) {
            error = "没有可继续的章节，请重新打开该漫画选择章节"
            return
        }
        busy = true
        error = null
        status = "加载章节：$chapterName"
        try {
            val local = downloads.localPages(mangaId, chapterId)
            var effectiveName = chapterName
            var prevId: String? = null
            var nextId: String? = null
            val pages: List<String>

            if (local.isNotEmpty()) {
                pages = local.map { it.toUri().toString() }
                readerImageHosts = emptyList()
            } else if (activeSource() == ContentSource.PLUGIN) {
                val plugin = activePlugin ?: return
                val outcome = runCatching { plugin.pages(chapterId) }
                pages = outcome.getOrDefault(emptyList())
                if (pages.isEmpty()) {
                    val detail = outcome.exceptionOrNull()?.let { "${it::class.simpleName}: ${it.message}" }
                    error = if (detail != null) {
                        "插件取图失败（${plugin.name}）：$detail"
                    } else {
                        "插件返回 0 张图片（${plugin.name}）：该章节可能是 VIP/付费章节，或插件需要登录"
                    }
                    return
                }
            } else if (activeSource() == ContentSource.LOCAL) {
                pages = localPages(mangaId)
            } else if (activeSource() == ContentSource.PICACG) {
                val client = picacg ?: return
                val target = resolvePicacgChapter(mangaId, chapterId) ?: run {
                    error = "找不到该章节对应的序号，无法取图"
                    return
                }
                pages = runCatching { client.pages(target.first, target.second) }.getOrDefault(emptyList())
                readerImageHosts = listOf(picacgImageHost) + PICACG_IMAGE_CANDIDATES
            } else if (activeSource() == ContentSource.JM) {
                if (!requireClient()) return
                val client = jm ?: return
                pages = runCatching { client.chapterImages(chapterId) }.getOrDefault(emptyList())
                readerImageHosts = listOfNotNull(jmImageHost.takeIf { it.isNotBlank() }) +
                    jmImageCandidates.map { it.trim().removePrefix("https://").removePrefix("http://") }
            } else {
                val session = session ?: return
                val content = runCatching { manwaCall { it.chapters(chapterId) } }.getOrNull()?.data
                val host = content?.let { resolveManwaImageHost(it) }
                pages = content?.let { manifest -> ChapterUrls.pages(manifest, host) }.orEmpty()
                // 记录本章可用的备用图源：图片 404/超时时换域名重试
                readerImageHosts = buildList {
                    listOfNotNull(host).forEach { add(it) }
                    content?.currentImgDomain?.takeIf { it.isNotBlank() }?.let { add(it) }
                    content?.imgDomains?.let { addAll(it) }
                }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
                // 从书架/上一话跳进来时没有章节名，用接口返回的 name 兜底
                effectiveName = chapterName.ifBlank { content?.name.orEmpty() }
                prevId = content?.prev?.takeIf { it.isNotBlank() }
                nextId = content?.next?.takeIf { it.isNotBlank() }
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

    /**
     * 取某本漫画的章节列表（阅读器目录用）。
     * 两个源走各自的接口，但都映射成统一的 [Chapter]。
     */
    suspend fun chaptersOf(mangaId: String): List<Chapter> {
        if (activeSource() == ContentSource.PLUGIN) {
            val plugin = activePlugin ?: return emptyList()
            return runCatching { plugin.chapters(mangaId) }
                .getOrDefault(emptyList())
                .map { Chapter(id = it.id, name = it.name, sort = it.order) }
        }
        if (activeSource() == ContentSource.LOCAL) return localChapters(mangaId)
        if (activeSource() == ContentSource.PICACG) {
            val client = picacg ?: return emptyList()
            return runCatching { client.detail(mangaId) }.getOrNull()
                ?.episodes
                ?.map { ep ->
                    picacgChapterIndex[ep.id] = mangaId to ep.order
                    Chapter(id = ep.id, name = ep.title, sort = ep.order)
                }
                .orEmpty()
        }
        if (activeSource() == ContentSource.JM) {
            val client = jm ?: return emptyList()
            return runCatching { client.album(mangaId) }.getOrNull()
                ?.chapters
                ?.map { Chapter(id = it.id, name = it.name, sort = it.sort) }
                .orEmpty()
        }
        val session = session ?: return emptyList()
        return runCatching { manwaCall { it.detail(mangaId) } }
            .getOrNull()
            ?.data
            ?.chapterList
            .orEmpty()
    }
    // ==================== 下载 ====================

    /** 下载整章（先拉章节内容拿图片列表，再入队）。 */
    suspend fun downloadChapter(manga: Manga, chapter: Chapter) {
        if (downloads.isDownloaded(manga.id, chapter.id)) {
            error = "「${chapter.name}」已经下载过了"
            return
        }
        if (!requireClient()) return
        busy = true
        error = null
        status = "准备下载：${chapter.name}"
        try {
            val pages = if (source == ContentSource.LOCAL) {
                error = "本地漫画不需要下载"
                return
            } else if (source == ContentSource.PICACG) {
                val client = picacg ?: return
                val target = resolvePicacgChapter(manga.id, chapter.id)
                if (target == null) {
                    error = "找不到该章节对应的序号，无法下载"
                    return
                }
                runCatching { client.pages(target.first, target.second) }.getOrDefault(emptyList())
            } else if (source == ContentSource.JM) {
                runCatching { jmCall { it.chapterImages(chapter.id) } }.getOrDefault(emptyList())
            } else {
                val content = runCatching { manwaCall { it.chapters(chapter.id) } }.getOrNull()?.data
                content?.let { manifest -> ChapterUrls.pages(manifest, resolveManwaImageHost(manifest)) }.orEmpty()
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
            lines = availableLines.ifEmpty { listOf(target) },
            initialLine = target,
            onLineChange = { switched ->
                line = switched
                runCatching { store.putState(KEY_LAST_LINE, switched) }
            },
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
        val manwaPool = fullLinePool(config.normalizedLines, config.sources)
        availableLines = manwaPool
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
     * 检查远端配置是否有更新：有就顺手应用，并刷新线路池。
     *
     * 和手机端「检查配置更新」一致——只拉配置、不动当前连接，重新测速后才生效。
     */
    suspend fun checkConfigUpdate() {
        configCheckResult = "检查中…"
        runCatching { RouteConfigLoader.refreshFromRemote() }
            .onSuccess { config ->
                val older = configVersion
                availableLines = fullLinePool(config.normalizedLines, config.sources)
                availableLines2 = fullLinePool(jmLineCandidates(config.normalizedLines2), config.sources2)
                manwaImageCandidates = config.sources
                jmImageCandidates = config.sources2
                manwaApiCount = config.normalizedLines.size
                manwaBackupCount = config.sources.size
                jmApiCount = config.normalizedLines2.size
                jmBackupCount = config.sources2.size
                configVersion = config.version
                configIsBundled = false
                configCheckResult = if (config.version > older) {
                    "发现新配置 v${config.version}（原 v$older），正在重新测速线路…"
                } else {
                    "已是最新（v${config.version}），正在重新测速线路…"
                }
                // 立刻按新线路池重新测速并切换
                routesReady = false
                prepareRoutes()
                configCheckResult = configCheckResult.replace("正在重新测速线路…", "已重新测速并切换线路")
            }
            .onFailure { configCheckResult = "检查失败：${it.message ?: it::class.simpleName}" }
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
            appendLine("漫蛙: API $manwaApiCount 条 / 备用 $manwaBackupCount 个 / 当前线路 ${planManwa.ifBlank { "未选择" }}")
            appendLine("JM: API $jmApiCount 条 / 备用 $jmBackupCount 个 / 当前线路 ${planJm.ifBlank { "未选择" }}")
            appendLine("哔咔: 当前线路 ${planPicacg.ifBlank { "未选择" }}")
            appendLine("漫蛙图源: ${planManwaImage.ifBlank { "未选择" }}（${manwaImageCandidates.size} 个候选）")
            appendLine("JM 图源: ${jmImageHost.ifBlank { "未选择" }}（${jmImageCandidates.size} 个候选）")
            appendLine("哔咔图源: ${picacgImageHost.ifBlank { "未选择" }}")
            appendLine()
            appendLine("--- 测速历史（前 15）---")
            probeHistory.entries
                .sortedBy { it.value }
                .take(15)
                .forEach { entry -> appendLine("${entry.key}  ${entry.value}ms") }
            appendLine()
            appendLine("--- 状态 ---")
            appendLine("当前模式: ${appMode.name} · 当前页面: ${screen::class.simpleName}")
            appendLine("书签: 漫画 ${bookmarks.size} 条 / 小说 ${novelBookmarks.size} 条")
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
        busy = true
        error = null
        status = "刷新线路配置…"
        try {
            val config = RouteConfigLoader.refreshFromRemote()
            // 与手机端一致：API 线路 + 备用域名（sources/sources2）都算线路池
            val manwaPool = fullLinePool(config.normalizedLines, config.sources)
            val jmPool = fullLinePool(jmLineCandidates(config.normalizedLines2), config.sources2)
            availableLines = manwaPool
            availableLines2 = jmPool
            manwaImageCandidates = config.sources
            jmImageCandidates = config.sources2
            manwaApiCount = config.normalizedLines.size
            manwaBackupCount = config.sources.size
            jmApiCount = config.normalizedLines2.size
            jmBackupCount = config.sources2.size
            jmImageHost = config.sources2.firstOrNull().orEmpty()
            configVersion = config.version
            configIsBundled = false
            session = null
            jm = null
            line = null
            booted = false
            bootstrap()
            // 新线路池要重新测速才会真正切换，否则看起来「配置更新了但线路没变」
            routesReady = false
            prepareRoutes()
        } catch (e: Exception) {
            // 刷新失败不影响已有配置：提示一下，继续用本地/内置快照
            error = null
            showNotice("刷新配置失败，继续使用当前配置（${e.message ?: e::class.simpleName}）")
        } finally {
            busy = false
            status = ""
        }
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
                    novelRules.indices.filter { i ->
                        novelRules[i].baseUrls.any { it.contains(host, ignoreCase = true) }
                    }.forEach { add(it) }
                }
                val matched = novelRules.indexOfFirst { it.name.equals(wantedRule, ignoreCase = true) }
                if (matched >= 0) add(matched)
                novelRules.indices.forEach { if (it !in this) add(it) }
            }
            novelInfo = info
            busy = true
            status = "正在找这本书对应的书源…"
            novelChapters = emptyList()
            try {
                for (index in order) {
                    val rule = novelRules.getOrNull(index) ?: continue
                    status = "尝试书源：${rule.name}"
                    val chapters = runCatching {
                        com.zycomic.app.novel.RuleNovelSource(rule).chapters(item.mangaId)
                    }.getOrDefault(emptyList())
                    if (chapters.isNotEmpty()) {
                        selectNovelRule(index)
                        if (item.source != "novel|${rule.name}") {
                            store.setSource(item.mangaId, "novel|${rule.name}")
                        }
                        novelChapters = chapters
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
        val all = store.shelf()
        val novelShelf = all.filter { it.source.startsWith("novel", ignoreCase = true) }
        val comicShelf = all.filterNot { it.source.startsWith("novel", ignoreCase = true) }
        val base = selectedCategory?.let { id -> comicShelf.filter { it.categoryId == id } } ?: comicShelf
        shelfItems = when (shelfSort) {
            ShelfSort.ADDED -> base.sortedByDescending { it.addedAt }
            ShelfSort.LAST_READ -> base.sortedByDescending { it.lastReadAt }
            ShelfSort.TITLE -> base.sortedBy { it.title.lowercase() }
        }
        // 小说书架/历史完全独立，不走漫画的分类、排序、筛选
        novelShelfItems = novelShelf.sortedByDescending { maxOf(it.addedAt, it.lastReadAt) }
        val recent = store.recent(400)
        recentItems = recent.filterNot { it.source.startsWith("novel", ignoreCase = true) }
        novelRecentItems = recent
            .filter { it.source.startsWith("novel", ignoreCase = true) && !it.onShelf }
            .sortedByDescending { it.lastReadAt }
        readStats = store.readStats()
    }

    /** 小说书架：移出书架（保留阅读记录）。 */
    fun removeNovelFromShelf(mangaId: String) {
        runCatching { store.removeFromShelf(mangaId) }
        refreshLibrary()
        showNotice("已移出小说书架")
    }

    /** 小说历史：彻底删除一条记录。 */
    fun forgetNovel(mangaId: String) {
        runCatching { store.forget(mangaId) }
        refreshLibrary()
    }

    /** 清空小说历史（书架上的条目保留）。 */
    fun clearNovelHistory(): Int {
        val doomed = novelRecentItems
        doomed.forEach { runCatching { store.forget(it.mangaId) } }
        refreshLibrary()
        showNotice("已清空小说历史：${doomed.size} 条")
        return doomed.size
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
    }

    fun removeFromShelf(mangaId: String) {
        store.removeFromShelf(mangaId)
        refreshLibrary()
    }

    /** 批量：移动到分类。 */
    fun assignCategoryMany(mangaIds: List<String>, categoryId: Long) {
        mangaIds.forEach { runCatching { store.setCategory(it, categoryId) } }
        refreshLibrary()
        showNotice("已移动 ${mangaIds.size} 本到分类")
    }

    /** 批量：移出书架（保留历史）。 */
    fun removeFromShelfMany(mangaIds: List<String>) {
        mangaIds.forEach { runCatching { store.removeFromShelf(it) } }
        refreshLibrary()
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
        // 清「当前模式」的栈：共用页（书架/历史/设置）不会把模式弄混
        stackForNovel().clear()
        this.screen = screen
        modeOfScreen(screen)?.let { appMode = it }
    }

    fun back() {
        val stack = stackForNovel()
        val previous = if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else null
        this.screen = previous ?: if (appMode == AppMode.NOVEL) Screen.NovelBrowse else Screen.Browse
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
/** JM 的内置备用线路（与 Android 端 JmRouteManager.OFFLINE_LINES 一致）。 */
val JM_OFFLINE_LINES: List<String> = listOf(
    "https://www.cdnaspa.vip",
    "https://www.cdnaspa.club",
    "https://www.cdnplaystation6.vip",
    "https://www.cdnplaystation6.cc",
)

/** JM 线路候选：配置的 lines2 + 内置备用，去重且保持顺序。 */
/**
 * 完整线路池：配置的 API 线路 + 备用域名（手机端把 sources/sources2 也算进候选）。
 *
 * 手机端显示「漫蛙 100+ 条、JM 二三十条」，就是 API 线路 + 备用域名的合集；
 * 桌面端之前只用了 API 线路，所以少很多。
 */
fun fullLinePool(apiLines: List<String>, backupDomains: List<String>): List<String> =
    (apiLines + backupDomains.map { domain ->
        val text = domain.trim().trimEnd('/')
        if (text.startsWith("http")) text else "https://$text"
    })
        // 统一去掉首尾空白与结尾斜杠，避免同一线路因写法不同被当成两条
        .map { it.trim().trimEnd('/') }
        .filter { it.isNotEmpty() && it != "https:" && it != "http:" }
        .distinct()

fun jmLineCandidates(configured: List<String>): List<String> =
    (configured + JM_OFFLINE_LINES).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
/**
 * 线路候选顺序：上次成功的线路优先，其余按配置顺序，去重。
 *
 * 这样"每次启动沿用上次路线"，只有它不可达时才往后试。
 */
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
/** 搜索历史最多保留多少条。 */
const val SEARCH_HISTORY_LIMIT = 20

/** JM 启动时最多串行探测多少条线路（完整池可能二三十条，全试太慢）。 */
const val JM_PROBE_LIMIT = 12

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
