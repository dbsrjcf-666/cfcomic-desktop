package com.zycomic.app.desktop.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.Bookmark
import kotlinx.coroutines.launch

/**
 * 书签中心：先按「漫画 / 小说」分标签，标签内再按书分组，组内按章节顺序排。
 */
@Composable
fun BookmarksScreen(state: AppState, initialNovel: Boolean = false) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(if (initialNovel) 1 else 0) }
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var editingNovel by remember { mutableStateOf(false) }

    val comicBookmarks = state.bookmarks
    val novelBookmarks = state.novelBookmarks
    val current = if (tab == 0) comicBookmarks else novelBookmarks

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("漫画书签 · ${comicBookmarks.size}") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("小说书签 · ${novelBookmarks.size}") })
        }
        Spacer(Modifier.height(12.dp))

        if (current.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (tab == 0) {
                        "还没有漫画书签。阅读时点顶栏「☆ 书签」即可标记当前页。"
                    } else {
                        "还没有小说书签。阅读时点顶栏「☆ 书签」即可标记当前章节。"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        // 按书分组；组内按章节顺序
        val groups = current
            .groupBy { it.mangaId }
            .mapValues { (_, list) ->
                list.sortedWith(compareBy({ chapterOrder(it.chapterName, it.chapterId) }, { it.page }))
            }
            .toList()
            .sortedByDescending { pair -> pair.second.maxOfOrNull { it.createdAt } ?: 0L }

        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        ScrollableLazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            groups.forEach { (mangaId, list) ->
                item(key = "grp-$mangaId") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = list.first().mangaTitle.ifBlank { "未知作品" },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${list.size} 条",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(list, key = { it.id }) { bookmark ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (tab == 0) {
                                        "${bookmark.chapterName} · 第 ${bookmark.page + 1} 页"
                                    } else {
                                        bookmark.chapterName
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (bookmark.note.isNotBlank()) {
                                    Text(
                                        text = bookmark.note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            TextButton(onClick = {
                                editingNovel = tab == 1
                                editing = bookmark
                            }) { Text("笔记") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    if (tab == 0) state.openBookmark(bookmark) else state.openNovelBookmark(bookmark)
                                }
                            }) { Text("跳转") }
                            TextButton(onClick = {
                                if (tab == 1) state.removeNovelBookmark(bookmark.id) else state.removeBookmark(bookmark.id)
                            }) { Text("删除") }
                        }
                    }
                }
            }
        }
    }

    editing?.let { bookmark ->
        var note by remember(bookmark.id) { mutableStateOf(bookmark.note) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { editing = null }) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.width(520.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("笔记：${bookmark.chapterName}", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Button(onClick = {
                            if (editingNovel) {
                                state.updateNovelBookmarkNote(bookmark.id, note)
                            } else {
                                state.updateBookmarkNote(bookmark.id, note)
                            }
                            editing = null
                        }) { Text("保存") }
                        OutlinedButton(onClick = { editing = null }) { Text("取消") }
                    }
                }
            }
        }
    }
}

/** 章节顺序：解析标题里的章节号（支持中文数字/全角），取不到再用章节 id 里的数字。 */
internal fun chapterOrder(chapterName: String, chapterId: String): Double {
    val fromName = com.zycomic.app.desktop.ChapterNumber.parse(chapterName)
    if (fromName != null) return fromName
    val fromId = Regex("\\d+").findAll(chapterId).lastOrNull()?.value?.toDoubleOrNull()
    return fromId ?: 1e9
}
