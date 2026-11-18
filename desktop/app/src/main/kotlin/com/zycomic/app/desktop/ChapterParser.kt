package com.zycomic.app.desktop

/**
 * 章节标题的结构化解析：版本 / 类型 / 卷号 / 话号。
 *
 * 参考 Kavita / Mihon 的做法：先把标题拆成结构化字段，再比较，
 * 不再用「整串字符串排序」或「只取一个数字」这种脆弱规则。
 *
 * 例：
 * - `全彩版：第12話[全彩]` → edition=全彩版, type=MAIN, chapter=12
 * - `01卷附录` → type=APPENDIX, volume=1（排在卷一正文之后）
 * - `第12话 番外` → type=EXTRA, chapter=12（排在 12.5）
 * - `序章 大荒` → type=PROLOGUE（最前）
 * - `动画宣传2` / `求月票` → type=PROMO（最后）
 */
data class ChapterInfo(
    val edition: String,
    val type: Type,
    val volume: Double?,
    val chapter: Double?,
    val raw: String,
) {
    enum class Type { PROLOGUE, MAIN, VOLUME, EXTRA, APPENDIX, PROMO }

    /** 排序用的一维数值：越小越靠前。 */
    /** 大类顺序：正篇 → 整卷 → 番外 → 附录 → 宣传公告。 */
    val typeRank: Int
        get() = when (type) {
            Type.MAIN -> 0
            Type.VOLUME -> 1
            Type.EXTRA -> 2
            Type.APPENDIX -> 3
            Type.PROMO -> 4
            Type.PROLOGUE -> -1
        }

    val order: Double
        get() = when (type) {
            Type.PROLOGUE -> -1_000_000.0
            Type.PROMO -> 1_000_000_000.0
            Type.VOLUME -> volume ?: 1e9
            Type.APPENDIX -> (volume ?: chapter ?: 1e9) + 0.5
            Type.EXTRA -> (chapter ?: 1e9) + 0.5
            Type.MAIN -> chapter ?: 1e9
        }
}

object ChapterParser {

    private const val NUM =
        "([0-9]+(?:\\.[0-9]+)?|[零〇一壹二两兩贰三叁四肆五伍六陆七柒八捌九玖十拾百佰千仟万]+)"
    private const val UNIT = "(章|话|話|回|节|節|集|期|卷)"

    private val chapterPattern = Regex("第\\s*$NUM\\s*$UNIT")
    private val looseChapterPattern = Regex("$NUM\\s*$UNIT")
    private val volumePattern = Regex("第\\s*$NUM\\s*卷")
    private val bareVolumePattern = Regex("(?<![0-9])$NUM\\s*卷")
    private val bareNumberPattern =
        Regex("(?<![0-9第])([0-9]+(?:\\.[0-9]+)?)(?![0-9年月日号點点岁歲%元块個个次本])")

    private val promoKeys = listOf(
        "月票", "推荐票", "请假", "加更", "断更", "公告", "通知", "说明", "感言",
        "上架", "求票", "双倍", "爆发", "抱歉", "补更", "恢复", "新书", "上传",
        "发布", "开书", "感谢", "收藏", "订阅", "打赏", "更新", "宣传",
        "投票", "人气", "特典", "活动", "抽奖", "通知",
    )

    fun parse(title: String): ChapterInfo {
        val text = title.trim()
        val edition = ChapterEdition.label(text)
        val type = detectType(text)
        val volume = parseVolume(text)
        val chapter = parseChapter(text)
        return ChapterInfo(edition = edition, type = type, volume = volume, chapter = chapter, raw = text)
    }

    private fun detectType(text: String): ChapterInfo.Type = when {
        listOf("序章", "楔子", "引子", "序言").any { text.contains(it) } -> ChapterInfo.Type.PROLOGUE
        // 「第1卷」这种只有卷号、没有话号的条目算整卷
        volumePattern.containsMatchIn(text) && parseChapter(text) == null -> ChapterInfo.Type.VOLUME
        listOf("总集篇", "合集", "全集").any { text.contains(it) } -> ChapterInfo.Type.VOLUME
        listOf("附录", "附錄").any { text.contains(it) } -> ChapterInfo.Type.APPENDIX
        listOf("番外", "特别篇", "特別篇", "后记", "後記", "尾声", "外传", "外傳").any { text.contains(it) } ->
            ChapterInfo.Type.EXTRA
        promoKeys.any { text.contains(it) } -> ChapterInfo.Type.PROMO
        else -> ChapterInfo.Type.MAIN
    }

    private fun parseVolume(text: String): Double? {
        volumePattern.find(text)?.let { return toNumber(it.groupValues[1]) }
        bareVolumePattern.find(text)?.let { return toNumber(it.groupValues[1]) }
        return null
    }

    private fun parseChapter(text: String): Double? {
        chapterPattern.find(text)?.let { match ->
            val unit = match.groupValues[2]
            if (unit == "卷") return null
            return toNumber(match.groupValues[1])
        }
        looseChapterPattern.find(text)?.let { match ->
            if (match.groupValues[2] == "卷") return null
            return toNumber(match.groupValues[1])
        }
        bareNumberPattern.find(text)?.let { return it.groupValues[1].toDoubleOrNull() }
        return null
    }

    private fun toNumber(raw: String): Double? =
        raw.toDoubleOrNull() ?: ChapterNumber.chineseToNumber(raw)
}
