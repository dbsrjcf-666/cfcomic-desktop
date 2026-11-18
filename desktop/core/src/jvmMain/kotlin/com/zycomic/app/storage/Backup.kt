package com.zycomic.app.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 阅读统计（派生值）。 */
data class ReadStats(
    val shelfCount: Int = 0,
    val historyCount: Int = 0,
    val chaptersStarted: Int = 0,
    val pagesRead: Long = 0,
    val pagesTotal: Long = 0,
    val categories: Int = 0,
)

/** 备份文件结构。 */
@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long = 0,
    val items: List<ShelfItem> = emptyList(),
    val categories: List<ShelfCategory> = emptyList(),
    val state: Map<String, String> = emptyMap(),
)

/** 备份用的 JSON：宽松（忽略未知字段），方便跨版本导入。 */
internal val BackupJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}