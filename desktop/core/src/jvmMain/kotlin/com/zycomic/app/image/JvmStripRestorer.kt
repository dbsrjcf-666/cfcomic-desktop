package com.zycomic.app.image

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO

/**
 * JM 条带逆序还原（JVM 实现）。
 *
 * 放在 `jvmMain` 而不是 `jvmCommonMain`：这里用了 `java.awt`，Android 目标没有。
 * 依赖 `imageio-webp` 插件，这样 ImageIO 才能读 JM 图床返回的 webp。
 *
 * 公共层 [JmImageLoader] 通过反射调用 [restore]，避免把 AWT 依赖带进 Android 目标。
 */
object JvmStripRestorer {

    private const val MAX_SCRAMBLE_PIXELS = 16_000_000L

    /**
     * 把被切成 [count] 条并逆序拼接的图片还原。
     *
     * 第 0 条带包含 `height % count` 的余数行且位于最下方；还原时"从下往上取、从上往下放"。
     */
    @JvmStatic
    fun restore(raw: ByteArray, count: Int): ByteArray {
        val source = ImageIO.read(ByteArrayInputStream(raw))
            ?: throw IOException("JM 图片无法解码（条带数 $count，可能是 ImageIO 不支持的格式）")
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0 || count > height || width.toLong() * height > MAX_SCRAMBLE_PIXELS) {
            throw IOException("JM 图片无法按条带数 $count 安全还原（${width}x$height）")
        }

        val output = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = output.createGraphics()
        try {
            val baseHeight = height / count
            val remainder = height % count
            for (index in 0 until count) {
                val sourceHeight = baseHeight + if (index == 0) remainder else 0
                val sourceTop = height - baseHeight * (index + 1) - remainder
                val destinationTop = baseHeight * index + if (index == 0) 0 else remainder
                graphics.drawImage(
                    source,
                    0,
                    destinationTop,
                    width,
                    destinationTop + sourceHeight,
                    0,
                    sourceTop,
                    width,
                    sourceTop + sourceHeight,
                    null,
                )
            }
        } finally {
            graphics.dispose()
        }

        return ByteArrayOutputStream().use { stream ->
            if (!ImageIO.write(output, "jpg", stream)) {
                throw IOException("JM 图片还原后 JPEG 编码失败")
            }
            stream.toByteArray()
        }
    }
}
