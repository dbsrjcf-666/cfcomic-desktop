package com.zycomic.app.desktop

import kotlinx.serialization.Serializable

/** 漫画书签（含可选笔记）。按 k/v 里的 JSON 列表存，不动 SQLDelight schema。 */
@Serializable
data class Bookmark(
    val id: String,
    val mangaId: String,
    val mangaTitle: String,
    val coverUrl: String = "",
    val chapterId: String,
    val chapterName: String,
    val page: Int,
    val note: String = "",
    val createdAt: Long = 0,
)