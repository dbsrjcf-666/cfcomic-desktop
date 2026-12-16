package com.zycomic.app.net

import com.zycomic.app.data.dto.StringOrIntSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 漫蛙登录用户信息。
 *
 * 字段与 Android 端 `data/dto/User.kt` 一致；uid 服务端可能返回字符串或数字，
 * 复用共享的 [StringOrIntSerializer] 兜住两种形态。
 */
@Serializable
data class ManwaUser(
    @Serializable(with = StringOrIntSerializer::class)
    val uid: String = "",
    val point: Int = 0,
    val level: Int = 0,
    @SerialName("favorite_count")
    val favoriteCount: Int = 0,
    val nickname: String = "",
    val username: String = "",
) {
    /** 界面上优先显示昵称，没有就退账号名。 */
    val displayName: String get() = nickname.ifBlank { username }
}
