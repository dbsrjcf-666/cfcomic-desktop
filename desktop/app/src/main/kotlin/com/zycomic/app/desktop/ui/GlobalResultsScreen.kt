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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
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
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                Text(
                    text = "正在搜索「$keyword」…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        return
    }

    if (hits.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有找到「$keyword」", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val grouped = shownHits.groupBy { it.source }

    if (viewMode == com.zycomic.app.desktop.ViewMode.GRID) {
        val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        ScrollableLazyGrid(
            state = gridState,
            columns = if (columns in 2..8) {
                androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns)
            } else {
                androidx.compose.foundation.lazy.grid.GridCells.Adaptive(160.dp)
            },
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                DisplayBar(
                    mode = viewMode,
                    columns = columns,
                    onModeChange = onViewModeChange,
                    onColumnsChange = onColumnsChange,
                )
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "「$keyword」· ${shownHits.size} 条结果",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            ContentSource.entries.filter { grouped.containsKey(it) }.forEach { source ->
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${sourceLabel(source)} · ${grouped.getValue(source).size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onOpenSource(source) }) {
                            Text("查看更多", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                items(grouped.getValue(source).size, key = { index -> grouped.getValue(source)[index].key }) { index ->
                    val hit = grouped.getValue(source)[index]
                    GlobalHitCard(hit = hit, onOpen = { onOpen(hit) })
                }
            }
        }
        return
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    ScrollableLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "display-bar") {
            DisplayBar(
                mode = viewMode,
                columns = columns,
                onModeChange = onViewModeChange,
                onColumnsChange = onColumnsChange,
            )
        }
        if (authorTarget.isNotBlank()) {
            item(key = "author-banner") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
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
        item {
            Text(
                text = "「$keyword」· ${shownHits.size} 条结果",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        ContentSource.entries.filter { grouped.containsKey(it) }.forEach { source ->
            item(key = "header-${source.name}") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${sourceLabel(source)} · ${grouped.getValue(source).size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onOpenSource(source) }) {
                        Text("查看更多", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            items(grouped.getValue(source), key = { it.key }) { hit ->
                GlobalHitRow(hit = hit, onOpen = { onOpen(hit) })
            }
        }
    }
}

@Composable
private fun GlobalHitRow(hit: SearchHit, onOpen: () -> Unit) {
    val cover: ImageBitmap? = rememberRemoteImage(ChapterUrls.cover(hit.manga))

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 44.dp, height = 60.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = hit.manga.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    text = hit.manga.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = hit.manga.author.ifBlank { "—" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = sourceLabel(hit.source),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun sourceLabel(source: ContentSource): String = when (source) {
    ContentSource.MANWA -> "漫蛙"
    ContentSource.JM -> "JM"
    ContentSource.PICACG -> "哔咔"
    ContentSource.LOCAL -> "本地"
    ContentSource.PLUGIN -> "插件"
}

/** 占位，避免未使用导入告警。 */
private val unusedHeight = 0.dp

/** 全局搜索的网格卡片：封面右上角标来源。 */
@Composable
private fun GlobalHitCard(hit: SearchHit, onOpen: () -> Unit) {
    val cover: ImageBitmap? = rememberRemoteImage(ChapterUrls.cover(hit.manga))
    val badge = sourceLabel(hit.source)
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen),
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
                androidx.compose.foundation.Image(
                    bitmap = cover,
                    contentDescription = hit.manga.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // 来源角标
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
        Text(
            text = hit.manga.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
        )
    }
}