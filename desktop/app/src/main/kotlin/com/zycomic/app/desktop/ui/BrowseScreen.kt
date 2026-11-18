package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.reader.ChapterUrls

/**
 * 漫画网格。排行榜和搜索结果共用。
 *
 * 宽屏自适应列数（150dp 起），比手机端单列更适合桌面；封面按 3:4 占位，避免图片加载时布局跳动。
 * 底部有"加载更多"（分页），到最后一页自动隐藏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowseScreen(
    mangas: List<Manga>,
    onOpen: (Manga) -> Unit,
    loadingMore: Boolean = false,
    hasMore: Boolean = true,
    onLoadMore: (() -> Unit)? = null,
    emptyHint: String = "没有内容",
    chipRows: List<ChipRow> = emptyList(),
    headerText: String? = null,
    /** 搜索历史（搜索页专用）：最近的在前。 */
    searchHistory: List<String> = emptyList(),
    onPickSearchHistory: (String) -> Unit = {},
    onRemoveSearchHistory: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    /** 源切换条（浏览页专用）：key 是源标签，value 是显示名。 */
    sourceOptions: List<Pair<String, String>> = emptyList(),
    selectedSource: String = "",
    onSelectSource: (String) -> Unit = {},
    /** 每排几个；0 = 按窗口宽度自适应。 */
    columns: Int = 0,
    /** 书名显示位置。 */
    titlePlace: GridTitlePlace = GridTitlePlace.BELOW,
    /** 书名是否完整显示。 */
    titleFull: Boolean = false,
    /** 网格 / 列表。 */
    viewMode: com.zycomic.app.desktop.ViewMode = com.zycomic.app.desktop.ViewMode.GRID,
    onViewModeChange: (com.zycomic.app.desktop.ViewMode) -> Unit = {},
    /** 每排列数（0 = 自适应）。传 null 表示这个页面不显示列数控件。 */
    onColumnsChange: ((Int) -> Unit)? = null,
) {
    // 注意：源切换条也算内容——列表为空时仍要渲染，否则切到空源后连切回去的入口都没了
    if (mangas.isEmpty() && chipRows.isEmpty() && sourceOptions.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyHint, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    ScrollableLazyGrid(
        state = gridState,
        // 用户指定了列数就固定，否则按窗口宽度自适应（拖动窗口大小时自动增减列）
        columns = when {
            viewMode == com.zycomic.app.desktop.ViewMode.LIST -> GridCells.Fixed(1)
            columns in 1..12 -> GridCells.Fixed(columns)
            else -> GridCells.Adaptive(150.dp)
        },
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            DisplayBar(
                mode = viewMode,
                columns = columns,
                onModeChange = onViewModeChange,
                onColumnsChange = { onColumnsChange?.invoke(it) },
                showColumns = onColumnsChange != null,
            )
        }
        if (!headerText.isNullOrBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = headerText,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (searchHistory.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "搜索历史",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onClearSearchHistory) { Text("清空") }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        searchHistory.forEach { keyword ->
                            // 点标签=再搜一次；右侧 × 单独移除这一条
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AssistChip(
                                    onClick = { onPickSearchHistory(keyword) },
                                    label = { Text(keyword) },
                                )
                                TextButton(onClick = { onRemoveSearchHistory(keyword) }) {
                                    Text("×", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (sourceOptions.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    sourceOptions.forEach { (key, label) ->
                        FilterChip(
                            selected = selectedSource == key,
                            onClick = { if (selectedSource != key) onSelectSource(key) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
        if (chipRows.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    chipRows.forEach { row ->
                        // 换行而不是横向滚动：桌面端鼠标滚轮滚不动横向列表，
                        // 用户会以为标签只有看到的那几个。
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            row.options.forEach { (key, label) ->
                                val multi = row.multi
                                if (multi != null) {
                                    FilterChip(
                                        selected = key in multi,
                                        onClick = { row.onToggle?.invoke(key) },
                                        label = { Text(label) },
                                    )
                                } else {
                                    FilterChip(
                                        selected = row.selected == key,
                                        onClick = { row.onSelect(key) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (mangas.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emptyHint, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        items(mangas, key = { it.id }) { manga ->
            if (viewMode == com.zycomic.app.desktop.ViewMode.LIST) {
                MangaRow(manga = manga, onClick = { onOpen(manga) })
            } else {
                MangaCard(manga = manga, onClick = { onOpen(manga) }, titlePlace = titlePlace, titleFull = titleFull)
            }
        }

        if (onLoadMore != null && hasMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadingMore) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    } else {
                        OutlinedButton(onClick = onLoadMore) { Text("加载更多") }
                    }
                }
            }
        }
    }
}

@Composable
fun MangaCard(
    manga: Manga,
    onClick: () -> Unit,
    titlePlace: GridTitlePlace = GridTitlePlace.BELOW,
    titleFull: Boolean = false,
) {
    val cover = rememberRemoteImage(ChapterUrls.cover(manga))

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover,
                    contentDescription = manga.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("…", color = Color(0xFF6B6270))
            }

            // 书名压在封面底部：省一行高度，适合想多放几排的场景
            if (titlePlace == GridTitlePlace.OVERLAY) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = manga.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = if (titleFull) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (titlePlace == GridTitlePlace.BELOW) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = manga.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (titleFull) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }

        if (manga.lastChapter.isNotBlank()) {
            Text(
                text = manga.lastChapter,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** 列表模式的一行：封面缩略图 + 书名/作者/最新章。 */
@Composable
private fun MangaRow(manga: Manga, onClick: () -> Unit) {
    val cover = rememberRemoteImage(ChapterUrls.cover(manga))
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 76.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = manga.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("…", color = Color(0xFF6B6270))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = manga.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (manga.author.isNotBlank()) {
                    Text(
                        text = manga.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (manga.lastChapter.isNotBlank()) {
                    Text(
                        text = manga.lastChapter,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (manga.state.isNotBlank()) {
                Text(
                    text = manga.state,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}