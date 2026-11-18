package com.zycomic.app.desktop.ui

/**
 * 一行筛选条。
 *
 * 浏览页需要不止一行（例如 JM 的「模式」+「分类/星期/期号」），
 * 所以把每行抽象成数据，界面只负责渲染，不关心语义。
 *
 * 两种模式：
 * - 单选：提供 [selected] 与 [onSelect]；
 * - 多选：提供 [multi] 与 [onToggle]，[multi] 里的项会显示为选中状态。
 */
data class ChipRow(
    val options: List<Pair<String, String>>,
    val selected: String = "",
    val onSelect: (String) -> Unit = {},
    /** 非 null 表示多选行：集合内为已选中项。 */
    val multi: Set<String>? = null,
    /** 多选行的点击回调（切换选中）。 */
    val onToggle: ((String) -> Unit)? = null,
)
