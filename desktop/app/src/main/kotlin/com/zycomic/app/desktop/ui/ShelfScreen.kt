package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.width
import androidx.compose.ui.window.Dialog
import com.zycomic.app.storage.ShelfCategory
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import com.zycomic.app.desktop.ShelfSort
import com.zycomic.app.desktop.ShelfDisplay
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.storage.ShelfItem

/**
 * 书架 / 继续阅读。
 *
 * 顶部是"继续阅读"（按最近阅读时间排，含未收藏的历史），下面是书架本体。
 * 数据来自 [com.zycomic.app.storage.LibraryStore]，落盘在 `%APPDATA%\ZYComic\library.json`。
 */
@Composable
fun ShelfScreen(
    state: AppState,
    onResume: (ShelfItem) -> Unit,
    onCreateCategory: (String) -> Unit = {},
    onSelectCategory: (Long?) -> Unit = {},
    onAssignCategory: (String, Long) -> Unit = { _, _ -> },
    onDeleteCategory: (Long) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onAssignCategoryMany: (List<String>, Long) -> Unit = { _, _ -> },
    onMarkReadMany: (List<String>) -> Unit = {},
    onRemoveMany: (List<String>) -> Unit = {},
) {
    // 只显示已加入书架的条目；仅仅“看过”的记录留在历史页，不混进书架
    // 小说模式不再单独显示「继续阅读」：书架本身已按最近阅读排，避免同一本书出现两次
    // 书架页只展示书架；阅读历史在「历史」页
    val recent = emptyList<com.zycomic.app.storage.ShelfItem>()
    val shelf = state.shelfItemsForMode
    var assigning by remember { mutableStateOf<ShelfItem?>(null) }
    var creatingCategory by remember { mutableStateOf(false) }
    // 多选批量操作 + 高级筛选
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var keyword by remember { mutableStateOf("") }
    var onlyUpdated by remember { mutableStateOf(false) }
    var bulkCategoryOpen by remember { mutableStateOf(false) }
    // 来源筛选：null = 全部
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    // 切换漫画/小说书架时清掉来源筛选，否则会显示 0 本
    androidx.compose.runtime.LaunchedEffect(state.shelfMode) { sourceFilter = null }

    // 漫画模式和小说模式共用同一张书架表，但各自只看自己那一半
    val modeShelf = shelf.filter { item ->
        val isNovel = item.source.startsWith("novel", ignoreCase = true)
        if (state.shelfMode == com.zycomic.app.desktop.AppMode.NOVEL) isNovel else !isNovel
    }
    val visibleShelf = modeShelf.filter { item ->
        (keyword.isBlank() || item.title.contains(keyword, ignoreCase = true) ||
            item.author.contains(keyword, ignoreCase = true)) &&
            (!onlyUpdated || state.updatedManga.contains(item.mangaId)) &&
            (sourceFilter == null ||
                if (sourceFilter == "novel") item.source.startsWith("novel", ignoreCase = true)
                else item.source.equals(sourceFilter, ignoreCase = true))
    }

    if (recent.isEmpty() && shelf.isEmpty() && state.categories.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("书架还是空的", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "在漫画详情页点「加入书架」，或直接开始阅读，进度会自动记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    // 统一用全局视图模式（设置/浏览/搜索/历史/书架共用一套）
    val gridMode = state.viewMode == com.zycomic.app.desktop.ViewMode.GRID
    val shelfGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    Box(Modifier.fillMaxSize()) {
    GridScrollBar(shelfGridState)
    LazyVerticalGrid(
        state = shelfGridState,
        columns = GridCells.Fixed(if (gridMode) (state.gridColumns.takeIf { it in 1..12 } ?: 5) else 1),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            CategoryBar(
                state = state,
                onSelect = onSelectCategory,
                onCreate = { creatingCategory = true },
                onDelete = onDeleteCategory,
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) { SortBar(state = state) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth()) {
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onCheckUpdates, enabled = !state.updateChecking) {
                    Text(if (state.updateChecking) "检查中…" else "检查更新")
                }
                OutlinedButton(onClick = {
                    selectMode = !selectMode
                    if (!selectMode) selected = emptySet()
                }) { Text(if (selectMode) "退出多选" else "多选") }
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    label = { Text("筛选书名/作者") },
                )
                androidx.compose.material3.FilterChip(
                    selected = onlyUpdated,
                    onClick = { onlyUpdated = !onlyUpdated },
                    label = { Text("只看更新") },
                )
            }
            // 来源筛选
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "来源",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(
                    null to "全部来源",
                    "manwa" to "漫蛙",
                    "jm" to "JM",
                    "picacg" to "哔咔",
                    "local" to "本地",
                    "plugin" to "插件",
                    "novel" to "小说",
                ).forEach { (value, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = sourceFilter == value,
                        onClick = { sourceFilter = value },
                        label = { Text(label) },
                    )
                }
                if (state.updateSummary.isNotBlank()) {
                    Text(
                        text = state.updateSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
        }


        if (visibleShelf.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(
                    "书架 · ${visibleShelf.size} 本" + if (selectMode) "（已选 ${selected.size}）" else "",
                )
            }
            gridItems(visibleShelf, key = { "shelf-${it.mangaId}" }) { item ->
                val isSelected = item.mangaId in selected
                if (gridMode) {
                    ShelfCard(
                        item = item,
                        onOpen = {
                            if (selectMode) {
                                selected = if (isSelected) selected - item.mangaId else selected + item.mangaId
                            } else {
                                onResume(item)
                            }
                        },
                        onAssign = { assigning = item },
                        selected = isSelected,
                        selectMode = selectMode,
                    )
                } else {
                    ShelfRow(
                        item = item,
                        onOpen = {
                            if (selectMode) {
                                selected = if (isSelected) selected - item.mangaId else selected + item.mangaId
                            } else {
                                onResume(item)
                            }
                        },
                        selected = isSelected,
                        selectMode = selectMode,
                        onRemove = { state.removeFromShelf(item.mangaId) },
                        onAssign = { assigning = item },
                        categoryName = state.categories.firstOrNull { it.id == item.categoryId }?.name,
                        hasUpdate = state.updatedManga.contains(item.mangaId),
                    )
                }
            }
        }
    }
    if (selectMode) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("已选 ${selected.size} 本", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = {
                    selected = if (selected.size == visibleShelf.size) emptySet() else visibleShelf.map { it.mangaId }.toSet()
                }) { Text("全选/取消") }
                Box {
                    OutlinedButton(enabled = selected.isNotEmpty(), onClick = { bulkCategoryOpen = true }) { Text("加分类") }
                    DropdownMenu(expanded = bulkCategoryOpen, onDismissRequest = { bulkCategoryOpen = false }) {
                        DropdownMenuItem(text = { Text("未分类") }, onClick = {
                            bulkCategoryOpen = false
                            onAssignCategoryMany(selected.toList(), 0L)
                            selected = emptySet()
                        })
                        state.categories.forEach { category ->
                            DropdownMenuItem(text = { Text(category.name) }, onClick = {
                                bulkCategoryOpen = false
                                onAssignCategoryMany(selected.toList(), category.id)
                                selected = emptySet()
                            })
                        }
                    }
                }
                OutlinedButton(enabled = selected.isNotEmpty(), onClick = {
                    onMarkReadMany(selected.toList())
                    selected = emptySet()
                }) { Text("标记已读") }
                OutlinedButton(enabled = selected.isNotEmpty(), onClick = {
                    onRemoveMany(selected.toList())
                    selected = emptySet()
                }) { Text("移出书架") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { selectMode = false; selected = emptySet() }) { Text("取消") }
            }
        }
    }

    }


    assigning?.let { item ->
        AssignCategoryDialog(
            item = item,
            categories = state.categories,
            onPick = { id ->
                onAssignCategory(item.mangaId, id)
                assigning = null
            },
            onDismiss = { assigning = null },
        )
    }

    if (creatingCategory) {
        NewCategoryDialog(
            onConfirm = { name ->
                onCreateCategory(name)
                creatingCategory = false
            },
            onDismiss = { creatingCategory = false },
        )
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
private fun ShelfRow(
    item: ShelfItem,
    onOpen: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onAssign: (() -> Unit)? = null,
    categoryName: String? = null,
    hasUpdate: Boolean = false,
    selected: Boolean = false,
    selectMode: Boolean = false,
) {
    val cover = rememberRemoteImage(item.coverUrl.takeIf { it.isNotBlank() })

    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 76.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    // 小说封面常被源站防盗链挡住：用书名首字当占位，别显示黑块
                    Text(
                        text = item.title.take(1).ifBlank { "书" },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title.ifBlank { "（未命名）" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))

                val subtitle = when {
                    item.lastChapterName.isNotBlank() && item.lastPageTotal > 0 ->
                        "${item.lastChapterName} · 第 ${item.lastPage + 1}/${item.lastPageTotal} 页"
                    item.lastChapterName.isNotBlank() -> item.lastChapterName
                    else -> "尚未开始阅读"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (item.lastPageTotal > 1) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (item.lastPage + 1).toFloat() / item.lastPageTotal },
                        modifier = Modifier.fillMaxWidth(0.6f).height(3.dp),
                    )
                }
            }

            if (hasUpdate) {
                Text(
                    text = "有新章节",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
            if (categoryName != null) {
                Text(
                    text = categoryName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
            if (onAssign != null) {
                TextButton(onClick = onAssign) { Text("归类", style = MaterialTheme.typography.labelSmall) }
            }
            if (onRemove != null) {
                TextButton(onClick = onRemove) { Text("移出", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}
@Composable
private fun CategoryBar(
    state: AppState,
    onSelect: (Long?) -> Unit,
    onCreate: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = state.selectedCategory == null,
            onClick = { onSelect(null) },
            label = { Text("全部") },
        )
        FilterChip(
            selected = state.selectedCategory == 0L,
            onClick = { onSelect(0L) },
            label = { Text("未分类") },
        )
        state.categories.forEach { category ->
            FilterChip(
                selected = state.selectedCategory == category.id,
                onClick = { onSelect(category.id) },
                label = { Text(category.name) },
            )
        }
        val selected = state.selectedCategory
        if (selected != null && selected != 0L) {
            TextButton(onClick = { onDelete(selected) }) {
                Text("删除当前分类", style = MaterialTheme.typography.labelSmall)
            }
        }
        TextButton(onClick = onCreate) { Text("+ 新建分类") }
    }
}

@Composable
private fun AssignCategoryDialog(
    item: ShelfItem,
    categories: List<ShelfCategory>,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(360.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("归类：${item.title.ifBlank { item.mangaId }}", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { onPick(0) }) { Text("未分类") }
                categories.forEach { category ->
                    TextButton(onClick = { onPick(category.id) }) { Text(category.name) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    }
}

@Composable
private fun NewCategoryDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(360.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("新建分类", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { if (name.isNotBlank()) onConfirm(name) }, enabled = name.isNotBlank()) { Text("创建") }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        }
    }
}
@Composable
private fun SortBar(state: AppState) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            ShelfSort.ADDED to "加入时间",
            ShelfSort.LAST_READ to "最近阅读",
            ShelfSort.TITLE to "标题",
        ).forEach { (mode, label) ->
            FilterChip(
                selected = state.shelfSort == mode,
                onClick = { state.switchShelfSort(mode) },
                label = { Text(label) },
            )
        }
        DisplayBar(
            mode = state.viewMode,
            columns = state.gridColumns,
            onModeChange = { state.switchViewMode(it) },
            onColumnsChange = { state.switchGridColumns(it) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ShelfCard(
    item: ShelfItem,
    onOpen: () -> Unit,
    onAssign: (() -> Unit)? = null,
    selected: Boolean = false,
    selectMode: Boolean = false,
) {
    val cover = rememberRemoteImage(item.coverUrl.takeIf { it.isNotBlank() })
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // 用比例而不是固定高度：改列数时封面宽高同步变化，不会被裁成一条
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    Image(bitmap = cover, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Text(
                        text = item.title.take(1).ifBlank { "书" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = sourceLabel(item.source),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.title.ifBlank { "（未命名）" },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.lastChapterName.isNotBlank()) {
                val progressText = if (item.source.startsWith("novel", ignoreCase = true) && item.lastPageTotal > 0) {
                    "已读 ${item.lastPage.coerceIn(0, 100)}%"
                } else {
                    item.lastChapterName
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onAssign != null) {
                TextButton(onClick = onAssign, contentPadding = PaddingValues(0.dp)) {
                    Text("归类", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}