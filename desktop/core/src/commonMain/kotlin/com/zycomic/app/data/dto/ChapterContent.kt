package com.zycomic.app.data.dto

import kotlinx.serialization.Serializable

/**
 * 章节内容（/api/chapters/index 响应解密后）。
 *
 * 移植自 app/src/main/java/com/zycomic/app/data/dto/ChapterContent.kt，字段与注释保持原样。
 */
@Serializable
data class ChapterContent(
    @Serializable(with = StringOrIntSerializer::class)
    val id: String = "",
    val name: String = "",
    @Serializable(with = PicListSerializer::class)
    val piclist: List<String> = emptyList(),
    @kotlinx.serialization.SerialName("img_domains")
    @kotlinx.serialization.json.JsonNames("_ALL_IMG_DOMAINS")
    @Serializable(with = ImgDomainsSerializer::class)
    val imgDomains: List<String> = emptyList(),
    @kotlinx.serialization.SerialName("_CURRENT_IMG_DOMAIN")
    val currentImgDomain: String = "",
    @kotlinx.serialization.SerialName("_CURRENT_IMG_INDEX")
    @Serializable(with = StringOrIntSerializer::class)
    val currentImgIndex: String = "",
    @Serializable(with = StringOrIntSerializer::class)
    val prev: String = "",
    @Serializable(with = StringOrIntSerializer::class)
    val next: String = "",
    @kotlinx.serialization.SerialName("book_id")
    @Serializable(with = StringOrIntSerializer::class)
    val bookId: String = "",
)
