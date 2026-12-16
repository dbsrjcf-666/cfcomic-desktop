package com.zycomic.app.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zycomic.app.novel.NovelChapter
import com.zycomic.app.novel.NovelHit
import com.zycomic.app.novel.NovelInfo
import com.zycomic.app.novel.NovelRule
import com.zycomic.app.novel.NovelRuleJson
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString

/**
 * [NovelSession] 需要的宿主能力。
 *
 * 小说会话不直接依赖 6000 行的 `AppState`：导航、提示、错误、书架刷新、搜索框这些
 * 属于壳层的事情通过这个接口回调，小说自身的逻辑与状态都留在会话里。
 */
interface NovelHost {
    fun libraryStore(): LibraryStore
    fun notify(message: String)
    fun currentError(): String?
    fun reportError(message: String?)
    fun currentScreen(): Screen
    fun replaceScreen(screen: Screen)
    fun navigateTo(screen: Screen)
    fun reloadLibrary()
    fun searchBoxText(): String
    fun setSearchBoxText(text: String)
    fun recordSearchHistory(keyword: String)
    fun isOnShelf(mangaId: String): Boolean
    fun removeFromShelf(mangaId: String)
    fun setAppMode(mode: AppMode)
    fun backgroundScope(): kotlinx.coroutines.CoroutineScope
}

/**
 * 小说模式的全部会话状态、持久化与动作。
 *
 * 漫画侧状态留在 [AppState]，小说这边自成一体：书源、搜索/浏览、详情/阅读、
 * 排版、进度、书签、离线缓存都在这里，壳层只提供 [NovelHost] 那几个回调。
 */
class NovelSession {
    /** 壳层注入；测试里可以不设，纯状态用例不碰它。 */
    lateinit var host: NovelHost

    private var storeRef: LibraryStore? = null

    private val store: LibraryStore
        get() = storeRef ?: error("NovelSession 还没绑定 LibraryStore")

    /** 当前规则对应的在线书源。 */
    val source: com.zycomic.app.novel.NovelSource
        get() = com.zycomic.app.novel.RuleNovelSource(
            rules.getOrElse(activeRuleIndex) { com.zycomic.app.novel.BUILTIN_BQG_RULE },
        )

    // ---------- 书架 / 历史 ----------
    var shelfItems by mutableStateOf<List<ShelfItem>>(emptyList())
    var recentItems by mutableStateOf<List<ShelfItem>>(emptyList())

    // ---------- 书源 ----------
    var rules by mutableStateOf<List<NovelRule>>(emptyList())
    var activeRuleIndex by mutableStateOf(0)
    var importing by mutableStateOf(false)
    var importResult by mutableStateOf("")
    var testResult by mutableStateOf("")

    // ---------- 搜索 / 浏览 ----------
    var searchHistory by mutableStateOf<List<String>>(emptyList())
    var results by mutableStateOf<List<NovelHit>>(emptyList())
    var browseItems by mutableStateOf<List<NovelHit>>(emptyList())
    var browseTitle by mutableStateOf("推荐")
    var browseHint by mutableStateOf("")
    var browseUrl by mutableStateOf("")
    var browseLoading by mutableStateOf(false)

    // ---------- 详情 / 阅读 ----------
    var loading by mutableStateOf(false)
    var info by mutableStateOf<NovelInfo?>(null)
    var chapters by mutableStateOf<List<NovelChapter>>(emptyList())
    var content by mutableStateOf("")
    var contentLoading by mutableStateOf(false)
    var chapterIndex by mutableStateOf(0)
    var resumeFraction by mutableStateOf(0f)

    // ---------- 排版 ----------
    var fontSize by mutableStateOf(18)
    var lineHeight by mutableStateOf(1.8f)
    var margin by mutableStateOf(48)
    var theme by mutableStateOf(NovelTheme.PAPER)
    var serif by mutableStateOf(true)

    // ---------- 进度 / 书签 ----------
    var progressMap by mutableStateOf<Map<String, NovelProgress>>(emptyMap())
    var bookmarks by mutableStateOf<List<Bookmark>>(emptyList())

    // ---------- 离线缓存 ----------
    var cacheRunning by mutableStateOf(false)
    var cacheProgress by mutableStateOf("")
    var cacheCanceled by mutableStateOf(false)
    var cacheVersion by mutableStateOf(0)
    var cacheAutoResume by mutableStateOf(true)
    var cacheRateLimited by mutableStateOf(false)
    var cachedIndexes by mutableStateOf<Set<Int>>(emptySet())
    var cacheDone by mutableStateOf(0)
    var cacheFailed by mutableStateOf(0)
    var cacheTotal by mutableStateOf(0)
    var cacheConcurrency by mutableStateOf(2)

    // ---------- 壳层回调的薄封装（搬过来的函数体不用改） ----------
    private fun showNotice(message: String) = host.notify(message)

    private var error: String?
        get() = host.currentError()
        set(value) = host.reportError(value)

    private var screen: Screen
        get() = host.currentScreen()
        set(value) = host.replaceScreen(value)

    private fun go(destination: Screen) = host.navigateTo(destination)

    private fun refreshLibrary() = host.reloadLibrary()

    private var searchBoxText: String
        get() = host.searchBoxText()
        set(value) = host.setSearchBoxText(value)

    private fun recordSearchHistory(keyword: String) = host.recordSearchHistory(keyword)

    private fun isOnShelf(mangaId: String): Boolean = host.isOnShelf(mangaId)

    private fun removeFromShelf(mangaId: String) = host.removeFromShelf(mangaId)

    private val backgroundScope: kotlinx.coroutines.CoroutineScope get() = host.backgroundScope()

    private fun normalizeChapterTitle(raw: String): String =
        raw.replace(Regex("[\\s\\u3000:：,，.。!！?？·\\-—()（）\\[\\]【】]"), "").lowercase()

    private fun sameTitle(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.contains(b) || b.contains(a)
    }

    private fun addRuleInternal(rule: com.zycomic.app.novel.NovelRule): String? {
        if (rule.name.isBlank()) return "书源缺少 name"
        if (rule.baseUrls.isEmpty()) return "书源缺少 baseUrls"
        if (rules.any { it.name == rule.name }) return "已存在同名书源：${rule.name}"
        rules = rules + rule
        persistRules()
        return null
    }

    /** 从本地存储恢复书源/进度/书签/排版配置。 */
    fun loadFrom(store: LibraryStore) {
        storeRef = store
        rules = runCatching {
            store.getState(KEY_RULES)?.let { raw -> NovelRuleJson.decodeFromString<List<NovelRule>>(raw) }
        }.getOrNull().orEmpty()
        activeRuleIndex = runCatching { store.getState(KEY_SOURCE)?.toIntOrNull() }.getOrNull()
            ?.coerceIn(0, (rules.size - 1).coerceAtLeast(0)) ?: 0
        progressMap = runCatching {
            store.getState(KEY_PROGRESS)?.let { raw ->
                NovelRuleJson.decodeFromString<Map<String, NovelProgress>>(raw)
            }
        }.getOrNull().orEmpty()
        cacheConcurrency = runCatching { store.getState(KEY_CACHE_CONCURRENCY)?.toIntOrNull() }
            .getOrNull()?.coerceIn(1, 8) ?: 2
        cacheAutoResume = runCatching { store.getState(KEY_CACHE_AUTO_RESUME) }.getOrNull() != "0"
        bookmarks = runCatching {
            store.getState(KEY_BOOKMARKS)?.let { raw -> NovelRuleJson.decodeFromString<List<Bookmark>>(raw) }
        }.getOrNull().orEmpty()
        fontSize = runCatching { store.getState(KEY_FONT)?.toIntOrNull() }.getOrNull()?.coerceIn(12, 32) ?: 18
        lineHeight = runCatching { store.getState(KEY_LINE_HEIGHT)?.toFloatOrNull() }.getOrNull()
            ?.coerceIn(1.2f, 2.6f) ?: 1.8f
        margin = runCatching { store.getState(KEY_MARGIN)?.toIntOrNull() }.getOrNull()?.coerceIn(8, 80) ?: 48
        theme = when (runCatching { store.getState(KEY_THEME) }.getOrNull()) {
            "sepia" -> NovelTheme.SEPIA
            "dark" -> NovelTheme.DARK
            else -> NovelTheme.PAPER
        }
        serif = (runCatching { store.getState(KEY_SERIF) }.getOrNull() ?: "1") == "1"
    }

    /** 书源列表或选中下标变化后写入存储。 */
    fun persistRules() {
        runCatching {
            store.putState(KEY_RULES, NovelRuleJson.encodeToString(rules))
            store.putState(KEY_SOURCE, activeRuleIndex.toString())
        }
    }

    fun persistProgress() {
        runCatching { store.putState(KEY_PROGRESS, NovelRuleJson.encodeToString(progressMap)) }
    }

    fun persistBookmarks() {
        runCatching { store.putState(KEY_BOOKMARKS, NovelRuleJson.encodeToString(bookmarks)) }
    }

    /** 排版设置与缓存并发/续传开关的落盘（字段少，统一写一遍即可）。 */
    fun persistSettings() {
        runCatching {
            store.putState(KEY_FONT, fontSize.toString())
            store.putState(KEY_LINE_HEIGHT, lineHeight.toString())
            store.putState(KEY_MARGIN, margin.toString())
            store.putState(KEY_THEME, theme.name.lowercase())
            store.putState(KEY_SERIF, if (serif) "1" else "0")
            store.putState(KEY_CACHE_CONCURRENCY, cacheConcurrency.toString())
            store.putState(KEY_CACHE_AUTO_RESUME, if (cacheAutoResume) "1" else "0")
        }
    }

    /** 测一下书源是否可用：搜索固定关键词。 */
    suspend fun testNovelSource() {
        testResult = "测试中…"
        testResult = runCatching {
            val hits = source.search("斗破苍穹")
            if (hits.isEmpty()) "连接正常，但没搜到结果（可能被反爬）" else "连接正常：搜到 ${hits.size} 条"
        }.getOrElse { "连接失败：${it.message ?: it::class.simpleName}" }
    }

    /** 按书的 URL 选源：本地 TXT 走文件解析，其余走当前在线书源（外挂离线缓存）。 */
    fun sourceForUrl(url: String): com.zycomic.app.novel.NovelSource =
        if (com.zycomic.app.novel.TxtNovelSource.isTxtUrl(url)) {
            com.zycomic.app.novel.TxtNovelSource(com.zycomic.app.novel.TxtNovelSource.pathOf(url))
        } else if (com.zycomic.app.novel.EpubNovelSource.isEpubUrl(url)) {
            com.zycomic.app.novel.EpubNovelSource(com.zycomic.app.novel.EpubNovelSource.pathOf(url))
        } else {
            com.zycomic.app.novel.CachedNovelSource(source, url.substringBefore('#'))
        }

    fun selectNovelRule(index: Int) {
        if (index !in rules.indices) return
        val changed = index != activeRuleIndex
        activeRuleIndex = index
        runCatching { store.putState(KEY_SOURCE, index.toString()) }
        if (changed) {
            // 切源后旧列表/结果都是上一个源的，必须清掉重拉，否则会看到空白或混源
            browseItems = emptyList()
            results = emptyList()
            browseHint = ""
            browseTitle = "推荐"
            backgroundScope.launch { loadNovelBrowse() }
        }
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
        importing = true
        importResult = "下载中…"
        try {
            val json = runCatching { com.zycomic.app.novel.NovelSourceFetcher.fetch(url) }
                .getOrElse {
                    importResult = "下载失败：${it.message ?: it::class.simpleName}"
                    return importResult
                }
            importResult = "已下载 ${json.length / 1024} KB，解析中…"
            val before = rules.size
            val error = addNovelRule(json)
            val added = rules.size - before
            importResult = if (error != null) {
                error
            } else {
                "导入完成：新增 $added 个书源（共 ${rules.size} 个）"
            }
            return error
        } finally {
            importing = false
        }
    }

    fun removeNovelRule(index: Int) {
        val rule = rules.getOrNull(index) ?: return
        if (rule.builtin) return
        rules = rules.filterIndexed { i, _ -> i != index }
        activeRuleIndex = activeRuleIndex.coerceIn(0, (rules.size - 1).coerceAtLeast(0))
        persistRules()
    }

    fun saveNovelProgress(index: Int, percent: Int) {
        val info = info ?: return
        val chapter = chapters.getOrNull(index) ?: return
        progressMap = progressMap + (
            info.url to NovelProgress(
                chapterIndex = index,
                chapterUrl = chapter.url,
                chapterName = chapter.title,
                percent = percent.coerceIn(0, 100),
                updatedAt = System.currentTimeMillis(),
            )
            )
        persistProgress()
    }

    /** 书签/详情页用：返回 (章节下标, 章节内百分比)。 */
    fun novelSavedProgress(bookUrl: String): Pair<Int, Int>? {
        progressMap[bookUrl]?.let { return it.chapterIndex to it.percent }
        // 兼容旧数据：历史表里 chapterId 能对上就用它
        val saved = runCatching { store.get(bookUrl) }.getOrNull() ?: return null
        if (!saved.source.equals("novel", ignoreCase = true)) return null
        val index = chapters.indexOfFirst { it.url == saved.lastChapterId }
        if (index < 0) return null
        val percent = saved.lastPage.coerceIn(0, 100)
        // 自愈：把历史表里的进度迁到独立进度表，下次不依赖章节列表反查
        runCatching {
            progressMap = progressMap + (
                bookUrl to NovelProgress(
                    chapterIndex = index,
                    chapterUrl = saved.lastChapterId,
                    chapterName = saved.lastChapterName,
                    percent = percent,
                    updatedAt = System.currentTimeMillis(),
                )
                )
            persistProgress()
        }
        return index to percent
    }

    fun novelBookmarkFor(bookUrl: String, chapterUrl: String): Bookmark? =
        bookmarks.firstOrNull { it.mangaId == bookUrl && it.chapterId == chapterUrl }

    fun toggleNovelBookmark(reader: Screen.NovelReader): Boolean {
        val chapter = reader.chapters.getOrNull(reader.index) ?: return false
        val existing = novelBookmarkFor(reader.info.url, chapter.url)
        if (existing != null) {
            bookmarks = bookmarks.filterNot { it.id == existing.id }
            persistBookmarks()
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
        bookmarks = listOf(bookmark) + bookmarks
        persistBookmarks()
        showNotice("已加小说书签：${chapter.title}")
        return true
    }

    fun updateNovelBookmarkNote(id: String, note: String) {
        bookmarks = bookmarks.map { if (it.id == id) it.copy(note = note) else it }
        persistBookmarks()
    }

    fun removeNovelBookmark(id: String) {
        bookmarks = bookmarks.filterNot { it.id == id }
        persistBookmarks()
    }

    /** 从小说书签跳到对应章节。 */
    suspend fun openNovelBookmark(bookmark: Bookmark) {
        val source = sourceForUrl(bookmark.mangaId)
        val info = com.zycomic.app.novel.NovelInfo(
            url = bookmark.mangaId,
            title = bookmark.mangaTitle,
            cover = bookmark.coverUrl,
        )
        this.info = info
        val chapters = runCatching { source.chapters(bookmark.mangaId) }.getOrElse { chapters }
        this.chapters = chapters
        val index = chapters.indexOfFirst { it.url == bookmark.chapterId }.takeIf { it >= 0 }
            ?: bookmark.page.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        if (chapters.isEmpty()) {
            showNotice("目录加载失败，无法跳转")
            return
        }
        openNovelChapter(index)
    }

    fun switchNovelCacheAutoResume(enabled: Boolean) {
        cacheAutoResume = enabled
        runCatching { store.putState(KEY_CACHE_AUTO_RESUME, if (enabled) "1" else "0") }
    }

    fun refreshNovelCachedIndexes() {
        val info = info ?: return
        cachedIndexes = runCatching {
            com.zycomic.app.novel.NovelCache.cachedIndexes(info.url.substringBefore('#'))
        }.getOrDefault(emptySet())
        cacheVersion++
    }

    fun switchNovelCacheConcurrency(value: Int) {
        cacheConcurrency = value.coerceIn(1, 8)
        runCatching { store.putState(KEY_CACHE_CONCURRENCY, cacheConcurrency.toString()) }
        showNotice("缓存并发：$cacheConcurrency 章")
    }

    /** 当前这本书已缓存多少章。 */
    fun novelCachedCount(bookUrl: String): Int =
        com.zycomic.app.novel.NovelCache.cachedCount(bookUrl)

    /** 缓存整本（逐章抓取正文写盘），已缓存的章会跳过。 */
    suspend fun cacheWholeNovel() {
        val info = info ?: return
        if (cacheRunning) return
        if (com.zycomic.app.novel.TxtNovelSource.isTxtUrl(info.url)) {
            showNotice("本地 TXT 本来就在磁盘上，不需要缓存")
            return
        }
        if (chapters.isEmpty()) {
            showNotice("目录还没加载好")
            return
        }
        cacheRunning = true
        cacheCanceled = false
        val bookUrl = info.url.substringBefore('#')
        val chapters = chapters.toList()
        val total = chapters.size
        val completed = java.util.concurrent.atomic.AtomicInteger(0)
        val failed = java.util.concurrent.atomic.AtomicInteger(0)
        val source = source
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
            cacheDone = 0
            cacheFailed = 0
            cacheTotal = total

            // 多章并发；空白正文视为被限流，退避重试两次
            val parallel = cacheConcurrency
            val gate = kotlinx.coroutines.sync.Semaphore(parallel)
            val failedIndexes = java.util.concurrent.CopyOnWriteArrayList<Int>()
            // 连续失败太多说明被站点限流了：立刻停，别把整本都白跑一遍
            val failureStreak = java.util.concurrent.atomic.AtomicInteger(0)
            val rateLimited = java.util.concurrent.atomic.AtomicBoolean(false)
            kotlinx.coroutines.coroutineScope {
                chapters.forEachIndexed { index, chapter ->
                    launch(kotlinx.coroutines.Dispatchers.IO) {
                        gate.withPermit {
                            if (cacheCanceled || rateLimited.get()) return@withPermit
                            if (com.zycomic.app.novel.NovelCache.readChapter(bookUrl, index) != null) {
                                val doneNow = completed.incrementAndGet()
                                cacheDone = doneNow
                                return@withPermit
                            }
                            cacheProgress = "缓存 ${index + 1}/$total：${chapter.title}"
                            var text = ""
                            var attempt = 0
                            while (attempt < 3 && text.isBlank() && !cacheCanceled) {
                                if (attempt > 0) kotlinx.coroutines.delay(400L * attempt)
                                text = runCatching { source.content(chapter.url) }.getOrDefault("")
                                attempt++
                            }
                            if (text.isBlank() && !cacheCanceled) {
                                // 本源拿不到：试试其他书源的同名章节
                                val fallback = runCatching { chapterFromOtherSources(index, chapter.title) }.getOrNull()
                                if (fallback != null) text = fallback.second
                            }
                            val written = text.isNotBlank() &&
                                com.zycomic.app.novel.NovelCache.writeChapter(bookUrl, index, text)
                            if (written) {
                                failureStreak.set(0)
                                val doneNow = completed.incrementAndGet()
                                cacheDone = doneNow
                            } else {
                                failedIndexes += index
                                val badNow = failed.incrementAndGet()
                                cacheFailed = badNow
                                if (failureStreak.incrementAndGet() >= 12) {
                                    rateLimited.set(true)
                                    cacheRateLimited = true
                                    cacheProgress = if (cacheAutoResume) {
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
            if (failedIndexes.isNotEmpty() && !cacheCanceled && !rateLimited.get()) {
                val retry = failedIndexes.toList()
                retry.forEachIndexed { order, index ->
                    if (cacheCanceled || rateLimited.get()) return@forEachIndexed
                    val chapter = chapters.getOrNull(index) ?: return@forEachIndexed
                    cacheProgress = "补抓 ${order + 1}/${retry.size}：${chapter.title}"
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
                        cacheDone = doneNow
                        failed.decrementAndGet()
                        cacheFailed = failed.get()
                    }
                }
            }

            val done = completed.get()
            val bad = failed.get()
            cacheProgress = when {
                cacheCanceled -> "已取消（完成 $done/$total）"
                rateLimited.get() -> "站点限流，已暂停：完成 $done/$total。稍后点「继续缓存」接着下"
                bad > 0 -> "已完成 $done 章，失败 $bad 章（再点一次可补抓）"
                else -> "已完成 $done 章"
            }
            val finished = !cacheCanceled && !rateLimited.get() && bad == 0
            if (finished) {
                showNotice("《${info.title}》缓存完成：$done 章")
            }
        } finally {
            cacheRunning = false
            refreshNovelCachedIndexes()
        }
    }

    /** 取消整本缓存（已在跑的章节会自然结束）。 */
    fun cancelNovelCache() {
        cacheCanceled = true
        cacheProgress = "正在停止…"
    }

    /** 从小说缓存页打开一本已缓存的书。 */
    fun openCachedNovel(meta: com.zycomic.app.novel.NovelCacheMeta) {
        val info = com.zycomic.app.novel.NovelInfo(
            url = meta.bookUrl,
            title = meta.title,
            author = meta.author,
            cover = meta.cover,
        )
        this.info = info
        chapters = meta.chapters.map { com.zycomic.app.novel.NovelChapter(it.title, it.url) }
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
        exportNovelTxt(info = info ?: return)
    }

    /** 把已缓存的小说章节合并导出为 UTF-8 的 txt 文件。 */
    fun exportNovelTxt(info: com.zycomic.app.novel.NovelInfo) {
        val indexes = com.zycomic.app.novel.NovelCache.cachedIndexes(info.url)
        if (indexes.isEmpty()) {
            showNotice("这本书还没有缓存章节，先在详情页点「缓存全本」")
            return
        }
        val chapters = chapters.ifEmpty {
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
        val info = info ?: return
        com.zycomic.app.novel.NovelCache.clearBook(info.url.substringBefore('#'))
        cacheProgress = "缓存已清除"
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
        val epubSource = com.zycomic.app.novel.EpubNovelSource(path)
        val detail = runCatching { epubSource.detail(bookUrl) }.getOrElse {
            error = "打不开这个 EPUB：${it.message ?: "文件损坏或不是标准 EPUB"}"
            return
        }
        info = detail
        chapters = runCatching { epubSource.chapters(bookUrl) }.getOrDefault(emptyList())
        if (chapters.isEmpty()) {
            error = "这个 EPUB 里没解析出章节（可能是纯图片或加密电子书）"
            return
        }
        host.setAppMode(AppMode.NOVEL)
        go(Screen.NovelDetail(detail))
        refreshNovelCachedIndexes()
        showNotice("已导入 EPUB：${detail.title}（${chapters.size} 章）")
    }

    /** 导入本地 TXT：解析章节后直接进详情页。 */
    suspend fun importTxt(path: String) {
        val bookUrl = com.zycomic.app.novel.TxtNovelSource.bookUrl(path)
        val txtSource = com.zycomic.app.novel.TxtNovelSource(path)
        val detail = runCatching { txtSource.detail(bookUrl) }.getOrElse {
            error = "打不开这个 TXT：${it.message ?: "编码或路径有问题"}"
            return
        }
        info = detail
        chapters = runCatching { txtSource.chapters(bookUrl) }.getOrDefault(emptyList())
        if (chapters.isEmpty()) {
            error = "这个 TXT 里没解析出任何章节"
            return
        }
        host.setAppMode(AppMode.NOVEL)
        go(Screen.NovelDetail(detail))
        showNotice("已导入：${detail.title}（${chapters.size} 章）")
    }

    /** 加载推荐 / 分类列表。 */
    suspend fun loadNovelBrowse(url: String = "", title: String = "推荐") {
        browseLoading = true
        error = null
        browseUrl = url
        browseTitle = title
        results = emptyList()
        try {
            val source = source as? com.zycomic.app.novel.BrowsableNovelSource
            if (source == null) {
                browseHint = "当前书源没有配置浏览页，用顶部搜索框搜书名"
            } else {
                browseHint = ""
            }
            browseItems = if (source == null) {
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
            browseLoading = false
        }
    }

    fun switchNovelLineHeight(value: Float) {
        lineHeight = value.coerceIn(1.2f, 2.6f)
        runCatching { store.putState(KEY_LINE_HEIGHT, lineHeight.toString()) }
    }

    fun switchNovelMargin(value: Int) {
        margin = value.coerceIn(8, 80)
        runCatching { store.putState(KEY_MARGIN, margin.toString()) }
    }

    fun switchNovelTheme(theme: NovelTheme) {
        this.theme = theme
        runCatching { store.putState(KEY_THEME, theme.name.lowercase()) }
    }

    fun switchNovelSerif(serif: Boolean) {
        this.serif = serif
        runCatching { store.putState(KEY_SERIF, if (serif) "1" else "0") }
    }

    /** 保存当前章节内的阅读比例（0f..1f）。 */
    fun saveNovelFraction(fraction: Float) {
        val info = info ?: return
        val chapter = chapters.getOrNull(chapterIndex) ?: return
        val percent = (fraction.coerceIn(0f, 1f) * 100).toInt()
        runCatching { saveNovelProgress(chapterIndex, percent) }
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
        fontSize = (fontSize + delta).coerceIn(12, 32)
        runCatching { store.putState(KEY_FONT, fontSize.toString()) }
    }

    /** 小说加入/移出书架（复用同一张表，source = novel）。 */
    fun toggleShelfNovel(info: com.zycomic.app.novel.NovelInfo) {
        if (isOnShelf(info.url)) {
            removeFromShelf(info.url)
            return
        }
        val ruleName = rules.getOrNull(activeRuleIndex)?.name.orEmpty()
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
        loading = true
        error = null
        results = emptyList()
        try {
            var hits = runCatching { source.search(query) }.getOrDefault(emptyList())
            var usedRule = rules.getOrNull(activeRuleIndex)?.name.orEmpty()
            if (hits.isEmpty()) {
                // 当前源搜不到就自动换其他源再试（很多源会限流或改版）
                for (index in rules.indices) {
                    if (index == activeRuleIndex) continue
                    val candidate = runCatching {
                        com.zycomic.app.novel.RuleNovelSource(rules[index]).search(query)
                    }.getOrDefault(emptyList())
                    if (candidate.isNotEmpty()) {
                        hits = candidate
                        usedRule = rules[index].name
                        activeRuleIndex = index
                        runCatching { store.putState(KEY_SOURCE, index.toString()) }
                        showNotice("当前书源没结果，已自动切到「$usedRule」")
                        break
                    }
                }
            }
            results = hits
            if (results.isEmpty()) error = "所有书源都没搜到「$query」，可以到设置里导入更多书源"
            if (screen !is Screen.NovelBrowse) go(Screen.NovelBrowse)
        } finally {
            loading = false
        }
    }

    /** 打开小说详情（拉简介 + 目录）。 */
    suspend fun openNovel(hit: com.zycomic.app.novel.NovelHit) {
        loading = true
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
            this.info = merged
            chapters = runCatching { source.chapters(hit.url) }.getOrDefault(emptyList())
            if (chapters.isEmpty()) error = "没有解析到目录：页面结构可能变了"
            go(Screen.NovelDetail(merged))
        } finally {
            loading = false
        }
    }

    /**
     * 跨源兜底：当前书源这一章正文空白（常见于限流）时，
     * 去其他在线书源搜同名书，找同名章节拿正文。
     */
    suspend fun chapterFromOtherSources(index: Int, chapterTitle: String): Pair<String, String>? {
        val title = info?.title?.trim().orEmpty()
        if (title.isBlank()) return null
        val normalizedTarget = normalizeChapterTitle(chapterTitle)
        rules.forEachIndexed { ruleIndex, rule ->
            if (ruleIndex == activeRuleIndex) return@forEachIndexed
            if (rule.baseUrls.isEmpty()) return@forEachIndexed
            if (rule.name == source.name) return@forEachIndexed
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

    /** 打开某一章（拉正文并进入阅读器）。 */
    suspend fun openNovelChapter(index: Int) {
        val info = info ?: return
        val chapter = chapters.getOrNull(index) ?: return
        contentLoading = true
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
            chapterIndex = index
            content = text
            // 同一章再次打开时，恢复上次的滚动比例（page 存的是章节内百分比）
            val saved = runCatching { store.get(info.url) }.getOrNull()
            resumeFraction = if (saved != null && saved.lastChapterId == chapter.url) {
                (saved.lastPage / 100f).coerceIn(0f, 1f)
            } else {
                0f
            }
            saveNovelProgress(index, (resumeFraction * 100f).toInt())
            // 阅读器内换章不入返回栈：否则返回键会一章节一章节往回退
            if (screen is Screen.NovelReader) {
                this.screen = Screen.NovelReader(info, chapters, index)
            } else {
                go(Screen.NovelReader(info, chapters, index))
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
                    page = (resumeFraction * 100f).toInt().coerceIn(0, 100),
                    total = 100,
                    source = "novel|${source.name}".takeIf { source.name.isNotBlank() } ?: "novel",
                )
            }
            refreshLibrary()
        } finally {
            contentLoading = false
        }
    }

    /** 目录显示顺序（按章节号升序，含中文数字）；元素保留原始下标，缓存/进度仍按原下标。 */
    fun novelOrderedIndexes(): List<Int> =
        chapters.indices.sortedWith(
            compareBy({ ChapterNumber.sortKey(chapters[it].title) }, { chapters[it].title }),
        )

    /** 按目录顺序切上一章/下一章（有些书源的原始顺序是乱的）。 */
    suspend fun novelStep(delta: Int) {
        val order = novelOrderedIndexes()
        val currentUrl = chapters.getOrNull(chapterIndex)?.url.orEmpty()
        val pos = order.indexOfFirst { chapters[it].url == currentUrl }
        val nextPos = if (pos >= 0) pos + delta else delta
        val target = order.getOrNull(nextPos)
        if (target == null) {
            showNotice(if (delta > 0) "已经是最后一章" else "已经是第一章")
            return
        }
        openNovelChapter(target)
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
        val doomed = recentItems
        doomed.forEach { runCatching { store.forget(it.mangaId) } }
        refreshLibrary()
        showNotice("已清空小说历史：${doomed.size} 条")
        return doomed.size
    }


    private companion object {
        const val KEY_RULES = "novel_rules"
        const val KEY_SOURCE = "novel_source_index"
        const val KEY_PROGRESS = "novel_progress"
        const val KEY_BOOKMARKS = "novel_bookmarks"
        const val KEY_FONT = "novel_font_size"
        const val KEY_LINE_HEIGHT = "novel_line_height"
        const val KEY_MARGIN = "novel_margin"
        const val KEY_THEME = "novel_theme"
        const val KEY_SERIF = "novel_serif"
        const val KEY_CACHE_CONCURRENCY = "novel_cache_concurrency"
        const val KEY_CACHE_AUTO_RESUME = "novel_cache_auto_resume"
    }
}
