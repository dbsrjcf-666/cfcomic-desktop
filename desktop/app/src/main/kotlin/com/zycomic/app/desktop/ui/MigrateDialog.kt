package com.zycomic.app.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.SearchHit

/**
 * 换源对话框内容（纯数据驱动，方便单独测试）。
 *
 * 交互：先选目标源 → 搜索框自动用当前标题做关键词 → 从候选里选一个完成迁移。
 */
@Composable
fun MigrateContent(
    title: String,
    target: ContentSource?,
    searching: Boolean,
    candidates: List<SearchHit>,
    onPickSource: (ContentSource) -> Unit,
    onPickCandidate: (SearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.width(520.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("换源：$title", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ContentSource.MANWA to "漫蛙",
                    ContentSource.JM to "JM",
                    ContentSource.PICACG to "哔咔",
                ).forEach { (source, label) ->
                    FilterChip(
                        selected = target == source,
                        onClick = { onPickSource(source) },
                        label = { Text(label) },
                    )
                }
            }

            when {
                searching -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.width(18.dp))
                    Text("正在搜索候选…", style = MaterialTheme.typography.bodySmall)
                }
                target == null -> Text(
                    "先选一个目标源；会用当前标题作为关键词去搜。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                candidates.isEmpty() -> Text(
                    "没有找到候选。可以先用搜索页找到目标源里的同一本书。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(candidates, key = { it.key }) { hit ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickCandidate(hit) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = hit.manga.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = hit.manga.author.ifBlank { "—" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss) { Text("取消") }
                Text(
                    "迁移后阅读进度会重置（两边章节 id 不通用）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 带 Dialog 外壳的版本。 */
@Composable
fun MigrateDialog(
    title: String,
    target: ContentSource?,
    searching: Boolean,
    candidates: List<SearchHit>,
    onPickSource: (ContentSource) -> Unit,
    onPickCandidate: (SearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        MigrateContent(title, target, searching, candidates, onPickSource, onPickCandidate, onDismiss)
    }
}
