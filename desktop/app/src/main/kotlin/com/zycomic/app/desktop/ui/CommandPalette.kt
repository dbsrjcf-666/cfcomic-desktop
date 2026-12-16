package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.Screen
import com.zycomic.app.desktop.isNetworkSource
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.launch

/** 命令面板里的一条：动作或一本书。 */
private data class PaletteEntry(
    val key: String,
    val title: String,
    val hint: String = "",
    val run: () -> Unit,
)

/**
 * Ctrl+K 命令面板：搜书架 / 历史里的书，或直接跑常用动作。
 *
 * 全是「已经存在的功能」，只是给它们一个统一的键盘入口（不用记快捷键、也不用一路点菜单）。
 */
@Composable
fun CommandPalette(state: AppState) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val commands = remember(state) {
        listOf(
            PaletteEntry("go-browse", "转到 浏览", "主界面", { state.go(Screen.Browse) }),
            PaletteEntry("go-shelf", "转到 书架", "收藏的书", { state.go(Screen.Shelf) }),
            PaletteEntry("go-history", "转到 历史", "阅读记录", { state.go(Screen.History) }),
            PaletteEntry("go-downloads", "转到 下载", "离线章节", { state.go(Screen.Downloads) }),
            PaletteEntry("go-bookmarks", "转到 书签", "页级书签", { state.go(Screen.Bookmarks) }),
            PaletteEntry("go-settings", "转到 设置", "线路 / 图源 / 显示", { state.go(Screen.Settings) }),
            PaletteEntry("clear-cache", "清空图片缓存", "磁盘 + 内存", {
                ImageDiskCache.clear()
                RemoteImageCache.clear()
                state.showNotice("图片缓存已清空")
            }),
            PaletteEntry("reprobe", "重新测速线路与图源", "忽略 24 小时缓存", {
                scope.launch { state.reprobeRoutes(forceFull = true) }
            }),
            PaletteEntry("multi-select", "切换浏览页多选", "批量加入书架 / 下载 / 隐藏", {
                if (state.screen is Screen.Browse || state.screen == Screen.Search) {
                    state.toggleBrowseSelectionMode()
                } else {
                    state.showNotice("多选只对浏览页 / 搜索页生效")
                }
            }),
            PaletteEntry("hide-unlock", "解锁 / 上锁隐藏", "书架里被遮住的书", {
                if (state.shelfHideUnlocked) state.lockShelfHide() else state.requestShelfHideUnlock()
            }),
        ) + ContentSource.entries.map { source ->
            PaletteEntry("src-${source.name}", "切换到内容源：${platformLabel(source)}", "浏览来自这个源", {
                if (source.isNetworkSource()) scope.launch { state.switchSource(source) } else state.showNotice("${platformLabel(source)} 需要在浏览页来源条里切换")
            })
        }
    }

    // 搜书：书架 + 历史（去重）；被隐藏的不进结果，免得命令面板把真名漏出来
    val books = remember(query, state.shelfItems, state.recentItems, state.hiddenShelfIds) {
        paletteBookHit(state.shelfItems + state.recentItems, query, state.hiddenShelfIds)
    }
    val hits = commands.filter { it.title.contains(query.trim(), ignoreCase = true) || it.hint.contains(query.trim(), ignoreCase = true) }

    fun runAndClose(entry: PaletteEntry) {
        state.closeCommandPalette()
        entry.run()
    }

    Dialog(onDismissRequest = { state.closeCommandPalette() }) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.width(560.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("输入书名，或动作名（Esc 关闭）") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                        .testTag("palette-input")
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                                state.closeCommandPalette()
                                true
                            } else {
                                false
                            }
                        },
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (books.isNotEmpty()) {
                        item(key = "books-title") { PaletteHeader("书架 / 历史里的书") }
                        items(books, key = { "book-${it.mangaId}" }) { item ->
                            PaletteRow(
                                title = item.title.ifBlank { item.mangaId },
                                hint = listOf(
                                    sourceLabel(item.source),
                                    item.lastChapterName.takeIf { it.isNotBlank() }.orEmpty(),
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                tag = "palette-book-${item.mangaId}",
                                onClick = {
                                    state.closeCommandPalette()
                                    scope.launch { state.resumeHistoryItem(item) }
                                },
                            )
                        }
                    }
                    if (hits.isNotEmpty()) {
                        item(key = "cmd-title") { PaletteHeader("动作") }
                        items(hits, key = { it.key }) { entry ->
                            PaletteRow(
                                title = entry.title,
                                hint = entry.hint,
                                tag = "palette-cmd-${entry.key}",
                                onClick = { runAndClose(entry) },
                            )
                        }
                    }
                    if (books.isEmpty() && hits.isEmpty()) {
                        item(key = "empty") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                Text("没有匹配的", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun PaletteRow(title: String, hint: String, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hint.isNotBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
    }
}

/** 供测试使用：只渲染一个可直接点开的「书名」项。 */
internal fun paletteBookHit(items: List<ShelfItem>, keyword: String, hidden: Set<String>): List<ShelfItem> {
    val k = keyword.trim()
    if (k.isBlank()) return emptyList()
    return items.distinctBy { it.mangaId }
        .filter { it.mangaId !in hidden }
        .filter { it.title.contains(k, ignoreCase = true) || it.author.contains(k, ignoreCase = true) }
        .take(12)
}
