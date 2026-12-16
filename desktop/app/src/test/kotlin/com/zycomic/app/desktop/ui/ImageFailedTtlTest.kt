package com.zycomic.app.desktop.ui

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 图片失败标记：只在短时间内生效，过期后允许自动重试。 */
class ImageFailedTtlTest {

    @Test
    fun `失败标记过期后自动失效`() {
        val url = "https://example.invalid/ttl-${System.nanoTime()}.jpg"
        val original = RemoteImageCache.failedTtlMs
        try {
            RemoteImageCache.failedTtlMs = 30
            RemoteImageCache.markFailed(url)
            assertTrue(RemoteImageCache.isFailed(url), "刚标记的应当算失败")
            Thread.sleep(80)
            assertFalse(RemoteImageCache.isFailed(url), "过期后应当允许重试")
        } finally {
            RemoteImageCache.failedTtlMs = original
            RemoteImageCache.clearFailed(url)
        }
    }

    @Test
    fun `手动清除失败标记后立刻可重试`() {
        val url = "https://example.invalid/clear-${System.nanoTime()}.jpg"
        RemoteImageCache.markFailed(url)
        assertTrue(RemoteImageCache.isFailed(url))
        RemoteImageCache.clearFailed(url)
        assertFalse(RemoteImageCache.isFailed(url))
    }
}
