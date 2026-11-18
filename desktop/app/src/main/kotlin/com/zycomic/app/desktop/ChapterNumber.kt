package com.zycomic.app.desktop

/**
 * 章节号解析：支持阿拉伯数字、全角数字、中文数字（含大写），以及「序章 / 番外」这类特殊章节。
 *
 * 例：
 * - `第12话`、`第 12 章`、`１２话` → 12.0
 * - `第一百零八章` → 108.0
 * - `第两百章`、`第兩百章` → 200.0
 * - `序章 大荒` → -1.0（排在最前）
 * - `番外`（没有数字）→ 1e9（排在最后）
 * - `求一张月票`、`请假一天`、`今天两章都在晚上更新` → null（不是章节）
 */
object ChapterNumber {

    private val chineseDigit = mapOf(
        '零' to 0, '〇' to 0, '一' to 1, '壹' to 1, '二' to 2, '两' to 2, '兩' to 2, '贰' to 2,
        '三' to 3, '叁' to 3, '四' to 4, '肆' to 4, '五' to 5, '伍' to 5,
        '六' to 6, '陆' to 6, '七' to 7, '柒' to 7, '八' to 8, '捌' to 8, '九' to 9, '玖' to 9,
    )
    private val chineseUnit = mapOf(
        '十' to 10, '拾' to 10, '百' to 100, '佰' to 100, '千' to 1000, '仟' to 1000, '万' to 10000,
    )

    /** 全角数字/字母转半角。 */
    private fun normalize(text: String): String = buildString {
        text.forEach { c ->
            when {
                c in '０'..'９' -> append('0' + (c - '０'))
                c == '　' -> append(' ')
                else -> append(c)
            }
        }
    }

    /** 中文数字转数值，如「一百零八」→108。 */
    fun chineseToNumber(raw: String): Double? {
        if (raw.isBlank()) return null
        var total = 0.0
        var section = 0.0
        var number = 0.0
        var seen = false
        raw.forEach { c ->
            val digit = chineseDigit[c]
            val unit = chineseUnit[c]
            when {
                digit != null -> {
                    number = digit.toDouble()
                    seen = true
                }
                unit != null -> {
                    seen = true
                    if (unit == 10000) {
                        section += number
                        total += (if (section == 0.0) 1.0 else section) * 10000
                        section = 0.0
                        number = 0.0
                    } else {
                        if (number == 0.0) number = 1.0
                        section += number * unit
                        number = 0.0
                    }
                }
            }
        }
        if (!seen) return null
        return total + section + number
    }

    private const val NUM =
        "([0-9]+(?:\\.[0-9]+)?|[零〇一壹二两兩贰三叁四肆五伍六陆七柒八捌九玖十拾百佰千仟万]+)"
    private const val UNIT = "(章|话|話|回|节|節|集|期|卷)"

    /** 优先级从高到低：第N章/话 → N章/话 → 纯阿拉伯数字。 */
    private val patterns = listOf(
        Regex("第\\s*$NUM\\s*$UNIT"),
        Regex("$NUM\\s*$UNIT"),
        Regex("(?<![0-9第])([0-9]+(?:\\.[0-9]+)?)(?![0-9年月日号點点岁歲%元块個个次本])"),
    )

    /** 公告/求票类关键词：含这些且没有严格章节写法时，不当章节号。 */
    private val announcementKeys = listOf(
        "月票", "推荐票", "请假", "加更", "断更", "公告", "通知", "说明", "感言",
        "上架", "求票", "双倍", "爆发", "抱歉", "补更", "恢复", "新书", "上传",
        "发布", "开书", "感谢", "收藏", "订阅", "打赏", "更新",
    )

    /**
     * 从章节标题里取章节号；取不到返回 null。
     *
     * 取**最靠前**的严格匹配：标题后面的「【第一章】」「天下第一」只是引用，不能当章节号。
     */
    fun parse(title: String): Double? {
        val text = normalize(title)
        if (text.contains("序章") || text.contains("楔子") || text.contains("引子")) return -1.0

        // 有「第N章/话/卷」这种严格写法的才承认；「冲第一」这种不算
        val hasStrict = Regex("第\\s*$NUM\\s*$UNIT").containsMatchIn(text)
        if (announcementKeys.any { text.contains(it) } && !hasStrict) return null

        for (pattern in patterns) {
            for (match in pattern.findAll(text)) {
                val raw = match.groupValues[1]
                val value = raw.toDoubleOrNull() ?: chineseToNumber(raw) ?: continue
                return value
            }
        }
        return null
    }

    /** 排序用键：数字章节按数值，特殊章节用 ±∞ 语义。 */
    fun sortKey(title: String): Double = parse(title) ?: 1e9
    /**
     * 自然排序：把标题里的数字段按数值比较（「附录10」排在「附录2」后面）。
     *
     * 参考 Mihon/Kavita 的章节排序：先按解析出的章节号，解析不到时按自然序。
     */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i
                var ej = j
                while (ei < a.length && a[ei].isDigit()) ei++
                while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0').ifEmpty { "0" }
                val nb = b.substring(j, ej).trimStart('0').ifEmpty { "0" }
                val cmp = if (na.length != nb.length) na.length - nb.length else na.compareTo(nb)
                if (cmp != 0) return cmp
                i = ei
                j = ej
            } else {
                if (ca != cb) return ca.compareTo(cb)
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}