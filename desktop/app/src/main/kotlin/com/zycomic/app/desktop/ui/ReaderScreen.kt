package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.READER_ZOOM_MAX
import com.zycomic.app.desktop.READER_ZOOM_MIN
import com.zycomic.app.desktop.READER_ZOOM_STEP
import com.zycomic.app.desktop.ReaderCommand
import com.zycomic.app.desktop.ReaderFilter
import com.zycomic.app.desktop.ReaderMode
import com.zycomic.app.desktop.Screen
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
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
 * 尚未做：双页跨页匹配（横版跨页自动整幅）、超长图分块解码。
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ReaderScreen(state: AppState, reader: Screen.Reader) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val mode = state.readerMode

    // 两种模式共享的位置真相
    var pageIndex by remember(reader.chapterId) { mutableStateOf(reader.startPage) }

    // 分页模式下的双页：每屏两张，横版跨页图独占一屏（跨页匹配）
    val double = state.doublePage && mode == ReaderMode.PAGED
    val rtl = state.rtl
    val screens: List<List<Int>> = if (double) {
        buildDoubleScreens(reader.pages) { ImageAspectCache.aspectOf(it) }
    } else {
        reader.pages.indices.map { listOf(it) }
    }
    val screenCount = screens.size
    fun pageToScreen(page: Int): Int = if (double) {
        screens.indexOfFirst { page in it }.coerceAtLeast(0)
    } else {
        page
    }
    fun screenToPage(screen: Int): Int = if (double) {
        screens.getOrNull(screen)?.firstOrNull() ?: 0
    } else {
        screen.coerceIn(0, reader.pages.lastIndex.coerceAtLeast(0))
    }

    val listState = remember(reader.chapterId) { LazyListState(reader.startPage) }
    // 按章节 + 分屏结构重建：pageCount 是 lambda，且跨页匹配会随图片宽高到达而变化
    val pagerState = remember(reader.chapterId, screens) {
        PagerState(currentPage = pageToScreen(pageIndex), pageCount = { screens.size })
    }

    // 自动滚动开关不落库：每次进阅读器 / 换章 / 切模式都从 OFF 开始
    val autoScrollSpeed = state.readerAutoScrollSpeed
    var autoScrollPhase by remember(reader.chapterId) { mutableStateOf(AutoScrollPhase.OFF) }
    fun updateAutoScrollPhase(action: AutoScrollAction) {
        autoScrollPhase = nextAutoScrollPhase(autoScrollPhase, action, listState.canScrollForward)
    }

    // 缩放持久化在 AppState（「连续阅读时想小一点」只需设一次，换话/重启保持）；
    // 平移是临时状态，换话重置
    val scale = state.readerZoom
    var pan by remember(reader.chapterId) { mutableStateOf(Offset.Zero) }
    fun setZoom(value: Float) {
        updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
        state.switchReaderZoom(value)
        if (state.readerZoom <= 1f) pan = Offset.Zero
    }

    // 章节目录：首次打开时拉一次章节列表
    var showChapters by remember(reader.chapterId) { mutableStateOf(false) }
    // 页码跳转（点顶栏页码/进度条都能用）
    var showJump by remember(reader.chapterId) { mutableStateOf(false) }
    // 一次性提示（保存图片成功/失败），2.6 秒后自动消失
    var toast by remember(reader.chapterId) { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(2_600)
            toast = null
        }
    }
    // 翻页：关掉「翻页动画」后键盘/点击/命令翻页是瞬切
    fun animateToPage(target: Int) {
        scope.launch {
            if (state.readerPageAnimation) pagerState.animateScrollToPage(target) else pagerState.scrollToPage(target)
        }
    }
    // 跳到指定页（进度条、跳页框都用它）
    fun seekTo(page: Int) {
        if (reader.pages.isEmpty()) return
        updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
        val target = page.coerceIn(0, reader.pages.lastIndex)
        pageIndex = target
        if (mode == ReaderMode.PAGED) {
            scope.launch { pagerState.scrollToPage(pageToScreen(target)) }
        } else {
            scope.launch { listState.scrollToItem(target) }
        }
    }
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
        updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
        when (event.command) {
            ReaderCommand.NEXT -> {
                if (mode == ReaderMode.PAGED) {
                    animateToPage((pagerState.currentPage + 1).coerceAtMost(lastScreen))
                } else {
                    val viewport = listState.layoutInfo.viewportSize.height.toFloat().takeIf { it > 0f } ?: 800f
                    listState.animateScrollBy(viewport * 0.9f)
                }
            }
            ReaderCommand.PREV -> {
                if (mode == ReaderMode.PAGED) {
                    animateToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                } else {
                    val viewport = listState.layoutInfo.viewportSize.height.toFloat().takeIf { it > 0f } ?: 800f
                    listState.animateScrollBy(-viewport * 0.9f)
                }
            }
            ReaderCommand.HOME -> {
                if (mode == ReaderMode.PAGED) animateToPage(0) else listState.animateScrollToItem(0)
            }
            ReaderCommand.END -> {
                if (mode == ReaderMode.PAGED) {
                    animateToPage(lastScreen)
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

    // 切换模式 / 分屏结构变化（跨页匹配）时把新容器对齐到当前位置
    LaunchedEffect(mode, reader.chapterId, pagerState) {
        if (mode == ReaderMode.PAGED) {
            pagerState.scrollToPage(pageToScreen(pageIndex))
        } else {
            if (reader.pages.isNotEmpty()) listState.scrollToItem(pageIndex.coerceIn(0, reader.pages.lastIndex))
        }
    }

    // 整章预取：打开章节后把「当前页之后的所有图片」排队下载进磁盘缓存。
    // 只下字节不解码，所以不会挤爆内存；翻页时命中本地缓存，几乎瞬开。
    LaunchedEffect(reader.chapterId, reader.pages, state.readerPreloadChapter, state.readerPrefetchConcurrency) {
        if (!state.readerPreloadChapter || reader.pages.isEmpty()) {
            ReaderPrefetcher.cancel()
            return@LaunchedEffect
        }
        // 当前页往后优先（最可能马上要看），再看已经翻过的部分（往回翻也快）
        ReaderPrefetcher.start(
            prefetchOrder(reader.pages, pageIndex),
            scope,
            concurrency = state.readerPrefetchConcurrency,
        )
    }

    // 下一话预热：读到本章倒数第 3 页时，先取下一话的页表 + 前 10 页，
    // 换话时不用再从零开始等（独立队列，不影响当前话的进度）
    LaunchedEffect(
        reader.chapterId,
        reader.nextChapterId,
        state.readerPreloadChapter,
        state.readerPreloadNextChapter,
        state.nextChapterPrefetchPages,
        state.readerPrefetchConcurrency,
    ) {
        val nextId = reader.nextChapterId
        if (nextId.isNullOrBlank() || !state.readerPreloadChapter || !state.readerPreloadNextChapter) {
            NextChapterPrefetcher.cancel()
            return@LaunchedEffect
        }
        val trigger = (reader.pages.lastIndex - 2).coerceAtLeast(0)
        snapshotFlow { pageIndex }.first { it >= trigger }
        val nextPages = state.peekChapterPages(
            mangaId = reader.mangaId,
            mangaTitle = reader.mangaTitle,
            coverUrl = reader.coverUrl,
            chapterId = nextId,
        )
        NextChapterPrefetcher.start(
            nextPages,
            scope,
            limit = state.nextChapterPrefetchPages,
            concurrency = state.readerPrefetchConcurrency,
        )
    }

    // 预取：paged 取前后若干页，webtoon 取可见范围之后 5 / 之前 2
    LaunchedEffect(mode, reader.chapterId) {
        if (mode == ReaderMode.PAGED) {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { current ->
                    val firstPage = screenToPage(current)
                    val lastPageAround = screenToPage((current + 1).coerceAtMost((screenCount - 1).coerceAtLeast(0)))
                    // 当前屏已经是可见项，真正要提前的是后面几屏（之前这里只取了当前屏，等于没预取）
                    val ahead = ((lastPageAround + 1)..(lastPageAround + 4)).filter { it in reader.pages.indices }
                    val around = (firstPage..lastPageAround).filter { it in reader.pages.indices }
                    prefetch((around + ahead).map { reader.pages[it] }, scope)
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

    // 切模式 / 换章后不允许继续自动滚动
    LaunchedEffect(mode, reader.chapterId) {
        autoScrollPhase = AutoScrollPhase.OFF
    }
    // 用户拖动列表（区别于程序 scrollBy）时暂停自动滚动
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
            }
        }
    }
    // 条漫自动滚动循环：用 scrollBy 步进（不叠动画），到底按状态机停住，不做自动翻章
    LaunchedEffect(autoScrollPhase, mode, autoScrollSpeed, reader.chapterId) {
        if (mode != ReaderMode.WEBTOON || autoScrollPhase != AutoScrollPhase.RUNNING) return@LaunchedEffect
        while (true) {
            if (!listState.canScrollForward) {
                autoScrollPhase = nextAutoScrollPhase(autoScrollPhase, AutoScrollAction.REACHED_END, false)
                return@LaunchedEffect
            }
            val viewport = listState.layoutInfo.viewportSize.height.toFloat()
            val step = autoScrollStep(autoScrollSpeed, viewport)
            listState.scrollBy(step.stepPx)
            kotlinx.coroutines.delay(step.intervalMs)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                // Ctrl+滚轮缩放：桌面端最顺手的缩放方式（不按 Ctrl 时滚轮照常滚动）
                .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
                    val modifiers = event.keyboardModifiers
                    if (!modifiers.isCtrlPressed) return@onPointerEvent
                    val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (delta != 0f) {
                        // scrollDelta 的单位因设备而异（像素/行），这里只看方向，每次滚一格按一档缩放
                        val step = if (delta > 0f) -READER_ZOOM_STEP else READER_ZOOM_STEP
                        setZoom(scale + step)
                        event.changes.forEach { it.consume() }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val lastPage = reader.pages.lastIndex
                    val lastScreen = (screenCount - 1).coerceAtLeast(0)
                    // 缩放键两种模式都生效：+ / = 放大、- 缩小、0 还原（条漫可缩到 50%）
                    when (event.key) {
                        Key.Plus, Key.Equals -> {
                            setZoom(scale + READER_ZOOM_STEP)
                            return@onPreviewKeyEvent true
                        }
                        Key.Minus -> {
                            setZoom(scale - READER_ZOOM_STEP)
                            return@onPreviewKeyEvent true
                        }
                        Key.Zero -> {
                            setZoom(1f)
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                    if (mode == ReaderMode.PAGED) {
                        when (event.key) {
                            Key.Spacebar, Key.PageDown, Key.DirectionRight -> {
                                animateToPage((pagerState.currentPage + 1).coerceAtMost(lastScreen))
                                true
                            }
                            Key.PageUp, Key.DirectionLeft -> {
                                animateToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                                true
                            }
                            Key.MoveHome -> {
                                animateToPage(0)
                                true
                            }
                            Key.MoveEnd -> {
                                animateToPage(lastScreen)
                                true
                            }
                            else -> false
                        }
                    } else {
                        val viewport = listState.layoutInfo.viewportSize.height.toFloat()
                        val delta = if (viewport > 0f) viewport * 0.9f else 800f
                        when (event.key) {
                            Key.Spacebar -> {
                                // 自动滚动开启/暂停时空格只切换暂停/恢复；未开启保持原「下翻一屏」
                                if (autoScrollPhase != AutoScrollPhase.OFF) {
                                    updateAutoScrollPhase(AutoScrollAction.PAUSE_OR_RESUME)
                                } else {
                                    scope.launch { listState.animateScrollBy(delta) }
                                }
                                true
                            }
                            Key.PageDown, Key.DirectionRight -> {
                                updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
                                scope.launch { listState.animateScrollBy(delta) }
                                true
                            }
                            Key.PageUp, Key.DirectionLeft -> {
                                updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
                                scope.launch { listState.animateScrollBy(-delta) }
                                true
                            }
                            Key.MoveHome -> {
                                updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
                                scope.launch { listState.animateScrollToItem(0) }
                                true
                            }
                            Key.MoveEnd -> {
                                updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION)
                                scope.launch { listState.animateScrollToItem(lastPage) }
                                true
                            }
                            else -> false
                        }
                    }
                },
        ) {
            if (mode == ReaderMode.PAGED) {
                // 查区与动作都可在设置里改，统一由 resolveTapZoneAction 决定（双页模式一次翻两页）；桌面端鼠标用户主要靠点击
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("reader-pager")
                        .pointerInput(
                            pagerState,
                            screenCount,
                            rtl,
                            state.readerTapLeft,
                            state.readerTapCenter,
                            state.readerTapRight,
                        ) {
                            detectTapGestures { offset ->
                                val width = size.width.toFloat()
                                val lastScreen = (screenCount - 1).coerceAtLeast(0)
                                val next = (pagerState.currentPage + 1).coerceAtMost(lastScreen)
                                val prev = (pagerState.currentPage - 1).coerceAtLeast(0)
                                when (
                                    resolveTapZoneAction(
                                        offset.x,
                                        width,
                                        state.readerTapLeft,
                                        state.readerTapCenter,
                                        state.readerTapRight,
                                        rtl,
                                    )
                                ) {
                                    TapZoneAction.PREV -> animateToPage(prev)
                                    TapZoneAction.NEXT -> animateToPage(next)
                                    TapZoneAction.MENU -> state.switchReaderImmersive(!state.readerImmersive)
                                    TapZoneAction.NONE -> Unit
                                }
                            }
                        },
                ) {
                    PagedContent(
                        reader,
                        pagerState,
                        screens = screens,
                        rtl = rtl,
                        fallbackHosts = state.readerImageHosts,
                        crop = state.readerCropBorders,
                        filter = state.readerFilter,
                        zoom = scale,
                        pan = pan,
                        onPanChange = { pan = it },
                    )
                }
            } else {
                WebtoonContent(
                    reader = reader,
                    listState = listState,
                    scale = scale,
                    pan = pan,
                    onScaleChange = { setZoom(it) },
                    onPanChange = { pan = it },
                    filter = state.readerFilter,
                    onNextChapter = reader.nextChapterId?.let { id ->
                        { scope.launch { state.openAdjacentChapter(reader, id, pageIndex) } }
                    },
                    onTap = {
                        // 自动滚动已开启时单击只做暂停/恢复；未开启保持无动作（双击缩放不变）
                        if (autoScrollPhase != AutoScrollPhase.OFF) {
                            updateAutoScrollPhase(AutoScrollAction.PAUSE_OR_RESUME)
                        }
                    },
                    onUserInteraction = { updateAutoScrollPhase(AutoScrollAction.MANUAL_INTERACTION) },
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
                zoom = scale,
                autoScrollPhase = autoScrollPhase,
                onToggleAutoScroll = {
                    updateAutoScrollPhase(AutoScrollAction.TOGGLE_ON_OFF)
                    // 点完顶栏按钮把焦点还给阅读区，否则紧接着按空格会落在按钮上而不是暂停滚动
                    focusRequester.requestFocus()
                },
                onZoomIn = { setZoom(scale + READER_ZOOM_STEP) },
                onZoomOut = { setZoom(scale - READER_ZOOM_STEP) },
                onZoomReset = { setZoom(1f) },
                onPrevChapter = { id -> scope.launch { state.openAdjacentChapter(reader, id, pageIndex) } },
                onNextChapter = { id -> scope.launch { state.openAdjacentChapter(reader, id, pageIndex) } },
                onOpenChapters = { showChapters = true },
                onRequestJump = { showJump = true },
                onSavePage = {
                    scope.launch {
                        val saved = state.saveReaderPage(reader, pageIndex)
                        toast = if (saved != null) "已保存到 $saved" else "保存失败：图片还没下载好或写盘失败"
                    }
                },
            )
        } else {
            // 沉浸模式：顶部居中的高对比胶囊，保证一眼能看到
            Surface(
                color = ReaderPalette.bar.copy(alpha = 0.92f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    Text("沉浸模式", color = ReaderPalette.hint, fontSize = 11.sp)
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
                            chapterList = chapters,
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

        // 底部进度条：拖一下就能跳页（条漫/分页通用）
        if (!state.readerImmersive && reader.pages.size > 1) {
            Surface(
                color = ReaderPalette.bar.copy(alpha = 0.78f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .testTag("reader-progress"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                ) {
                    Slider(
                        value = pageIndex.coerceIn(0, reader.pages.lastIndex).toFloat(),
                        onValueChange = { seekTo(it.roundToInt()) },
                        valueRange = 0f..reader.pages.lastIndex.toFloat(),
                        modifier = Modifier.width(300.dp).testTag("reader-progress-slider"),
                    )
                }
            }
        }

        // 分页模式读到最后一页：底部给个「下一话」大按钮（沉浸模式也能用）
        val nextChapterId = reader.nextChapterId
        if (mode == ReaderMode.PAGED && nextChapterId != null && !state.busy &&
            pagerState.currentPage >= (screenCount - 1).coerceAtLeast(0)
        ) {
            Button(
                onClick = { scope.launch { state.openAdjacentChapter(reader, nextChapterId, pageIndex) } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 76.dp)
                    .testTag("reader-next-chapter"),
            ) { Text("下一话 →") }
        }

        if (showJump) {
            PageJumpDialog(
                current = pageIndex,
                total = reader.pages.size,
                onJump = { page ->
                    showJump = false
                    seekTo(page)
                },
                onDismiss = { showJump = false },
            )
        }

        // 保存图片等一次性提示
        toast?.let { message ->
            Surface(
                color = Color.Black.copy(alpha = 0.8f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 72.dp)
                    .testTag("reader-toast"),
            ) {
                Text(
                    text = message,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        Surface(
            color = Color.Black.copy(alpha = 0.45f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (mode == ReaderMode.PAGED) {
                    Text("← / → 翻页 · Home/End 首尾 · + / - 缩放", color = ReaderPalette.hint, fontSize = 11.sp)
                } else {
                    Text("Space / → 下翻 · ← 上翻 · 双击放大 · + / - / 0 缩放", color = ReaderPalette.hint, fontSize = 11.sp)
                }
                Text("顶部可切条漫/分页、翻上一话/下一话 · 缩放会记住", color = ReaderPalette.hint, fontSize = 11.sp)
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
    filter: ReaderFilter = ReaderFilter.NORMAL,
    onNextChapter: (() -> Unit)? = null,
    onTap: () -> Unit = {},
    onUserInteraction: () -> Unit = {},
) {
    val zoomed = scale > 1.01f
    // 小于 100% 时不做整层缩放：那样只是把画面缩小、四周留黑边，滚动距离还不变；
    // 改成让每一页按比例变窄并居中，图片变小的同时一屏能看到更多内容，滚动也同步变短。
    val shrinkFraction = if (scale < 0.99f) scale else 1f
    val latestPan by androidx.compose.runtime.rememberUpdatedState(pan)
    val latestOnTap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val latestOnUserInteraction by androidx.compose.runtime.rememberUpdatedState(onUserInteraction)
    // pointerInput(Unit) 不会随重组重启，直接捕获 zoomed 会让第二次双击读到旧的 1f 状态
    val latestZoomed by androidx.compose.runtime.rememberUpdatedState(zoomed)
    val latestScaleChange by androidx.compose.runtime.rememberUpdatedState(onScaleChange)
    val latestPanChange by androidx.compose.runtime.rememberUpdatedState(onPanChange)

    val panModifier = if (zoomed) {
        Modifier.pointerInput(scale) {
            detectDragGestures(
                onDragStart = { latestOnUserInteraction() },
            ) { change, delta ->
                change.consume()
                onPanChange(latestPan + delta)
            }
        }
    } else {
        Modifier
    }

    // 单击必须和双击放在同一个 detectTapGestures 里，另挂 pointerInput 会让双击失效
    val doubleTapModifier = Modifier.pointerInput(Unit) {
        detectTapGestures(
            onTap = { latestOnTap() },
            onDoubleTap = {
                if (latestZoomed) {
                    latestScaleChange(1f)
                    latestPanChange(Offset.Zero)
                } else {
                    latestScaleChange(2f)
                }
            },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (zoomed) {
                    Modifier.graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = pan.x,
                        translationY = pan.y,
                    )
                } else {
                    Modifier
                },
            )
            .then(panModifier)
            .then(doubleTapModifier)
            .testTag("reader-webtoon"),
    ) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(reader.pages) { index, url ->
                WebtoonPage(
                    url = url,
                    index = index,
                    total = reader.pages.size,
                    fallbacks = fallbacksOf(url, fallbackHosts),
                    widthFraction = shrinkFraction,
                    filter = filter,
                )
            }
            // 章末：直接给「下一话」大按钮，免得滚到底还要回顶部点
            if (onNextChapter != null) {
                item(key = "next-chapter-footer") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = onNextChapter,
                            modifier = Modifier.testTag("reader-next-chapter-footer"),
                        ) { Text("下一话 →") }
                    }
                }
            }
        }
    }
}

/**
 * 双页模式分屏：横版跨页图（宽高比 > [SPREAD_ASPECT]）独占一屏，其余两页一屏。
 *
 * 还不知道宽高的页按竖版处理（两页一屏），等图片解码出宽高后自动重排。
 * 抽成纯函数方便单测。
 */
internal const val SPREAD_ASPECT = 1.15f

internal fun buildDoubleScreens(pages: List<String>, aspectOf: (String) -> Float?): List<List<Int>> {
    val out = mutableListOf<List<Int>>()
    var i = 0
    while (i < pages.size) {
        val current = aspectOf(pages[i]) ?: 0f
        val next = if (i + 1 < pages.size) aspectOf(pages[i + 1]) ?: 0f else 0f
        if (current > SPREAD_ASPECT || i + 1 >= pages.size || next > SPREAD_ASPECT) {
            out += listOf(i)
            i += 1
        } else {
            out += listOf(i, i + 1)
            i += 2
        }
    }
    return out
}

@Composable
private fun PagedContent(
    reader: Screen.Reader,
    pagerState: PagerState,
    screens: List<List<Int>>,
    rtl: Boolean,
    fallbackHosts: List<String> = emptyList(),
    crop: Boolean = false,
    filter: ReaderFilter = ReaderFilter.NORMAL,
    zoom: Float = 1f,
    pan: Offset = Offset.Zero,
    onPanChange: (Offset) -> Unit = {},
) {
    val zoomed = zoom > 1.01f
    val latestPan by androidx.compose.runtime.rememberUpdatedState(pan)
    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize(), reverseLayout = rtl) { screen ->
        // 缩放作用在每页内容上（而不是整层）：分页模式放大后可以拖拽平移
        val pageModifier = Modifier
            .fillMaxSize()
            .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y)
            .then(
                if (zoomed) {
                    Modifier.pointerInput(zoom) {
                        detectDragGestures { change, delta ->
                            change.consume()
                            onPanChange(latestPan + delta)
                        }
                    }
                } else {
                    Modifier
                },
            )
        Box(pageModifier) {
            val indices = screens.getOrNull(screen).orEmpty().filter { it in reader.pages.indices }
            if (indices.size <= 1) {
                indices.firstOrNull()?.let { index ->
                    PagedImage(
                        url = reader.pages[index],
                        label = "${index + 1} / ${reader.pages.size}",
                        fallbacks = fallbacksOf(reader.pages[index], fallbackHosts),
                        crop = crop,
                        filter = filter,
                    )
                }
            } else {
                // 日漫方向：偶数页在右、奇数页在左 → 屏内顺序反过来
                val ordered = if (rtl) indices.reversed() else indices
                Row(Modifier.fillMaxSize()) {
                    ordered.forEach { index ->
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            PagedImage(
                                url = reader.pages[index],
                                label = "${index + 1}",
                                fallbacks = fallbacksOf(reader.pages[index], fallbackHosts),
                                crop = crop,
                                filter = filter,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 图片加载失败后自动重试的次数与间隔（共重试 N 次，间隔按数组顺序）。 */
private const val IMAGE_AUTO_RETRY = 2
private val IMAGE_RETRY_DELAYS = longArrayOf(1_200L, 3_000L)

/**
 * 阅读器里的一张图：加载中显示转圈，**失败时自动重试**，仍失败才显示原因和「重试」。
 *
 * 之前失败也会一直转圈，用户没法区分「慢」和「挂了」，也看不到图片域名到底能不能访问。
 */
@Composable
private fun ReaderImage(
    url: String,
    fallbacks: List<String>,
    contentDescription: String,
    contentScale: ContentScale,
    modifier: Modifier,
    placeholderAspect: Float? = null,
    label: String = "",
    filter: ReaderFilter = ReaderFilter.NORMAL,
) {
    var attempt by remember(url) { mutableIntStateOf(0) }
    var bitmap by remember(url) { mutableStateOf(RemoteImageCache.get(url)) }
    var failed by remember(url) { mutableStateOf(false) }
    var retrying by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url, attempt) {
        val cached = bitmap
        if (cached != null) {
            ImageAspectCache.remember(url, cached)
            return@LaunchedEffect
        }
        failed = false
        var tries = 0
        while (true) {
            // 自动重试也要清失败标记，否则会被上一轮的失败拦住
            RemoteImageCache.clearFailed(url)
            val loaded = loadRemoteImageWithFallback(url, fallbacks)
            if (loaded != null) {
                bitmap = loaded
                // 宽高比记在组合线程里：双页跨页匹配靠它判断横版页，写在这里才能可靠触发重排
                ImageAspectCache.remember(url, loaded)
                retrying = false
                return@LaunchedEffect
            }
            if (tries >= IMAGE_AUTO_RETRY) break
            retrying = true
            kotlinx.coroutines.delay(IMAGE_RETRY_DELAYS[tries])
            tries++
        }
        retrying = false
        failed = true
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image != null -> Image(
                bitmap = image,
                contentDescription = contentDescription,
                contentScale = contentScale,
                colorFilter = filter.toColorFilter(),
                modifier = Modifier.fillMaxSize(),
            )
            failed -> Column(
                modifier = if (placeholderAspect != null) Modifier.fillMaxWidth().aspectRatio(placeholderAspect) else Modifier,
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("图片加载失败", color = ReaderPalette.error, fontSize = 12.sp)
                if (label.isNotBlank()) {
                    // 页码单独一个节点：测试和用户都要能直接看到「第几页」
                    Text(label, color = ReaderPalette.placeholder, fontSize = 12.sp)
                }
                Text(
                    url.substringAfter("://").take(60),
                    color = ReaderPalette.placeholder,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                TextButton(onClick = { attempt++ }) { Text("重试", color = Color.White) }
            }
            else -> Column( // 加载中的占位
                modifier = if (placeholderAspect != null) Modifier.fillMaxWidth().aspectRatio(placeholderAspect) else Modifier,
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                if (label.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(label, color = ReaderPalette.placeholder, fontSize = 12.sp)
                }
                if (retrying) {
                    Spacer(Modifier.height(6.dp))
                    Text("加载失败，正在自动重试…", color = ReaderPalette.hint, fontSize = 11.sp)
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
    filter: ReaderFilter = ReaderFilter.NORMAL,
) {
    ReaderImage(
        url = url,
        fallbacks = fallbacks,
        contentDescription = "第 $label 页",
        contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
        label = label,
        filter = filter,
    )
}

/** 阅读滤镜 → Compose 颜色矩阵；原图返回 null，避免多余的合成开销。 */
internal fun ReaderFilter.toColorFilter(): ColorFilter? = when (this) {
    ReaderFilter.NORMAL -> null
    ReaderFilter.GRAYSCALE -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    ReaderFilter.INVERT -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun ReaderTopBar(
    state: AppState,
    reader: Screen.Reader,
    mode: ReaderMode,
    pageIndex: Int,
    zoom: Float = 1f,
    autoScrollPhase: AutoScrollPhase = AutoScrollPhase.OFF,
    onToggleAutoScroll: () -> Unit = {},
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onZoomReset: () -> Unit = {},
    onPrevChapter: (String) -> Unit,
    onNextChapter: (String) -> Unit,
    onOpenChapters: () -> Unit,
    onRequestJump: () -> Unit = {},
    onSavePage: () -> Unit = {},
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
            IconAction(
                glyph = ZyGlyph.Back,
                label = "退出阅读（Esc）",
                tint = Color.White,
                onClick = {
                    // 退出前先把当前页写进进度，避免刚好在防抖窗口里丢进度
                    scope.launch {
                        state.recordProgress(reader, pageIndex)
                        state.back()
                    }
                },
            )

            // 回详情页（不是退出阅读器）
            IconAction(
                glyph = ZyGlyph.Info,
                label = "回到详情页",
                tint = Color.White,
                onClick = {
                    state.go(
                        Screen.Detail(
                            com.zycomic.app.data.dto.Manga(
                                id = reader.mangaId,
                                name = reader.mangaTitle,
                                picx = reader.coverUrl,
                            ),
                        ),
                    )
                },
            )

            Text(
                text = reader.displayTitle,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp),
            )

            // 整章预取的进度不在这里显示：沉浸模式下顶栏会隐藏，进度统一放到窗口底部状态栏

            // 书签：标记当前页（再点取消）
            val marked = state.bookmarkFor(reader.mangaId, reader.chapterId, pageIndex) != null
            IconAction(
                glyph = if (marked) ZyGlyph.StarFilled else ZyGlyph.Star,
                label = if (marked) "取消书签" else "标记当前页",
                tint = if (marked) ReaderPalette.active else Color.White,
                onClick = { state.toggleBookmark(reader, pageIndex) },
            )

            // 保存当前页图片到「图片\CFComic\<书名>」
            IconAction(
                glyph = ZyGlyph.Download,
                label = "保存当前页图片",
                tint = Color.White,
                onClick = onSavePage,
            )

            // 滤镜：原图 → 黑白 → 反色
            IconAction(
                glyph = ZyGlyph.Filter,
                label = "滤镜：${state.readerFilter.label}（点击切换）",
                tint = if (state.readerFilter == ReaderFilter.NORMAL) ReaderPalette.action else ReaderPalette.active,
                onClick = { state.cycleReaderFilter() },
            )

            IconAction(
                glyph = ZyGlyph.List,
                label = "章节目录",
                tint = Color.White,
                onClick = onOpenChapters,
            )

            IconAction(
                glyph = ZyGlyph.Grid,
                label = if (mode == ReaderMode.PAGED) "切换条漫模式" else "切换分页模式",
                tint = ReaderPalette.action,
                onClick = {
                    state.switchReaderMode(if (mode == ReaderMode.PAGED) ReaderMode.WEBTOON else ReaderMode.PAGED)
                },
            )

            if (mode == ReaderMode.WEBTOON) {
                val autoOn = autoScrollPhase != AutoScrollPhase.OFF
                // 顶栏是开关（点击走 TOGGLE_ON_OFF），文案必须描述开关态而不是「点一下会发生什么」
                val autoLabel = if (autoOn) "关闭自动滚动" else "开启自动滚动"
                TextButton(
                    onClick = onToggleAutoScroll,
                    modifier = Modifier
                        .testTag("reader-auto-scroll-toggle")
                        .semantics {
                            contentDescription = autoLabel
                            stateDescription = when (autoScrollPhase) {
                                AutoScrollPhase.OFF -> "已关闭"
                                AutoScrollPhase.RUNNING -> "滚动中"
                                AutoScrollPhase.PAUSED -> "已暂停"
                            }
                        },
                ) {
                    Text(
                        autoLabel,
                        color = if (autoOn) ReaderPalette.active else Color.White,
                    )
                }
            }

            if (mode == ReaderMode.PAGED) {
                IconAction(
                    glyph = ZyGlyph.DoublePage,
                    label = if (state.doublePage) "关闭双页" else "开启双页",
                    tint = if (state.doublePage) ReaderPalette.active else ReaderPalette.action,
                    onClick = { state.switchDoublePage() },
                )
                IconAction(
                    glyph = ZyGlyph.Direction,
                    label = if (state.rtl) "改为从左到右" else "改为从右到左",
                    tint = if (state.rtl) ReaderPalette.active else ReaderPalette.action,
                    onClick = { state.switchRtl() },
                )
            }

            // 缩放控件：− / 百分比（点击还原 100%）/ +
            IconAction(
                glyph = ZyGlyph.ZoomOut,
                label = "缩小图片（-）",
                tint = if (zoom <= READER_ZOOM_MIN + 0.001f) ReaderPalette.hint else Color.White,
                enabled = zoom > READER_ZOOM_MIN + 0.001f,
                onClick = onZoomOut,
            )
            Surface(
                color = if (zoom == 1f) Color.Transparent else Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .testTag("reader-zoom-label")
                    .clickable(onClick = onZoomReset)
                    .semantics { contentDescription = "缩放 ${(zoom * 100).roundToInt()}%，点击还原" },
            ) {
                Text(
                    text = "${(zoom * 100).roundToInt()}%",
                    color = if (zoom == 1f) ReaderPalette.hint else ReaderPalette.active,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            IconAction(
                glyph = ZyGlyph.ZoomIn,
                label = "放大图片（+）",
                tint = if (zoom >= READER_ZOOM_MAX - 0.001f) ReaderPalette.hint else Color.White,
                enabled = zoom < READER_ZOOM_MAX - 0.001f,
                onClick = onZoomIn,
            )

            Text(
                text = "第 ${pageIndex + 1} / ${reader.pages.size} 页",
                color = ReaderPalette.hint,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .testTag("reader-page-label")
                    .clickable(onClick = onRequestJump)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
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
private fun WebtoonPage(
    url: String,
    index: Int,
    total: Int,
    fallbacks: List<String> = emptyList(),
    widthFraction: Float = 1f,
    filter: ReaderFilter = ReaderFilter.NORMAL,
) {
    // 占位高度按常见条漫页面比例，避免加载完成后位置大幅跳动
    val page = @Composable {
        ReaderImage(
            url = url,
            // 之前这里漏传备用图源，换域名重试对条漫模式无效
            fallbacks = fallbacks,
            contentDescription = "第 ${index + 1} 页",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth(widthFraction).testTag("reader-page-$index").background(Color.Black),
            placeholderAspect = 0.62f,
            label = "${index + 1} / $total",
            filter = filter,
        )
    }
    if (widthFraction >= 0.999f) {
        page()
    } else {
        // 缩小：整行占满宽度、图片按比例居中，左右留黑（连续阅读更省眼）
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { page() }
    }
}

/** 同一张图换备用图源域名，用于加载失败重试。 */
private fun fallbacksOf(url: String, hosts: List<String>): List<String> =
    if (url.startsWith("file:")) emptyList()
    else hosts.map { host -> withImageHost(url, host) }.filter { it != url }

/** 页码跳转对话框（顶栏点页码 / 进度条都能用）。 */
@Composable
private fun PageJumpDialog(
    current: Int,
    total: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf((current + 1).toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = ReaderPalette.bar) {
            Column(Modifier.width(320.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("跳到第几页（共 $total 页）", color = Color.White, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit); error = null },
                    singleLine = true,
                    label = { Text("页码") },
                    modifier = Modifier.fillMaxWidth().testTag("reader-jump-input"),
                )
                error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.labelSmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss) { Text("取消", color = ReaderPalette.hint) }
                    Button(
                        onClick = {
                            val page = text.toIntOrNull()
                            if (page == null || page < 1 || page > total) {
                                error = "请输入 1 ~ $total 之间的页码"
                            } else {
                                onJump(page - 1)
                            }
                        },
                        modifier = Modifier.testTag("reader-jump-confirm"),
                    ) { Text("跳转") }
                }
            }
        }
    }
}
