package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.novel.NovelCache
import com.zycomic.app.novel.NovelCacheMeta

/**
 * 小说缓存管理：相当于漫画模式的「下载管理」。
 *
 * 列出每本缓存的书、已缓存章数、占用空间，可继续阅读、导出 TXT、删除缓存。
 */
@Composable
fun NovelCacheScreen(state: AppState) {
    var keyword by remember { mutableStateOf("") }
    val books = remember(state.novel.cacheVersion) {
        NovelCache.listBooks()
    }
    val shown = remember(books, keyword) {
        val q = keyword.trim()
        if (q.isEmpty()) books else books.filter { it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true) }
    }
    val totalBytes = remember(books) { books.sumOf { NovelCache.sizeOf(it.bookUrl) } }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("小说缓存", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${books.size} 本 · ${formatBytes(totalBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                singleLine = true,
                label = { Text("筛选书名/作者") },
                modifier = Modifier.width(220.dp),
            )
        }

        Spacer(Modifier.height(10.dp))

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (books.isEmpty()) "还没有缓存的小说：在小说详情页点「缓存全本」" else "没有匹配的书",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return
        }

        val listState = rememberLazyListState()
        ScrollableLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            items(shown.size, key = { shown[it].bookUrl }) { index ->
                val meta = shown[index]
                CacheRow(
                    state = state,
                    meta = meta,
                    onOpen = { state.novel.openCachedNovel(meta) },
                    onExport = { state.novel.exportCachedNovel(meta) },
                    onDelete = { state.novel.deleteCachedNovel(meta) },
                )
            }
        }
    }
}

@Composable
private fun CacheRow(
    state: AppState,
    meta: NovelCacheMeta,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val cached = remember(meta.bookUrl) { NovelCache.cachedCount(meta.bookUrl) }
    val size = remember(meta.bookUrl) { NovelCache.sizeOf(meta.bookUrl) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 46.dp, height = 62.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = meta.title.take(1).ifBlank { "书" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = meta.title.ifBlank { "（未命名）" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        if (meta.author.isNotBlank()) append(meta.author).append(" · ")
                        append("已缓存 $cached/${meta.chapters.size} 章")
                        append(" · ").append(formatBytes(size))
                        if (meta.sourceName.isNotBlank()) append(" · ").append(meta.sourceName)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onOpen) { Text("继续阅读") }
            TextButton(onClick = onExport) { Text("导出 TXT") }
            OutlinedButton(onClick = onDelete) { Text("删除缓存") }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
