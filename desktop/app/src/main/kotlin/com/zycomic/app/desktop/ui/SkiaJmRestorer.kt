package com.zycomic.app.desktop.ui

import com.zycomic.app.image.JmImageLoader
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.IOException

/**
 * JM 条带逆序还原的 Skia 实现。
 *
 * 核心层的默认实现（[com.zycomic.app.image.JvmStripRestorer]）用 ImageIO + 纯 Java webp 解码器，
 * 实测解一张要 ~700ms（再加 JPEG 编码 ~130ms），整章 30 页光还原就 20 秒以上。
 * 这里改用 Skia 原生解码/绘制/编码，快一个数量级；注册到 [JmImageLoader.fastRestorer]。
 *
 * 条带规则与 [JmImageLoader] 的说明一致：第 0 条带含 `height % count` 的余数行，位于最下方；
 * 还原时「从下往上取、从上往下放」。
 */
internal object SkiaJmRestorer {

    private const val MAX_SCRAMBLE_PIXELS = 16_000_000L

    fun install() {
        JmImageLoader.fastRestorer = ::restore
    }

    fun restore(raw: ByteArray, count: Int): ByteArray {
        val source = SkiaImage.makeFromEncoded(raw)
        try {
            val width = source.width
            val height = source.height
            if (width <= 0 || height <= 0 || count > height || width.toLong() * height > MAX_SCRAMBLE_PIXELS) {
                throw IOException("JM 图片无法按条带数 $count 安全还原（${width}x$height）")
            }
            val surface = Surface.makeRasterN32Premul(width, height)
            try {
                val canvas = surface.canvas
                val baseHeight = height / count
                val remainder = height % count
                for (index in 0 until count) {
                    val sourceHeight = baseHeight + if (index == 0) remainder else 0
                    val sourceTop = height - baseHeight * (index + 1) - remainder
                    val destinationTop = baseHeight * index + if (index == 0) 0 else remainder
                    canvas.drawImageRect(
                        source,
                        Rect.makeXYWH(0f, sourceTop.toFloat(), width.toFloat(), sourceHeight.toFloat()),
                        Rect.makeXYWH(0f, destinationTop.toFloat(), width.toFloat(), sourceHeight.toFloat()),
                        SamplingMode.LINEAR,
                        null,
                        true,
                    )
                }
                val snapshot = surface.makeImageSnapshot()
                val encoded = snapshot.encodeToData(EncodedImageFormat.JPEG, 88)
                    ?: throw IOException("JM 图片还原后编码失败")
                return encoded.bytes
            } finally {
                surface.close()
            }
        } finally {
            source.close()
        }
    }
}
