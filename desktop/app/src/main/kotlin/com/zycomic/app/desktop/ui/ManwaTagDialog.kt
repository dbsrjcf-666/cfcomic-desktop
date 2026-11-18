package com.zycomic.app.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zycomic.app.net.ManwaTags

/**
 * 「更多标签」面板：全量标签 + 搜索 + 多选。
 *
 * 布局要点：标签用 [FlowRow] 自动换行并放进可滚动列，右侧常驻滚动条。
 * 之前用固定高度网格，用户以为只有可见的那十几项（桌面端没有触摸滑动的手感）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManwaTagDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    // 保留选择顺序：先选的排在前面，和接口参数一致
    var selected by remember { mutableStateOf(initial.toList()) }
    var keyword by remember { mutableStateOf("") }

    val shown = remember(keyword) { ManwaTags.search(keyword) }
    val scroll = rememberScrollState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.width(540.dp).heightIn(min = 420.dp, max = 680.dp),
        ) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("选择标签（可多选）", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (selected.isEmpty()) {
                        "未选择（不限标签）· 共 ${ManwaTags.ALL.size} 个标签"
                    } else {
                        "已选 ${selected.size} 个 · 共 ${ManwaTags.ALL.size} 个标签"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    label = { Text("搜索标签（当前显示 ${shown.size} 个）") },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (selected.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        selected.forEach { tag ->
                            AssistChip(
                                onClick = { selected = selected - tag },
                                label = { Text("$tag ×") },
                            )
                        }
                    }
                }

                // 可滚动区域 + 常驻滚动条，明确告诉用户"下面还有"
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(end = 14.dp),
                    ) {
                        if (shown.isEmpty()) {
                            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                                Text("没有匹配的标签", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                shown.forEach { tag ->
                                    FilterChip(
                                        selected = selected.contains(tag),
                                        onClick = {
                                            selected = if (selected.contains(tag)) selected - tag else selected + tag
                                        },
                                        label = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                            }
                        }
                    }
                    VerticalScrollbar(
                        adapter = rememberScrollbarAdapter(scroll),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { selected = emptyList() }) { Text("清空") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = { onConfirm(selected) }) { Text("确定") }
                }
            }
        }
    }
}
