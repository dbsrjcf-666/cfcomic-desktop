package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * 自绘图标。
 *
 * 之前整个界面没有一个图标，全靠「刷新」「多选」「更多」这类文字按钮，占地方也不统一；
 * 引入 material-icons-extended 又会给安装包多塞几十 MB。这里按 Material 的 24dp 网格
 * 手绘一套够用的小图标，风格统一、零依赖。
 */
enum class ZyGlyph {
    Menu,
    Search,
    Filter,
    Refresh,
    Download,
    Star,
    StarFilled,
    Close,
    Back,
    More,
    Settings,
    Grid,
    List,
    ChevronDown,
    ChevronUp,
    Check,

    /** 信息/详情。 */
    Info,

    /** 双页并排。 */
    DoublePage,

    /** 阅读方向（左右箭头）。 */
    Direction,

    /** 缩放：放大 / 缩小（放大镜里带加减号）。 */
    ZoomIn,
    ZoomOut,
}

@Composable
fun ZyIcon(
    glyph: ZyGlyph,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 18.dp,
) {
    Canvas(modifier.size(size)) { drawGlyph(glyph, tint) }
}

/**
 * 图标按钮 + 悬停提示。
 *
 * 桌面上没人想读一排文字按钮，图标 + tooltip 是更常规的形态。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IconAction(
    glyph: ZyGlyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
) {
    TooltipArea(
        delayMillis = 400,
        tooltip = {
            Surface(
                shape = RoundedCornerShape(6.dp),
                tonalElevation = 4.dp,
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        IconButton(onClick = onClick, modifier = modifier.semantics { contentDescription = label }, enabled = enabled) {
            ZyIcon(glyph, tint = if (enabled) tint else tint.copy(alpha = 0.38f))
        }
    }
}

private fun DrawScope.drawGlyph(glyph: ZyGlyph, tint: Color) {
    val w = size.width
    val h = size.height
    val strokeWidth = w * 0.09f
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
    fun p(x: Float, y: Float) = Offset(x * w, y * h)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth, StrokeCap.Round)

    when (glyph) {
        ZyGlyph.Menu -> {
            line(0.16f, 0.28f, 0.84f, 0.28f)
            line(0.16f, 0.5f, 0.84f, 0.5f)
            line(0.16f, 0.72f, 0.84f, 0.72f)
        }

        ZyGlyph.Search -> {
            drawCircle(
                color = tint,
                radius = w * 0.27f,
                center = p(0.44f, 0.44f),
                style = stroke,
            )
            line(0.64f, 0.64f, 0.84f, 0.84f)
        }

        ZyGlyph.Filter -> {
            line(0.12f, 0.24f, 0.88f, 0.24f)
            line(0.26f, 0.5f, 0.74f, 0.5f)
            line(0.4f, 0.76f, 0.6f, 0.76f)
        }

        ZyGlyph.Refresh -> {
            drawArc(
                color = tint,
                startAngle = -50f,
                sweepAngle = -270f,
                useCenter = false,
                topLeft = p(0.15f, 0.15f),
                size = Size(w * 0.7f, h * 0.7f),
                style = stroke,
            )
            // 箭头
            val path = Path().apply {
                moveTo(w * 0.62f, h * 0.1f)
                lineTo(w * 0.9f, h * 0.22f)
                lineTo(w * 0.66f, h * 0.42f)
            }
            drawPath(path, tint, style = stroke)
        }

        ZyGlyph.Download -> {
            line(0.5f, 0.14f, 0.5f, 0.58f)
            line(0.32f, 0.42f, 0.5f, 0.6f)
            line(0.68f, 0.42f, 0.5f, 0.6f)
            line(0.18f, 0.8f, 0.82f, 0.8f)
        }

        ZyGlyph.Star, ZyGlyph.StarFilled -> {
            val path = starPath(w, h)
            if (glyph == ZyGlyph.StarFilled) {
                drawPath(path, tint)
            } else {
                drawPath(path, tint, style = stroke)
            }
        }

        ZyGlyph.Close -> {
            line(0.22f, 0.22f, 0.78f, 0.78f)
            line(0.78f, 0.22f, 0.22f, 0.78f)
        }

        ZyGlyph.Back -> {
            line(0.6f, 0.18f, 0.34f, 0.5f)
            line(0.34f, 0.5f, 0.6f, 0.82f)
        }

        ZyGlyph.More -> {
            val r = w * 0.07f
            listOf(0.22f, 0.5f, 0.78f).forEach { x ->
                drawCircle(tint, r, p(x, 0.5f))
            }
        }

        ZyGlyph.Settings -> {
            // 三条带滑块的横线（比齿轮更好画，也更耐看）
            listOf(0.26f to 0.35f, 0.5f to 0.65f, 0.74f to 0.45f).forEach { (y, knob) ->
                line(0.14f, y, 0.86f, y)
                drawCircle(tint, w * 0.07f, p(knob, y))
            }
        }

        ZyGlyph.Grid -> {
            val cell = Size(w * 0.3f, h * 0.3f)
            listOf(0f to 0f, 0.4f to 0f, 0f to 0.4f, 0.4f to 0.4f).forEach { (dx, dy) ->
                drawRoundRect(
                    color = tint,
                    topLeft = p(0.15f + dx, 0.15f + dy),
                    size = cell,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f),
                    style = stroke,
                )
            }
        }

        ZyGlyph.List -> {
            listOf(0.24f, 0.5f, 0.76f).forEach { y ->
                drawCircle(tint, w * 0.05f, p(0.2f, y))
                line(0.36f, y, 0.84f, y)
            }
        }

        ZyGlyph.ChevronDown -> {
            line(0.26f, 0.4f, 0.5f, 0.64f)
            line(0.5f, 0.64f, 0.74f, 0.4f)
        }

        ZyGlyph.ChevronUp -> {
            line(0.26f, 0.62f, 0.5f, 0.38f)
            line(0.5f, 0.38f, 0.74f, 0.62f)
        }

        ZyGlyph.Check -> {
            line(0.2f, 0.54f, 0.42f, 0.76f)
            line(0.42f, 0.76f, 0.8f, 0.26f)
        }

        ZyGlyph.Info -> {
            drawCircle(tint, w * 0.34f, p(0.5f, 0.5f), style = stroke)
            line(0.5f, 0.44f, 0.5f, 0.68f)
            drawCircle(tint, w * 0.045f, p(0.5f, 0.32f))
        }

        ZyGlyph.DoublePage -> {
            val one = Size(w * 0.34f, h * 0.56f)
            drawRoundRect(
                color = tint,
                topLeft = p(0.1f, 0.22f),
                size = one,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                style = stroke,
            )
            drawRoundRect(
                color = tint,
                topLeft = p(0.54f, 0.22f),
                size = one,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                style = stroke,
            )
        }

        ZyGlyph.Direction -> {
            line(0.16f, 0.35f, 0.84f, 0.35f)
            line(0.68f, 0.2f, 0.84f, 0.35f)
            line(0.84f, 0.35f, 0.68f, 0.5f)
            line(0.16f, 0.68f, 0.84f, 0.68f)
            line(0.32f, 0.53f, 0.16f, 0.68f)
            line(0.16f, 0.68f, 0.32f, 0.83f)
        }

        ZyGlyph.ZoomIn, ZyGlyph.ZoomOut -> {
            // 放大镜：圆 + 手柄；圆内加号或减号
            drawCircle(tint, w * 0.27f, p(0.42f, 0.42f), style = stroke)
            line(0.62f, 0.62f, 0.84f, 0.84f)
            line(0.3f, 0.42f, 0.54f, 0.42f)
            if (glyph == ZyGlyph.ZoomIn) line(0.42f, 0.3f, 0.42f, 0.54f)
        }
    }
}

private fun starPath(w: Float, h: Float): Path {
    val cx = w / 2f
    val cy = h / 2f + h * 0.03f
    val outer = w * 0.42f
    val inner = outer * 0.44f
    val path = Path()
    for (i in 0 until 10) {
        val radius = if (i % 2 == 0) outer else inner
        val angle = (-90f + i * 36f) * (Math.PI / 180f).toFloat()
        val x = cx + radius * cos(angle)
        val y = cy + radius * sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}
