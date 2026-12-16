package com.zycomic.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.PlatformProbe
import com.zycomic.app.desktop.ProbeLevel
import com.zycomic.app.desktop.STARTUP_PLATFORMS
import kotlinx.coroutines.launch

private val ManwaAccent = PlatformColors.manwa
private val JmAccent = PlatformColors.jm
private val PicacgAccent = PlatformColors.picacg

/**
 * 启动页：快测/完整测速、平台开关、每平台明细。
 *
 * 结果缓存在 AppState.planXxx 里，24 小时内再次启动会直接沿用。
 */
@Composable
fun StartupScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    // 平台开关/重新测速会递增 generation；旧一轮被取消，新一轮立即开始。
    LaunchedEffect(state.link.prepareGeneration) { state.prepareRoutes() }

    StartupContent(
        steps = state.link.routeSteps,
        configVersion = state.configVersion,
        configStatus = state.configStatusText,
        preparing = state.link.preparingRoutes,
        routesReady = state.link.routesReady,
        cached = state.link.lastProbeWasCached,
        platformEnabled = { state.isSourceEnabled(it) },
        onTogglePlatform = { source, enabled -> scope.launch { state.setSourceEnabled(source, enabled) } },
        onRetest = { scope.launch { state.reprobeRoutes(forceFull = true) } },
    )
}

/** 纯数据版本，方便 Compose 界面测试（不碰网络/数据库）。 */
@Composable
internal fun StartupContent(
    steps: List<PlatformProbe>,
    configVersion: Int,
    configStatus: String,
    preparing: Boolean,
    routesReady: Boolean,
    cached: Boolean,
    platformEnabled: (ContentSource) -> Boolean,
    onTogglePlatform: (ContentSource, Boolean) -> Unit,
    onRetest: () -> Unit,
) {
    val enabledSteps = steps.filter { it.enabled }
    val enabledCount = enabledSteps.size
    val readyCount = enabledSteps.count { it.done && it.picked.isNotBlank() }
    val title = when {
        routesReady -> "全部平台就绪"
        cached -> "已沿用快测缓存"
        preparing -> "正在准备线路与图源"
        else -> "准备线路与图源"
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.width(620.dp),
        ) {
            Column(Modifier.padding(horizontal = 30.dp, vertical = 26.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        steps.isEmpty() -> "读取线路配置…"
                        enabledCount == 0 -> "请在下方至少启用一个平台"
                        routesReady -> "正在进入主界面…"
                        else -> "已就绪 $readyCount/$enabledCount 个平台 · 首次启动会久一点，之后就秒进"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (configVersion > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "线路配置 $configStatus",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (cached) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "测速结果仍在 24 小时有效期内；点「重新完整测速」可重新测试。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(16.dp))

                if (steps.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("读取线路配置…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                steps.forEach { probe -> ProbeRow(probe) }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    STARTUP_PLATFORMS.forEach { platform ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(platformAccent(platform.source), CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(platform.label, style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.width(6.dp))
                            Switch(
                                checked = platformEnabled(platform.source),
                                onCheckedChange = { onTogglePlatform(platform.source, it) },
                                modifier = Modifier.testTag("platform-toggle-${platform.source.name}"),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "关闭的平台不会参与启动测速，也会从浏览/搜索中隐藏；至少保留一个。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onRetest,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("重新完整测速")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (routesReady) "完成后自动进入" else "首次会完整测速；24 小时内再次启动会沿用快测缓存。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun ProbeRow(probe: PlatformProbe) {
    val accent = platformAccentForName(probe.name)
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                when {
                    !probe.enabled -> Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    probe.done && probe.picked.isNotBlank() -> Text("✓", color = accent)
                    probe.done -> Text("!", color = MaterialTheme.colorScheme.error)
                    else -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = probe.name,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.width(52.dp),
            )
            Text(
                text = probe.summary,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${probe.percent}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(44.dp),
            )
        }
        if (probe.enabled) {
            Spacer(Modifier.height(5.dp))
            LinearProgressIndicator(
                progress = { probe.percent / 100f },
                color = when (probe.level) {
                    ProbeLevel.GOOD -> accent
                    ProbeLevel.BAD -> MaterialTheme.colorScheme.error
                    ProbeLevel.PENDING -> MaterialTheme.colorScheme.outline
                },
                trackColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().padding(start = 62.dp),
            )
        }
        if (probe.detail.isNotBlank()) {
            Text(
                text = probe.detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 62.dp, top = 3.dp),
            )
        }
    }
}

private fun platformAccent(source: ContentSource): Color = when (source) {
    ContentSource.MANWA -> ManwaAccent
    ContentSource.JM -> JmAccent
    ContentSource.PICACG -> PicacgAccent
    else -> PlatformColors.yuzong
}

private fun platformAccentForName(name: String): Color = when (name) {
    "漫蛙" -> ManwaAccent
    "JM" -> JmAccent
    "哔咔" -> PicacgAccent
    else -> PlatformColors.yuzong
}
