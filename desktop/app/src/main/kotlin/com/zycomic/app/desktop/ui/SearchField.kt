package com.zycomic.app.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp

/**
 * 顶栏搜索框 + 历史建议下拉。
 *
 * 交互：聚焦或输入时弹出最近搜索，点一条直接搜；点「搜索」/「全局」或选中后收起。
 * 单独抽成 composable 是为了能脱开 [com.zycomic.app.desktop.AppState] 做界面测试。
 *
 * 搜索历史只在这里出现：之前浏览/搜索页网格里还铺了一份标签墙，
 * 同一批历史在屏幕上重复两遍，占掉半屏高度。
 */
@Composable
fun SearchFieldWithSuggestions(
    keyword: String,
    onChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onGlobalSearch: (String) -> Unit,
    history: List<String> = emptyList(),
    onPickHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    /** 删除单条历史（下拉里的 ×）。 */
    onRemoveHistory: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    fieldWidth: Int = 240,
    /** 自增即请求聚焦（Ctrl+F）。 */
    focusTick: Int = 0,
    /** 小说模式没有全局搜索，隐藏「全局」按钮。 */
    showGlobal: Boolean = true,
    hint: String = "搜索漫画…",
    /** 搜索框占位文字（漫画/小说不同）。 */
) {
    var expanded by remember { mutableStateOf(false) }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(focusTick) {
        if (focusTick > 0) {
            focusRequester.requestFocus()
            expanded = true
        }
    }

    Row(
        modifier = modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            OutlinedTextField(
                value = keyword,
                onValueChange = {
                    onChange(it)
                    expanded = true
                },
                singleLine = true,
                modifier = Modifier
                    .width(fieldWidth.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { focus -> if (focus.isFocused) expanded = true },
                placeholder = { Text(hint) },
                shape = RoundedCornerShape(10.dp),
            )

            DropdownMenu(
                expanded = expanded && history.isNotEmpty(),
                onDismissRequest = { expanded = false },
                // 高度限死成「5 行历史 + 分隔线 + 清空项」：多出来的历史由菜单自身滚动，
                // 不再把下拉铺到屏幕外（外层 Material3 的滚动容器会接管滚轮）
                modifier = Modifier
                    .width((fieldWidth + 40).dp)
                    .heightIn(max = HISTORY_ROW_HEIGHT * HISTORY_ROWS + 52.dp),
                // 关键：菜单不抢焦点，否则每输入/删除一个字符焦点就被菜单拿走
                properties = androidx.compose.ui.window.PopupProperties(focusable = false),
            ) {
                // 「清空」放在最上面：下拉只有 5 行高，历史多时它会被滚出视野，
                // 放顶部才能始终点得到
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ZyIcon(ZyGlyph.Close, size = 14.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "清空搜索历史（${history.size} 条）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onClearHistory()
                    },
                )
                HorizontalDivider()
                history.forEach { item ->
                    SearchHistoryRow(
                        text = item,
                        onClick = {
                            expanded = false
                            onChange(item)
                            onPickHistory(item)
                        },
                        onRemove = { onRemoveHistory(item) },
                    )
                }
            }
        }

        Button(
            onClick = {
                expanded = false
                onSearch(keyword)
            },
            enabled = keyword.isNotBlank(),
        ) { Text("搜索") }

        if (showGlobal) {
            TextButton(
                onClick = {
                    expanded = false
                    onGlobalSearch(keyword)
                },
                enabled = keyword.isNotBlank(),
            ) { Text("全局", style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** 下拉里最多显示几行历史。 */
private const val HISTORY_ROWS = 5

private val HISTORY_ROW_HEIGHT = 44.dp

/**
 * 一条历史：整行点击=再搜一次，右侧 × 只删除这一条（不触发搜索）。
 *
 * 用固定高度而不是 DropdownMenuItem，才能把「5 行 + 滚动」的高度算准。
 */
@Composable
private fun SearchHistoryRow(
    text: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HISTORY_ROW_HEIGHT)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconAction(
            glyph = ZyGlyph.Close,
            label = "删除这条历史",
            onClick = onRemove,
        )
    }
}

/** 窄窗口用：搜索框占满一行。 */
@Composable
fun SearchFieldFullWidth(
    keyword: String,
    onChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onGlobalSearch: (String) -> Unit,
    history: List<String> = emptyList(),
    onPickHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
) {
    Box(Modifier.fillMaxWidth()) {
        SearchFieldWithSuggestions(
            keyword = keyword,
            onChange = onChange,
            onSearch = onSearch,
            onGlobalSearch = onGlobalSearch,
            history = history,
            onPickHistory = onPickHistory,
            onClearHistory = onClearHistory,
            modifier = Modifier.fillMaxWidth(),
            fieldWidth = 320,
        )
    }
}
