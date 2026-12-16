package com.zycomic.app.desktop.ui



import androidx.compose.foundation.background

import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.aspectRatio

import androidx.compose.foundation.layout.FlowRow

import androidx.compose.foundation.lazy.grid.LazyVerticalGrid

import androidx.compose.foundation.lazy.grid.GridCells

import androidx.compose.foundation.lazy.grid.items

import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.foundation.layout.Row

import androidx.compose.foundation.layout.Spacer

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.width

import androidx.compose.foundation.lazy.LazyColumn

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.verticalScroll

import androidx.compose.material3.Button

import androidx.compose.material3.CircularProgressIndicator

import androidx.compose.material3.FilterChip

import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.OutlinedButton

import androidx.compose.material3.OutlinedTextField

import androidx.compose.material3.Surface

import androidx.compose.material3.Text

import androidx.compose.material3.TextButton

import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue

import androidx.compose.runtime.LaunchedEffect

import androidx.compose.runtime.snapshotFlow

import kotlinx.coroutines.flow.debounce

import kotlinx.coroutines.flow.first

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.remember

import androidx.compose.runtime.rememberCoroutineScope

import androidx.compose.runtime.setValue

import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier

import androidx.compose.ui.draw.clip

import androidx.compose.ui.graphics.Color

import androidx.compose.ui.text.font.FontFamily

import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.ui.unit.dp

import androidx.compose.ui.unit.sp

import com.zycomic.app.desktop.AppState

import com.zycomic.app.desktop.Screen

import com.zycomic.app.novel.NovelHit

import com.zycomic.app.novel.NovelInfo

import kotlinx.coroutines.launch



/** 小说浏览：推荐 + 分类，搜索在顶栏。 */

@Composable

fun NovelBrowseScreen(state: AppState) {

    val scope = rememberCoroutineScope()

    val browsing = state.novel.results.isEmpty()

    val items = if (browsing) state.novel.browseItems else state.novel.results



    LaunchedEffect(Unit) {

        if (state.novel.browseItems.isEmpty() && state.novel.results.isEmpty()) {

            state.novel.loadNovelBrowse("", "推荐")

        }

    }



    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {

        // 推荐 + 分类

        androidx.compose.foundation.layout.FlowRow(

            horizontalArrangement = Arrangement.spacedBy(8.dp),

            verticalArrangement = Arrangement.spacedBy(6.dp),

        ) {

            androidx.compose.material3.FilterChip(

                selected = browsing && state.novel.browseUrl.isBlank(),

                onClick = { scope.launch { state.novel.loadNovelBrowse("", "推荐") } },

                label = { Text("推荐") },

            )

            state.novelCategories.forEach { category ->

                androidx.compose.material3.FilterChip(

                    selected = browsing && state.novel.browseUrl == category.url,

                    onClick = { scope.launch { state.novel.loadNovelBrowse(category.url, category.name) } },

                    label = { Text(category.name) },

                )

            }

        }



        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {

            Text(

                text = if (browsing) "· ${state.novel.browseTitle}" else "· 搜索「${state.searchBoxText}」",

                style = MaterialTheme.typography.labelMedium,

                color = MaterialTheme.colorScheme.onSurfaceVariant,

                modifier = Modifier.weight(1f),

            )

            Text(

                text = "${items.size} 本",

                style = MaterialTheme.typography.labelSmall,

                color = MaterialTheme.colorScheme.onSurfaceVariant,

            )

        }

        Spacer(Modifier.height(8.dp))

        DisplayBar(
            mode = state.viewMode,
            columns = state.gridColumns,
            onModeChange = { state.switchViewMode(it) },
            onColumnsChange = { state.switchGridColumns(it) },
        )

        Spacer(Modifier.height(8.dp))

        val cachedOf: (String) -> Int = { url ->
            runCatching {
                if (com.zycomic.app.novel.TxtNovelSource.isTxtUrl(url) ||
                    com.zycomic.app.novel.EpubNovelSource.isEpubUrl(url)
                ) {
                    -1
                } else {
                    com.zycomic.app.novel.NovelCache.cachedCount(url.substringBefore('#'))
                }
            }.getOrDefault(0)
        }

        when {
            (state.novel.browseLoading || state.novel.loading) && items.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }

            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (state.novel.browseHint.isNotBlank()) {
                        state.novel.browseHint
                    } else when {
                        else -> "这个分类没有内容（可能被反爬或站点改版）"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.viewMode == com.zycomic.app.desktop.ViewMode.LIST -> {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                ScrollableLazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(items, key = { it.url }) { hit ->
                        val cached = remember(hit.url, state.novel.cacheVersion) { cachedOf(hit.url) }
                        NovelRow(hit, cached) { scope.launch { state.novel.openNovel(hit) } }
                    }
                }
            }

            else -> {
                val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                ScrollableLazyGrid(
                    state = gridState,
                    columns = if (state.gridColumns in 2..8) {
                        androidx.compose.foundation.lazy.grid.GridCells.Fixed(state.gridColumns)
                    } else {
                        androidx.compose.foundation.lazy.grid.GridCells.Adaptive(140.dp)
                    },
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items, key = { it.url }) { hit ->
                        val cached = remember(hit.url, state.novel.cacheVersion) { cachedOf(hit.url) }
                        NovelCard(hit, cached) { scope.launch { state.novel.openNovel(hit) } }
                    }
                }
            }
        }

    }

}



@Composable

private fun NovelCard(hit: NovelHit, cachedCount: Int = 0, onClick: () -> Unit) {

    val cover = rememberRemoteImage(hit.cover.takeIf { it.isNotBlank() })

    Column(

        modifier = Modifier.clickable(onClick = onClick).padding(2.dp),

    ) {

        NovelCover(

            coverUrl = hit.cover,

            title = hit.title,

            modifier = Modifier.fillMaxWidth().aspectRatio(0.72f),

            bigInitial = true,

        )

        Spacer(Modifier.height(4.dp))

        Text(hit.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)

        if (hit.author.isNotBlank()) {

            Text(

                hit.author,

                style = MaterialTheme.typography.labelSmall,

                color = MaterialTheme.colorScheme.onSurfaceVariant,

                maxLines = 1,

                overflow = TextOverflow.Ellipsis,

            )

        }

    }

}



@Composable

private fun NovelHitRow(hit: NovelHit, onClick: () -> Unit) {

    Surface(

        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),

        shape = RoundedCornerShape(8.dp),

        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),

    ) {

        Row(

            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),

            verticalAlignment = Alignment.CenterVertically,

            horizontalArrangement = Arrangement.spacedBy(10.dp),

        ) {

            Text(

                text = hit.title,

                style = MaterialTheme.typography.bodyMedium,

                maxLines = 1,

                overflow = TextOverflow.Ellipsis,

                modifier = Modifier.weight(1f),

            )

            if (hit.author.isNotBlank()) {

                Text(

                    text = hit.author,

                    style = MaterialTheme.typography.labelSmall,

                    color = MaterialTheme.colorScheme.onSurfaceVariant,

                )

            }

        }

    }

}



/** 小说详情页：简介 + 目录 + 开始/继续阅读。 */

@Composable

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun NovelDetailScreen(state: AppState, info: NovelInfo, onBack: () -> Unit) {

    val scope = rememberCoroutineScope()

    val chapters = state.novel.chapters



    Row(Modifier.fillMaxSize()) {

        Column(

            modifier = Modifier

                .width(320.dp)

                .fillMaxSize()

                .verticalScroll(rememberScrollState())

                .padding(20.dp),

            verticalArrangement = Arrangement.spacedBy(10.dp),

        ) {

            TextButton(onClick = onBack) { Text("← 返回") }

            NovelCover(

                coverUrl = info.cover,

                title = info.title,

                modifier = Modifier.fillMaxWidth().aspectRatio(0.72f),

            )

            Text(info.title, style = MaterialTheme.typography.titleMedium)

            if (info.author.isNotBlank()) {

                Text("作者：${info.author}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            }

            if (info.intro.isNotBlank()) {

                Text(info.intro, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            }

            val saved = remember(chapters, info.url, state.novel.progressMap) { state.novel.novelSavedProgress(info.url) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (saved != null) {
                    Button(
                        enabled = chapters.isNotEmpty() && !state.novel.contentLoading,
                        onClick = { scope.launch { state.novel.openNovelChapter(saved.first) } },
                    ) {
                        Text(
                            if (state.novel.contentLoading) "加载中…"
                            else "继续阅读 · 第 ${saved.first + 1} 章 (${saved.second}%)",
                        )
                    }
                } else {
                    Button(
                        enabled = chapters.isNotEmpty() && !state.novel.contentLoading,
                        onClick = { scope.launch { state.novel.openNovelChapter(0) } },
                    ) { Text(if (state.novel.contentLoading) "加载中…" else "开始阅读") }
                }

                OutlinedButton(onClick = { state.novel.toggleShelfNovel(info) }) {
                    Text(if (state.isOnShelf(info.url)) "✓ 已在书架" else "＋ 加入书架")
                }
            }



            // 离线缓存
            androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (state.novel.cacheRunning) {
                    OutlinedButton(onClick = { state.novel.cancelNovelCache() }) { Text("取消缓存") }
                } else {
                    val hasPartial = state.novel.novelCachedCount(info.url) > 0
                    OutlinedButton(onClick = { scope.launch { state.novel.cacheWholeNovel() } }) {
                        Text(if (hasPartial) "继续缓存" else "缓存全本")
                    }
                }
                val cachedLabel = if (state.novel.cacheRunning) {
                    "已缓存 ${state.novel.cacheDone} / ${state.novel.cacheTotal} 章"
                } else {
                    "已缓存 ${state.novel.novelCachedCount(info.url)} / ${chapters.size} 章"
                }
                Text(
                    text = cachedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { state.novel.clearNovelCache() }) { Text("清除缓存") }
                OutlinedButton(onClick = { state.novel.exportNovelTxt(info) }) { Text("导出 TXT") }
            }
            if (state.novel.cacheRunning) {
                val total = state.novel.cacheTotal.coerceAtLeast(1)
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { (state.novel.cacheDone.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (state.novel.cacheProgress.isNotBlank()) {
                Text(
                    text = state.novel.cacheProgress,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

        }



        Column(Modifier.weight(1f).fillMaxSize()) {

            var chapterQuery by remember(info.url) { mutableStateOf("") }
            // 按章节号升序显示（支持中文数字），但保留原始下标给缓存/进度用
            val orderedPairs = remember(chapters) {
                chapters.withIndex()
                    .sortedWith(
                        compareBy(
                            { com.zycomic.app.desktop.ChapterNumber.sortKey(it.value.title) },
                            { it.value.title },
                        ),
                    )
                    .map { it.index to it.value }
            }
            val shownPairs = if (chapterQuery.isBlank()) {
                orderedPairs
            } else {
                orderedPairs.filter { it.second.title.contains(chapterQuery, ignoreCase = true) }
            }

            androidx.compose.material3.OutlinedTextField(
                value = chapterQuery,
                onValueChange = { chapterQuery = it },
                singleLine = true,
                label = { Text("目录 · ${chapters.size} 章 · 搜章节") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )


            val sections = remember(shownPairs, chapterQuery) { groupIndexedIntoVolumes(shownPairs) }
            var collapsedVolumes by remember(chapters) { mutableStateOf<Set<String>>(emptySet()) }
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                sections.forEach { section ->
                    val volumeTitle = section.title
                    if (volumeTitle != null) {
                        item(key = "vol-$volumeTitle") {
                            val collapsed = volumeTitle in collapsedVolumes
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        collapsedVolumes = if (collapsed) {
                                            collapsedVolumes - volumeTitle
                                        } else {
                                            collapsedVolumes + volumeTitle
                                        }
                                    }
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (collapsed) "▶" else "▼", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = volumeTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "${section.entries.size} 章",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (volumeTitle == null || volumeTitle !in collapsedVolumes) {
                        section.entries.forEach { (index, chapter) ->
                            item(key = chapter.url) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { scope.launch { state.novel.openNovelChapter(index) } }
                                        .padding(horizontal = 20.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = chapter.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (index in state.novel.cachedIndexes) {
                                        Text(
                                            text = "已缓存",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .background(
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                                    RoundedCornerShape(4.dp),
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

        }

    }

}



/** 小说阅读器：滚动阅读 + 目录 + 排版设置 + 章节内进度。 */

@Composable

fun NovelReaderScreen(state: AppState, reader: Screen.NovelReader) {

    val scope = rememberCoroutineScope()

    val scroll = rememberScrollState()

    val chapters = reader.chapters

    val chapterTitle = chapters.getOrNull(reader.index)?.title.orEmpty()

    val progress = if (chapters.isEmpty()) "" else "${reader.index + 1} / ${chapters.size}"



    var immersive by remember { mutableStateOf(false) }

    var showToc by remember { mutableStateOf(false) }

    var showTypo by remember { mutableStateOf(false) }

    var tocQuery by remember { mutableStateOf("") }



    val paper = when (state.novel.theme) {

        com.zycomic.app.desktop.NovelTheme.PAPER -> Color(0xFFFAF6EF) to Color(0xFF2B2B2B)

        com.zycomic.app.desktop.NovelTheme.SEPIA -> Color(0xFFF2E8D5) to Color(0xFF3A3226)

        com.zycomic.app.desktop.NovelTheme.DARK -> Color(0xFF14161A) to Color(0xFFD8DEE9)

    }

    val (bgColor, fgColor) = paper






    // 换章回到顶部；同章重进则恢复上次位置（先恢复再开始记录，避免 0% 覆盖）

    // 章节内进度：滚动停止 600ms 后落盘；同章重进则恢复上次位置

    LaunchedEffect(reader.index, state.novel.content) {

        scroll.scrollTo(0)

        if (state.novel.resumeFraction > 0f) {

            val max = kotlinx.coroutines.withTimeoutOrNull(1500) {

                snapshotFlow { scroll.maxValue }.first { it > 0 }

            }

            if (max != null) scroll.scrollTo((max * state.novel.resumeFraction).toInt())

        }

        snapshotFlow { scroll.value }

            .debounce(600)

            .collect { value ->

                val maxValue = scroll.maxValue

                if (maxValue > 0) state.novel.saveNovelFraction(value.toFloat() / maxValue)

            }

    }



    Column(Modifier.fillMaxSize()) {

        if (!immersive) {

            Surface(color = Color.Black.copy(alpha = 0.55f)) {

                Row(

                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),

                    verticalAlignment = Alignment.CenterVertically,

                    horizontalArrangement = Arrangement.spacedBy(6.dp),

                ) {

                    TextButton(onClick = {
                        // 退出前把当前滚动比例写进进度，避免 600ms 防抖窗口丢进度
                        val max = scroll.maxValue
                        if (max > 0) state.novel.saveNovelFraction(scroll.value.toFloat() / max)
                        state.back()
                    }) { Text("← 退出", color = Color.White) }

                    TextButton(onClick = {
                        val max = scroll.maxValue
                        if (max > 0) state.novel.saveNovelFraction(scroll.value.toFloat() / max)
                        scope.launch { state.novel.novelStep(-1) }
                    }) { Text("上一章", color = Color.White) }

                    TextButton(onClick = {
                        val max = scroll.maxValue
                        if (max > 0) state.novel.saveNovelFraction(scroll.value.toFloat() / max)
                        scope.launch { state.novel.novelStep(1) }
                    }) { Text("下一章", color = Color.White) }

                    Text(

                        text = chapterTitle,

                        color = Color.White,

                        maxLines = 1,

                        overflow = TextOverflow.Ellipsis,

                        modifier = Modifier.weight(1f),

                    )

                    Text(progress, color = ReaderPalette.hint, style = MaterialTheme.typography.labelSmall)

                    val chapterUrlNow = chapters.getOrNull(reader.index)?.url.orEmpty()
                    val markedNow = state.novel.novelBookmarkFor(reader.info.url, chapterUrlNow) != null
                    TextButton(onClick = { state.novel.toggleNovelBookmark(reader) }) {
                        Text(
                            if (markedNow) "★ 已标记" else "☆ 书签",
                            color = if (markedNow) ReaderPalette.active else ReaderPalette.action,
                        )
                    }

                    TextButton(onClick = { showToc = true }) { Text("目录", color = ReaderPalette.action) }

                    TextButton(onClick = { showTypo = true }) { Text("排版", color = ReaderPalette.action) }

                    TextButton(onClick = { immersive = true }) { Text("沉浸", color = ReaderPalette.action) }

                }

            }

        }



        Box(Modifier.fillMaxSize().background(bgColor)) {

            if (state.novel.contentLoading) {

                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {

                    CircularProgressIndicator(strokeWidth = 2.dp)

                }

            } else {

                Column(

                    modifier = Modifier

                        .fillMaxSize()

                        .verticalScroll(scroll)

                        .padding(horizontal = state.novel.margin.dp, vertical = 24.dp),

                ) {

                    Text(

                        text = chapterTitle,

                        style = MaterialTheme.typography.titleMedium,

                        color = fgColor,

                        modifier = Modifier.padding(bottom = 14.dp),

                    )

                    state.novel.content.split("\n\n").forEach { paragraph ->

                        Text(

                            text = paragraph,

                            fontSize = state.novel.fontSize.sp,

                            lineHeight = (state.novel.fontSize * state.novel.lineHeight).sp,

                            fontFamily = if (state.novel.serif) FontFamily.Serif else FontFamily.SansSerif,

                            color = fgColor,

                            modifier = Modifier.padding(bottom = 12.dp),

                        )

                    }

                    Spacer(Modifier.height(48.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {

                        OutlinedButton(onClick = { scope.launch { state.novel.novelStep(-1) } }) { Text("上一章") }

                        OutlinedButton(onClick = { scope.launch { state.novel.novelStep(1) } }) { Text("下一章") }

                    }

                }



                if (immersive) {

                    // 沉浸模式下点任意位置退出

                    Box(

                        Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {

                            immersive = false

                        },

                    )

                }

            }

        }

    }



    if (showToc) {

        val filtered = if (tocQuery.isBlank()) {

            chapters

        } else {

            chapters.filter { it.title.contains(tocQuery, ignoreCase = true) }

        }

        androidx.compose.ui.window.Dialog(onDismissRequest = { showToc = false }) {

            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {

                Column(Modifier.width(520.dp).height(520.dp).padding(16.dp)) {

                    Text("目录 · ${chapters.size} 章", style = MaterialTheme.typography.titleSmall)

                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(

                        value = tocQuery,

                        onValueChange = { tocQuery = it },

                        singleLine = true,

                        label = { Text("筛选章节") },

                        modifier = Modifier.fillMaxWidth(),

                    )

                    Spacer(Modifier.height(8.dp))

                    LazyColumn(Modifier.weight(1f)) {

                        items(filtered, key = { it.url }) { chapter ->

                            val index = chapters.indexOf(chapter)

                            val current = index == state.novel.chapterIndex

                            Text(

                                text = chapter.title,

                                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,

                                style = MaterialTheme.typography.bodySmall,

                                maxLines = 1,

                                overflow = TextOverflow.Ellipsis,

                                modifier = Modifier

                                    .fillMaxWidth()

                                    .clickable {

                                        showToc = false

                                        scope.launch { state.novel.openNovelChapter(index) }

                                    }

                                    .padding(vertical = 8.dp, horizontal = 4.dp),

                            )

                        }

                    }

                    Spacer(Modifier.height(8.dp))

                    OutlinedButton(onClick = { showToc = false }) { Text("关闭") }

                }

            }

        }

    }



    if (showTypo) {

        androidx.compose.ui.window.Dialog(onDismissRequest = { showTypo = false }) {

            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {

                Column(Modifier.width(460.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

                    Text("排版设置", style = MaterialTheme.typography.titleSmall)



                    Text("字号：${state.novel.fontSize}sp", style = MaterialTheme.typography.labelMedium)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                        OutlinedButton(onClick = { state.novel.switchNovelFontSize(-2) }) { Text("A-") }

                        OutlinedButton(onClick = { state.novel.switchNovelFontSize(2) }) { Text("A+") }

                    }



                    Text("行距：${"%.1f".format(state.novel.lineHeight)}", style = MaterialTheme.typography.labelMedium)

                    androidx.compose.material3.Slider(

                        value = state.novel.lineHeight,

                        onValueChange = { state.novel.switchNovelLineHeight(it) },

                        valueRange = 1.2f..2.6f,

                    )



                    Text("左右边距：${state.novel.margin}dp", style = MaterialTheme.typography.labelMedium)

                    androidx.compose.material3.Slider(

                        value = state.novel.margin.toFloat(),

                        onValueChange = { state.novel.switchNovelMargin(it.toInt()) },

                        valueRange = 8f..80f,

                    )



                    Text("背景", style = MaterialTheme.typography.labelMedium)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                        listOf(

                            com.zycomic.app.desktop.NovelTheme.PAPER to "纸白",

                            com.zycomic.app.desktop.NovelTheme.SEPIA to "米黄",

                            com.zycomic.app.desktop.NovelTheme.DARK to "夜间",

                        ).forEach { (theme, label) ->

                            androidx.compose.material3.FilterChip(

                                selected = state.novel.theme == theme,

                                onClick = { state.novel.switchNovelTheme(theme) },

                                label = { Text(label) },

                            )

                        }

                    }



                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                        androidx.compose.material3.FilterChip(

                            selected = state.novel.serif,

                            onClick = { state.novel.switchNovelSerif(true) },

                            label = { Text("宋体") },

                        )

                        androidx.compose.material3.FilterChip(

                            selected = !state.novel.serif,

                            onClick = { state.novel.switchNovelSerif(false) },

                            label = { Text("黑体") },

                        )

                    }



                    OutlinedButton(onClick = { showTypo = false }) { Text("完成") }

                }

            }

        }

    }

}



/**

 * 小说封面：有图显示图，没图（或站点封面加密/防盗链）用文字占位。

 *

 * 占位图按书名哈希取渐变色 + 首字，保证列表不会出现一片空白。

 */

@Composable

fun NovelCover(

    coverUrl: String,

    title: String,

    modifier: Modifier = Modifier,

    bigInitial: Boolean = false,

) {

    val palette = listOf(

        Color(0xFF8E5A3C) to Color(0xFFD9A066),

        Color(0xFF355C7D) to Color(0xFF6C9BB5),

        Color(0xFF5B4B8A) to Color(0xFFA490C2),

        Color(0xFF2F6E5A) to Color(0xFF6FBF9F),

        Color(0xFF7A3B4E) to Color(0xFFC97D93),

        Color(0xFF4A4A55) to Color(0xFF8C8C99),

    )

    val pair = palette[(title.hashCode() and 0x7fffffff) % palette.size]

    val image = rememberRemoteImage(coverUrl.takeIf { it.isNotBlank() })



    Box(

        modifier = modifier.clip(RoundedCornerShape(8.dp)),

        contentAlignment = Alignment.Center,

    ) {

        if (image != null) {

            androidx.compose.foundation.Image(

                bitmap = image,

                contentDescription = title,

                contentScale = androidx.compose.ui.layout.ContentScale.Crop,

                modifier = Modifier.fillMaxSize(),

            )

        } else {

            Box(

                modifier = Modifier

                    .fillMaxSize()

                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(pair.first, pair.second))),

                contentAlignment = Alignment.Center,

            ) {

                Text(

                    text = title.trim().take(1).ifBlank { "书" },

                    fontSize = if (bigInitial) 40.sp else 22.sp,

                    color = Color.White.copy(alpha = 0.92f),

                    style = MaterialTheme.typography.titleLarge,

                )

            }

        }

    }

}

/** 按「第 X 卷 / 卷 N」把章节切成卷；没有卷名的归到第一段。 */
private data class VolumeSection(val title: String?, val entries: List<Pair<Int, com.zycomic.app.novel.NovelChapter>>)

private fun groupIntoVolumes(chapters: List<com.zycomic.app.novel.NovelChapter>): List<VolumeSection> {
    val volumeRegex = Regex(
        "^\\s*(第[0-9一二三四五六七八九十百千万零两〇]+卷|卷[0-9一二三四五六七八九十]+|Volume\\s*\\d+)",
        RegexOption.IGNORE_CASE,
    )
    val sections = mutableListOf<VolumeSection>()
    var currentTitle: String? = null
    var current = mutableListOf<Pair<Int, com.zycomic.app.novel.NovelChapter>>()
    chapters.forEachIndexed { index, chapter ->
        if (volumeRegex.containsMatchIn(chapter.title)) {
            if (current.isNotEmpty() || currentTitle != null) sections += VolumeSection(currentTitle, current)
            currentTitle = chapter.title
            current = mutableListOf(index to chapter)
        } else {
            current.add(index to chapter)
        }
    }
    if (current.isNotEmpty() || currentTitle != null) sections += VolumeSection(currentTitle, current)
    return sections
}

/** 小说列表行（列表模式）。 */
@Composable
private fun NovelRow(hit: NovelHit, cachedCount: Int = 0, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NovelCover(
                coverUrl = hit.cover,
                title = hit.title,
                modifier = Modifier.width(44.dp).aspectRatio(0.72f),
            )
            Column(Modifier.weight(1f)) {
                Text(hit.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hit.author.isNotBlank()) {
                    Text(
                        hit.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (cachedCount != 0) {
                Text(
                    text = if (cachedCount < 0) "本地" else "已缓存 $cachedCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
/** 卷分组（输入已带原始下标的有序列表）。 */
private fun groupIndexedIntoVolumes(
    chapters: List<Pair<Int, com.zycomic.app.novel.NovelChapter>>,
): List<VolumeSection> {
    val volumeRegex = Regex(
        "^\\s*(第[0-9一二三四五六七八九十百千万零两〇]+卷|卷[0-9一二三四五六七八九十]+|Volume\\s*\\d+)",
        RegexOption.IGNORE_CASE,
    )
    val sections = mutableListOf<VolumeSection>()
    var currentTitle: String? = null
    var current = mutableListOf<Pair<Int, com.zycomic.app.novel.NovelChapter>>()
    chapters.forEach { pair ->
        if (volumeRegex.containsMatchIn(pair.second.title)) {
            if (current.isNotEmpty() || currentTitle != null) sections += VolumeSection(currentTitle, current)
            currentTitle = pair.second.title
            current = mutableListOf(pair)
        } else {
            current.add(pair)
        }
    }
    if (current.isNotEmpty() || currentTitle != null) sections += VolumeSection(currentTitle, current)
    return sections
}
