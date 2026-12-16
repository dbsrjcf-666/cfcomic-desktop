package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.desktop.SearchHit
import com.zycomic.app.reader.ChapterUrls

/**
 * 跨源搜索结果页。
 *
 * 结果按来源分组显示：同一条关键词同时查漫蛙 / JM / 哔咔 / 本地。
 * 点击结果会切到对应来源再进详情（`AppState.overrideSource`）。
 */
@Composable
fun GlobalResultsScreen(
    hits: List<SearchHit>,
    keyword: String,
    loading: Boolean,
    onOpen: (SearchHit) -> Unit,
    /** 分源状态（哪个源搜到多少 / 为什么没结果）。 */
    notes: List<String> = emptyList(),
    /** 非空表示这是「作者搜索」，会显示横幅并支持"仅看该作者"。 */
    authorTarget: String = "",
    /** 点某个源的「查看更多」：跳到该源的完整搜索结果。 */
    onOpenSource: (ContentSource) -> Unit = {},
    /** 网格 / 列表。 */
    viewMode: com.zycomic.app.desktop.ViewMode = com.zycomic.app.desktop.ViewMode.LIST,
    onViewModeChange: (com.zycomic.app.desktop.ViewMode) -> Unit = {},
    columns: Int = 0,
    onColumnsChange: (Int) -> Unit = {},
    /** 书名是否完整显示（跟随设置页「浏览显示」）。 */
    titleFull: Boolean = false,
    /** 书名显示位置（跟随设置页「浏览显示」）。 */
    titlePlace: GridTitlePlace = GridTitlePlace.BELOW,
    /** 列表滚动位置：切走再回来恢复。 */
    initialScroll: Int = 0,
    onScroll: (Int) -> Unit = {},
) {
    val onlyAuthorState = androidx.compose.runtime.remember(authorTarget) { androidx.compose.runtime.mutableStateOf(false) }
    val onlyAuthor = onlyAuthorState.value
    val setOnlyAuthor = { value: Boolean -> onlyAuthorState.value = value }
    val shownHits = if (onlyAuthor && authorTarget.isNotBlank()) {
        hits.filter { it.manga.author.contains(authorTarget, ignoreCase = true) }
    } else {
        hits
    }
    if (notes.isNotEmpty() && !loading) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            notes.forEach { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        RoundedCornerShape(6.dp),
                    ).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }

    if (loading && hits.isEmpty()) {
        LoadingState(text = "正在搜索「$keyword」…")
        return
    }

    if (hits.isEmpty()) {
        EmptyState(
            title = "没有找到「$keyword」",
            hint = "换个关键词，或到设置里启用更多平台/扩展。",
            glyph = ZyGlyph.Search,
        )
        return
    }

    val grouped = shownHits.groupBy { it.source }
    val listMode = viewMode == com.zycomic.app.desktop.ViewMode.LIST
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        initialFirstVisibleItemIndex = initialScroll,
    )
    androidx.compose.runtime.LaunchedEffect(gridState) {
        androidx.compose.runtime.snapshotFlow { gridState.firstVisibleItemIndex }.collect { onScroll(it) }
    }

    Box(Modifier.fillMaxSize()) {
        GridScrollBar(gridState)
        LazyVerticalGrid(
            state = gridState,
            columns = when {
                listMode -> androidx.compose.foundation.lazy.grid.GridCells.Fixed(1)
                columns in 2..8 -> androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns)
                else -> androidx.compose.foundation.lazy.grid.GridCells.Adaptive(160.dp)
            },
            modifier = Modifier.fillMaxSize(),
            contentPadding = PagePadding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (listMode) ListGap else GridGap),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                DisplayBar(
                    mode = viewMode,
                    columns = columns,
                    onModeChange = onViewModeChange,
                    onColumnsChange = onColumnsChange,
                )
            }
            if (authorTarget.isNotBlank()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "作者搜索：$authorTarget（跨源）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                RoundedCornerShape(6.dp),
                            ).padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        FilterChip(
                            selected = onlyAuthor,
                            onClick = { setOnlyAuthor(!onlyAuthor) },
                            label = { Text("仅看该作者") },
                        )
                    }
                }
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                PageTitle(text = "「$keyword」· ${shownHits.size} 条结果")
            }
            ContentSource.entries.filter { grouped.containsKey(it) }.forEach { source ->
                item(
                    key = "header-${source.name}",
                    span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) },
                ) {
                    PageTitle(text = "${platformLabel(source)} · ${grouped.getValue(source).size}") {
                        TextButton(onClick = { onOpenSource(source) }) {
                            Text("查看更多", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                gridItems(grouped.getValue(source), key = { it.key }) { hit ->
                    val open = { onOpen(hit) }
                    if (listMode) {
                        MangaRow(
                            manga = hit.manga,
                            onClick = open,
                            titleFull = titleFull,
                            badge = platformLabel(hit.source),
                            badgeColor = sourceColor(hit.source),
                        )
                    } else {
                        MangaCard(
                            manga = hit.manga,
                            onClick = open,
                            titlePlace = titlePlace,
                            titleFull = titleFull,
                            badge = platformLabel(hit.source),
                            badgeColor = sourceColor(hit.source),
                        )
                    }
                }
            }
        }
    }
}
