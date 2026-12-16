package com.zycomic.app.desktop.ui

/** 枚举名直接落库，改名会让旧设置回退默认。 */
internal enum class TapZoneAction {
    PREV,
    NEXT,
    MENU,
    NONE,
}

internal val TapZoneAction.label: String
    get() = when (this) {
        TapZoneAction.PREV -> "上一页"
        TapZoneAction.NEXT -> "下一页"
        TapZoneAction.MENU -> "菜单"
        TapZoneAction.NONE -> "无"
    }

/**
 * 把点击横坐标换算成最终动作。
 *
 * RTL 在返回前就交换 PREV/NEXT，调用方拿到的已经是可直接执行的动作，避免各处漏转。
 */
internal fun resolveTapZoneAction(
    x: Float,
    width: Float,
    left: TapZoneAction,
    center: TapZoneAction,
    right: TapZoneAction,
    rtl: Boolean,
): TapZoneAction {
    if (width <= 0f) return TapZoneAction.NONE
    val raw = when {
        x < 0.38f * width -> left
        x > 0.62f * width -> right
        else -> center
    }
    if (!rtl) return raw
    return when (raw) {
        TapZoneAction.PREV -> TapZoneAction.NEXT
        TapZoneAction.NEXT -> TapZoneAction.PREV
        TapZoneAction.MENU, TapZoneAction.NONE -> raw
    }
}
