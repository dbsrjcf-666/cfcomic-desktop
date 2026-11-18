package com.zycomic.app.data.dto

import kotlinx.serialization.Serializable

/**
 * 通用响应包装。
 * 注意：newest 响应的 nums 在顶层（不在 data 内），故单独提取。
 *
 * 移植自 app/src/main/java/com/zycomic/app/data/dto/ApiResponse.kt，逻辑未改动。
 */
@Serializable
data class ApiResponse<T>(
    val code: Int = 0,
    val msg: String = "",
    val data: T? = null,
    val nums: Int? = null,
)
