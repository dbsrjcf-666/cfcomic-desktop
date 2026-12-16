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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.download.ChapterMeta
import com.zycomic.app.download.DownloadState
import com.zycomic.app.download.DownloadTask

/**
 * 下载页：进行中的任务 + 已下载章节。
 *
 * 下载状态来自 [com.zycomic.app.download.DownloadManager] 的 StateFlow（只在内存里），
 * 已下载列表来自扫描磁盘，所以重启后仍然能看到已下载的章节。
 */
@Composable
fun DownloadsScreen(state: AppState, onOpen: (ChapterMeta) -> Unit, onRetry: (DownloadTask) -> Unit) {
    val tasks by state.downloads.tasks.collectAsState()

    // 任务列表变化时重扫磁盘，拿到最新的"已完成"集合
    val completed = remember(tasks) { state.downloads.downloadedChapters() }

    Column(Modifier.fillMaxSize()) {
        // 并发设置：同时下几章
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("同时下载", style = MaterialTheme.typography.labelMedium)
            listOf(1, 2, 3, 4, 6, 8).forEach { value ->
                androidx.compose.material3.FilterChip(
                    selected = state.downloadConcurrency == value,
                    onClick = { state.switchDownloadConcurrency(value) },
                    label = { Text("$value 章") },
                )
            }
            Text(
                text = "当前 ${state.downloadConcurrency} 章并行",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.downloads.paused) {
                ToolbarButton(label = "继续队列", onClick = { state.downloads.resumeQueue() })
            } else {
                ToolbarButton(label = "暂停队列", onClick = { state.downloads.pauseQueue() })
            }
            ToolbarButton(
                label = "全部重试",
                onClick = {
                    val n = state.downloads.retryAllFailed()
                    state.showNotice(if (n > 0) "已重试 $n 个失败任务" else "没有失败的任务")
                },
            )
            ToolbarButton(label = "清空已完成", onClick = { state.downloads.clearFinished() }, danger = true)
            Text(
                text = if (state.downloads.paused) "队列已暂停" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DownloadsBody(state, onOpen, onRetry, tasks, completed)
    }
}

@Composable
private fun DownloadsBody(
    state: AppState,
    onOpen: (ChapterMeta) -> Unit,
    onRetry: (DownloadTask) -> Unit,
    tasks: List<DownloadTask>,
    completed: List<ChapterMeta>,
) {
    if (tasks.isEmpty() && completed.isEmpty()) {
        EmptyState(
            title = "还没有下载",
            hint = "在漫画详情页点章节右侧的「下载」，下载完成后可离线阅读。",
            glyph = ZyGlyph.Download,
        )
        return
    }

    // 按漫画分组：key 用 mangaId，标题用 meta 里的书名（旧的下载记录可能没有，用库里查）
    val taskGroups = tasks.groupBy { it.mangaId }
        .mapValues { (_, list) -> list.sortedWith(compareBy({ chapterOrder(it.chapterName, it.chapterId) }, { it.chapterId })) }
    val doneGroups = completed.groupBy { it.mangaId }
        .mapValues { (_, list) -> list.sortedWith(compareBy({ chapterOrder(it.chapterName, it.chapterId) }, { it.chapterId })) }
    fun titleOf(mangaId: String, fallback: String): String =
        fallback.ifBlank { state.mangaTitleOf(mangaId) }.ifBlank { "未知漫画" }

    // 已下载按书折叠：默认收起，点书名那行展开（或直接「离线阅读」一键打开第一章）
    var expandedBooks by remember { mutableStateOf(emptySet<String>()) }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    ScrollableLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PagePadding,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (tasks.isNotEmpty()) {
            item { SectionHeader("进行中 · ${tasks.size} 章 / ${taskGroups.size} 本") }
            taskGroups.forEach { (mangaId, group) ->
                item(key = "tg-$mangaId") {
                    val doneChapters = group.count { it.state == com.zycomic.app.download.DownloadState.DONE }
                    val progress = if (group.isEmpty()) 0f else group.map { it.progress }.average().toFloat()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = titleOf(mangaId, group.first().mangaTitle),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "$doneChapters/${group.size} 章",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                items(group, key = { "task-${it.chapterId}" }) { task ->
                    TaskRow(
                        task = task,
                        onCancel = { state.downloads.cancel(task.chapterId) },
                        onRetry = { onRetry(task) },
                    )
                }
            }
        }

        if (completed.isNotEmpty()) {
            val totalBytes = completed.sumOf { it.bytes }
            item { SectionHeader("已下载 · ${completed.size} 章 · ${formatSize(totalBytes)}") }
            doneGroups.forEach { (mangaId, group) ->
                val expanded = mangaId in expandedBooks
                item(key = "dg-$mangaId") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = titleOf(mangaId, group.first().mangaTitle),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${group.size} 章 · ${formatSize(group.sumOf { it.bytes })}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            ToolbarButton(
                                label = "离线阅读",
                                onClick = { onOpen(group.first()) },
                                icon = ZyGlyph.Download,
                                modifier = Modifier.testTag("download-book-read-$mangaId"),
                            )
                            ToolbarButton(
                                label = if (expanded) "收起" else "展开 ${group.size} 章",
                                onClick = {
                                    expandedBooks = if (expanded) expandedBooks - mangaId else expandedBooks + mangaId
                                },
                                selected = expanded,
                                icon = if (expanded) ZyGlyph.ChevronUp else ZyGlyph.ChevronDown,
                            )
                        }
                    }
                }
                if (expanded) {
                    items(group, key = { "done-${it.mangaId}-${it.chapterId}" }) { meta ->
                        CompletedRow(
                            meta = meta,
                            onOpen = { onOpen(meta) },
                            onDelete = { state.downloads.deleteDownload(meta.mangaId, meta.chapterId) },
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
    )
}

@Composable
private fun TaskRow(task: DownloadTask, onCancel: () -> Unit, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = task.chapterName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val label = when (task.state) {
                    DownloadState.QUEUED -> "排队中 · ${task.done}/${task.total}"
                    DownloadState.RUNNING -> "下载中 ${task.done}/${task.total} · ${formatSize(task.bytes)}"
                    DownloadState.DONE -> "已完成 · ${formatSize(task.bytes)}"
                    DownloadState.FAILED -> "失败：${task.error ?: "未知错误"}"
                    DownloadState.CANCELED -> "已取消"
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (task.state == DownloadState.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (task.state == DownloadState.QUEUED || task.state == DownloadState.RUNNING) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { task.progress },
                        modifier = Modifier.fillMaxWidth(0.7f).height(3.dp),
                    )
                }
            }

            when (task.state) {
                DownloadState.QUEUED, DownloadState.RUNNING -> TextButton(onClick = onCancel) { Text("取消") }
                DownloadState.FAILED -> TextButton(onClick = onRetry) { Text("重试") }
                else -> Unit
            }
        }
    }
}

@Composable
private fun CompletedRow(meta: ChapterMeta, onOpen: () -> Unit, onDelete: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = meta.chapterName.ifBlank { meta.chapterId },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${meta.pageCount} 页 · ${formatSize(meta.bytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onOpen) { Text("离线阅读") }
            TextButton(onClick = onDelete) { Text("删除") }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes > 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / 1024.0 / 1024 / 1024)
    bytes > 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    bytes > 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
