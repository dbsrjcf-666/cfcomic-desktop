package com.zycomic.app.desktop

/**
 * 章节标题里的「版本 / 版式」前缀，例如：
 *
 * - `全彩版：第12話[全彩]` → `全彩版`
 * - `单行本：第01卷` → `单行本`
 * - `第01话` → ``（原版，无前缀）
 *
 * 同一部漫画常把「原版 / 全彩版 / 单行本」混在一个目录里，
 * 章节号会互相重叠，按版本分组后各自排序更清晰。
 *
 * 注意：**纯数字、含「第/话/章/卷」的都不算版本**，
 * 否则「100话：标题」会被误判成版本名 100，目录会变成一屏数字按钮。
 */
object ChapterEdition {

    private val badWords = listOf("第", "话", "話", "章", "卷", "集", "回", "节", "節")

    /** 提取版本标签；没有前缀返回空串。 */
    fun label(name: String): String {
        val text = name.trim()
        val colon = text.indexOfAny(charArrayOf('：', ':'))
        val candidate = when {
            colon in 1..12 -> text.substring(0, colon).trim()
            else -> {
                val di = text.indexOf('第')
                if (di in 1..12) {
                    text.substring(0, di)
                        .trim()
                        .trimEnd('：', ':', ' ', '·', '-')
                        .trim('[', ']', '【', '】')
                } else {
                    ""
                }
            }
        }
        if (candidate.isBlank() || candidate.length > 10) return ""
        if (candidate.any { it.isDigit() }) return ""
        if (badWords.any { candidate.contains(it) }) return ""
        return candidate
    }

    /** 分组展示顺序：原版 → 全彩 → 单行本 → 单话 → 其他。 */
    fun rank(label: String): Int = when {
        label.isEmpty() -> 0
        label.contains("全彩") -> 1
        label.contains("单行") -> 2
        label.contains("单话") || label.contains("单話") -> 3
        label.contains("原版") -> 0
        else -> 10
    }
}
