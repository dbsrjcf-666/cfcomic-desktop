package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ReaderCommand
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * 阅读器。两种模式共用同一个"当前页"位置，切换模式时互相对齐。
 *
 * - WEBTOON（默认）：竖向连续滚动，`LazyColumn`，双击缩放 + 放大后拖拽；
 * - PAGED：单页左右翻页，`HorizontalPager`，图片按 Fit 居中。
 *
 * 对应 Android 端的 `WebtoonViewer` / `PagerViewer`（那边是 RecyclerView + 自定义
 * `ReaderPageImageView`，桌面端用 Compose 的两套滚动容器重写）。
 *
 * 尚未做：双页跨页匹配、超长图分块解码、按页跳转输入框。
 */
@Composable
fun ReaderScreen(state: AppState, reader: Screen.Reader) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val mode = state.readerMode

    // 两种模式共享的位置真相
    var pageIndex by remember(reader.chapterId) { mutableStateOf(reader.startPage) }

    // 分页模式下的双页：每屏两张，页码 0/1、2/3 …
    val double = state.doublePage && mode == ReaderMode.PAGED
    val rtl = state.rtl
    val screenCount = if (double) (reader.pages.size + 1) / 2 else reader.pages.size
    fun pageToScreen(page: Int): Int = if (double) (page / 2).coerceIn(0, (screenCount - 1).coerceAtLeast(0)) else page
    fun screenToPage(screen: Int): Int = if (double) {
        if (reader.pages.isEmpty()) 0 else (screen * 2).coerceIn(0, reader.pages.lastIndex)
    } else {
        screen.coerceIn(0, reader.pages.lastIndex.coerceAtLeast(0))
    }

    val listState = remember(reader.chapterId) { LazyListState(reader.startPage) }
    // 按章节 + 双页开关重建：pageCount 是 lambda，复用旧实例会拿到旧的屏数
    val pagerState = remember(reader.chapterId, double) {
        PagerState(currentPage = pageToScreen(reader.startPage), pageCount = { screenCount })
    }

    var scale by remember(reader.chapterId) { mutableStateOf(1f) }
    var pan by remember(reader.chapterId) { mutableStateOf(Offset.Zero) }

    // 章节目录：首次打开时拉一次章节列表
    var showChapters by remember(reader.chapterId) { mutableStateOf(false) }
    var chapters by remember(reader.chapterId) { mutableStateOf<List<com.zycomic.app.data.dto.Chapter>>(emptyList()) }
    LaunchedEffect(showChapters, reader.mangaId) {
        if (showChapters && chapters.isEmpty()) {
            chapters = state.chaptersOf(reader.mangaId)
        }
    }

    LaunchedEffect(reader.chapterId) { focusRequester.requestFocus() }

    // 章节页数变少时（换源/重下）把页码夹回有效范围，避免「第 30/10 页」
    LaunchedEffect(reader.pages.size) {
        if (reader.pages.isNotEmpty() && pageIndex > reader.pages.lastIndex) {
            pageIndex = reader.pages.lastIndex
        }
    }

    // 窗口层发来的阅读器命令（方向键/空格/Home/End）
    LaunchedEffect(state.readerCommand) {
        val event = state.readerCommand ?: return@LaunchedEffect
        val lastScreen = (screenCount - 1).coerceAtLeast(0)
        when (event.command) {
            ReaderCommand.NEXT -> {
                if (mode == ReaderMode.PAGED) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(lastScreen))
                } else {
                    val viewport = listState.layoutInfo.viewportSize.height.toFloat().takeIf { it > 0f } ?: 800f
                    listState.animateScrollBy(viewport * 0.9f)
                }
            }
            ReaderCommand.PREV -> {
                if (mode == ReaderMode.PAGED) {
                    pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                } else {
                    val viewport = listState.layoutInfo.viewportSize.height.toFloat().takeIf { it > 0f } ?: 800f
                    listState.animateScrollBy(-viewport * 0.9f)
                }
            }
            ReaderCommand.HOME -> {
                if (mode == ReaderMode.PAGED) pagerState.animateScrollToPage(0) else listState.animateScrollToItem(0)
            }
            ReaderCommand.END -> {
                if (mode == ReaderMode.PAGED) {
                    pagerState.animateScrollToPage(lastScreen)
                } else {
                    listState.animateScrollToItem(reader.pages.lastIndex.coerceAtLeast(0))
                }
            }
            else -> Unit
        }
        state.consumeReaderCommand()
    }

    // 进度：位置变化后防抖 400ms 再落盘（之前每翻一页都写库 + 重读书架，明显卡顿）
    LaunchedEffect(reader.chapterId) {
        snapshotFlow { pageIndex }
            .debounce(400)
            .distinctUntilChanged()
            .collect { state.recordProgress(reader, it) }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { pageIndex = it }
    }
    LaunchedEffect(pagerState, double) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { pageIndex = screenToPage(it) }
    }

    // 切换模式时把新容器对齐到当前位置
    LaunchedEffect(mode, reader.chapterId, double) {
        if (mode == ReaderMode.PAGED) {
            pagerState.scrollToPage(pageToScreen(pageIndex))
        } else {
            if (reader.pages.isNotEmpty()) listState.scrollToItem(pageIndex.coerceIn(0, reader.pages.lastIndex))
        }
    }

    // 预取：paged 取前后若干页，webtoon 取可见范围之后 5 / 之前 2
    LaunchedEffect(mode, reader.chapterId) {
        if (mode == ReaderMode.PAGED) {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { current ->
                    val firstPage = screenToPage(current)
                    val lastPageAround = screenToPage((current + 1).coerceAtMost((screenCount - 1).coerceAtLeast(0)))
                    val around = (firstPage..lastPageAround).filter { it in reader.pages.indices }
                    prefetch(around.map { reader.pages[it] }, scope)
                }
        } else {
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                val first = visible.firstOrNull()?.index
                val last = visible.lastOrNull()?.index
                if (first == null || last == null) null else Pair(first, last)
            }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { (first, last) ->
                    val ahead = ((last + 1)..(last + 5)).filter { it in reader.pages.indices }
                    val behind = ((first - 2)..(first - 1)).filter { it in reader.pages.indices }
                    prefetch((ahead + behind).map { reader.pages[it] }, scope)
                }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val lastPage = reader.pages.lastIndex
                    val lastScreen = (screenCount - 1).coerceAtLeast(0)
                    if (mode == ReaderMode.PAGED) {
                        when (event.key) {
                            Key.Spacebar, Key.PageDown, Key.DirectionRight -> {
                                scope.launch {
                                    pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(lastScreen))
                                }
                                true
                            }
                            Key.PageUp, Key.DirectionLeft -> {
                                scope.launch {
                                    pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                                }
                                true
                            }
                            Key.MoveHome -> {
                                scope.launch { pagerState.animateScrollToPage(0) }
                                true
                            }
                            Key.MoveEnd -> {
                                scope.launch { pagerState.animateScrollToPage(lastScreen) }
                                true
                            }
                            else -> false
                        }
                    } else {
                        val viewport = listState.layoutInfo.viewportSize.height.toFloat()
                        val delta = if (viewport > 0f) viewport * 0.9f else 800f
                        when (event.key) {
                            Key.Spacebar, Key.PageDown, Key.DirectionRight -> {
                                scope.launch { listState.animateScrollBy(delta) }
                                true
                            }
                            Key.PageUp, Key.DirectionLeft -> {
                                scope.launch { listState.animateScrollBy(-delta) }
                                true
                            }
                            Key.MoveHome -> {
                                scope.launch { listState.animateScrollToItem(0) }
                                true
                            }
                            Key.Plus, Key.Equals -> {
                                // 放大：条漫模式常用
                                scale = (scale + 0.25f).coerceAtMost(4f)
                                true
                            }
                            Key.Minus -> {
                                scale = (scale - 0.25f).coerceAtLeast(1f)
                                if (scale <= 1f) pan = Offset.Zero
                                true
                            }
                            Key.Zero -> {
                                scale = 1f
                                pan = Offset.Zero
                                true
                            }
                            Key.MoveEnd -> {
                                scope.launch { listState.animateScrollToItem(lastPage) }
                                true
                            }
                            else -> false
                        }
                    }
                },
        ) {
            if (mode == ReaderMode.PAGED) {
                // 点击左右三分之一翻页（双页模式一次翻两页）；桌面端鼠标用户主要靠点击
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("reader-pager")
                        .pointerInput(pagerState, screenCount, rtl) {
                            detectTapGestures { offset ->
                                val width = size.width.toFloat()
                                val lastScreen = (screenCount - 1).coerceAtLeast(0)
                                val next = (pagerState.currentPage + 1).coerceAtMost(lastScreen)
                                val prev = (pagerState.currentPage - 1).coerceAtLeast(0)
                                when {
                                    offset.x > width * 0.62f -> scope.launch {
                                        pagerState.animateScrollToPage(if (rtl) prev else next)
                                    }
                                    offset.x < width * 0.38f -> scope.launch {
                                        pagerState.animateScrollToPage(if (rtl) next else prev)
                                    }
                                }
                            }
                        },
                ) {
                    PagedContent(reader, pagerState, double = double, rtl = rtl, fallbackHosts = state.readerImageHosts, crop = state.readerCropBorders)
                }
            } else {
                WebtoonContent(
                    reader = reader,
                    listState = listState,
                    scale = scale,
                    pan = pan,
                    onScaleChange = { scale = it },
                    onPanChange = { pan = it },
                )
            }
        }

        // 亮度：用一层黑色蒙版压暗（不拦截点击）
        if (state.readerBrightness < 100) {
            val alpha = ((100 - state.readerBrightness) / 100f) * 0.75f
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = alpha)))
        }

        if (!state.readerImmersive) {
            ReaderTopBar(
                state = state,
                reader = reader,
                mode = mode,
                pageIndex = pageIndex,
                onPrevChapter = { id -> scope.launch { state.openAdjacentChapter(reader, id, pageIndex) } },
                onNextChapter = { id -> scope.launch { state.openAdjacentChapter(reader, id, pageIndex) } },
                onOpenChapters = { showChapters = true },
            )
        } else {
            // 沉浸模式：顶部居中的高对比胶囊，保证一眼能看到
            Surface(
                color = Color(0xFF2B2B2B).copy(alpha = 0.92f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    Text("沉浸模式", color = Color(0xFFBFC9D9), fontSize = 11.sp)
                    TextButton(onClick = { state.switchReaderImmersive(false) }) {
                        Text("退出（Esc）", color = Color(0xFFFFB35C), fontSize = 12.sp)
                    }
                }
            }
        }



        if (showChapters) {
            ChapterPickerDialog(
                chapters = chapters,
                currentChapterId = reader.chapterId,
                onSelect = { chapter ->
                    showChapters = false
                    scope.launch {
                        state.openChapter(
                            mangaId = reader.mangaId,
                            mangaTitle = reader.mangaTitle,
                            coverUrl = reader.coverUrl,
                            chapterId = chapter.id,
                            chapterName = chapter.name,
                            startPage = 0,
                        )
                    }
                },
                onDismiss = { showChapters = false },
            )
        }

        if (state.busy) {
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = Color.White)
                    Spacer(Modifier.width(10.dp))
                    Text(state.status.ifBlank { "加载中…" }, color = Color.White, fontSize = 12.sp)
                }
            }
        }

        Surface(
            color = Color.Black.copy(alpha = 0.45f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (mode == ReaderMode.PAGED) {
                    Text("← / → 翻页 · Home/End 首尾", color = Color(0xFFBDBDBD), fontSize = 11.sp)
                } else {
                    Text("Space / → 下翻 · ← 上翻 · 双击放大", color = Color(0xFFBDBDBD), fontSize = 11.sp)
                }
                Text("顶部可切条漫/分页、翻上一话/下一话", color = Color(0xFFBDBDBD), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun WebtoonContent(
    reader: Screen.Reader,
    fallbackHosts: List<String> = emptyList(),
    listState: LazyListState,
    scale: Float,
    pan: Offset,
    onScaleChange: (Float) -> Unit,
    onPanChange: (Offset) -> Unit,
) {
    val zoomed = scale > 1.01f

    val panModifier = if (zoomed) {
        Modifier.pointerInput(scale) {
            detectDragGestures { change, delta ->
                change.consume()
                onPanChange(pan + delta)
            }
        }
    } else {
        Modifier
    }

    val doubleTapModifier = Modifier.pointerInput(Unit) {
        detectTapGestures(
            onDoubleTap = {
                if (zoomed) {
                    onScaleChange(1f)
                    onPanChange(Offset.Zero)
                } else {
                    onScaleChange(2.2f)
                }
            },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = pan.x,
                translationY = pan.y,
            )
            .then(panModifier)
            .then(doubleTapModifier),
    ) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(reader.pages) { index, url ->
                WebtoonPage(url = url, index = index, total = reader.pages.size, fallbacks = fallbacksOf(url, fallbackHosts))
            }
        }
    }
}

@Composable
private fun PagedContent(reader: Screen.Reader, pagerState: PagerState, double: Boolean, rtl: Boolean, fallbackHosts: List<String> = emptyList(), crop: Boolean = false) {
    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize(), reverseLayout = rtl) { screen ->
        if (!double) {
            PagedImage(url = reader.pages[screen], label = "${screen + 1} / ${reader.pages.size}", fallbacks = fallbacksOf(reader.pages[screen], fallbackHosts), crop = crop)
        } else {
            val left = screen * 2
            val rightPage = left + 1
            // 日漫方向：偶数页在右、奇数页在左
            val firstIndex = if (rtl) rightPage.coerceAtMost(reader.pages.lastIndex) else left
            val secondIndex = if (rtl) left else rightPage
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (firstIndex in reader.pages.indices) {
                        PagedImage(url = reader.pages[firstIndex], label = "${firstIndex + 1}", fallbacks = fallbacksOf(reader.pages[firstIndex], fallbackHosts), crop = crop)
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (secondIndex in reader.pages.indices) {
                        PagedImage(url = reader.pages[secondIndex], label = "${secondIndex + 1}", fallbacks = fallbacksOf(reader.pages[secondIndex], fallbackHosts), crop = crop)
                    }
                }
            }
        }
    }
}

@Composable
private fun PagedImage(
    url: String,
    label: String,
    fallbacks: List<String> = emptyList(),
    crop: Boolean = false,
) {
    val bitmap = rememberRemoteImage(url, fallbacks)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "第 $label 页",
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(10.dp))
                Text(label, color = Color(0xFF7A7A7A), fontSize = 12.sp)
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun ReaderTopBar(
    state: AppState,
    reader: Screen.Reader,
    mode: ReaderMode,
    pageIndex: Int,
    onPrevChapter: (String) -> Unit,
    onNextChapter: (String) -> Unit,
    onOpenChapters: () -> Unit,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Surface(
        color = Color.Black.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = {
                // 退出前先把当前页写进进度，避免刚好在防抖窗口里丢进度
                scope.launch {
                    state.recordProgress(reader, pageIndex)
                    state.back()
                }
            }) {
                Text("← 退出", color = Color.White)
            }

            // 回详情页（不是退出阅读器）
            TextButton(onClick = {
                state.go(
                    Screen.Detail(
                        com.zycomic.app.data.dto.Manga(
                            id = reader.mangaId,
                            name = reader.mangaTitle,
                            picx = reader.coverUrl,
                        ),
                    ),
                )
            }) {
                Text("详情", color = Color.White)
            }

            Text(
                text = reader.displayTitle,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            // 书签：标记当前页（再点取消）
            val marked = state.bookmarkFor(reader.mangaId, reader.chapterId, pageIndex) != null
            TextButton(onClick = { state.toggleBookmark(reader, pageIndex) }) {
                Text(if (marked) "★ 已标记" else "☆ 书签", color = if (marked) Color(0xFFFFC15E) else Color.White)
            }

            TextButton(onClick = onOpenChapters) {
                Text("目录", color = Color.White)
            }

            TextButton(
                onClick = {
                    state.switchReaderMode(if (mode == ReaderMode.PAGED) ReaderMode.WEBTOON else ReaderMode.PAGED)
                },
            ) {
                Text(if (mode == ReaderMode.PAGED) "分页" else "条漫", color = Color(0xFF9FD7FF))
            }

            if (mode == ReaderMode.PAGED) {
                TextButton(onClick = { state.switchDoublePage() }) {
                    Text(if (state.doublePage) "双页✓" else "双页", color = Color(0xFF9FD7FF))
                }
                TextButton(onClick = { state.switchRtl() }) {
                    Text(if (state.rtl) "从右到左✓" else "从右到左", color = Color(0xFF9FD7FF))
                }
            }

            Text(
                text = "第 ${pageIndex + 1} / ${reader.pages.size} 页",
                color = Color(0xFFCCCCCC),
                style = MaterialTheme.typography.labelSmall,
            )

            reader.prevChapterId?.let { prevId ->
                TextButton(onClick = { onPrevChapter(prevId) }, enabled = !state.busy) {
                    Text("上一话", color = Color.White)
                }
            }

            reader.nextChapterId?.let { nextId ->
                TextButton(onClick = { onNextChapter(nextId) }, enabled = !state.busy) {
                    Text("下一话", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun WebtoonPage(url: String, index: Int, total: Int, fallbacks: List<String> = emptyList()) {
    val bitmap = rememberRemoteImage(url)

    Box(
        modifier = Modifier.fillMaxWidth().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "第 ${index + 1} 页",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            // 占位高度按常见条漫页面比例，避免加载完成后位置大幅跳动
            Column(
                modifier = Modifier.fillMaxWidth().aspectRatio(0.62f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(10.dp))
                Text("${index + 1} / $total", color = Color(0xFF7A7A7A), fontSize = 12.sp)
            }
        }
    }
}

/** 同一张图换备用图源域名，用于加载失败重试。 */
private fun fallbacksOf(url: String, hosts: List<String>): List<String> =
    if (url.startsWith("file:")) emptyList()
    else hosts.map { host -> withImageHost(url, host) }.filter { it != url }
