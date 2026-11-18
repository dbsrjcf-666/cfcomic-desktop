package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.blur
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.JmBrowseMode
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.desktop.tag
import com.zycomic.app.desktop.ManwaMode
import com.zycomic.app.desktop.ThemeMode
import com.zycomic.app.net.ManwaFilters
import com.zycomic.app.net.ManwaTags
import com.zycomic.app.net.JmCategories
import com.zycomic.app.desktop.Screen
import kotlinx.coroutines.launch

/** 应用根：负责导航分发、顶栏、全局 loading / 错误提示。 */
@OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)
@Composable
fun AppRoot(
    state: AppState,
    /** 磨砂背景快照（窗口背后的屏幕，Main 里截取后模糊）。 */
    frostedBackdrop: androidx.compose.ui.graphics.ImageBitmap? = null,
) {
    LaunchedEffect(Unit) { state.bootstrap() }

    val scope = rememberCoroutineScope()
    val screen = state.screen
    var showTagDialog by remember { mutableStateOf(false) }

    // 阅读器全屏，不带顶栏
    if (screen is Screen.Reader) {
        ReaderScreen(state, screen)
        return
    }

    // 拖放导入：TXT/EPUB → 小说书架；CBZ/ZIP/图片目录 → 本地漫画
    val dropTarget = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = runCatching {
                    @Suppress("DEPRECATION")
                    val transferable = event.awtTransferable
                    val data = transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
                    @Suppress("UNCHECKED_CAST")
                    (data as? List<java.io.File>).orEmpty().map { it.absolutePath }
                }.getOrDefault(emptyList())
                if (files.isEmpty()) return false
                scope.launch { state.importDroppedPaths(files) }
                return true
            }
        }
    }

    // 背景由 Main 统一绘制（AppBackdrop），这里只负责内容
    Box(
        Modifier
            .fillMaxSize()
            .dragAndDropTarget(
                shouldStartDragAndDrop = { true },
                target = dropTarget,
            ),
    ) {
        Scaffold(
        // 磨砂时主题里的 background 本身已是半透明色，不再额外压暗
        containerColor = MaterialTheme.colorScheme.background,
        // 磨砂模式下背景半透明，才能透出窗口后面的模糊
        topBar = {
            AppTopBar(
                state = state,
                onSearch = { keyword ->
                    scope.launch {
                        if (state.appMode == com.zycomic.app.desktop.AppMode.NOVEL) {
                            state.searchNovels(keyword)
                        } else {
                            state.search(keyword)
                        }
                    }
                },
                onGlobalSearch = { keyword -> scope.launch { state.globalSearch(keyword) } },
                onBrowse = {
                    if (state.appMode == com.zycomic.app.desktop.AppMode.NOVEL) {
                        state.root(Screen.NovelBrowse)
                    } else {
                        state.root(Screen.Browse)
                        if (state.rank.isEmpty()) scope.launch { state.loadRank() }
                    }
                },
                onShelf = {
                    state.refreshLibrary()
                    state.root(
                        if (state.appMode == com.zycomic.app.desktop.AppMode.NOVEL) Screen.NovelShelf
                        else Screen.Shelf,
                    )
                },
                onHistory = {
                    state.refreshHistory()
                    state.root(
                        if (state.appMode == com.zycomic.app.desktop.AppMode.NOVEL) Screen.NovelHistory
                        else Screen.History,
                    )
                },
                onDownloads = {
                    state.root(
                        if (state.appMode == com.zycomic.app.desktop.AppMode.NOVEL) Screen.NovelCache
                        else Screen.Downloads,
                    )
                },
                onSettings = {
                    state.refreshStats()
                    state.root(Screen.Settings)
                },
                onSource = { target -> scope.launch { state.switchSource(target) } },
                mode = state.appMode,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                Screen.Browse -> BrowseScreen(
                    mangas = state.rank,
                    sourceOptions = buildList {
                        add("manwa" to "漫蛙")
                        add("jm" to "JM")
                        add("picacg" to "哔咔")
                        add("local" to "本地")
                        if (state.plugins.isNotEmpty()) add("plugin" to "插件")
                    },
                    selectedSource = state.source.tag(),
                    onSelectSource = { tag ->
                        scope.launch {
                            state.switchSource(
                                when (tag) {
                                    "jm" -> ContentSource.JM
                                    "picacg" -> ContentSource.PICACG
                                    "local" -> ContentSource.LOCAL
                                    "plugin" -> ContentSource.PLUGIN
                                    else -> ContentSource.MANWA
                                },
                            )
                        }
                    },
                    onOpen = { state.go(Screen.Detail(it)) },
                    loadingMore = state.loadingMore,
                    hasMore = state.rankHasMore,
                    onLoadMore = { scope.launch { state.loadRank(loadMore = true) } },
                    columns = state.gridColumns,
                    viewMode = state.viewMode,
                    onViewModeChange = { state.switchViewMode(it) },
                    onColumnsChange = { state.switchGridColumns(it) },
                    titlePlace = state.titlePlace,
                    titleFull = state.titleFull,
                    emptyHint = if (state.source == ContentSource.JM) {
                        "该分类暂无内容，可以换一个分类或改用搜索"
                    } else {
                        "没有内容"
                    },
                    headerText = if (state.source == ContentSource.MANWA && state.manwaMode == ManwaMode.CLASSES) {
                        val gender = ManwaFilters.GENDERS.firstOrNull { it.first == state.manwaGender }?.second ?: ""
                        val area = ManwaFilters.AREAS.firstOrNull { it.first == state.manwaArea }?.second ?: ""
                        val end = ManwaFilters.ENDS.firstOrNull { it.first == state.manwaEnd }?.second ?: ""
                        val order = ManwaFilters.ORDERS.firstOrNull { it.first == state.manwaOrder }?.second ?: ""
                        val tags = if (state.manwaTags.isEmpty()) {
                            "不限标签"
                        } else {
                            "标签 ${state.manwaTags.size} 个：" + state.manwaTags.joinToString("、")
                        }
                        "$gender · $area · $end · $order · $tags · 已加载 ${state.rank.size} 条"
                    } else if (state.source == ContentSource.JM && state.jmMode == JmBrowseMode.CATEGORY) {
                        val name = JmCategories.ALL.firstOrNull { it.first == state.jmCategory }?.second ?: "分类"
                        val sort = JmCategories.ORDERS.firstOrNull { it.first == state.jmOrder }?.second ?: ""
                        "$name · $sort · 已加载 ${state.rank.size} 条"
                    } else {
                        null
                    },
                    chipRows = if (state.source == ContentSource.MANWA) {
                        buildList {
                            add(
                                ChipRow(
                                    options = listOf("rank" to "排行榜", "classes" to "分类"),
                                    selected = if (state.manwaMode == ManwaMode.CLASSES) "classes" else "rank",
                                    onSelect = { key ->
                                        scope.launch {
                                            state.selectManwaMode(
                                                if (key == "classes") ManwaMode.CLASSES else ManwaMode.RANK,
                                            )
                                        }
                                    },
                                ),
                            )
                            if (state.manwaMode == ManwaMode.CLASSES) {
                                add(
                                    ChipRow(
                                        options = ManwaFilters.GENDERS.map { it.first.toString() to it.second },
                                        selected = state.manwaGender.toString(),
                                        onSelect = { value -> scope.launch { state.updateManwaFilter(gender = value.toInt()) } },
                                    ),
                                )
                                add(
                                    ChipRow(
                                        options = ManwaFilters.AREAS.map { it.first.toString() to it.second },
                                        selected = state.manwaArea.toString(),
                                        onSelect = { value -> scope.launch { state.updateManwaFilter(area = value.toInt()) } },
                                    ),
                                )
                                add(
                                    ChipRow(
                                        options = ManwaFilters.ENDS.map { it.first.toString() to it.second },
                                        selected = state.manwaEnd.toString(),
                                        onSelect = { value -> scope.launch { state.updateManwaFilter(end = value.toInt()) } },
                                    ),
                                )
                                add(
                                    ChipRow(
                                        options = ManwaFilters.ORDERS.map { it.first.toString() to it.second },
                                        selected = state.manwaOrder.toString(),
                                        onSelect = { value -> scope.launch { state.updateManwaFilter(order = value.toInt()) } },
                                    ),
                                )
                                add(
                                    // 快捷标签多选；最后一项打开全量面板
                                    ChipRow(
                                        options = buildList {
                                            addAll(ManwaTags.QUICK.map { it to it })
                                            if (state.manwaTags.any { it !in ManwaTags.QUICK }) {
                                                state.manwaTags.filter { it !in ManwaTags.QUICK }
                                                    .forEach { add(it to it) }
                                            }
                                            add(MORE_TAGS_KEY to "更多标签…（${ManwaTags.ALL.size}）")
                                        },
                                        multi = state.manwaTags.toSet(),
                                        onToggle = { tag ->
                                            if (tag == MORE_TAGS_KEY) {
                                                showTagDialog = true
                                            } else {
                                                scope.launch { state.toggleManwaTag(tag) }
                                            }
                                        },
                                    ),
                                )
                            }
                        }
                    } else if (state.source == ContentSource.JM) {
                        buildList {
                            add(
                                ChipRow(
                                    options = listOf(
                                        "promote" to "推荐",
                                        "category" to "分类",
                                        "serialization" to "连载",
                                        "week" to "周更",
                                    ),
                                    selected = when (state.jmMode) {
                                        JmBrowseMode.PROMOTE -> "promote"
                                        JmBrowseMode.CATEGORY -> "category"
                                        JmBrowseMode.SERIALIZATION -> "serialization"
                                        JmBrowseMode.WEEK -> "week"
                                    },
                                    onSelect = { key ->
                                        scope.launch {
                                            state.selectJmMode(
                                                when (key) {
                                                    "category" -> JmBrowseMode.CATEGORY
                                                    "serialization" -> JmBrowseMode.SERIALIZATION
                                                    "week" -> JmBrowseMode.WEEK
                                                    else -> JmBrowseMode.PROMOTE
                                                },
                                            )
                                        }
                                    },
                                ),
                            )
                            when (state.jmMode) {
                                JmBrowseMode.CATEGORY -> {
                                    // 10 个分类拆成两行，避免一行横向滚动找半天
                                    JmCategories.ALL.chunked(5).forEach { row ->
                                        add(
                                            ChipRow(
                                                options = row,
                                                selected = state.jmCategory,
                                                onSelect = { slug -> scope.launch { state.selectJmCategory(slug) } },
                                            ),
                                        )
                                    }
                                    add(
                                        ChipRow(
                                            options = JmCategories.ORDERS,
                                            selected = state.jmOrder,
                                            onSelect = { order -> scope.launch { state.selectJmOrder(order) } },
                                        ),
                                    )
                                }
                                JmBrowseMode.SERIALIZATION -> add(
                                    ChipRow(
                                        options = WEEKDAYS,
                                        selected = state.jmDay.toString(),
                                        onSelect = { day -> scope.launch { state.selectJmDay(day.toInt()) } },
                                    ),
                                )
                                JmBrowseMode.WEEK -> add(
                                    ChipRow(
                                        options = state.jmWeeks.map { it.id to it.title },
                                        selected = state.jmWeekId,
                                        onSelect = { id -> scope.launch { state.selectJmWeek(id) } },
                                    ),
                                )
                                JmBrowseMode.PROMOTE -> Unit
                            }
                        }
                    } else if (state.source == ContentSource.PICACG) {
                        buildList {
                            if (state.picacgCategories.isEmpty()) {
                                // 分类还没加载出来时占位，切换源后会自动拉取
                                add(ChipRow(options = listOf("" to "全部"), selected = "", onSelect = {}))
                            } else {
                                // 分类可能有十几二十个：每行 5 个，避免一行太长
                                val options = listOf("" to "全部") +
                                    state.picacgCategories.map { it.id to it.title }
                                options.chunked(5).forEach { row ->
                                    add(
                                        ChipRow(
                                            options = row,
                                            selected = state.picacgCategory,
                                            onSelect = { id -> scope.launch { state.selectPicacgCategory(id) } },
                                        ),
                                    )
                                }
                            }
                        }
                    } else {
                        emptyList()
                    },
                )
                Screen.Shelf -> ShelfScreen(
                    state = state,
                    onResume = { item -> scope.launch { state.openShelfItem(item) } },
                    onCreateCategory = { name -> state.createCategory(name) },
                    onSelectCategory = { id -> state.selectCategory(id) },
                    onAssignCategory = { mangaId, id -> state.assignCategory(mangaId, id) },
                    onDeleteCategory = { id -> state.deleteCategory(id) },
                    onCheckUpdates = { scope.launch { state.checkUpdates() } },
                    onAssignCategoryMany = { ids, categoryId -> state.assignCategoryMany(ids, categoryId) },
                    onMarkReadMany = { ids -> state.markReadMany(ids) },
                    onRemoveMany = { ids -> state.removeFromShelfMany(ids) },
                )
                Screen.GlobalResults -> GlobalResultsScreen(
                    hits = state.globalResults,
                    keyword = state.globalKeyword,
                    loading = state.globalLoading,
                    notes = state.globalNotes,
                    authorTarget = state.authorSearchTarget,
                    onOpenSource = { src -> scope.launch { state.openSourceSearch(src, state.globalKeyword) } },
                    viewMode = state.viewMode,
                    onViewModeChange = { state.switchViewMode(it) },
                    columns = state.gridColumns,
                    onColumnsChange = { state.switchGridColumns(it) },
                    onOpen = { hit -> state.openGlobalHit(hit) },
                )

                Screen.Search -> BrowseScreen(
                    searchHistory = state.searchHistory,
                    onPickSearchHistory = { keyword -> scope.launch { state.search(keyword) } },
                    onRemoveSearchHistory = { keyword -> state.removeSearchHistory(keyword) },
                    onClearSearchHistory = { state.clearSearchHistory() },
                    mangas = state.results,
                    onOpen = { state.go(Screen.Detail(it)) },
                    loadingMore = state.loadingMore,
                    hasMore = state.searchHasMore,
                    onLoadMore = {
                        scope.launch { state.search(state.lastKeyword, loadMore = true) }
                    },
                    columns = state.gridColumns,
                    viewMode = state.viewMode,
                    onViewModeChange = { state.switchViewMode(it) },
                    onColumnsChange = { state.switchGridColumns(it) },
                )
                is Screen.Detail -> DetailScreen(
                    state = state,
                    manga = screen.manga,
                    onRead = { chapter -> scope.launch { state.openReader(screen.manga, chapter) } },
                    onContinue = { item -> scope.launch { state.resume(item) } },
                    onDownload = { chapter -> scope.launch { state.downloadChapter(screen.manga, chapter) } },
                    onTagClick = { tag -> scope.launch { state.openTag(tag) } },
                    onAuthorClick = { author -> scope.launch { state.searchAuthor(author) } },
                )
                Screen.Bookmarks -> BookmarksScreen(state, initialNovel = false)
                Screen.NovelBrowse -> NovelBrowseScreen(state)
                Screen.NovelBookmarks -> BookmarksScreen(state, initialNovel = true)
                is Screen.NovelDetail -> NovelDetailScreen(state, screen.info) { state.back() }
                is Screen.NovelReader -> NovelReaderScreen(state, screen)
                Screen.Extensions -> ExtensionsScreen(
                    entries = state.extensions,
                    installed = state.installedExtensionKeys,
                    loading = state.extensionsLoading,
                    error = state.extensionsError,
                    installing = state.installingExtension,
                    onRefresh = { scope.launch { state.loadExtensions(force = true) } },
                    onInstall = { entry -> scope.launch { state.installExtension(entry) } },
                    onUninstall = { entry -> state.uninstallExtension(entry) },
                    onBack = { state.back() },
                )
                Screen.NovelShelf -> NovelShelfScreen(state)
                Screen.NovelCache -> NovelCacheScreen(state)
                Screen.NovelHistory -> NovelHistoryScreen(state)
                Screen.History -> HistoryScreen(
                    viewMode = state.viewMode,
                    onViewModeChange = { state.switchViewMode(it) },
                    columns = state.gridColumns,
                    onColumnsChange = { state.switchGridColumns(it) },
                    items = state.historyItemsForMode,
                    onDelete = { item -> state.removeHistoryItem(item.mangaId) },
                    onOpen = { item -> scope.launch { state.openHistoryItem(item) } },
                    onClear = { state.clearHistory() },
                )
                Screen.Downloads -> DownloadsScreen(
                    state = state,
                    onOpen = { meta -> scope.launch { state.openDownloaded(meta) } },
                    onRetry = { task -> scope.launch { state.retryDownload(task) } },
                )
                Screen.Settings -> if (state.appMode == com.zycomic.app.desktop.AppMode.NOVEL) {
                    NovelSettingsScreen(state)
                } else SettingsScreen(
                    state = state,
                    onPinLine = { state.pinLine(it) },
                    onAutoSelect = { scope.launch { state.autoSelectLine() } },
                    onClearHistory = { state.clearHistory() },
                    onClearDownloads = { state.clearDownloads() },
                    onRefreshConfig = { scope.launch { state.refreshConfig() } },
                    onLoginPicacg = { email, password -> scope.launch { state.loginPicacg(email, password) } },
                    onOpenExtensions = {
                        scope.launch {
                            state.loadExtensions()
                            state.go(Screen.Extensions)
                        }
                    },
                    onLogoutPicacg = { state.logoutPicacg() },
                    onResetImageHost = { state.resetImageHost() },
                    onPickLocalRoot = {
                        val chooser = javax.swing.JFileChooser().apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY }
                        if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                            state.useLocalRoot(chooser.selectedFile.absolutePath)
                            state.showNotice("已扫描：${state.localItems.size} 本")
                        }
                    },
                    onRescanLocal = {
                        state.rescanLocal()
                        state.showNotice("已重新扫描：${state.localItems.size} 本")
                    },
                    onReloadPlugins = {
                        state.reloadPlugins()
                        state.showNotice("插件：已加载 ${state.plugins.size} 个，失败 ${state.pluginErrors.size} 个")
                    },
                    onUsePlugin = { id -> scope.launch { state.selectPlugin(id) } },
                    onUninstallPlugin = { fileName -> state.uninstallPluginFile(fileName) },
                    onToggleTheme = {
                        state.switchTheme(
                            if (state.themeMode == ThemeMode.LIGHT) ThemeMode.DARK else ThemeMode.LIGHT,
                        )
                    },
                    onExportBackup = {
                        val chooser = javax.swing.JFileChooser().apply {
                            selectedFile = java.io.File("zycomic-backup-${System.currentTimeMillis()}.json")
                        }
                        if (chooser.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                            runCatching { chooser.selectedFile.writeText(state.exportBackupText()) }
                                .onSuccess { state.showNotice("已导出到 ${chooser.selectedFile.path}") }
                                .onFailure { state.showNotice("导出失败：${it.message}") }
                        }
                    },
                    onImportBackup = {
                        val chooser = javax.swing.JFileChooser()
                        if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                            runCatching { state.importBackupText(chooser.selectedFile.readText()) }
                                .onSuccess { state.showNotice("已导入 $it 条") }
                                .onFailure { state.showNotice("导入失败：${it.message}") }
                        }
                    },
                )
                is Screen.Reader -> Unit
            }

            state.error?.let { message ->
                ErrorBanner(message) { state.error = null }
            }

            // 全局提示：以前只在设置页最底部显示，用户根本看不到
            val noticeText = state.notice
            if (noticeText.isNotBlank()) {
                LaunchedEffect(noticeText) {
                    kotlinx.coroutines.delay(4000)
                    state.clearNotice()
                }
                Box(
                    modifier = Modifier.fillMaxSize().padding(bottom = 32.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        tonalElevation = 8.dp,
                        shadowElevation = 8.dp,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = noticeText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.busy) {
                LoadingOverlay(state.status.ifBlank { "处理中…" })
            } else if (!state.isBooted && state.error == null && screen == Screen.Browse) {
                // 只有还没连接成功、且没有报错时才显示这层遮罩；
                // 否则源不可用时会一直卡在"正在连接线路…"，把错误提示盖住。
                LoadingOverlay(state.status.ifBlank { "正在连接线路…" })
            }

            if (showTagDialog) {
                ManwaTagDialog(
                    initial = state.manwaTags,
                    onDismiss = { showTagDialog = false },
                    onConfirm = { tags ->
                        showTagDialog = false
                        scope.launch { state.setManwaTags(tags) }
                    },
                )
            }
        }
    }
    }
}

/** 「更多标签」这一项的伪 key，不会作为真实标签提交。 */
private const val MORE_TAGS_KEY = "__more_tags__"

@Composable
private fun AppTopBar(
    state: AppState,
    onSearch: (String) -> Unit,
    onGlobalSearch: (String) -> Unit,
    onBrowse: () -> Unit,
    onShelf: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
    onSource: (ContentSource) -> Unit,
    mode: com.zycomic.app.desktop.AppMode = com.zycomic.app.desktop.AppMode.COMIC,
) {
    // 搜索框内容放在 AppState 里：作者搜索/全局搜索会同步过去，界面不会和结果脱节
    val keyword = state.searchBoxText
    val setKeyword: (String) -> Unit = { state.updateSearchBoxText(it) }
    var menuOpen by remember { mutableStateOf(false) }
    val screen = state.screen

    Surface(color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 窄窗口时把搜索框挪到第二行、隐藏线路信息，避免按钮被挤出去
            val compact = maxWidth < 960.dp
            val menuScope = androidx.compose.runtime.rememberCoroutineScope()
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.canGoBack) {
                        TextButton(onClick = { state.back() }) { Text("← 返回") }
                    }


                    if (!compact) {
                        state.line?.let { line ->
                            Text(
                                text = line.removePrefix("https://").removePrefix("http://"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (compact) {
                        // 窄窗口：导航收进汉堡菜单，顶栏只留标题 + 菜单 + 搜索
                        Box {
                            TextButton(onClick = { menuOpen = true }) { Text("☰ 菜单") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (mode == com.zycomic.app.desktop.AppMode.NOVEL) {
                                    // 小说菜单：只放小说相关入口，和漫画菜单完全分开
                                    DropdownMenuItem(text = { Text("小说浏览") }, onClick = { menuOpen = false; onBrowse() })
                                    DropdownMenuItem(text = { Text("小说书架") }, onClick = { menuOpen = false; state.root(Screen.NovelShelf) })
                                    DropdownMenuItem(text = { Text("小说历史") }, onClick = { menuOpen = false; state.root(Screen.NovelHistory) })
                                    DropdownMenuItem(text = { Text("小说缓存") }, onClick = { menuOpen = false; state.root(Screen.NovelCache) })
                                    DropdownMenuItem(text = { Text("小说书签") }, onClick = { menuOpen = false; state.root(Screen.NovelBookmarks) })
                                    DropdownMenuItem(text = { Text("书源与排版") }, onClick = { menuOpen = false; onSettings() })
                                } else {
                                    DropdownMenuItem(text = { Text("浏览") }, onClick = { menuOpen = false; onBrowse() })
                                    DropdownMenuItem(text = { Text("书架") }, onClick = { menuOpen = false; state.shelfMode = com.zycomic.app.desktop.AppMode.COMIC; onShelf() })
                                    DropdownMenuItem(text = { Text("历史") }, onClick = { menuOpen = false; onHistory() })
                                    DropdownMenuItem(text = { Text("下载") }, onClick = { menuOpen = false; onDownloads() })
                                    DropdownMenuItem(text = { Text("书签/笔记") }, onClick = { menuOpen = false; state.root(Screen.Bookmarks) })
                                    DropdownMenuItem(text = { Text("设置") }, onClick = { menuOpen = false; onSettings() })
                                }
                                DropdownMenuItem(text = { Text("重置窗口位置") }, onClick = {
                                    menuOpen = false
                                    menuScope.launch { kotlinx.coroutines.delay(250); state.requestResetWindow() }
                                })
                    DropdownMenuItem(text = { Text("手机比例窗口") }, onClick = {
                        menuOpen = false
                        menuScope.launch { kotlinx.coroutines.delay(250); state.requestPhoneWindow() }
                    })
                                DropdownMenuItem(text = { Text("退出应用") }, onClick = { menuOpen = false; state.requestExit() })
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    } else {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (mode == com.zycomic.app.desktop.AppMode.NOVEL) {
                                TabButton("小说浏览", screen == Screen.NovelBrowse || screen is Screen.NovelDetail || screen is Screen.NovelReader, onBrowse)
                                TabButton("小说书架", screen == Screen.NovelShelf) { state.root(Screen.NovelShelf) }
                                TabButton("小说历史", screen == Screen.NovelHistory) { state.root(Screen.NovelHistory) }
                                TabButton("小说缓存", screen == Screen.NovelCache) { state.root(Screen.NovelCache) }
                                TabButton("书签", screen == Screen.NovelBookmarks, { state.root(Screen.NovelBookmarks) })
                                TabButton("书源/排版", screen == Screen.Settings, onSettings)
                            } else {
                                TabButton("浏览", screen == Screen.Browse || screen is Screen.Detail || screen is Screen.Search, onBrowse)
                                TabButton("书架", screen == Screen.Shelf && state.shelfMode == com.zycomic.app.desktop.AppMode.COMIC) { state.shelfMode = com.zycomic.app.desktop.AppMode.COMIC; onShelf() }
                                TabButton("历史", screen == Screen.History, onHistory)
                                TabButton("下载", screen == Screen.Downloads, onDownloads)
                                TabButton("书签", screen == Screen.Bookmarks, { state.root(Screen.Bookmarks) })
                                TabButton("设置", screen == Screen.Settings, onSettings)
                            }
                        }
                    }

                    if (!compact) {
                        SearchBox(
                            keyword = keyword,
                            onChange = { setKeyword(it) },
                            onSearch = onSearch,
                            onGlobalSearch = onGlobalSearch,
                            showGlobal = mode == com.zycomic.app.desktop.AppMode.COMIC,
                            hint = if (mode == com.zycomic.app.desktop.AppMode.NOVEL) "搜索小说…" else "搜索漫画…",
                            history = state.searchHistory,
                            onPickHistory = { picked -> setKeyword(picked) },
                            onClearHistory = { state.clearSearchHistory() },
                            onRemoveHistory = { keyword -> state.removeSearchHistory(keyword) },
                            focusTick = state.searchFocusTick,
                        )
                    }
                }

                if (compact) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SearchBox(
                            keyword = keyword,
                            onChange = { setKeyword(it) },
                            onSearch = onSearch,
                            onGlobalSearch = onGlobalSearch,
                            showGlobal = mode == com.zycomic.app.desktop.AppMode.COMIC,
                            hint = if (mode == com.zycomic.app.desktop.AppMode.NOVEL) "搜索小说…" else "搜索漫画…",
                            history = state.searchHistory,
                            onPickHistory = { picked -> setKeyword(picked) },
                            onClearHistory = { state.clearSearchHistory() },
                            onRemoveHistory = { keyword -> state.removeSearchHistory(keyword) },
                            modifier = Modifier.weight(1f),
                            focusTick = state.searchFocusTick,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBox(
    keyword: String,
    onChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onGlobalSearch: (String) -> Unit,
    showGlobal: Boolean = true,
    hint: String = "搜索漫画…",
    history: List<String> = emptyList(),
    onPickHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onRemoveHistory: (String) -> Unit = {},
    focusTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    SearchFieldWithSuggestions(
        keyword = keyword,
        onChange = onChange,
        onSearch = onSearch,
        onGlobalSearch = onGlobalSearch,
        history = history,
        onPickHistory = onPickHistory,
        onClearHistory = onClearHistory,
        onRemoveHistory = onRemoveHistory,
        modifier = modifier,
        focusTick = focusTick,
        showGlobal = showGlobal,
        hint = hint,
    )
}
@Composable
private fun TabButton(text: String, selected: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(
            text = text,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@Composable
private fun LoadingOverlay(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(strokeWidth = 2.dp)
            Spacer(Modifier.height(14.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SourceButton(text: String, selected: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(
            text = text,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
/** 连载的星期选项（JM 用 1=周一 … 7=周日）。 */
private val WEEKDAYS = listOf(
    "1" to "周一",
    "2" to "周二",
    "3" to "周三",
    "4" to "周四",
    "5" to "周五",
    "6" to "周六",
    "7" to "周日",
)

/**
 * 磨砂背景：两团模糊的强调色光晕 + 底色。
 *
 * 不依赖 Windows 亚克力（那需要无边框窗口，装饰窗口不允许透明背景），
 * 用 Compose 的 blur 在应用内做"磨砂"观感：界面底色半透明透出这层模糊。
 */
@Composable
private fun FrostedBackdrop() {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .blur(80.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.55f), Color.Transparent),
                        center = Offset.Unspecified,
                        radius = 1200f,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .blur(120.dp)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}

/**
 * 自定义背景图：铺满窗口（裁剪）+ 暗色蒙版保证文字可读。
 *
 * 与磨砂/亚克力共存：图片在最底层，界面底色半透明透出来。
 */
@Composable
private fun BackgroundImageLayer(path: String, dimPercent: Int) {
    val url = remember(path) {
        val normalized = path.replace('\\', '/')
        if (normalized.startsWith("file:")) normalized else "file:///$normalized"
    }
    val image = rememberRemoteImage(url)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (image != null) {
            androidx.compose.foundation.Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (dimPercent / 100f).coerceIn(0f, 1f))))
    }
}
