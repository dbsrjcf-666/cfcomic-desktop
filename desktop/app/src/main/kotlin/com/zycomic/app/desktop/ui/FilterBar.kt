package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 浏览页筛选条。
 *
 * 之前把源切换 + 6~8 行标签全部平铺在列表头上，1000px 高的窗口里第一张封面被挤到屏幕外
 * （实测要滚 900+ px 才看到内容）。现在默认折叠成一行摘要，点「筛选」才展开。
 */
@Composable
fun FilterBar(
    chipRows: List<ChipRow>,
    sourceOptions: List<Pair<String, String>>,
    selectedSource: String,
    onSelectSource: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (chipRows.isEmpty() && sourceOptions.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val summary = filterSummary(chipRows)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 摘要用 weight 而不是固定最大宽度：窄窗口（手机比例）里跟着按钮一起收缩省略，不会撑出屏幕
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ToolbarButton(
                label = if (expanded) "收起" else "筛选",
                onClick = { expanded = !expanded },
                selected = expanded,
                icon = if (expanded) ZyGlyph.ChevronUp else ZyGlyph.Filter,
            )
            Text(
                text = summary.ifBlank { "全部" },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!expanded) return@Column

        if (sourceOptions.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sourceOptions.forEach { (key, label) ->
                    AssistChip(
                        onClick = { if (selectedSource != key) onSelectSource(key) },
                        label = { Text(label) },
                        leadingIcon = if (selectedSource == key) {
                            { ZyIcon(ZyGlyph.Check, size = 14.dp) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        chipRows.forEach { row ->
            // 换行而不是横向滚动：桌面端鼠标滚轮滚不动横向列表，
            // 用户会以为标签只有看到的那几个。
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.options.forEach { (key, label) ->
                    val multi = row.multi
                    if (multi != null) {
                        FilterChip(
                            selected = key in multi,
                            onClick = { row.onToggle?.invoke(key) },
                            label = { Text(label) },
                        )
                    } else {
                        FilterChip(
                            selected = row.selected == key,
                            onClick = { row.onSelect(key) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }
}

/** 已生效的筛选项，拼成一行摘要。 */
private fun filterSummary(rows: List<ChipRow>): String {
    val parts = buildList {
        rows.forEach { row ->
            val multi = row.multi
            if (multi != null) {
                val labels = multi.mapNotNull { key -> row.options.firstOrNull { it.first == key }?.second }
                if (labels.isNotEmpty()) add(labels.take(3).joinToString("/") + if (labels.size > 3) " 等${labels.size}项" else "")
            } else if (row.selected.isNotBlank()) {
                val label = row.options.firstOrNull { it.first == row.selected }?.second ?: return@forEach
                // 「全部」这类默认项不占摘要，避免一行全是废话
                if (label != "全部" && label != "不限") add(label)
            }
        }
    }
    return parts.joinToString(" · ")
}
