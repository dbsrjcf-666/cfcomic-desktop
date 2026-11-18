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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.launch

/**
 * 小说书架：和漫画书架完全分开的一套界面。
 *
 * 只有「打开 / 移出书架」，不掺漫画的分类、网格列数、来源筛选等控件。
 */
@Composable
fun NovelShelfScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }

    val items = remember(state.novelShelfItems, keyword) {
        val q = keyword.trim()
        if (q.isEmpty()) {
            state.novelShelfItems
        } else {
            state.novelShelfItems.filter {
                it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true)
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("小说书架", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${state.novelShelfItems.size} 本",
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

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (state.novelShelfItems.isEmpty()) {
                        "小说书架还是空的：在小说详情页点「加入书架」"
                    } else {
                        "没有匹配的书"
                    },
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
            items(items.size, key = { items[it].mangaId }) { index ->
                val item = items[index]
                NovelLibraryRow(
                    state = state,
                    item = item,
                    onOpen = { scope.launch { state.openShelfItem(item) } },
                    actionLabel = "移出",
                    onAction = { state.removeNovelFromShelf(item.mangaId) },
                )
            }
        }
    }
}

/** 小说历史：只显示读过但没加入书架的小说。 */
@Composable
fun NovelHistoryScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }

    val items = remember(state.novelRecentItems, keyword) {
        val q = keyword.trim()
        if (q.isEmpty()) {
            state.novelRecentItems
        } else {
            state.novelRecentItems.filter {
                it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true)
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("小说历史", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${items.size} 条",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                singleLine = true,
                label = { Text("筛选书名/作者") },
                modifier = Modifier.width(200.dp),
            )
            OutlinedButton(onClick = { state.clearNovelHistory() }, enabled = items.isNotEmpty()) {
                Text("清空历史")
            }
        }

        Spacer(Modifier.height(10.dp))

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("还没有小说阅读记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            items(items.size, key = { items[it].mangaId }) { index ->
                val item = items[index]
                NovelLibraryRow(
                    state = state,
                    item = item,
                    onOpen = { scope.launch { state.openShelfItem(item) } },
                    actionLabel = "删除",
                    onAction = { state.forgetNovel(item.mangaId) },
                )
            }
        }
    }
}

@Composable
private fun NovelLibraryRow(
    state: AppState,
    item: ShelfItem,
    onOpen: () -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val progress = state.novelProgressMap[item.mangaId]
    val progressText = when {
        progress != null -> "第 ${progress.chapterIndex + 1} 章 · ${progress.percent}%"
        item.lastChapterName.isNotBlank() -> "${item.lastChapterName} · ${item.lastPage.coerceIn(0, 100)}%"
        else -> "还没开始读"
    }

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
                    text = item.title.take(1).ifBlank { "书" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title.ifBlank { "（未命名）" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.author.isNotBlank()) {
                    Text(
                        text = item.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = onOpen) { Text("继续阅读") }
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}
