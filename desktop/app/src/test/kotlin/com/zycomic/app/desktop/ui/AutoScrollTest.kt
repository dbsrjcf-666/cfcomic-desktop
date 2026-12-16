package com.zycomic.app.desktop.ui

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 条漫自动滚动纯逻辑：速度夹取 / 步进换算 / 状态机。 */
class AutoScrollTest {

    @Test
    fun `速度档夹取到 1 到 5`() {
        assertEquals(1, clampAutoScrollSpeed(0))
        assertEquals(1, clampAutoScrollSpeed(1))
        assertEquals(3, clampAutoScrollSpeed(3))
        assertEquals(5, clampAutoScrollSpeed(5))
        assertEquals(5, clampAutoScrollSpeed(9))
        assertEquals(1, clampAutoScrollSpeed(-4))
    }

    @Test
    fun `档位越高每秒滚动像素越多且间隔固定`() {
        val viewport = 800f
        val rates = (AUTO_SCROLL_SPEED_MIN..AUTO_SCROLL_SPEED_MAX).map { speed ->
            val step = autoScrollStep(speed, viewport)
            assertTrue(step.intervalMs > 0, "步进间隔必须为正")
            assertEquals(AUTO_SCROLL_INTERVAL_MS, step.intervalMs)
            step.stepPx * 1000f / step.intervalMs
        }
        rates.zipWithNext().forEach { (slow, fast) ->
            assertTrue(fast > slow, "档位越高速度应越大：$rates")
        }
    }

    @Test
    fun `视口高度非法时兜底而不是除零或负步长`() {
        val fallback = autoScrollStep(3, AUTO_SCROLL_FALLBACK_VIEWPORT)
        assertEquals(fallback, autoScrollStep(3, 0f))
        assertEquals(fallback, autoScrollStep(3, -120f))
        assertEquals(fallback, autoScrollStep(3, Float.NaN))
        val step = autoScrollStep(1, 0f)
        assertTrue(step.stepPx.isFinite() && step.stepPx > 0f, "兜底后步长仍为正：${step.stepPx}")
    }

    @Test
    fun `开关切换在 OFF 与 RUNNING 间往返`() {
        assertEquals(
            AutoScrollPhase.RUNNING,
            nextAutoScrollPhase(AutoScrollPhase.OFF, AutoScrollAction.TOGGLE_ON_OFF, canScrollForward = true),
        )
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.RUNNING, AutoScrollAction.TOGGLE_ON_OFF, canScrollForward = true),
        )
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.PAUSED, AutoScrollAction.TOGGLE_ON_OFF, canScrollForward = true),
        )
        // 已在底部时点开关保持 OFF：进 PAUSED 会变成无法恢复的死状态
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.OFF, AutoScrollAction.TOGGLE_ON_OFF, canScrollForward = false),
        )
    }

    @Test
    fun `空格单击在运行与暂停之间切换`() {
        // 未开启时保持 OFF，走原有翻页行为
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.OFF, AutoScrollAction.PAUSE_OR_RESUME, canScrollForward = true),
        )
        assertEquals(
            AutoScrollPhase.PAUSED,
            nextAutoScrollPhase(AutoScrollPhase.RUNNING, AutoScrollAction.PAUSE_OR_RESUME, canScrollForward = true),
        )
        assertEquals(
            AutoScrollPhase.RUNNING,
            nextAutoScrollPhase(AutoScrollPhase.PAUSED, AutoScrollAction.PAUSE_OR_RESUME, canScrollForward = true),
        )
        // 已经到底不能恢复成 RUNNING
        assertEquals(
            AutoScrollPhase.PAUSED,
            nextAutoScrollPhase(AutoScrollPhase.PAUSED, AutoScrollAction.PAUSE_OR_RESUME, canScrollForward = false),
        )
    }

    @Test
    fun `手动交互只打断运行中的滚动`() {
        assertEquals(
            AutoScrollPhase.PAUSED,
            nextAutoScrollPhase(AutoScrollPhase.RUNNING, AutoScrollAction.MANUAL_INTERACTION, canScrollForward = true),
        )
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.OFF, AutoScrollAction.MANUAL_INTERACTION, canScrollForward = true),
        )
        assertEquals(
            AutoScrollPhase.PAUSED,
            nextAutoScrollPhase(AutoScrollPhase.PAUSED, AutoScrollAction.MANUAL_INTERACTION, canScrollForward = true),
        )
    }

    @Test
    fun `滚动到底停止自动滚动`() {
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.RUNNING, AutoScrollAction.REACHED_END, canScrollForward = false),
        )
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.PAUSED, AutoScrollAction.REACHED_END, canScrollForward = false),
        )
        assertEquals(
            AutoScrollPhase.OFF,
            nextAutoScrollPhase(AutoScrollPhase.OFF, AutoScrollAction.REACHED_END, canScrollForward = false),
        )
    }

    @Test
    fun `完整生命周期状态转移`() {
        var phase = AutoScrollPhase.OFF
        phase = nextAutoScrollPhase(phase, AutoScrollAction.TOGGLE_ON_OFF, canScrollForward = true)
        assertEquals(AutoScrollPhase.RUNNING, phase)
        phase = nextAutoScrollPhase(phase, AutoScrollAction.MANUAL_INTERACTION, canScrollForward = true)
        assertEquals(AutoScrollPhase.PAUSED, phase)
        phase = nextAutoScrollPhase(phase, AutoScrollAction.PAUSE_OR_RESUME, canScrollForward = true)
        assertEquals(AutoScrollPhase.RUNNING, phase)
        phase = nextAutoScrollPhase(phase, AutoScrollAction.REACHED_END, canScrollForward = false)
        assertEquals(AutoScrollPhase.OFF, phase)
    }
}
