package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * 自绘标题栏：无边框窗口下替代系统标题栏。
 *
 * 三个按钮用 Canvas 画（不依赖字体，任何精简运行时都能正常显示），
 * 带悬停高亮；关闭按钮悬停变红。
 */
@Composable
fun WindowTitleBar(
    title: String,
    maximized: Boolean,
    /** 按下时记录"鼠标 - 窗口"偏移。 */
    onDragStart: () -> Unit,
    /** 拖动中：按当前鼠标屏幕坐标重定位窗口（不用 delta，避免 DPI 缩放导致飞走）。 */
    onDrag: () -> Unit,
    onMinimize: () -> Unit,
    onMaximize: () -> Unit,
    onClose: () -> Unit,
    /** 当前主模式（标题栏 Comic / Novel 切换）。 */
    mode: com.zycomic.app.desktop.AppMode = com.zycomic.app.desktop.AppMode.COMIC,
    onModeChange: (com.zycomic.app.desktop.AppMode) -> Unit = {},
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                    ) { change, _ ->
                        change.consume()
                        onDrag()
                    }
                }
                .padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            // 主模式切换：Comic / Novel
            ModeChip(
                label = "Comic",
                selected = mode == com.zycomic.app.desktop.AppMode.COMIC,
                onClick = { onModeChange(com.zycomic.app.desktop.AppMode.COMIC) },
            )
            ModeChip(
                label = "Novel",
                selected = mode == com.zycomic.app.desktop.AppMode.NOVEL,
                onClick = { onModeChange(com.zycomic.app.desktop.AppMode.NOVEL) },
            )
            Box(Modifier.weight(1f))

            CaptionButton(
                type = CaptionType.MINIMIZE,
                onClick = onMinimize,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                hoverColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            )
            CaptionButton(
                type = if (maximized) CaptionType.RESTORE else CaptionType.MAXIMIZE,
                onClick = onMaximize,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                hoverColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            )
            CaptionButton(
                type = CaptionType.CLOSE,
                onClick = onClose,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                hoverColor = Color(0xFFE5484D).copy(alpha = 0.9f),
                hoverTint = Color.White,
            )
            Box(Modifier.size(6.dp))
        }
    }
}

private enum class CaptionType { MINIMIZE, MAXIMIZE, RESTORE, CLOSE }

/**
 * 窗口按钮：Canvas 画的线性图标 + 悬停背景。
 *
 * 用绘制而不是字符，避免精简运行时缺字形导致"方块"。
 */
@Composable
private fun CaptionButton(
    type: CaptionType,
    onClick: () -> Unit,
    tint: Color,
    hoverColor: Color,
    hoverTint: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val iconColor = if (hovered) (hoverTint ?: tint) else tint

    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (hovered) hoverColor else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val stroke = Stroke(width = 1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val w = size.width
            val h = size.height
            when (type) {
                CaptionType.MINIMIZE -> drawLine(
                    color = iconColor,
                    start = Offset(w * 0.15f, h * 0.5f),
                    end = Offset(w * 0.85f, h * 0.5f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
                CaptionType.MAXIMIZE -> drawRect(
                    color = iconColor,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke,
                )
                CaptionType.RESTORE -> {
                    // 两个错位的方框，表示"还原"
                    drawRect(
                        color = iconColor,
                        topLeft = Offset(w * 0.26f, h * 0.12f),
                        size = Size(w * 0.6f, h * 0.6f),
                        style = stroke,
                    )
                    drawRect(
                        color = iconColor,
                        topLeft = Offset(w * 0.14f, h * 0.28f),
                        size = Size(w * 0.6f, h * 0.6f),
                        style = stroke,
                    )
                }
                CaptionType.CLOSE -> {
                    drawLine(
                        color = iconColor,
                        start = Offset(w * 0.2f, h * 0.2f),
                        end = Offset(w * 0.8f, h * 0.8f),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                    drawLine(
                        color = iconColor,
                        start = Offset(w * 0.8f, h * 0.2f),
                        end = Offset(w * 0.2f, h * 0.8f),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                }
            }
        }
    }
}

/** 标题栏里的模式切换按钮（Comic / Novel）。 */
@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = fg)
    }
}
