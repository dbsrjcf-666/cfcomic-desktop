package com.zycomic.app.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 浏览标签页持久化用的 JSON：宽松读取，跨版本加字段不会炸。 */
val BrowseTabsJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

/** 浏览页标签所属平台（宇总排行是聚合页，不算内容源）。 */
enum class BrowsePlatform(val label: String) {
    YUZONG("宇总排行"),
    MANWA("漫蛙"),
    JM("JM"),
    PICACG("哔咔"),
}

/** 一个标签页对应的页面类型。 */
enum class BrowsePageType {
    YUZONG_RANK,
    MANWA_CLASSES,
    MANWA_RANK,
    JM_PROMOTE,
    JM_CATEGORY,
    JM_SERIALIZATION,
    JM_WEEK,
    PICACG_RANK,
    PICACG_CATEGORY,
}

/**
 * 浏览页的可配置标签页。
 *
 * 所有筛选项都存一份快照：切走时保存、切回时恢复，等价于手机端的“每个 Tab 独立筛选”。
 * 动态数据（JM 周更期号、哔咔分类列表）不写入快照，只保存选中的 id。
 */
@Serializable
data class BrowseTab(
    val id: String,
    val name: String,
    val pageType: BrowsePageType,
    val manwaGender: Int = 2,
    val manwaArea: Int = 0,
    val manwaEnd: Int = 0,
    val manwaOrder: Int = 0,
    val manwaTags: List<String> = emptyList(),
    val jmCategory: String = "",
    val jmOrder: String = "mr",
    val jmDay: Int = 1,
    val jmWeekId: String = "",
    val picacgCategory: String = "",
    val yuzongPlatformId: String = "BILIBILI",
    val yuzongSubId: String = "1",
    val builtin: Boolean = false,
) {
    val platform: BrowsePlatform
        get() = when (pageType) {
            BrowsePageType.YUZONG_RANK -> BrowsePlatform.YUZONG
            BrowsePageType.MANWA_CLASSES, BrowsePageType.MANWA_RANK -> BrowsePlatform.MANWA
            BrowsePageType.JM_PROMOTE,
            BrowsePageType.JM_CATEGORY,
            BrowsePageType.JM_SERIALIZATION,
            BrowsePageType.JM_WEEK,
            -> BrowsePlatform.JM
            BrowsePageType.PICACG_RANK, BrowsePageType.PICACG_CATEGORY -> BrowsePlatform.PICACG
        }

    /** 对应的内容源；宇总排行没有内容源。 */
    val source: ContentSource?
        get() = when (platform) {
            BrowsePlatform.MANWA -> ContentSource.MANWA
            BrowsePlatform.JM -> ContentSource.JM
            BrowsePlatform.PICACG -> ContentSource.PICACG
            BrowsePlatform.YUZONG -> null
        }
}

/** 默认标签页：宇总排行置顶，其余覆盖三平台的常用入口。 */
const val DEFAULT_BROWSE_TAB_ID = "manwa_general"

fun defaultBrowseTabs(): List<BrowseTab> = listOf(
    BrowseTab(
        id = "yuzong",
        name = "宇总排行",
        pageType = BrowsePageType.YUZONG_RANK,
        yuzongPlatformId = "BILIBILI",
        yuzongSubId = "1",
        builtin = true,
    ),
    BrowseTab(
        id = DEFAULT_BROWSE_TAB_ID,
        name = "漫蛙 · 一般向",
        pageType = BrowsePageType.MANWA_CLASSES,
        manwaGender = 2,
        builtin = true,
    ),
    BrowseTab(
        id = "manwa_rank",
        name = "漫蛙 · 排行榜",
        pageType = BrowsePageType.MANWA_RANK,
        builtin = true,
    ),
    BrowseTab(
        id = "jm_home",
        name = "JM · 推荐",
        pageType = BrowsePageType.JM_PROMOTE,
        builtin = true,
    ),
    BrowseTab(
        id = "jm_category",
        name = "JM · 分类",
        pageType = BrowsePageType.JM_CATEGORY,
        jmCategory = "",
        jmOrder = "mr",
        builtin = true,
    ),
    BrowseTab(
        id = "picacg_rank",
        name = "哔咔 · 排行榜",
        pageType = BrowsePageType.PICACG_RANK,
        builtin = true,
    ),
)

/** 新增标签页时的默认名称。 */
fun defaultBrowseTabName(pageType: BrowsePageType): String = when (pageType) {
    BrowsePageType.YUZONG_RANK -> "宇总排行"
    BrowsePageType.MANWA_CLASSES -> "漫蛙 · 分类"
    BrowsePageType.MANWA_RANK -> "漫蛙 · 排行榜"
    BrowsePageType.JM_PROMOTE -> "JM · 推荐"
    BrowsePageType.JM_CATEGORY -> "JM · 分类"
    BrowsePageType.JM_SERIALIZATION -> "JM · 连载"
    BrowsePageType.JM_WEEK -> "JM · 周更"
    BrowsePageType.PICACG_RANK -> "哔咔 · 排行榜"
    BrowsePageType.PICACG_CATEGORY -> "哔咔 · 分类"
}

/** 新建标签页的默认快照。 */
fun newBrowseTab(
    id: String,
    pageType: BrowsePageType,
    name: String = defaultBrowseTabName(pageType),
): BrowseTab = BrowseTab(
    id = id,
    name = name,
    pageType = pageType,
    yuzongPlatformId = "BILIBILI",
    yuzongSubId = "1",
    jmOrder = "mr",
)
