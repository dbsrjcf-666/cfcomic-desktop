package com.zycomic.app.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * 全项目统一的 JSON 配置。
 *
 * 与 Android 端保持一致的三点：
 * - `ignoreUnknownKeys`：服务端随时加字段，不能让解析挂掉；
 * - `coerceInputValues`：空字符串/null 落到默认值；
 * - `useAlternativeNames`：DTO 上的 @JsonNames 才会生效（book_id/title/chapters 等别名依赖它）。
 */
@OptIn(ExperimentalSerializationApi::class)
val ZyJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    useAlternativeNames = true
    explicitNulls = false
}
