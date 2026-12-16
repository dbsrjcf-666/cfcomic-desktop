package com.zycomic.app.desktop.ui

/**
 * 条漫自动滚动（Auto Scroll）的纯逻辑：速度档换算 + 状态机。
 *
 * 抽出来单独放，不依赖 Compose，方便直接用 JUnit 覆盖边界与所有状态转移；
 * 界面层只负责按返回结果读写本地状态和执行滚动。
 */
internal const val AUTO_SCROLL_SPEED_MIN = 1
internal const val AUTO_SCROLL_SPEED_MAX = 5
internal const val AUTO_SCROLL_SPEED_DEFAULT = 3

/** 步进间隔固定，避免高频改延迟造成视觉顿挫。 */
internal const val AUTO_SCROLL_INTERVAL_MS = 40L

/** 每档速度对应的「每秒滚动多少屏」：1 档 0.1 屏/秒，5 档 0.5 屏/秒。 */
internal const val AUTO_SCROLL_SCREEN_PER_SECOND = 0.1f

/** 拿不到有效视口高度时的兜底值（常见桌面窗口高度量级）。 */
internal const val AUTO_SCROLL_FALLBACK_VIEWPORT = 800f

internal fun clampAutoScrollSpeed(speed: Int): Int =
    speed.coerceIn(AUTO_SCROLL_SPEED_MIN, AUTO_SCROLL_SPEED_MAX)

internal data class AutoScrollStep(val stepPx: Float, val intervalMs: Long)

/**
 * 把速度档换算成每步滚动像素数与步进间隔。
 *
 * 视口高度 <= 0 / NaN 时退回 [AUTO_SCROLL_FALLBACK_VIEWPORT]，避免除零或负步长。
 */
internal fun autoScrollStep(speed: Int, viewportHeight: Float): AutoScrollStep {
    val level = clampAutoScrollSpeed(speed)
    val viewport = if (viewportHeight.isFinite() && viewportHeight > 0f) {
        viewportHeight
    } else {
        AUTO_SCROLL_FALLBACK_VIEWPORT
    }
    val pxPerSecond = viewport * AUTO_SCROLL_SCREEN_PER_SECOND * level
    val stepPx = pxPerSecond * AUTO_SCROLL_INTERVAL_MS / 1000f
    return AutoScrollStep(stepPx = stepPx.coerceAtLeast(1f), intervalMs = AUTO_SCROLL_INTERVAL_MS)
}

/** 自动滚动相位：OFF=未开启，RUNNING=滚动中，PAUSED=已暂停（保留开关状态）。 */
internal enum class AutoScrollPhase { OFF, RUNNING, PAUSED }

internal enum class AutoScrollAction {
    /** 顶栏开关：OFF → RUNNING（已到底保持 OFF）；RUNNING/PAUSED → OFF。 */
    TOGGLE_ON_OFF,

    /** 空格 / 单击：RUNNING ↔ PAUSED；OFF 不变。 */
    PAUSE_OR_RESUME,

    /** 手动拖动 / 缩放 / 拖进度条 / 跳页：只有 RUNNING 会被打断成 PAUSED。 */
    MANUAL_INTERACTION,

    /** 已到底：停止自动滚动（不做自动翻章）。 */
    REACHED_END,
}

/**
 * 自动滚动状态机。
 *
 * [canScrollForward] 为 false 时不允许进入 RUNNING（例如已在章末，或暂停在底部）。
 */
internal fun nextAutoScrollPhase(
    current: AutoScrollPhase,
    action: AutoScrollAction,
    canScrollForward: Boolean,
): AutoScrollPhase = when (action) {
    AutoScrollAction.TOGGLE_ON_OFF -> when (current) {
        // 已到底时进 PAUSED 会处于「开着但永远无法恢复」的死状态，保持 OFF 更符合开关语义
        AutoScrollPhase.OFF -> if (canScrollForward) AutoScrollPhase.RUNNING else AutoScrollPhase.OFF
        AutoScrollPhase.RUNNING, AutoScrollPhase.PAUSED -> AutoScrollPhase.OFF
    }
    AutoScrollAction.PAUSE_OR_RESUME -> when (current) {
        AutoScrollPhase.OFF -> AutoScrollPhase.OFF
        AutoScrollPhase.RUNNING -> AutoScrollPhase.PAUSED
        AutoScrollPhase.PAUSED -> if (canScrollForward) AutoScrollPhase.RUNNING else AutoScrollPhase.PAUSED
    }
    AutoScrollAction.MANUAL_INTERACTION -> when (current) {
        AutoScrollPhase.RUNNING -> AutoScrollPhase.PAUSED
        AutoScrollPhase.OFF, AutoScrollPhase.PAUSED -> current
    }
    AutoScrollAction.REACHED_END -> AutoScrollPhase.OFF
}
