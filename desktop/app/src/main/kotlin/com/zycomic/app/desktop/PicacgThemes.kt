package com.zycomic.app.desktop

/**
 * PicACG 主题（分类）。
 *
 * 关键：`/comics?c=` 的取值是**标题**，不是 `/categories` 返回的 `_id`。
 * 手机端 `PicacgThemes.titles` 就是这么用的；桌面端早期传 id，结果分类页一律「没有内容」。
 */
object PicacgThemes {
    val titles: List<String> = listOf(
        "大家都在看",
        "大濕推薦",
        "那年今天",
        "官方都在看",
        "嗶咔漢化",
        "全彩",
        "長篇",
        "同人",
        "短篇",
        "圓神領域",
        "碧藍幻想",
        "CG雜圖",
        "英語 ENG",
        "生肉",
        "純愛",
        "百合花園",
        "耽美花園",
        "偽娘哲學",
        "後宮閃光",
        "扶他樂園",
        "單行本",
        "姐姐系",
        "妹妹系",
        "SM",
        "性轉換",
        "足の恋",
        "人妻",
        "NTR",
        "強暴",
        "非人類",
        "艦隊收藏",
        "Love Live",
        "SAO 刀劍神域",
        "Fate",
        "東方",
        "WEBTOON",
        "禁書目錄",
        "歐美",
        "Cosplay",
        "重口地帶",
    )

    /** 主题值是否有效（空串表示「全部」）。 */
    fun isValid(value: String): Boolean = value.isBlank() || value in titles
}
