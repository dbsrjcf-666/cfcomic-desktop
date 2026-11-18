package com.zycomic.app.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.sourceForHistoryTag
import com.zycomic.app.reader.ChapterUrls
import com.zycomic.app.storage.ShelfItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 历史页：最近读过的漫画（按时间倒序），点一条进详情页。
 *
 * 与 Android 端 `ui/history` 对齐：分组显示、显示来源与阅读进度、可清空。
 */
@Composable
fun HistoryScreen(
    items: List<ShelfItem>,
    onOpen: (ShelfItem) -> Unit,
    onClear: () -> Unit,
    viewMode: com.zycomic.app.desktop.ViewMode = com.zycomic.app.desktop.ViewMode.LIST,
    onViewModeChange: (com.zycomic.app.desktop.ViewMode) -> Unit = {},
    columns: Int = 0,
    onColumnsChange: (Int) -> Unit = {},
    onDelete: (ShelfItem) -> Unit = {},
) {
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("还没有阅读记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val groups = groupByDay(items)

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    ScrollableLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "历史 · ${items.size} 条",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                OutlinedButton(onClick = onClear) { Text("清空历史") }
            }
        }

        groups.forEach { (label, groupItems) ->
            item(key = "header-$label") {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
            }
            items(groupItems, key = { "hist-${it.mangaId}" }) { item ->
                HistoryRow(item = item, onClick = { onOpen(item) }, onDelete = { onDelete(item) })
            }
        }
    }
}

@Composable
private fun HistoryRow(item: ShelfItem, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    val manga = Manga(id = item.mangaId, name = item.title, picx = item.coverUrl)
    val cover = rememberRemoteImage(ChapterUrls.cover(manga))

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 46.dp, height = 62.dp)
                    .clip(RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    androidx.compose.foundation.Image(
                        bitmap = cover,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title.ifBlank { item.mangaId },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(sourceLabel(item.source))
                        if (item.lastChapterName.isNotBlank()) append(" · ${item.lastChapterName}")
                        if (item.source.equals("novel", ignoreCase = true)) {
                            // 小说 page 存的是章节内百分比
                            if (item.lastPage > 0) append(" · ${item.lastPage}%")
                        } else if (item.lastPageTotal > 0) {
                            append(" · ${item.lastPage}/${item.lastPageTotal} 页")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = relativeTime(item.lastReadAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onDelete != null) {
                TextButton(onClick = onDelete) {
                    Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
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

/** 历史页的网格卡片。 */
@Composable
private fun HistoryCoverCard(item: ShelfItem, onOpen: () -> Unit, onDelete: (() -> Unit)? = null) {
    val cover = rememberRemoteImage(item.coverUrl.takeIf { it.isNotBlank() })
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
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onDelete != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .clickable(onClick = onDelete)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text("✕", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(sourceLabel(item.source), style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
        )
        Text(
            text = relativeTime(item.lastReadAt),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}
