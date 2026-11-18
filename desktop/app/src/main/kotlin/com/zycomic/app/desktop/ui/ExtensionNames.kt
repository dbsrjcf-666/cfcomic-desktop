package com.zycomic.app.desktop.ui

import com.zycomic.app.ext.ExtensionEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 扩展的中文显示名。
 *
 * keiyoushi 索引只有英文名。这里用内置映射补中文：
 * - 先按「包名最后一段」（如 `eighteenmanhua`）匹配；
 * - 再按「英文名规范化」（去空格/符号、小写，如 `18Manhua` → `18manhua`）匹配。
 * 没命中的继续显示英文名，不影响使用。
 */
object ExtensionNames {
    private data class Tables(
        val packages: Map<String, String> = emptyMap(),
        val names: Map<String, String> = emptyMap(),
    )

    private val tables: Tables by lazy {
        runCatching {
            val stream = object {}.javaClass.getResourceAsStream("/extension_zh_names.json")
                ?: return@runCatching Tables()
            val root = Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }) as? JsonObject
                ?: return@runCatching Tables()
            fun read(key: String): Map<String, String> {
                val obj = root[key] as? JsonObject ?: return emptyMap()
                return obj.entries.mapNotNull { (k, v) ->
                    ((v as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() })?.let { k.lowercase() to it }
                }.toMap()
            }
            Tables(packages = read("packages"), names = read("names"))
        }.getOrDefault(Tables())
    }

    private fun normalize(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    /** 显示名：优先中文映射，其次原始英文名。 */
    fun displayName(entry: ExtensionEntry): String {
        val pkgKey = entry.pkg.substringAfterLast('.').lowercase()
        tables.packages[pkgKey]?.let { return it }
        tables.names[normalize(entry.name)]?.let { return it }
        return entry.name
    }

    /** 英文原名（当显示名是中文时用来做副标题）。 */
    fun englishName(entry: ExtensionEntry): String =
        if (displayName(entry) != entry.name) entry.name else ""

    /** 从扩展文件名推中文名（`tachiyomi-zh.yiqiqimanhua-v1.6.1.jar` → 177漫画）。 */
    fun nameForFile(fileName: String): String? {
        val lower = fileName.lowercase()
        if (!lower.endsWith(".jar") && !lower.endsWith(".apk")) return null
        val base = fileName.dropLast(4)
        val head = base.substringBeforeLast("-v", base).replace(Regex("-\\d{10,}$"), "")
        val key = head.substringAfter('.', head).lowercase()
        return tables.packages[key] ?: tables.names[normalize(key)]
    }
}
