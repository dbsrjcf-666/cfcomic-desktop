package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
                modifier = Modifier.width(fieldWidth.dp),
                // 关键：菜单不抢焦点，否则每输入/删除一个字符焦点就被菜单拿走
                properties = androidx.compose.ui.window.PopupProperties(focusable = false),
            ) {
                history.take(10).forEach { item ->
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    item,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                // 单条删除：只移除这一条，不触发搜索
                                TextButton(onClick = { onRemoveHistory(item) }) {
                                    Text("×", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        },
                        onClick = {
                            expanded = false
                            onChange(item)
                            onPickHistory(item)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        Text(
                            "清空搜索历史",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = {
                        expanded = false
                        onClearHistory()
                    },
                )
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
