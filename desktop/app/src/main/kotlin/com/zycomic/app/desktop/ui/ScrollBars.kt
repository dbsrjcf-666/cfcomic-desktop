package com.zycomic.app.desktop.ui

import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

/**
 * 桌面端滚动条：贴在容器右侧，随内容长度变化。
 *
 * 必须放在 `Box` 作用域里（和列表同级），用 `Modifier.align` 定位。
 */
@Composable
fun BoxScope.ScrollBar(adapter: ScrollbarAdapter) {
    val style = androidx.compose.foundation.ScrollbarStyle(
        minimalHeight = 36.dp,
        thickness = 12.dp,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
        hoverDurationMillis = 250,
        unhoverColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f),
        hoverColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f),
    )
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.LocalScrollbarStyle provides style,
    ) {
        VerticalScrollbar(
            adapter = adapter,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(end = 4.dp, top = 6.dp, bottom = 6.dp),
        )
    }
}

@Composable
fun BoxScope.ListScrollBar(state: LazyListState) {
    ScrollBar(rememberScrollbarAdapter(state))
}

@Composable
fun BoxScope.GridScrollBar(state: LazyGridState) {
    ScrollBar(rememberScrollbarAdapter(state))
/** 带滚动条的 LazyColumn（内容参数和原版一致，直接替换即可）。 */
}
@Composable
fun ScrollableLazyColumn(
    state: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(0.dp),
    verticalArrangement: androidx.compose.foundation.layout.Arrangement.Vertical =
        androidx.compose.foundation.layout.Arrangement.Top,
    horizontalAlignment: androidx.compose.ui.Alignment.Horizontal =
        androidx.compose.ui.Alignment.Start,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    androidx.compose.foundation.layout.Box(modifier) {
        androidx.compose.foundation.lazy.LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().padding(end = 10.dp),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
        ScrollBar(rememberScrollbarAdapter(state))
    }
}

/** 带滚动条的 LazyVerticalGrid。 */
@Composable
fun ScrollableLazyGrid(
    state: LazyGridState,
    columns: androidx.compose.foundation.lazy.grid.GridCells,
    modifier: Modifier = Modifier,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(0.dp),
    verticalArrangement: androidx.compose.foundation.layout.Arrangement.Vertical =
        androidx.compose.foundation.layout.Arrangement.Top,
    horizontalArrangement: androidx.compose.foundation.layout.Arrangement.Horizontal =
        androidx.compose.foundation.layout.Arrangement.Start,
    content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit,
) {
    androidx.compose.foundation.layout.Box(modifier) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            state = state,
            columns = columns,
            modifier = Modifier.fillMaxSize().padding(end = 10.dp),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            horizontalArrangement = horizontalArrangement,
            content = content,
        )
        ScrollBar(rememberScrollbarAdapter(state))
    }
}
