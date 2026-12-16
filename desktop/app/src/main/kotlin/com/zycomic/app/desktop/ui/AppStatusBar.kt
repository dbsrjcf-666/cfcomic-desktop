package com.zycomic.app.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ContentSource

/**
 * 窗口底部状态栏：当前源 · 线路 / 正在做的事 / 预加载进度。
 *
 * 之所以放在窗口最底部而不是阅读器顶栏：沉浸模式下顶栏会隐藏，
 * 「预加载 12/40」就看不见了；底部条始终可见，也顺带把后台任务的状态露出来。
 */
@Composable
fun AppStatusBar(state: AppState) {
    val source = sourceLabelOf(state.source)
    val line = state.line?.removePrefix("https://")?.removePrefix("http://").orEmpty()
    val busyText = state.status

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth().testTag("app-status-bar"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (line.isBlank()) source else "$source · $line",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (busyText.isNotBlank()) {
                Text(
                    text = busyText,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.weight(1f))

            // 本章整章预取
            if (ReaderPrefetcher.running && ReaderPrefetcher.total > 0) {
                Text(
                    text = "预加载 ${ReaderPrefetcher.done}/${ReaderPrefetcher.total}",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            // 下一话预热
            if (NextChapterPrefetcher.running && NextChapterPrefetcher.total > 0) {
                if (ReaderPrefetcher.running) Spacer(Modifier.width(2.dp))
                Text(
                    text = "下一话 ${NextChapterPrefetcher.done}/${NextChapterPrefetcher.total}",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 内容源的中文名（状态栏用）。 */
private fun sourceLabelOf(source: ContentSource): String = when (source) {
    ContentSource.MANWA -> "漫蛙"
    ContentSource.JM -> "JM"
    ContentSource.PICACG -> "哔咔"
    ContentSource.LOCAL -> "本地"
    ContentSource.PLUGIN -> "插件"
}
