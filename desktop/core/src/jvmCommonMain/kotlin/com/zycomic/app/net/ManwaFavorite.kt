package com.zycomic.app.net

import com.zycomic.app.data.dto.BooleanOrIntSerializer
import com.zycomic.app.data.dto.StringOrIntSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 漫蛙「我的收藏」一条。
 *
 * 字段对齐 Android 端 `data/dto/FavoriteHistory.kt`。
 */
@Serializable
data class ManwaFavorite(
    @Serializable(with = StringOrIntSerializer::class)
    val id: String = "",
    @SerialName("book_id")
    @Serializable(with = StringOrIntSerializer::class)
    val bookId: String = "",
    @SerialName("book_name")
    val bookName: String = "",
    @SerialName("book_img")
    val bookImg: String = "",
    val end: String = "",
    @SerialName("chapter_name")
    val chapterName: String = "",
    @SerialName("read_last")
    val readLast: String = "",
    @SerialName("last_time")
    val lastTime: String = "",
    @SerialName("is_new")
    @Serializable(with = BooleanOrIntSerializer::class)
    val isNew: Boolean = false,
)

/** 漫蛙「阅读历史」一条（与收藏的区别：没有 is_new / read_last）。 */
@Serializable
data class ManwaHistoryEntry(
    @Serializable(with = StringOrIntSerializer::class)
    val id: String = "",
    @SerialName("book_id")
    @Serializable(with = StringOrIntSerializer::class)
    val bookId: String = "",
    @SerialName("book_name")
    val bookName: String = "",
    @SerialName("book_img")
    val bookImg: String = "",
    val end: String = "",
    @SerialName("chapter_name")
    val chapterName: String = "",
    @SerialName("last_time")
    val lastTime: String = "",
)
