package com.zycomic.app.desktop.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.AppMode
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ShelfSort
import com.zycomic.app.desktop.ViewMode
import com.zycomic.app.download.DownloadState
import com.zycomic.app.storage.ShelfCategory
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 书架页。
 *
 * 卡片与浏览页完全同一套（[MangaCard] / [MangaRow]）：右键菜单里放「归类 / 隐藏 / 移出书架」，
 * 顶部也收成两条：分类条 + [DisplayBar]（显示 / 列数 / 排序），筛选收进「筛选」折叠面板。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShelfScreen(
    state: AppState,
    onResume: (ShelfItem) -> Unit,
    onCreateCategory: (String) -> Unit = {},
    onSelectCategory: (Long?) -> Unit = {},
    onAssignCategory: (String, Long) -> Unit = { _, _ -> },
    onDeleteCategory: (Long) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onAssignCategoryMany: (List<String>, Long) -> Unit = { _, _ -> },
    onMarkReadMany: (List<String>) -> Unit = {},
    onRemoveMany: (List<String>) -> Unit = {},
    /** 列表滚动位置：切走再回来恢复。 */
    initialScroll: Int = 0,
    onScroll: (Int) -> Unit = {},
) {
    val shelf = state.shelfItemsForMode
    var assigning by remember { mutableStateOf<ShelfItem?>(null) }
    var creatingCategory by remember { mutableStateOf(false) }
    // 点被隐藏的书要先验口令：解锁后再继续打开
    var showUnlock by remember { mutableStateOf(false) }
    var unlockFor by remember { mutableStateOf<ShelfItem?>(null) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    // 多选批量操作 + 筛选
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var keyword by remember { mutableStateOf("") }
    var onlyUpdated by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var bulkCategoryOpen by remember { mutableStateOf(false) }
    // 来源筛选：null = 全部
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    // 阅读/下载状态筛选：都只在本次界面会话内生效，不落库
    var readFilter by remember { mutableStateOf(ShelfReadFilter.ALL) }
    var downloadFilter by remember { mutableStateOf(ShelfDownloadFilter.ALL) }
    var onlyDownloaded by remember { mutableStateOf(false) }
    // 切换漫画/小说书架时清掉来源筛选，否则会显示 0 本
    LaunchedEffect(state.shelfMode) { sourceFilter = null }

    // 已下载要扫盘（每章读 meta + 列目录），必须放 IO 协程，组合线程只读结果；
    // 只在用到下载筛选且书架非空时扫，空书架/普通浏览不付出磁盘代价
    val downloadTasks by state.downloads.tasks.collectAsState()
    // 任务按页进度会频繁 upsert，只把「已完成任务集合」当失效 key，避免每下一页就重扫
    val completedTaskIds = remember(downloadTasks) {
        downloadTasks.filter { it.state == DownloadState.DONE }.map { it.chapterId }.sorted()
    }
    val needsDownloadedIds = downloadFilter != ShelfDownloadFilter.ALL || onlyDownloaded
    val hasShelfItems = shelf.isNotEmpty()
    // 刷新时机：进入书架（组合重新挂载）、切换下载筛选、书架由空变有、已完成集合变化、
    // 外部显式失效（清空下载等）；删除单个已下载章节若不在 tasks 里，则靠重新进入书架兜底
    val downloadedRefreshKey = listOf<Any>(
        needsDownloadedIds,
        hasShelfItems,
        completedTaskIds,
        state.downloadsRevision,
    )
    val downloadedMangaIds by produceState(
        initialValue = emptySet<String>(),
        key1 = downloadedRefreshKey,
    ) {
        value = if (needsDownloadedIds && hasShelfItems) {
            loadDownloadedMangaIds(state)
        } else {
            emptySet()
        }
    }

    // 漫画模式和小说模式共用同一张书架表，但各自只看自己那一半
    val modeShelf = shelf.filter { item ->
        val isNovel = item.source.startsWith("novel", ignoreCase = true)
        if (state.shelfMode == AppMode.NOVEL) isNovel else !isNovel
    }
    val visibleShelf = filterShelfItems(
        items = modeShelf,
        keyword = keyword,
        onlyUpdated = onlyUpdated,
        updatedMangaIds = state.updatedManga,
        sourceFilter = sourceFilter,
        readFilter = readFilter,
        downloadFilter = downloadFilter,
        onlyDownloaded = onlyDownloaded,
        downloadedMangaIds = downloadedMangaIds,
        maskedIds = state.maskedShelfIds,
        chapterReadMap = state.chapterReadMap,
    )
    val filterActive = isShelfFilterActive(
        keyword = keyword,
        onlyUpdated = onlyUpdated,
        sourceFilter = sourceFilter,
        readFilter = readFilter,
        downloadFilter = downloadFilter,
        onlyDownloaded = onlyDownloaded,
    )

    if (shelf.isEmpty() && state.categories.isEmpty()) {
        EmptyState(
            title = "书架还是空的",
            hint = "在漫画详情页点「加入书架」，或直接开始阅读，进度会自动记录。",
            glyph = ZyGlyph.Star,
        )
        return
    }

    val shelfGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        initialFirstVisibleItemIndex = initialScroll,
    )
    LaunchedEffect(shelfGridState) {
        androidx.compose.runtime.snapshotFlow { shelfGridState.firstVisibleItemIndex }.collect { onScroll(it) }
    }
    val listMode = state.viewMode == ViewMode.LIST

    Box(Modifier.fillMaxSize()) {
        GridScrollBar(shelfGridState)
        LazyVerticalGrid(
            state = shelfGridState,
            columns = when {
                listMode -> GridCells.Fixed(1)
                state.gridColumns in 1..12 -> GridCells.Fixed(state.gridColumns)
                else -> GridCells.Adaptive(150.dp)
            },
            modifier = Modifier.fillMaxSize(),
            contentPadding = PagePadding,
            verticalArrangement = Arrangement.spacedBy(if (listMode) ListGap else GridGap),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ShelfHeader(
                    state = state,
                    selectMode = selectMode,
                    onToggleSelectMode = {
                        selectMode = !selectMode
                        if (!selectMode) selected = emptySet()
                    },
                    showFilters = showFilters || filterActive,
                    onToggleFilters = { showFilters = !showFilters },
                    onCheckUpdates = onCheckUpdates,
                    onSetPassword = { showPasswordDialog = true },
                    onToggleUnlock = {
                        when {
                            state.shelfHideUnlocked -> state.lockShelfHide()
                            // 还没设口令：先去设一个
                            !state.hasShelfHidePassword -> showPasswordDialog = true
                            else -> {
                                unlockFor = null
                                showUnlock = true
                            }
                        }
                    },
                    onSelectCategory = onSelectCategory,
                    onCreateCategory = { creatingCategory = true },
                    onDeleteCategory = onDeleteCategory,
                )
            }
            if (showFilters || filterActive) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ShelfFilterPanel(
                        keyword = keyword,
                        onKeyword = { keyword = it },
                        onlyUpdated = onlyUpdated,
                        onOnlyUpdated = { onlyUpdated = !onlyUpdated },
                        sourceFilter = sourceFilter,
                        onSourceFilter = { sourceFilter = it },
                        readFilter = readFilter,
                        onReadFilter = { readFilter = it },
                        downloadFilter = downloadFilter,
                        onDownloadFilter = { downloadFilter = it },
                        onlyDownloaded = onlyDownloaded,
                        onOnlyDownloaded = { onlyDownloaded = !onlyDownloaded },
                    )
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "书架 · ${visibleShelf.size} 本" + if (selectMode) "（已选 ${selected.size}）" else "",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (visibleShelf.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (filterActive) "没有符合条件的漫画" else "书架里还没有漫画",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            gridItems(visibleShelf, key = { "shelf-${it.mangaId}" }) { item ->
                val isSelected = item.mangaId in selected
                val masked = state.isShelfMasked(item.mangaId)
                val hidden = state.isShelfHidden(item.mangaId)
                val manga = shelfItemToManga(state, item, masked)
                // 被隐藏的书点一下要先验口令：解锁后再继续原来的动作
                val openItem: () -> Unit = {
                    if (selectMode) {
                        selected = if (isSelected) selected - item.mangaId else selected + item.mangaId
                    } else if (masked) {
                        unlockFor = item
                        showUnlock = true
                    } else {
                        onResume(item)
                    }
                }
                // 右键菜单：归类 / 隐藏 / 移出书架（被隐藏时菜单只剩「输入口令查看」）
                val menu = if (masked) {
                    emptyList()
                } else {
                    buildList {
                        add(CardMenuItem("继续阅读") { onResume(item) })
                        add(CardMenuItem("归类…") { assigning = item })
                        if (hidden) {
                            add(CardMenuItem("取消隐藏") { state.requestUnhideShelfItems(listOf(item.mangaId)) })
                        } else {
                            add(CardMenuItem("隐藏（遮住封面与书名）") { state.requestHideShelfItems(listOf(item.mangaId)) })
                        }
                        add(CardMenuItem("移出书架") { state.removeFromShelf(item.mangaId) })
                    }
                }
                if (listMode) {
                    MangaRow(
                        manga = manga,
                        onClick = openItem,
                        titleFull = state.titleFull,
                        selected = isSelected,
                        selectionMode = selectMode,
                        extraMenu = menu,
                        masked = masked,
                    )
                } else {
                    MangaCard(
                        manga = manga,
                        onClick = openItem,
                        titlePlace = state.titlePlace,
                        titleFull = state.titleFull,
                        selected = isSelected,
                        selectionMode = selectMode,
                        extraMenu = menu,
                        masked = masked,
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(56.dp)) }
        }

        if (selectMode) {
            SelectionBar(
                count = selected.size,
                total = visibleShelf.size,
                onSelectAll = {
                    selected = if (selected.size == visibleShelf.size) emptySet() else visibleShelf.map { it.mangaId }.toSet()
                },
                onCancel = { selectMode = false; selected = emptySet() },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Box {
                    ToolbarButton(
                        label = "加分类",
                        onClick = { bulkCategoryOpen = true },
                        enabled = selected.isNotEmpty(),
                    )
                    DropdownMenu(expanded = bulkCategoryOpen, onDismissRequest = { bulkCategoryOpen = false }) {
                        DropdownMenuItem(text = { Text("未分类") }, onClick = {
                            bulkCategoryOpen = false
                            onAssignCategoryMany(selected.toList(), 0L)
                            selected = emptySet()
                        })
                        state.categories.forEach { category ->
                            DropdownMenuItem(text = { Text(category.name) }, onClick = {
                                bulkCategoryOpen = false
                                onAssignCategoryMany(selected.toList(), category.id)
                                selected = emptySet()
                            })
                        }
                    }
                }
                ToolbarButton(
                    label = "标记已读",
                    onClick = {
                        onMarkReadMany(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                )
                ToolbarButton(
                    label = "隐藏",
                    onClick = {
                        state.requestHideShelfItems(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("shelf-bulk-hide"),
                )
                ToolbarButton(
                    label = "取消隐藏",
                    onClick = {
                        state.requestUnhideShelfItems(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("shelf-bulk-unhide"),
                )
                ToolbarButton(
                    label = "移出书架",
                    onClick = {
                        onRemoveMany(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                    danger = true,
                )
            }
        }
    }

    assigning?.let { item ->
        AssignCategoryDialog(
            item = item,
            categories = state.categories,
            onPick = { id ->
                onAssignCategory(item.mangaId, id)
                assigning = null
            },
            onDismiss = { assigning = null },
        )
    }

    if (creatingCategory) {
        NewCategoryDialog(
            onConfirm = { name ->
                onCreateCategory(name)
                creatingCategory = false
            },
            onDismiss = { creatingCategory = false },
        )
    }

    if (showPasswordDialog) {
        ShelfHidePasswordDialog(state = state, onDismiss = { showPasswordDialog = false })
    }
    if (showUnlock) {
        ShelfHideUnlockDialog(
            state = state,
            onDismiss = { showUnlock = false; unlockFor = null },
            onUnlocked = {
                showUnlock = false
                val target = unlockFor
                unlockFor = null
                if (target != null) onResume(target)
            },
        )
    }
}

/**
 * 扫盘聚合已下载漫画 id：磁盘 IO 放 IO 线程，失败兜底为空集合
 * （最坏只是已下载筛选暂时偏少，不能让书架整页崩掉）。
 */
private suspend fun loadDownloadedMangaIds(state: AppState): Set<String> =
    withContext(Dispatchers.IO) {
        try {
            downloadedMangaIdsOf(state.downloads.downloadedChapters())
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptySet()
        }
    }

/** 书架条目 → 卡片数据：下面那行小字放进度（有更新时带上「有新章节」）。 */
private fun shelfItemToManga(state: AppState, item: ShelfItem, masked: Boolean): Manga {
    val progress = when {
        item.lastChapterName.isNotBlank() && item.source.startsWith("novel", ignoreCase = true) && item.lastPageTotal > 0 ->
            "已读 ${item.lastPage.coerceIn(0, 100)}%"
        item.lastChapterName.isNotBlank() && item.lastPageTotal > 0 ->
            "${item.lastChapterName} · 第 ${item.lastPage + 1}/${item.lastPageTotal} 页"
        item.lastChapterName.isNotBlank() -> item.lastChapterName
        else -> ""
    }
    val caption = if (masked) {
        ""
    } else {
        listOf(
            if (state.updatedManga.contains(item.mangaId)) "有新章节" else "",
            progress,
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    return Manga(
        id = item.mangaId,
        name = item.title.ifBlank { "（未命名）" },
        picx = item.coverUrl,
        author = if (masked) "" else item.author,
        lastChapter = caption,
    )
}

/** 书架顶部的两条：分类条 + 显示/列数/排序 + 操作行（筛选 / 多选 / 检查更新 / 隐藏控制）。 */
@Composable
private fun ShelfHeader(
    state: AppState,
    selectMode: Boolean,
    onToggleSelectMode: () -> Unit,
    showFilters: Boolean,
    onToggleFilters: () -> Unit,
    onCheckUpdates: () -> Unit,
    onSetPassword: () -> Unit,
    onToggleUnlock: () -> Unit,
    onSelectCategory: (Long?) -> Unit,
    onCreateCategory: () -> Unit,
    onDeleteCategory: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CategoryBar(
            state = state,
            onSelect = onSelectCategory,
            onCreate = onCreateCategory,
            onDelete = onDeleteCategory,
        )
        DisplayBar(
            mode = state.viewMode,
            columns = state.gridColumns,
            onModeChange = { state.switchViewMode(it) },
            onColumnsChange = { state.switchGridColumns(it) },
        ) {
            ShelfSortChips(state)
        }
        ShelfActionRow(
            state = state,
            selectMode = selectMode,
            showFilters = showFilters,
            onToggleSelectMode = onToggleSelectMode,
            onToggleFilters = onToggleFilters,
            onCheckUpdates = onCheckUpdates,
            onSetPassword = onSetPassword,
            onToggleUnlock = onToggleUnlock,
        )
    }
}

/** 排序 chips（并进 [DisplayBar] 那一行，不用单独占一行）。 */
@Composable
private fun ShelfSortChips(state: AppState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            ShelfSort.ADDED to "加入时间",
            ShelfSort.LAST_READ to "最近阅读",
            ShelfSort.TITLE to "标题",
        ).forEach { (mode, label) ->
            FilterChip(
                selected = state.shelfSort == mode,
                onClick = { state.switchShelfSort(mode) },
                label = { Text(label) },
            )
        }
    }
}

/** 操作行：筛选 / 多选 / 检查更新 / 隐藏控制（一直显示，免得没设口令时找不到入口）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfActionRow(
    state: AppState,
    selectMode: Boolean,
    showFilters: Boolean,
    onToggleSelectMode: () -> Unit,
    onToggleFilters: () -> Unit,
    onCheckUpdates: () -> Unit,
    onSetPassword: () -> Unit,
    onToggleUnlock: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarButton(
            label = "筛选",
            onClick = onToggleFilters,
            selected = showFilters,
            icon = ZyGlyph.Filter,
        )
        ToolbarButton(
            label = if (selectMode) "退出多选" else "多选",
            onClick = onToggleSelectMode,
            selected = selectMode,
            icon = ZyGlyph.Check,
        )
        ToolbarButton(
            label = if (state.updateChecking) "检查中…" else "检查更新",
            onClick = onCheckUpdates,
            enabled = !state.updateChecking,
            icon = ZyGlyph.Refresh,
        )
        ToolbarButton(
            label = when {
                !state.hasShelfHidePassword -> "🔒 隐藏（未设口令）"
                state.shelfHideUnlocked -> "🔓 上锁"
                else -> "🔒 解锁隐藏（${state.hiddenShelfCount} 本）"
            },
            onClick = onToggleUnlock,
            selected = state.shelfHideUnlocked,
            modifier = Modifier.testTag("shelf-hide-toggle"),
        )
        ToolbarButton(
            label = if (state.hasShelfHidePassword) "修改隐藏口令" else "设置隐藏口令",
            onClick = onSetPassword,
            modifier = Modifier.testTag("shelf-hide-password"),
        )
        if (state.updateSummary.isNotBlank()) {
            Text(
                text = state.updateSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 收起在「筛选」按钮后面的面板：关键词 / 只看更新 / 阅读状态 / 下载状态 / 来源。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfFilterPanel(
    keyword: String,
    onKeyword: (String) -> Unit,
    onlyUpdated: Boolean,
    onOnlyUpdated: () -> Unit,
    sourceFilter: String?,
    onSourceFilter: (String?) -> Unit,
    readFilter: ShelfReadFilter,
    onReadFilter: (ShelfReadFilter) -> Unit,
    downloadFilter: ShelfDownloadFilter,
    onDownloadFilter: (ShelfDownloadFilter) -> Unit,
    onlyDownloaded: Boolean,
    onOnlyDownloaded: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = onKeyword,
                singleLine = true,
                label = { Text("筛选书名/作者") },
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = onlyUpdated,
                onClick = onOnlyUpdated,
                label = { Text("只看更新") },
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "阅读",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            listOf(
                Triple(ShelfReadFilter.ALL, "全部", "shelf-filter-read-all"),
                Triple(ShelfReadFilter.UNREAD, "未读", "shelf-filter-read-unread"),
                Triple(ShelfReadFilter.READ, "已读", "shelf-filter-read-read"),
            ).forEach { (value, label, tag) ->
                FilterChip(
                    selected = readFilter == value,
                    onClick = { onReadFilter(value) },
                    label = { Text(label) },
                    modifier = Modifier.testTag(tag),
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "下载",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            listOf(
                Triple(ShelfDownloadFilter.ALL, "全部", "shelf-filter-download-all"),
                Triple(ShelfDownloadFilter.DOWNLOADED, "已下载", "shelf-filter-download-downloaded"),
                Triple(ShelfDownloadFilter.NOT_DOWNLOADED, "未下载", "shelf-filter-download-not-downloaded"),
            ).forEach { (value, label, tag) ->
                FilterChip(
                    selected = downloadFilter == value,
                    onClick = { onDownloadFilter(value) },
                    label = { Text(label) },
                    modifier = Modifier.testTag(tag),
                )
            }
            FilterChip(
                selected = onlyDownloaded,
                onClick = onOnlyDownloaded,
                label = { Text("仅显示已下载") },
                modifier = Modifier.testTag("shelf-only-downloaded"),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "来源",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            listOf(
                null to "全部来源",
                "manwa" to "漫蛙",
                "jm" to "JM",
                "picacg" to "哔咔",
                "local" to "本地",
                "plugin" to "插件",
                "novel" to "小说",
            ).forEach { (value, label) ->
                FilterChip(
                    selected = sourceFilter == value,
                    onClick = { onSourceFilter(value) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun CategoryBar(
    state: AppState,
    onSelect: (Long?) -> Unit,
    onCreate: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = state.selectedCategory == null,
            onClick = { onSelect(null) },
            label = { Text("全部") },
        )
        FilterChip(
            selected = state.selectedCategory == 0L,
            onClick = { onSelect(0L) },
            label = { Text("未分类") },
        )
        state.categories.forEach { category ->
            FilterChip(
                selected = state.selectedCategory == category.id,
                onClick = { onSelect(category.id) },
                label = { Text(category.name) },
            )
        }
        val selected = state.selectedCategory
        if (selected != null && selected != 0L) {
            TextButton(onClick = { onDelete(selected) }) {
                Text("删除当前分类", style = MaterialTheme.typography.labelSmall)
            }
        }
        TextButton(onClick = onCreate) { Text("+ 新建分类") }
    }
}

@Composable
private fun AssignCategoryDialog(
    item: ShelfItem,
    categories: List<ShelfCategory>,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(360.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("归类：${item.title.ifBlank { item.mangaId }}", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { onPick(0) }) { Text("未分类") }
                categories.forEach { category ->
                    TextButton(onClick = { onPick(category.id) }) { Text(category.name) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    }
}

@Composable
private fun NewCategoryDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(360.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("新建分类", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { if (name.isNotBlank()) onConfirm(name) }, enabled = name.isNotBlank()) { Text("创建") }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        }
    }
}
