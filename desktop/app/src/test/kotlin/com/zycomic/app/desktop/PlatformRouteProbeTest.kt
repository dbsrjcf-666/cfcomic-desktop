package com.zycomic.app.desktop

import com.zycomic.app.net.RouteSelector.ProbeResult
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 启动测速的数据模型 / 缓存策略 / 统计逻辑（纯函数，不联网）。 */
class PlatformRouteProbeTest {

    @Test
    fun `快测缓存二十四小时内有效`() {
        val now = 1_700_000_000_000L
        assertTrue(ProbeCachePolicy.isFresh(now - 1, now))
        assertTrue(ProbeCachePolicy.isFresh(now - ProbeCachePolicy.TTL_MS + 1, now))
        assertFalse(ProbeCachePolicy.isFresh(now - ProbeCachePolicy.TTL_MS, now))
        assertFalse(ProbeCachePolicy.isFresh(0, now), "没有测速时间视为过期")
        assertFalse(ProbeCachePolicy.isFresh(now + 1, now), "未来时间视为过期")
    }

    @Test
    fun `summarize 统计可用失败并选最快`() {
        val probe = summarize(
            name = "漫蛙",
            results = listOf(
                ProbeResult("https://slow.example", true, 900),
                ProbeResult("https://fast.example", true, 120),
                ProbeResult("https://bad.example", false, 5_000),
            ),
            image = "img.example",
        ).copy(total = 54)

        assertEquals(54, probe.total)
        assertEquals(2, probe.ok)
        assertEquals(1, probe.failed)
        assertEquals(3, probe.tested)
        assertEquals("https://fast.example", probe.picked)
        assertEquals(120, probe.pickedMs)
        assertEquals("线路 3/54（可用 2，失败 1）", probe.summary)
        assertEquals(5, probe.percent)
        assertEquals(ProbeLevel.GOOD, probe.level)
    }

    @Test
    fun `全失败时保留上次线路并提示`() {
        val probe = summarize(
            name = "JM",
            results = listOf(ProbeResult("https://bad.example", false, 100)),
            previous = "https://previous.example",
            imageFallback = "old-img.example",
        ).copy(
            total = 12,
            note = probeNote(listOf(ProbeResult("https://bad.example", false, 100)), "https://previous.example"),
        )

        assertEquals(0, probe.ok)
        assertEquals(1, probe.failed)
        assertEquals("https://previous.example", probe.picked)
        assertEquals(ProbeLevel.GOOD, probe.level)
        assertTrue(probe.detail.contains("本次全部失败，沿用上次"))
        assertTrue(probe.detail.contains("old-img.example"))
    }

    @Test
    fun `禁用平台不参与进度`() {
        val probe = PlatformProbe.disabled("JM")
        assertFalse(probe.enabled)
        assertEquals("已禁用", probe.summary)
        assertEquals(0, probe.percent)
        assertEquals(ProbeLevel.PENDING, probe.level)
        assertEquals("", probe.detail)
    }

    @Test
    fun `缓存命中显示沿用快测缓存`() {
        val probe = PlatformProbe.cached(
            name = "漫蛙",
            picked = "https://manwa.example",
            image = "img.example",
            pickedMs = 88,
        )
        assertTrue(probe.cached)
        assertEquals("沿用快测缓存", probe.summary)
        assertEquals(100, probe.percent)
        assertTrue(probe.detail.contains("manwa.example"))
        assertTrue(probe.detail.contains("img.example"))
    }

    @Test
    fun `manwaProbeTargets 去重并限制预算`() {
        val pool = (1..100).map { "https://line-$it.example" } + listOf(" ", "https://line-1.example")
        val targets = manwaProbeTargets(pool, limit = 40)
        assertEquals(32, targets.size, "40 * 80% = 32")
        assertEquals(targets.distinct(), targets)
        assertFalse(targets.any { it.isBlank() })
    }
}
