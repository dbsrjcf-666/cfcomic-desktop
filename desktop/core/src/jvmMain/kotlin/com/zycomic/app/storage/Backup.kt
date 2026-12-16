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

/**
 * 备份时必须排除的凭据类 key。
 *
 * 备份文件常被分享/上传网盘，里面带 token、密码密文或代理地址等于泄漏账号。
 * 前缀/片段匹配而非精确列表，新增同类 key 时不用再改这里。
 */
internal val SENSITIVE_STATE_KEY_PATTERNS = listOf(
    "token",
    "password",
    "passwd",
    "pwd",
    "secret",
    "credential",
    "cookie",
    "proxy",
    "auth",
    // 隐藏书架：口令密文和「哪些书被隐藏」都是本机隐私，不进备份
    "hidden",
    "shelf_hide",
)

/** 这个 key 是否属于凭据/隐私，不能进备份。 */
fun isSensitiveStateKey(key: String): Boolean {
    val lower = key.lowercase()
    return SENSITIVE_STATE_KEY_PATTERNS.any { lower.contains(it) }
}