package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.ViewMode
import kotlin.math.roundToInt

/**
 * 统一的显示控制条：网格/列表 + 每排列数（滑块 + 自适应）。
 *
 * 用 FlowRow 而不是 Row：窄窗口（手机比例）时自动换行，
 * 不会把「自适应」「只看更新」这类按钮挤成竖排或被裁掉。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DisplayBar(
    mode: ViewMode,
    columns: Int,
    onModeChange: (ViewMode) -> Unit,
    onColumnsChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showColumns: Boolean = true,
    /** 跟在后面的附加控件（书架用它把排序 chips 并进同一行，省一行高度）。 */
    trailing: (@Composable () -> Unit)? = null,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("显示", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilterChip(
            selected = mode == ViewMode.GRID,
            onClick = { onModeChange(ViewMode.GRID) },
            label = { Text("网格") },
        )
        FilterChip(
            selected = mode == ViewMode.LIST,
            onClick = { onModeChange(ViewMode.LIST) },
            label = { Text("列表") },
        )

        if (showColumns && mode == ViewMode.GRID) {
            val adaptive = columns !in 2..8
            FilterChip(
                selected = adaptive,
                onClick = { onColumnsChange(0) },
                label = { Text("自适应") },
            )
            // 滑块始终显示：自适应时拖动它即可切回固定列数
            Column {
                Slider(
                    value = (if (adaptive) 4 else columns).toFloat().coerceIn(2f, 8f),
                    onValueChange = { onColumnsChange(it.roundToInt().coerceIn(2, 8)) },
                    valueRange = 2f..8f,
                    steps = 5,
                    modifier = Modifier.width(160.dp),
                )
                Text(
                    text = if (adaptive) "自适应（拖滑块固定列数）" else "$columns 列",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 2.dp),
                )
            }
        }
        trailing?.invoke()
    }
}

/** 只要网格/列表切换时用。 */
@Composable
fun ViewModeChips(
    mode: ViewMode,
    onModeChange: (ViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = mode == ViewMode.GRID,
            onClick = { onModeChange(ViewMode.GRID) },
            label = { Text("网格") },
        )
        FilterChip(
            selected = mode == ViewMode.LIST,
            onClick = { onModeChange(ViewMode.LIST) },
            label = { Text("列表") },
        )
    }
}
