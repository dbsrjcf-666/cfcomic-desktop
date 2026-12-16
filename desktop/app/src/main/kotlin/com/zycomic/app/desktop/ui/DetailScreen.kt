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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.SuggestionChip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.data.dto.Chapter
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.Screen
import com.zycomic.app.reader.ChapterUrls

/**
 * 详情页：左栏封面与简介，右栏章节列表（桌面双栏布局，手机端是单列）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    state: AppState,
    manga: Manga,
    onRead: (Manga, Chapter) -> Unit,
    onContinue: (com.zycomic.app.storage.ShelfItem) -> Unit,
    onDownload: (Chapter) -> Unit,
    onTagClick: (String) -> Unit = {},
    onAuthorClick: (String) -> Unit = {},
) {
    var detail by remember(manga.id) { mutableStateOf<Manga?>(null) }
    var loading by remember(manga.id) { mutableStateOf(true) }

    var loadFailed by remember(manga.id) { mutableStateOf(false) }
    LaunchedEffect(manga.id) {
        val fetched = state.detailOf(manga)
        detail = fetched ?: manga
        loadFailed = fetched == null
        loading = false
    }

    // 收集下载任务，任务变化时章节行会重组
    val tasks by state.downloads.tasks.collectAsState()

    val shown = detail ?: manga

    // 章节筛选：全部 / 未下载 / 已下载
    var chapterFilter by remember(shown.id) { mutableStateOf(0) }
    var showMigrate by remember(shown.id) { mutableStateOf(false) }
    // 批量下载：多选模式 + 已选章节
    var batchMode by remember(shown.id) { mutableStateOf(false) }
    var selectedChapters by remember(shown.id) { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()
    val allChapters = shown.chapterList
    val chapters = when (chapterFilter) {
        1 -> allChapters.filterNot { state.downloads.isDownloaded(shown.id, it.id) }
        2 -> allChapters.filter { state.downloads.isDownloaded(shown.id, it.id) }
        else -> allChapters
    }
    val saved = state.recentItems.firstOrNull { it.mangaId == shown.id && it.lastChapterId.isNotBlank() }
    // 目录搜索
    var chapterQuery by remember(shown.id) { mutableStateOf("") }

    // 版本隔离：同一部作品可能有「原版 / 全彩版 / 单行本」，默认只显示一个版本
    val editionLabels = remember(chapters) {
        chapters.map { com.zycomic.app.desktop.ChapterEdition.label(it.name) }.distinct()
            .sortedWith(compareBy({ com.zycomic.app.desktop.ChapterEdition.rank(it) }, { it }))
    }
    var editionChoice by remember(shown.id) { mutableStateOf("auto") }
    var specialOpen by remember(shown.id) { mutableStateOf(false) }
    var editingChapter by remember(shown.id) { mutableStateOf<com.zycomic.app.data.dto.Chapter?>(null) }
    val resolvedEdition: String? = when (editionChoice) {
        "all" -> null
        "auto" -> when {
            "单行本" in editionLabels -> "单行本"
            "" in editionLabels -> ""
            else -> editionLabels.firstOrNull()
        }
        else -> editionChoice
    }
    val editionFiltered = if (resolvedEdition == null) {
        chapters
    } else {
        chapters.filter { com.zycomic.app.desktop.ChapterEdition.label(it.name) == resolvedEdition }
    }
    val filteredChapters = if (chapterQuery.isBlank()) {
        editionFiltered
    } else {
        editionFiltered.filter { it.name.contains(chapterQuery, ignoreCase = true) }
    }

    // 结构化：正篇单独成列；整卷 / 番外 / 附录 / 宣传公告归入「特殊内容」
    val parsedChapters = filteredChapters.map { it to com.zycomic.app.desktop.ChapterParser.parse(it.name) }
    val mainChapters = parsedChapters
        .filter { it.second.type == com.zycomic.app.desktop.ChapterInfo.Type.MAIN }
        .sortedWith(compareBy({ it.second.order }, { it.first.name }))
        .map { it.first }
    val specialChapters = parsedChapters
        .filterNot { it.second.type == com.zycomic.app.desktop.ChapterInfo.Type.MAIN }
        .sortedWith(compareBy({ it.second.typeRank }, { it.second.order }, { it.first.name }))
        .map { it.first }

    Row(Modifier.fillMaxSize()) {
        // ---------- 左栏 ----------
        Column(
            modifier = Modifier
                .fillMaxWidth(0.42f)
                .widthIn(max = 300.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            val cover = rememberRemoteImage(ChapterUrls.cover(shown))
            Box(
                modifier = Modifier
                    // 固定宽度 + 比例：封面再小一圈，把空间留给信息区
                    .width(180.dp)
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = shown.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (loadFailed) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    Text(
                        text = "详情加载失败：可能是线路不可用或该源未登录。可到「设置 → 线路」重新测速，或换一个源试试。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Text(shown.name, style = MaterialTheme.typography.titleMedium)

            Spacer(Modifier.height(6.dp))

            // 作者：可点，点了搜该作者的作品
            val authors = parseAuthors(shown.author)
            if (authors.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    authors.forEach { author ->
                        SuggestionChip(
                            onClick = { onAuthorClick(author) },
                            label = { Text("作者：$author", style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                    Text(
                        "点作者名可跨源搜该作者的作品",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 状态 / 分类 / 漫画号：一行小字，弱化显示
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val meta = buildList {
                    shown.state.takeIf { it.isNotBlank() }?.let { add(it) }
                    shown.categoryName.takeIf { it.isNotBlank() }?.let { add(it) }
                    add("漫画号 ${shown.id}")
                }
                Text(
                    text = meta.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 标签：默认显示 8 个，超过就有明确的「显示全部」按钮
            if (shown.tags.isNotEmpty()) {
                var tagsExpanded by remember(shown.id) { mutableStateOf(false) }
                val limited = 8
                val visible = if (tagsExpanded) shown.tags else shown.tags.take(limited)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "标签（${shown.tags.size}）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (shown.tags.size > limited) {
                        TextButton(onClick = { tagsExpanded = !tagsExpanded }) {
                            Text(
                                if (tagsExpanded) "收起" else "显示全部 ${shown.tags.size} 个",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                MangaTagChips(tags = visible.map { it.name }, onTagClick = onTagClick)
                if (!tagsExpanded && shown.tags.size > limited) {
                    Text(
                        text = "还有 ${shown.tags.size - limited} 个标签未显示",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (shown.text.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = shown.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ---------- 右栏 ----------
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // 主操作行：加入书架 / 继续读（一眼能看到的两个动作）
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.isOnShelf(shown.id)) {
                    Button(onClick = { state.toggleShelf(shown) }) { Text("✓ 已加入书架") }
                } else {
                    Button(onClick = { state.addToShelf(shown) }) { Text("＋ 加入书架") }
                }

                if (saved != null) {
                    Button(onClick = { onContinue(saved) }) {
                        Text("继续读 ${saved.lastChapterName} · p.${saved.lastPage + 1}")
                    }
                } else if (chapters.isNotEmpty()) {
                    Button(onClick = { onRead(shown, chapters.first()) }) { Text("从第 1 章开始") }
                }
            }

            // 次要操作行：章节计数、搜章节、换源、批量下载
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (loading) {
                        "章节加载中…"
                    } else {
                        buildString {
                            append("共 ${mainChapters.size} 话")
                            if (specialChapters.isNotEmpty()) append(" · 特殊 ${specialChapters.size}")
                        }
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                androidx.compose.material3.OutlinedTextField(
                    value = chapterQuery,
                    onValueChange = { chapterQuery = it },
                    singleLine = true,
                    label = { Text("搜章节") },
                    modifier = Modifier.width(170.dp),
                )
                OutlinedButton(onClick = { showMigrate = true }) { Text("换源") }
                OutlinedButton(
                    onClick = {
                        batchMode = !batchMode
                        if (!batchMode) selectedChapters = emptySet()
                    },
                ) {
                    Text(if (batchMode) "退出批量下载" else "批量下载章节")
                }
                if (batchMode) {
                    Text(
                        text = "已选 ${selectedChapters.size} 章",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

            if (loading) {                LoadingState(text = "章节加载中…")
            } else if (chapters.isEmpty()) {
                EmptyState(
                    title = "没有解析到章节",
                    hint = "可能是线路不稳或该源返回的结构变了：可以先「换源」，或到设置里重新测速线路。",
                    glyph = ZyGlyph.List,
                    action = "换源",
                    onAction = { showMigrate = true },
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("全部", "未下载", "已下载").forEachIndexed { index, label ->
                        FilterChip(
                            selected = chapterFilter == index,
                            onClick = { chapterFilter = index },
                            label = { Text(label) },
                        )
                    }
                    Text(
                        text = "${mainChapters.size} 话",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (editionLabels.any { it.isNotBlank() }) {
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = editionChoice == "all",
                            onClick = { editionChoice = "all" },
                            label = { Text("全部版本") },
                        )
                        editionLabels.forEach { label ->
                            FilterChip(
                                selected = resolvedEdition == label && editionChoice != "all",
                                onClick = { editionChoice = label },
                                label = { Text(if (label.isBlank()) "原版" else label) },
                            )
                        }
                    }
                }

                Box(Modifier.fillMaxSize()) {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    ScrollableLazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 0.dp, top = 8.dp, end = 0.dp, bottom = if (batchMode) 64.dp else 8.dp),
                    ) {
                        @Composable
                        fun ChapterEntry(chapter: com.zycomic.app.data.dto.Chapter) {
                            ChapterRow(
                                chapter = chapter,
                                task = tasks.firstOrNull { it.chapterId == chapter.id },
                                downloaded = state.downloads.isDownloaded(shown.id, chapter.id),
                                selectable = batchMode,
                                read = chapter.readed == 1 || state.isChapterRead(shown.id, chapter.id),
                                onToggleRead = { state.toggleChapterRead(shown.id, chapter.id) },
                                selected = chapter.id in selectedChapters,
                                onClick = {
                                    if (batchMode) {
                                        selectedChapters = if (chapter.id in selectedChapters) {
                                            selectedChapters - chapter.id
                                        } else {
                                            selectedChapters + chapter.id
                                        }
                                    } else {
                                        onRead(shown, chapter)
                                    }
                                },
                                onDownload = { onDownload(chapter) },
                                onEdit = { editingChapter = chapter },
                            )
                        }
                        items(mainChapters, key = { it.id }) { chapter -> ChapterEntry(chapter) }
                        if (specialChapters.isNotEmpty()) {
                            item(key = "special-header") {
                                Text(
                                    text = (if (specialOpen) "▾ " else "▸ ") +
                                        "特殊内容 · ${specialChapters.size}（整卷 / 番外 / 附录 / 宣传）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { specialOpen = !specialOpen }
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                )
                            }
                            if (specialOpen) {
                                items(specialChapters, key = { "special-${it.id}" }) { chapter -> ChapterEntry(chapter) }
                            }
                        }
                        // 相关推荐放在列表末尾：放在章节上方会把章节往下挤，章节多时要滑很久才看到目录
                        if (shown.loveList.isNotEmpty()) {
                            item(key = "related") {
                                RelatedRow(related = shown.loveList) { related ->
                                    state.go(Screen.Detail(related))
                                }
                            }
                        }
                    }

                    // 批量操作条：固定在底部，随时能下载
                    if (batchMode) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            tonalElevation = 3.dp,
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "已选 ${selectedChapters.size} / ${chapters.size} 章",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    selectedChapters = if (selectedChapters.size == chapters.size) {
                                        emptySet()
                                    } else {
                                        chapters.map { it.id }.toSet()
                                    }
                                }) { Text("全选/取消") }
                                TextButton(onClick = {
                                    batchMode = false
                                    selectedChapters = emptySet()
                                }) { Text("取消") }
                                Button(
                                    enabled = selectedChapters.isNotEmpty(),
                                    onClick = {
                                        val targets = chapters.filter { it.id in selectedChapters }
                                        batchMode = false
                                        selectedChapters = emptySet()
                                        targets.forEach { onDownload(it) }
                                    },
                                ) { Text("下载选中") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMigrate) {
        MigrateDialog(
            title = shown.name,
            target = state.migrationTarget,
            searching = state.migrationSearching,
            candidates = state.migrationCandidates,
            onPickSource = { source -> scope.launch { state.searchForMigration(shown.name, source) } },
            onPickCandidate = { hit ->
                state.applyMigration(shown.id, hit)
                showMigrate = false
                // 迁移完直接切到目标源并打开新条目
                scope.launch { state.openMigrated(hit) }
            },
            onDismiss = { showMigrate = false },
        )
    }

    editingChapter?.let { chapter ->
        var draft by remember(chapter.id) { mutableStateOf(chapter.name) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editingChapter = null },
            title = { Text("纠正章节标题") },
            text = {
                Column {
                    Text(
                        "有些源会把「卷」错命名成「第X话」。改完会按新标题重新归类排序，并保存在本机。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        label = { Text("章节标题") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.OutlinedButton(onClick = {
                        draft = draft.replace("话", "卷").replace("話", "卷").replace("章", "卷")
                    }) { Text("改成「第X卷」") }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    state.setChapterTitleOverride(shown.id, chapter.id, draft)
                    editingChapter = null
                    scope.launch { detail = state.detailOf(shown) ?: detail }
                }) { Text("保存") }
            },
            dismissButton = {
                Row {
                    androidx.compose.material3.TextButton(onClick = {
                        state.setChapterTitleOverride(shown.id, chapter.id, "")
                        editingChapter = null
                        scope.launch { detail = state.detailOf(shown) ?: detail }
                    }) { Text("恢复原名") }
                    androidx.compose.material3.TextButton(onClick = { editingChapter = null }) { Text("取消") }
                }
            },
        )
    }
}


@Composable
private fun ChapterRow(
    chapter: Chapter,
    task: com.zycomic.app.download.DownloadTask?,
    downloaded: Boolean,
    selectable: Boolean = false,
    selected: Boolean = false,
    read: Boolean = false,
    onToggleRead: (() -> Unit)? = null,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    onEdit: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectable) {
                androidx.compose.material3.Checkbox(checked = selected, onCheckedChange = { onClick() })
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = chapter.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (read) {
                Text(
                    text = "已读",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (onToggleRead != null) {
                        Modifier.clickable(onClick = onToggleRead)
                    } else {
                        Modifier
                    },
                )
                Spacer(Modifier.width(10.dp))
            }

            if (onEdit != null) {
                TextButton(onClick = onEdit) {
                    Text("⋯", style = MaterialTheme.typography.labelSmall)
                }
            }

            when {
                downloaded -> Text(
                    text = "✓ 已下载",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                task != null && (task.state == com.zycomic.app.download.DownloadState.RUNNING ||
                    task.state == com.zycomic.app.download.DownloadState.QUEUED) -> Text(
                    text = "${task.done}/${task.total}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                task?.state == com.zycomic.app.download.DownloadState.FAILED -> CompactAction("重试", onDownload)
                else -> CompactAction("下载", onDownload)
            }
        }
    }
}
/** 章节行里的紧凑文字动作（比 TextButton 矮 20dp，一屏能多看几话）。 */
@Composable
private fun CompactAction(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** 相关推荐（漫蛙详情接口返回的 love_list）。 */@Composable
private fun RelatedRow(related: List<Manga>, onOpen: (Manga) -> Unit) {
    if (related.isEmpty()) return
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text("相关推荐", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(related, key = { it.id }) { item ->
                Column(
                    modifier = Modifier.width(84.dp).clickable { onOpen(item) },
                ) {
                    val cover = rememberRemoteImage(ChapterUrls.cover(item))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        if (cover != null) {
                            Image(bitmap = cover, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
/**
 * 漫画的标签条：每个标签可点击，点了跳到该标签的分类页。
 *
 * 单独抽出来是为了能脱离 [AppState] 做界面测试（详情页整体需要联网）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MangaTagChips(
    tags: List<String>,
    onTagClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach { tag ->
            AssistChip(
                onClick = { onTagClick(tag) },
                label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}
/**
 * 拆分作者字段。
 *
 * 站点的作者经常写成 `A/B`、`A、B`、`A，B`，拆开才能单独点搜。
 */
fun parseAuthors(raw: String): List<String> =
    raw.split('/', '、', '，', ',', '&', '；', ';')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
/** 「全彩版：第11卷」这类整卷条目（不是单独一话）。 */
private fun isVolumeEntry(name: String): Boolean =
    Regex("第\\s*[0-9０-９零〇一二两兩三四五六七八九十百千万]+\\s*卷").containsMatchIn(name)
