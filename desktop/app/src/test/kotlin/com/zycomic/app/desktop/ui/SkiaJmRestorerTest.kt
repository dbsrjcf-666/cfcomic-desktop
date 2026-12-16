package com.zycomic.app.desktop.ui

import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * JM 条带还原的 Skia 实现。
 *
 * 用一张合成的「条带图」走一遍 restore：把每个条带涂成不同颜色，
 * 还原后每一段应当回到它原来的位置（允许 JPEG 压缩带来的少量误差）。
 */
class SkiaJmRestorerTest {

    private fun encode(image: BufferedImage, format: String): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()

    private fun decode(bytes: ByteArray): BufferedImage =
        ImageIO.read(ByteArrayInputStream(bytes)) ?: error("解码失败")

    /** 按还原逻辑的逆过程，把原图切成条带并逆序拼成「打乱图」。 */
    private fun scramble(original: BufferedImage, count: Int): BufferedImage {
        val width = original.width
        val height = original.height
        val base = height / count
        val remainder = height % count
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (index in 0 until count) {
            val stripHeight = base + if (index == 0) remainder else 0
            val destTop = base * index + if (index == 0) 0 else remainder
            val sourceTop = height - base * (index + 1) - remainder
            for (y in 0 until stripHeight) {
                for (x in 0 until width) {
                    out.setRGB(x, sourceTop + y, original.getRGB(x, destTop + y))
                }
            }
        }
        return out
    }

    @Test
    fun `还原后每个条带回到正确位置`() {
        val width = 24
        val height = 100 // 100 / 4 = 25 余 0；再用 102 验证余数分支
        for (h in listOf(height, 102)) {
            val count = 4
            val colors = listOf(0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00)
            val original = BufferedImage(width, h, BufferedImage.TYPE_INT_RGB)
            val base = h / count
            val remainder = h % count
            for (index in 0 until count) {
                val stripHeight = base + if (index == 0) remainder else 0
                val start = base * index + if (index == 0) 0 else remainder
                val color = colors[index]
                for (y in start until start + stripHeight) {
                    for (x in 0 until width) original.setRGB(x, y, color)
                }
            }

            val scrambled = scramble(original, count)
            val restored = SkiaJmRestorer.restore(encode(scrambled, "png"), count)
            val decoded = decode(restored)

            assertEquals(width, decoded.width)
            assertEquals(h, decoded.height)
            for (index in 0 until count) {
                val stripHeight = base + if (index == 0) remainder else 0
                val start = base * index + if (index == 0) 0 else remainder
                val midY = start + stripHeight / 2
                val expected = original.getRGB(width / 2, midY)
                val actual = decoded.getRGB(width / 2, midY)
                // JPEG 有损：只比较通道差
                assertTrue(channelDiff(expected, actual) < 24, "条带 $index 颜色不对: ${Integer.toHexString(expected)} vs ${Integer.toHexString(actual)}")
            }
        }
    }

    private fun channelDiff(a: Int, b: Int): Int {
        val dr = Math.abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = Math.abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = Math.abs((a and 0xFF) - (b and 0xFF))
        return maxOf(dr, dg, db)
    }
}
