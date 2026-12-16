package com.zycomic.app.net

import com.zycomic.app.data.dto.BooleanOrIntSerializer
import com.zycomic.app.data.dto.IntOrStringSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 漫蛙签到福利（`POST api/users/welfare`）的返回体。
 *
 * 调用这个接口本身就完成当天签到——服务端没有单独的"签到"入口。
 * 字段对齐 Android 端 `data/dto/Welfare.kt`。
 */
@Serializable
data class ManwaWelfareData(
    @SerialName("user_data")
    val userData: ManwaWelfareUser? = null,
    @SerialName("sign_list")
    val signList: List<ManwaSignDay> = emptyList(),
    @SerialName("prev_date")
    val prevDate: String = "",
    @SerialName("next_date")
    val nextDate: String = "",
    @SerialName("current_month")
    val currentMonth: Int = 0,
    /** 连续签到天数（今天还没签也保留昨天的值）。 */
    @SerialName("consecutive_sign")
    val consecutiveSign: Int = 0,
    @SerialName("ad_bonus")
    @Serializable(with = BooleanOrIntSerializer::class)
    val adBonus: Boolean = false,
    @SerialName("check_ad_bonus_today")
    @Serializable(with = BooleanOrIntSerializer::class)
    val checkAdBonusToday: Boolean = false,
    @SerialName("ad_clicks")
    val adClicks: Int = 0,
) {
    val point: Int get() = userData?.point ?: 0

    /** 今天是否已经签到（[signList] 的日期是 `yyyy-MM-dd`）。 */
    fun signedOn(date: String): Boolean = signList.any { it.isSigned && it.date == date }

    /** 已签到天数 / 当月总天数。 */
    val signedDays: Int get() = signList.count { it.isSigned }
}

@Serializable
data class ManwaWelfareUser(
    val point: Int = 0,
    @SerialName("consecutiveDays")
    val consecutiveDays: Int = 0,
    @SerialName("availableCount")
    val availableCount: Int = 0,
)

/** 签到日历里的一天；[status] 取 `signedin` / `signednot` / `signedyet` / 空（占位）。 */
@Serializable
data class ManwaSignDay(
    val date: String = "",
    val status: String = "",
    @Serializable(with = IntOrStringSerializer::class)
    val index: Int? = null,
) {
    val isSigned: Boolean get() = status == "signedin"
}
