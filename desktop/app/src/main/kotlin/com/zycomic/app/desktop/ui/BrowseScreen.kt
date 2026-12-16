package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.onClick
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.reader.ChapterUrls

/** 列表为空时「加载中 / 空态」占位区高度：两态一致，切换时不会跳动。 */
private val StateAreaHeight = 180.dp

/**
 * 漫画网格。排行榜和搜索结果共用。
 *
 * 宽屏自适应列数（150dp 起），比手机端单列更适合桌面；封面按 3:4 占位，避免图片加载时布局跳动。
 * 底部有"加载更多"（分页），到最后一页自动隐藏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowseScreen(
    mangas: List<Manga>,
    onOpen: (Manga) -> Unit,
    loadingMore: Boolean = false,
    /** 首屏加载中：列表为空时显示进度而不是「没有内容」（切分类/切源时最明显）。 */
    loading: Boolean = false,
    /** 多选模式：点卡片是「选中」而不是「打开」。 */
    selectionMode: Boolean = false,
    selected: Set<String> = emptySet(),
    hasMore: Boolean = true,
    onLoadMore: (() -> Unit)? = null,
    emptyHint: String = "没有内容",
    chipRows: List<ChipRow> = emptyList(),
    headerText: String? = null,
    /** 源切换条（浏览页专用）：key 是源标签，value 是显示名。 */
    sourceOptions: List<Pair<String, String>> = emptyList(),
    selectedSource: String = "",
    onSelectSource: (String) -> Unit = {},
    /** 每排几个；0 = 按窗口宽度自适应。 */
    columns: Int = 0,
    /** 书名显示位置。 */
    titlePlace: GridTitlePlace = GridTitlePlace.BELOW,
    /** 书名是否完整显示。 */
    titleFull: Boolean = false,
    /** 网格 / 列表。 */
    viewMode: com.zycomic.app.desktop.ViewMode = com.zycomic.app.desktop.ViewMode.GRID,
    onViewModeChange: (com.zycomic.app.desktop.ViewMode) -> Unit = {},
    /** 每排列数（0 = 自适应）。传 null 表示这个页面不显示列数控件。 */
    onColumnsChange: ((Int) -> Unit)? = null,
    /** 右键菜单「加入书架」；null 表示不显示该项。 */
    onAddToShelf: ((Manga) -> Unit)? = null,
    /** 右键菜单里追加的条目（如「隐藏 / 取消隐藏」）。 */
    extraMenu: (Manga) -> List<CardMenuItem> = { emptyList() },
    /** 被书架「隐藏」的漫画：封面与书名换成占位、菜单只留「解锁」。 */
    maskedIds: Set<String> = emptySet(),
    /** 封面右上角的角标（全局搜索/搜索页用来标来源）；空串表示不显示。 */
    badge: String = "",
    /** 来源角标颜色；null 用默认深色底。 */
    badgeColor: Color? = null,
    /** 搜索页工具区的多选入口；null 表示不显示。 */
    selectionToggle: (() -> Unit)? = null,
    /** 空态的副标题（统一 EmptyState 的 hint）。 */
    emptySubHint: String? = null,
    /** 是否显示「加载更多」；搜索页按未过滤的 results 传入，过滤后为空仍可继续加载。 */
    showLoadMore: Boolean = mangas.isNotEmpty(),
    /** 筛选条容器修饰（搜索页挂 testTag）。 */
    filterBarModifier: Modifier = Modifier,
    /** 加载态文案；null 用默认「加载中…」。 */
    loadingText: String? = null,
    /** 列表滚动位置：切走再回来恢复（AppState 里按 key 存）。 */
    initialScroll: Int = 0,
    onScroll: (Int) -> Unit = {},
) {
    // 注意：源切换条也算内容——列表为空时仍要渲染，否则切到空源后连切回去的入口都没了
    if (mangas.isEmpty() && chipRows.isEmpty() && sourceOptions.isEmpty()) {
        EmptyState(title = emptyHint, hint = emptySubHint, glyph = ZyGlyph.Search)
        return
    }

    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
    initialFirstVisibleItemIndex = initialScroll,
    )
    androidx.compose.runtime.LaunchedEffect(gridState) {
    androidx.compose.runtime.snapshotFlow { gridState.firstVisibleItemIndex }
        .collect { onScroll(it) }
    }
    ScrollableLazyGrid(
        state = gridState,
        // 用户指定了列数就固定，否则按窗口宽度自适应（拖动窗口大小时自动增减列）
        columns = when {
            viewMode == com.zycomic.app.desktop.ViewMode.LIST -> GridCells.Fixed(1)
            columns in 1..12 -> GridCells.Fixed(columns)
            else -> GridCells.Adaptive(150.dp)
        },
    contentPadding = PagePadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalArrangement = Arrangement.spacedBy(if (viewMode == com.zycomic.app.desktop.ViewMode.LIST) ListGap else GridGap),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            val toggle = selectionToggle
            DisplayBar(
                mode = viewMode,
                columns = columns,
                onModeChange = onViewModeChange,
                onColumnsChange = { onColumnsChange?.invoke(it) },
                showColumns = onColumnsChange != null,
                trailing = if (toggle != null) {
                    { SelectionToggleButton(selected = selectionMode, onClick = toggle) }
                } else {
                    null
                },
            )
        }
        if (!headerText.isNullOrBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PageTitle(headerText, modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (sourceOptions.isNotEmpty() || chipRows.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                FilterBar(
                    chipRows = chipRows,
                    sourceOptions = sourceOptions,
                    selectedSource = selectedSource,
                    onSelectSource = onSelectSource,
                    modifier = filterBarModifier,
                )
            }
        }

        if (mangas.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(StateAreaHeight)) {
                    if (loading) {
                        LoadingState(text = loadingText ?: "加载中…")
                    } else {
                        EmptyState(title = emptyHint, hint = emptySubHint, glyph = ZyGlyph.Search)
                    }
                }
            }
        }

        items(mangas, key = { it.id }) { manga ->
            val marked = manga.id in selected
            val masked = manga.id in maskedIds
            val menu = extraMenu(manga)
            if (viewMode == com.zycomic.app.desktop.ViewMode.LIST) {
                MangaRow(
                    manga = manga,
                    onClick = { onOpen(manga) },
                    titleFull = titleFull,
                    selected = marked,
                    selectionMode = selectionMode,
                    onAddToShelf = onAddToShelf,
                    extraMenu = menu,
                    masked = masked,
                    badge = badge,
                    badgeColor = badgeColor,
                )
            } else {
                MangaCard(
                    manga = manga,
                    onClick = { onOpen(manga) },
                    titlePlace = titlePlace,
                    titleFull = titleFull,
                    selected = marked,
                    selectionMode = selectionMode,
                    onAddToShelf = onAddToShelf,
                    extraMenu = menu,
                    masked = masked,
                    badge = badge,
                    badgeColor = badgeColor,
                )
            }
        }

        // 首屏还在加载、列表又为空时，底部不要再冒出「加载更多」——三个加载提示会同时出现
        if (onLoadMore != null && hasMore && (showLoadMore || loadingMore)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadingMore) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    } else {
                        ToolbarButton(label = "加载更多", onClick = onLoadMore)
                    }
                }
            }
        }
    }
}

/** 搜索页工具区的多选入口（与浏览页标签栏同一套 ToolbarButton 样式）。 */
@Composable
private fun SelectionToggleButton(selected: Boolean, onClick: () -> Unit) {
    ToolbarButton(
        label = if (selected) "退出多选" else "多选",
        onClick = onClick,
        selected = selected,
        icon = ZyGlyph.Check,
        modifier = Modifier
            .testTag("search-multi-toggle")
            .semantics { contentDescription = "切换多选模式" },
    )
}

@Composable
fun MangaCard(
    manga: Manga,
    onClick: () -> Unit,
    titlePlace: GridTitlePlace = GridTitlePlace.BELOW,
    titleFull: Boolean = false,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onAddToShelf: ((Manga) -> Unit)? = null,
    extraMenu: List<CardMenuItem> = emptyList(),
    masked: Boolean = false,
    badge: String = "",
    badgeColor: Color? = null,
) {
    // 隐藏条目：不下载封面，书名也只显示占位
    val cover = rememberRemoteImage(ChapterUrls.cover(manga).takeIf { !masked })
    var menuOpen by remember { mutableStateOf(false) }
    val title = if (masked) HIDDEN_SHELF_TITLE else manga.name

    Box {
        CardContextMenu(
            manga = manga,
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            onAddToShelf = onAddToShelf,
            onOpen = onClick,
            extraMenu = extraMenu,
            locked = masked,
        )

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .onSecondaryClick { menuOpen = true },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            when {
                masked -> HiddenCoverPlaceholder(Modifier.fillMaxSize())
                cover != null -> Image(
                    bitmap = cover,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Text("…", color = ReaderPalette.placeholder)
            }

            // 多选态：整个封面压一层半透明 + 右上角勾选标记
            if (selectionMode) {
                if (selected) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (selected) "✓" else "",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            // 来源角标（全局搜索/搜索页用）；多选时让位给勾选标记
            if (!selectionMode && badge.isNotBlank()) {
                PlatformBadge(
                    label = badge,
                    color = badgeColor,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }

            // 书名压在封面底部：省一行高度，适合想多放几排的场景
            if (titlePlace == GridTitlePlace.OVERLAY) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = if (titleFull) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (titlePlace == GridTitlePlace.BELOW) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (titleFull) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }

        val caption = if (masked) HIDDEN_SHELF_HINT else manga.lastChapter
        if (caption.isNotBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
    }
}

/** 卡片右键菜单里的一项（书架/历史等页面用来追加「归类 / 隐藏 / 移出」）。 */
data class CardMenuItem(val label: String, val onClick: () -> Unit)

/**
 * 右键菜单：详情 / 加入书架 / 追加项 / 复制书名。
 *
 * 桌面端习惯，列表页不必先进详情就能做常用动作。
 * [locked]（被隐藏的书）时只留一项「输入口令查看」，不让菜单漏出真名或绕过口令。
 */
@Composable
private fun CardContextMenu(
    manga: Manga,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAddToShelf: ((Manga) -> Unit)?,
    onOpen: () -> Unit,
    extraMenu: List<CardMenuItem> = emptyList(),
    locked: Boolean = false,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (locked) {
            DropdownMenuItem(
                text = { Text("🔒 输入口令查看") },
                onClick = {
                    onDismiss()
                    onOpen()
                },
            )
            return@DropdownMenu
        }
        DropdownMenuItem(
            text = { Text("打开详情") },
            leadingIcon = { ZyIcon(ZyGlyph.Search, size = 16.dp) },
            onClick = {
                onDismiss()
                onOpen()
            },
        )
        if (onAddToShelf != null) {
            DropdownMenuItem(
                text = { Text("加入书架") },
                leadingIcon = { ZyIcon(ZyGlyph.Star, size = 16.dp) },
                onClick = {
                    onDismiss()
                    onAddToShelf(manga)
                },
            )
        }
        extraMenu.forEach { item ->
            DropdownMenuItem(
                text = { Text(item.label) },
                onClick = {
                    onDismiss()
                    item.onClick()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("复制书名") },
            leadingIcon = { ZyIcon(ZyGlyph.Check, size = 16.dp) },
            onClick = {
                onDismiss()
                runCatching {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                        java.awt.datatransfer.StringSelection(manga.name),
                        null,
                    )
                }
            },
        )
    }
}

/** 右键（次要键）按下时触发。 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier =
    this.onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary)) { onClick() }

/** 列表模式的一行：封面缩略图 + 书名/作者/最新章。 */
@Composable
fun MangaRow(
    manga: Manga,
    onClick: () -> Unit,
    titleFull: Boolean = false,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onAddToShelf: ((Manga) -> Unit)? = null,
    extraMenu: List<CardMenuItem> = emptyList(),
    masked: Boolean = false,
    badge: String = "",
    badgeColor: Color? = null,
) {
    val cover = rememberRemoteImage(ChapterUrls.cover(manga).takeIf { !masked })
    var menuOpen by remember { mutableStateOf(false) }
    val title = if (masked) HIDDEN_SHELF_TITLE else manga.name
    Box {
        CardContextMenu(
            manga = manga,
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            onAddToShelf = onAddToShelf,
            onOpen = onClick,
            extraMenu = extraMenu,
            locked = masked,
        )
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .onSecondaryClick { menuOpen = true },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 76.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    masked -> HiddenCoverPlaceholder(Modifier.fillMaxSize(), compact = true)
                    cover != null -> Image(
                        bitmap = cover,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> Text("…", color = ReaderPalette.placeholder)
                }
                if (selectionMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (selected) "✓" else "", color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (titleFull) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val author = if (masked) "" else manga.author
                if (author.isNotBlank()) {
                    Text(
                        text = author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val caption = if (masked) HIDDEN_SHELF_HINT else manga.lastChapter
                if (caption.isNotBlank()) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!masked) {
                if (badge.isNotBlank()) {
                    PlatformBadge(label = badge, color = badgeColor)
                } else if (manga.state.isNotBlank()) {
                    Text(
                        text = manga.state,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
    }
}