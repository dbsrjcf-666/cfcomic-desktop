package com.zycomic.app.desktop.ui

import androidx.compose.ui.graphics.Color

/**
 * 阅读器/深色层用的固定色。
 *
 * 阅读器和小说阅读页总是铺在图片或黑底上，Material 主题色那边取「白/浅色」才对，
 * 但之前这些颜色是散落在各文件里的字面量（同一支青色写了 7 遍、灰字 3 种深浅），
 * 改一处观感要靠全局搜索。集中在这里，调色只改一行。
 */
object ReaderPalette {
    /** 次要文字（键盘提示、页脚计数）。 */
    val hint: Color = Color(0xFFBDBDBD)

    /** 更暗的占位文字（图片未加载时的「…」）。 */
    val placeholder: Color = Color(0xFF7A7A7A)

    /** 可点的次要动作（切模式、目录、排版）。 */
    val action: Color = Color(0xFF9FD7FF)

    /** 已选中/已标记（书签、当前模式）。 */
    val active: Color = Color(0xFFFFC15E)

    /** 失败/错误提示文字。 */
    val error: Color = Color(0xFFE57373)

    /** 阅读器工具栏底色。 */
    val bar: Color = Color(0xFF2B2B2B)

    /** 进度条/边框这类弱分隔。 */
    val divider: Color = Color(0xFF3A3A3A)
}

/** 平台色（标签页圆点、宇总排行角标）。 */
object PlatformColors {
    val yuzong = Color(0xFF7BD3EA)
    val manwa = Color(0xFF2FD3A0)
    val jm = Color(0xFFFFA657)
    val picacg = Color(0xFFF06A9B)
}
