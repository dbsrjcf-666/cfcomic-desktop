package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.BrowsePageType
import com.zycomic.app.desktop.BrowsePlatform
import com.zycomic.app.desktop.DEFAULT_BROWSE_TAB_ID
import com.zycomic.app.desktop.defaultBrowseTabName
import kotlinx.coroutines.launch

/** 浏览页顶部的混合标签栏：漫蛙/JM/哔咔/宇总排行混排。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowseTabBar(state: AppState) {
    var showManage by remember { mutableStateOf(false) }
    var showJmJump by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        state.browseTabs.forEach { tab ->
            FilterChip(
                selected = state.activeBrowseTabId == tab.id,
                onClick = { scope.launch { state.selectBrowseTab(tab.id) } },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlatformDot(tab.platform)
                        Spacer(Modifier.width(5.dp))
                        Text(tab.name)
                    }
                },
            )
        }
        IconAction(ZyGlyph.Refresh, label = "刷新当前标签页", onClick = { scope.launch { state.refreshBrowse() } })
        // 多选：与书架/历史同一套 ToolbarButton（之前各页面样式不一样）
        ToolbarButton(
            label = if (state.browseSelectionMode) "退出多选" else "多选",
            onClick = { state.toggleBrowseSelectionMode() },
            selected = state.browseSelectionMode,
            icon = ZyGlyph.Check,
        )
        Box {
            IconAction(ZyGlyph.More, label = "更多（禁漫号 / 本地 / 插件）", onClick = { showMore = true })
            DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                DropdownMenuItem(
                    text = { Text(if (state.browseSelectionMode) "退出多选" else "多选（批量加入书架 / 隐藏 / 下载）") },
                    onClick = {
                        showMore = false
                        state.toggleBrowseSelectionMode()
                    },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(if (state.jmJumpBusy) "禁漫号 / 随机本（请求中）" else "禁漫号 / 随机本") },
                    enabled = !state.jmJumpBusy,
                    onClick = {
                        showMore = false
                        showJmJump = true
                    },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("本地漫画") },
                    onClick = {
                        showMore = false
                        scope.launch { state.switchSource(com.zycomic.app.desktop.ContentSource.LOCAL) }
                    },
                )
                if (state.plugins.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text("插件浏览") },
                        onClick = {
                            showMore = false
                            scope.launch { state.switchSource(com.zycomic.app.desktop.ContentSource.PLUGIN) }
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("管理标签页") },
                    onClick = {
                        showMore = false
                        showManage = true
                    },
                )
            }
        }
    }

    if (showManage) {
        BrowseTabManagerDialog(state) { showManage = false }
    }
    if (showJmJump) {
        JmJumpDialog(state) { showJmJump = false }
    }
}

/**
 * 浏览 / 搜索页的多选操作条（贴在屏幕底部，与书架的多选条同一套样式）。
 *
 * 之前它在标签栏下面（页面顶部），书架却在底部，两个页面的多选用起来不一样。
 */
@Composable
fun BrowseSelectionOverlay(state: AppState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val count = state.browseSelection.size
    SelectionBar(
        count = count,
        total = state.visibleBrowseCount(),
        onSelectAll = { state.selectAllBrowse() },
        onCancel = { state.toggleBrowseSelectionMode() },
        modifier = modifier,
    ) {
        Button(
            enabled = count > 0,
            onClick = { state.addBrowseSelectionToShelf() },
        ) { Text("加入书架") }
        ToolbarButton(
            label = if (state.browseBatchBusy) "下载中…" else "批量下载",
            onClick = { scope.launch { state.downloadBrowseSelection() } },
            enabled = count > 0 && !state.browseBatchBusy,
            icon = ZyGlyph.Download,
        )
        ToolbarButton(
            label = "隐藏",
            onClick = { state.hideBrowseSelection() },
            enabled = count > 0,
            icon = ZyGlyph.Star,
        )
        if (state.browseBatchStatus.isNotBlank()) {
            Text(
                state.browseBatchStatus,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun BrowseTabManagerDialog(state: AppState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var renamingId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var addType by remember { mutableStateOf(BrowsePageType.MANWA_CLASSES) }
    var addName by remember { mutableStateOf(defaultBrowseTabName(addType)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("浏览标签页") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "↑/↓ 调整顺序；每个标签会记住自己的筛选。默认的「漫蛙 · 一般向」不能删除。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.browseTabs.forEachIndexed { index, tab ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PlatformDot(tab.platform)
                        if (renamingId == tab.id) {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                state.renameBrowseTab(tab.id, renameText)
                                renamingId = null
                            }) { Text("保存") }
                            TextButton(onClick = { renamingId = null }) { Text("取消") }
                        } else {
                            Column(Modifier.weight(1f)) {
                                Text(tab.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    pageTypeLabel(tab.pageType),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                enabled = index > 0,
                                onClick = { state.moveBrowseTab(tab.id, -1) },
                            ) { Text("↑") }
                            TextButton(
                                enabled = index < state.browseTabs.lastIndex,
                                onClick = { state.moveBrowseTab(tab.id, 1) },
                            ) { Text("↓") }
                            TextButton(onClick = {
                                renamingId = tab.id
                                renameText = tab.name
                            }) { Text("改名") }
                            TextButton(
                                enabled = tab.id != DEFAULT_BROWSE_TAB_ID && state.browseTabs.size > 1,
                                onClick = { scope.launch { state.deleteBrowseTab(tab.id) } },
                            ) {
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("新增标签页", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BrowsePageType.entries.forEach { type ->
                        FilterChip(
                            selected = addType == type,
                            onClick = {
                                addType = type
                                addName = defaultBrowseTabName(type)
                            },
                            label = { Text(pageTypeLabel(type)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = addName,
                    onValueChange = { addName = it },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = addName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            state.addBrowseTab(addType, addName)
                            onDismiss()
                        }
                    },
                ) { Text("添加并切换") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun PlatformDot(platform: BrowsePlatform) {
    Box(
        Modifier
            .size(8.dp)
            .background(browsePlatformColor(platform), CircleShape),
    )
}

private fun pageTypeLabel(type: BrowsePageType): String = when (type) {
    BrowsePageType.YUZONG_RANK -> "宇总排行"
    BrowsePageType.MANWA_CLASSES -> "漫蛙 · 分类"
    BrowsePageType.MANWA_RANK -> "漫蛙 · 排行榜"
    BrowsePageType.JM_PROMOTE -> "JM · 推荐"
    BrowsePageType.JM_CATEGORY -> "JM · 分类"
    BrowsePageType.JM_SERIALIZATION -> "JM · 连载"
    BrowsePageType.JM_WEEK -> "JM · 周更"
    BrowsePageType.PICACG_RANK -> "哔咔 · 排行榜"
    BrowsePageType.PICACG_CATEGORY -> "哔咔 · 分类"
}
