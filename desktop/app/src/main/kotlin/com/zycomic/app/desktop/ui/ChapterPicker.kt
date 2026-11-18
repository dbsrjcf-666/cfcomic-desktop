package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zycomic.app.data.dto.Chapter

/**
 * 阅读器内的章节目录。
 *
 * 纯数据驱动（不自己取数），便于单独做界面测试。
 *
 * @param currentChapterId 当前正在读的章节，用于高亮
 */
@Composable
fun ChapterPickerDialog(
    chapters: List<Chapter>,
    currentChapterId: String,
    onSelect: (Chapter) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        ChapterPickerContent(
            chapters = chapters,
            currentChapterId = currentChapterId,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )
    }
}

/**
 * 目录的内容部分。
 *
 * 之所以从 [ChapterPickerDialog] 里拆出来：Compose Desktop 的 `Dialog` 是独立窗口，
 * 界面测试拿不到里面的节点；拆成普通 composable 后可以直接渲染并断言。
 */
@Composable
fun ChapterPickerContent(
    chapters: List<Chapter>,
    currentChapterId: String,
    onSelect: (Chapter) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        ) {
            Column(Modifier.padding(vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "目录 · ${chapters.size} 章",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }

                if (chapters.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("章节加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                        items(chapters, key = { it.id }) { chapter ->
                            ChapterPickerRow(
                                chapter = chapter,
                                current = chapter.id == currentChapterId,
                                onClick = { onSelect(chapter) },
                            )
                        }
                    }
                }
            }
        }
}

@Composable
private fun ChapterPickerRow(chapter: Chapter, current: Boolean, onClick: () -> Unit) {
    val background = if (current) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = chapter.name.ifBlank { "第 ${chapter.sort} 话" },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (chapter.readed == 1) {
            Text(
                text = "已读",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (current) {
            Text(
                text = "当前",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
