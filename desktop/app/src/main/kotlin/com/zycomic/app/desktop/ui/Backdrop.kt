package com.zycomic.app.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.zycomic.app.desktop.AppState

/**
 * 应用背景层：自定义图片 > 磨砂（屏幕快照模糊）> 应用内光晕。
 *
 * 主界面和启动测速界面都画这一层，保证两处的背景一致。
 */
@Composable
fun AppBackdrop(state: AppState, frostedBackdrop: ImageBitmap? = null) {
    when {
        state.backgroundImage.isNotBlank() -> BackgroundImageLayer(state.backgroundImage, state.backgroundDim)
        state.frostedGlass -> {
            if (frostedBackdrop != null) {
                Image(
                    bitmap = frostedBackdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(48.dp),
                )
            } else {
                FrostedBackdrop()
            }
        }
    }
}

/** 自定义背景图：铺满窗口（裁剪）+ 可调蒙版。 */
@Composable
private fun BackgroundImageLayer(path: String, dimPercent: Int) {
    val url = remember(path) {
        val normalized = path.replace('\\', '/')
        if (normalized.startsWith("file:")) normalized else "file:///$normalized"
    }
    val image = rememberRemoteImage(url)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (dimPercent / 100f).coerceIn(0f, 1f))))
    }
}

/** 应用内磨砂兜底：两团模糊的强调色光晕。 */
@Composable
private fun FrostedBackdrop() {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .blur(80.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.55f), Color.Transparent),
                        center = Offset.Unspecified,
                        radius = 1200f,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .blur(120.dp)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}
