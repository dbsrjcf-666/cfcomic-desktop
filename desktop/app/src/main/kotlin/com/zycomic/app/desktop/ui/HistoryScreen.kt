package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.desktop.ViewMode
import com.zycomic.app.desktop.sourceForHistoryTag
import com.zycomic.app.storage.ShelfItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 历史页：最近读过的漫画（按时间倒序），点一条进详情页。
 *
 * 卡片与浏览/书架同一套（[MangaCard] / [MangaRow]），网格 / 列表跟随设置页的显示选项；
 * 右键菜单里有「隐藏 / 取消隐藏」「从历史删除」。
 */
@Composable
fun HistoryScreen(
    items: List<ShelfItem>,
    onOpen: (ShelfItem) -> Unit,
    onClear: () -> Unit,
    viewMode: ViewMode = ViewMode.LIST,
    onViewModeChange: (ViewMode) -> Unit = {},
    columns: Int = 0,
    onColumnsChange: (Int) -> Unit = {},
    onDelete: (ShelfItem) -> Unit = {},
    /** 书名是否完整显示（跟随设置页「浏览显示」）。 */
    titleFull: Boolean = false,
    /** 书名显示位置（跟随设置页「浏览显示」）。 */
    titlePlace: GridTitlePlace = GridTitlePlace.BELOW,
    /** 被书架「隐藏」的漫画 id：同样遮住封面与书名。 */
    maskedIds: Set<String> = emptySet(),
    /** 被书架隐藏的全部 id（含已解锁的，用来决定菜单项是「隐藏」还是「取消隐藏」）。 */
    hiddenIds: Set<String> = emptySet(),
    /** 点到了被遮住的条目（要先去验口令，不能直接打开）。 */
    onMaskedOpen: (ShelfItem) -> Unit = {},
    onHide: (ShelfItem) -> Unit = {},
    onUnhide: (ShelfItem) -> Unit = {},
    /** 批量：隐藏 / 取消隐藏 / 从历史删除（多选条用）。 */
    onHideMany: (List<String>) -> Unit = {},
    onUnhideMany: (List<String>) -> Unit = {},
    onDeleteMany: (List<String>) -> Unit = {},
    /** 右键「继续阅读」：直接打开上次读到的章节。 */
    onResume: (ShelfItem) -> Unit = onOpen,
    /** 列表滚动位置：切走再回来恢复。 */
    initialScroll: Int = 0,
    onScroll: (Int) -> Unit = {},
) {
    if (items.isEmpty()) {
        EmptyState(
            title = "还没有阅读记录",
            hint = "打开任意一本漫画开始阅读，这里会自动记录进度。",
            glyph = ZyGlyph.List,
        )
        return
    }

    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }

    val groups = groupByDay(items)
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        initialFirstVisibleItemIndex = initialScroll,
    )
    androidx.compose.runtime.LaunchedEffect(gridState) {
        androidx.compose.runtime.snapshotFlow { gridState.firstVisibleItemIndex }.collect { onScroll(it) }
    }
    val listMode = viewMode == ViewMode.LIST

    Box(Modifier.fillMaxSize()) {
        GridScrollBar(gridState)
        LazyVerticalGrid(
            state = gridState,
            columns = when {
                listMode -> GridCells.Fixed(1)
                columns in 1..12 -> GridCells.Fixed(columns)
                else -> GridCells.Adaptive(150.dp)
            },
            modifier = Modifier.fillMaxSize(),
            contentPadding = PagePadding,
            verticalArrangement = Arrangement.spacedBy(if (listMode) ListGap else GridGap),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                DisplayBar(
                    mode = viewMode,
                    columns = columns,
                    onModeChange = onViewModeChange,
                    onColumnsChange = onColumnsChange,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                PageTitle(text = "历史 · ${items.size} 条", modifier = Modifier.padding(top = 4.dp)) {
                    ToolbarButton(
                        label = if (selectMode) "退出多选" else "多选",
                        onClick = {
                            selectMode = !selectMode
                            if (!selectMode) selected = emptySet()
                        },
                        selected = selectMode,
                        icon = ZyGlyph.Check,
                    )
                    ToolbarButton(label = "清空历史", onClick = onClear, danger = true)
                }
            }
            groups.forEach { (label, groupItems) ->
                item(key = "header-$label", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                gridItems(groupItems, key = { "hist-${it.mangaId}" }) { item ->
                    val masked = item.mangaId in maskedIds
                    val hidden = item.mangaId in hiddenIds
                    val isSelected = item.mangaId in selected
                    val manga = historyItemToManga(item, masked)
                    val menu = if (masked) {
                        emptyList()
                    } else {
                        listOf(
                            CardMenuItem("继续阅读") { onResume(item) },
                            CardMenuItem(if (hidden) "取消隐藏" else "隐藏（遮住封面与书名）") {
                                if (hidden) onUnhide(item) else onHide(item)
                            },
                            CardMenuItem("从历史删除") { onDelete(item) },
                        )
                    }
                    // 多选时点卡片是「选中」；否则被遮住的要先验口令
                    val open: () -> Unit = {
                        when {
                            selectMode -> {
                                selected = if (isSelected) selected - item.mangaId else selected + item.mangaId
                            }
                            masked -> onMaskedOpen(item)
                            else -> onOpen(item)
                        }
                    }
                    if (listMode) {
                        MangaRow(
                            manga = manga,
                            onClick = open,
                            titleFull = titleFull,
                            selected = isSelected,
                            selectionMode = selectMode,
                            extraMenu = menu,
                            masked = masked,
                        )
                    } else {
                        MangaCard(
                            manga = manga,
                            onClick = open,
                            titlePlace = titlePlace,
                            titleFull = titleFull,
                            selected = isSelected,
                            selectionMode = selectMode,
                            extraMenu = menu,
                            masked = masked,
                        )
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(56.dp)) }
        }

        if (selectMode) {
            SelectionBar(
                count = selected.size,
                total = items.size,
                onSelectAll = {
                    selected = if (selected.size == items.size) emptySet() else items.map { it.mangaId }.toSet()
                },
                onCancel = { selectMode = false; selected = emptySet() },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ToolbarButton(
                    label = "隐藏",
                    onClick = {
                        onHideMany(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("history-bulk-hide"),
                )
                ToolbarButton(
                    label = "取消隐藏",
                    onClick = {
                        onUnhideMany(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("history-bulk-unhide"),
                )
                ToolbarButton(
                    label = "从历史删除",
                    onClick = {
                        onDeleteMany(selected.toList())
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty(),
                    danger = true,
                    modifier = Modifier.testTag("history-bulk-delete"),
                )
            }
        }
    }
}

/** 历史条目 → 卡片数据：下面那行小字是「来源 · 章节 · 页数」，末尾带相对时间。 */
private fun historyItemToManga(item: ShelfItem, masked: Boolean): Manga {
    val caption = if (masked) {
        ""
    } else {
        buildString {
            append(sourceLabel(item.source))
            if (item.lastChapterName.isNotBlank()) append(" · ${item.lastChapterName}")
            if (item.source.equals("novel", ignoreCase = true)) {
                // 小说 page 存的是章节内百分比
                if (item.lastPage > 0) append(" · ${item.lastPage}%")
            } else if (item.lastPageTotal > 0) {
                append(" · ${item.lastPage}/${item.lastPageTotal} 页")
            }
            val time = relativeTime(item.lastReadAt)
            if (time.isNotBlank()) append(" · $time")
        }
    }
    return Manga(
        id = item.mangaId,
        name = item.title.ifBlank { item.mangaId },
        picx = item.coverUrl,
        lastChapter = caption,
    )
}

/** 来源标签的中文名。 */
fun sourceLabel(tag: String): String = if (tag.startsWith("novel", ignoreCase = true)) {
    val rule = tag.substringAfter('|', "").trim()
    if (rule.isBlank()) "小说" else "小说·$rule"
} else when (sourceForHistoryTag(tag)) {
    ContentSource.MANWA -> "漫蛙"
    ContentSource.JM -> "JM"
    ContentSource.PICACG -> "哔咔"
    ContentSource.LOCAL -> "本地"
    ContentSource.PLUGIN -> "插件"
}

/** 按"今天 / 昨天 / 本周 / 更早"分组。 */
fun groupByDay(items: List<ShelfItem>, now: Long = System.currentTimeMillis()): List<Pair<String, List<ShelfItem>>> {
    val dayMillis = 24 * 60 * 60 * 1000L
    val buckets = linkedMapOf<String, MutableList<ShelfItem>>()
    items.sortedByDescending { it.lastReadAt }.forEach { item ->
        val age = now - item.lastReadAt
        val label = when {
            age < dayMillis -> "今天"
            age < 2 * dayMillis -> "昨天"
            age < 7 * dayMillis -> "本周"
            else -> "更早"
        }
        buckets.getOrPut(label) { mutableListOf() }.add(item)
    }
    return buckets.map { it.key to it.value }
}

/** 相对时间：刚刚 / N 分钟前 / N 小时前 / 日期。 */
fun relativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0) return ""
    val diff = now - timestamp
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000} 分钟前"
        diff < 24 * 3_600_000L -> "${diff / 3_600_000} 小时前"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(timestamp))
    }
}
