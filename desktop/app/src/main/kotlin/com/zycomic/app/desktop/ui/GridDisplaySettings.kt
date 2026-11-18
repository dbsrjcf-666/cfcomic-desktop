package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.desktop.ViewMode

/**
 * 设置页的「显示」：与浏览/搜索/全局搜索/历史/书架共用同一套控制条。
 *
 * 之前这里和页面上的工具条各有一套列数按钮，功能重复；现在统一走 [DisplayBar]。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GridDisplaySettings(
    viewMode: ViewMode,
    columns: Int,
    titlePlace: GridTitlePlace,
    titleFull: Boolean,
    onViewMode: (ViewMode) -> Unit,
    onColumns: (Int) -> Unit,
    onTitlePlace: (GridTitlePlace) -> Unit,
    onTitleFull: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DisplayBar(
            mode = viewMode,
            columns = columns,
            onModeChange = onViewMode,
            onColumnsChange = onColumns,
        )
        Text(
            "「自适应」会随窗口宽度自动增减列数；拖动滑块可固定 2~8 列。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SettingLabel("书名位置")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = titlePlace == GridTitlePlace.BELOW,
                onClick = { onTitlePlace(GridTitlePlace.BELOW) },
                label = { Text("封面下方") },
            )
            FilterChip(
                selected = titlePlace == GridTitlePlace.OVERLAY,
                onClick = { onTitlePlace(GridTitlePlace.OVERLAY) },
                label = { Text("压在封面上") },
            )
            FilterChip(
                selected = titlePlace == GridTitlePlace.HIDDEN,
                onClick = { onTitlePlace(GridTitlePlace.HIDDEN) },
                label = { Text("不显示") },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Switch(checked = titleFull, onCheckedChange = onTitleFull, enabled = titlePlace != GridTitlePlace.HIDDEN)
            Column {
                Text("书名完整显示", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = if (titleFull) "不截断，长标题换行显示" else "最多两行，超出用省略号",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}
