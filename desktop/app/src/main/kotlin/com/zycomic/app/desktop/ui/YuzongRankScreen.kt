package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.BrowsePageType
import com.zycomic.app.platform.PlatformCatalog
import com.zycomic.app.platform.PlatformRankItem
import kotlinx.coroutines.launch

/**
 * 宇总排行：B 站 / 腾讯 / 快看官方榜单聚合。
 *
 * 点击漫画不会直接跳官方详情，而是用现有全局搜索按标题找可用图源。
 */
@Composable
fun YuzongRankScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var showInfo by remember { mutableStateOf(false) }

    LaunchedEffect(state.activeBrowseTabId, state.yuzongPlatformId, state.yuzongSubId) {
        if (state.activeBrowseTab?.pageType == BrowsePageType.YUZONG_RANK) {
            state.loadYuzong()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlatformCatalog.platforms.forEach { platform ->
                    FilterChip(
                        selected = state.yuzongPlatformId == platform.id.id,
                        onClick = { scope.launch { state.selectYuzongPlatform(platform.id.id) } },
                        label = { Text(platform.label) },
                    )
                }
            }
            TextButton(onClick = { showInfo = true }) { Text("说明") }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            state.yuzongPlatform.subs.forEach { sub ->
                FilterChip(
                    selected = state.yuzongSubId == sub.id,
                    onClick = { scope.launch { state.selectYuzongSub(sub.id) } },
                    label = { Text(sub.label) },
                )
            }
        }

        Box(Modifier.fillMaxSize()) {
            when {
                state.yuzongLoading && state.yuzongItems.isEmpty() -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                state.yuzongError != null && state.yuzongItems.isEmpty() -> {
                    RankError(
                        message = state.yuzongError.orEmpty(),
                        onRetry = { scope.launch { state.loadYuzong(force = true) } },
                    )
                }
                state.yuzongItems.isEmpty() -> {
                    RankEmpty(onRetry = { scope.launch { state.loadYuzong(force = true) } })
                }
                else -> {
                    LazyVerticalGrid(
                        columns = if (state.gridColumns > 0) {
                            GridCells.Fixed(state.gridColumns.coerceIn(1, 10))
                        } else {
                            GridCells.Adaptive(150.dp)
                        },
                        contentPadding = PagePadding,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(
                            items = state.yuzongItems,
                            key = { "${state.yuzongPlatformId}_${state.yuzongSubId}_${it.rank}" },
                        ) { item ->
                            RankCard(item, titleFull = state.titleFull) {
                                scope.launch { state.openYuzongItem(item) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("宇总排行说明") },
            text = {
                Text(
                    "榜单来自哔哩哔哩 / 腾讯 / 快看的官方页面，打开或切换平台/分类时自动抓取。" +
                        "点击漫画会按标题在已启用图源里搜索：只有一个结果时直接进详情，多个结果时留在结果页选择。",
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) { Text("知道了") }
            },
        )
    }
}

@Composable
private fun RankCard(item: PlatformRankItem, titleFull: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            val image = rememberExternalImage(item.coverUrl.takeIf { it.isNotBlank() })
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "无封面",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            RankBadge(
                rank = item.rank,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = if (titleFull) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    val background = when (rank) {
        1 -> Color(0xFFFFC107)
        2 -> Color(0xFFB0BEC5)
        3 -> Color(0xFFCD7F32)
        else -> Color(0x99000000)
    }
    Box(
        modifier = modifier
            .padding(6.dp)
            .size(22.dp)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = rank.toString(),
            color = if (rank <= 3) Color.Black else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun RankError(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "加载失败：$message",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

@Composable
private fun RankEmpty(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "暂无榜单数据",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRetry) { Text("重试") }
    }
}
