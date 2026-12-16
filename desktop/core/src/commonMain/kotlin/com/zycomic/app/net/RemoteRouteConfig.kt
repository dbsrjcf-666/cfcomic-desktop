package com.zycomic.app.net

import com.zycomic.app.core.ZyJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * 远程线路配置（doh.json）。
 *
 * Android 端的对应实现是 [com.zycomic.app.net.RemoteConfigFetcher] + [com.zycomic.app.net.DevConfig]：
 * 先拉验证过的远程快照，再交给 RouteManager 维护当前线路/图源域名。
 *
 * 桌面端第一步只做"读得到、解析得出、能选线路"，DNS 规则(rule)/测速落库/IP 直连等后续再补。
 * 手机端的 `lines` 是接口线路（可带 http/https），`sources` 是图片域名（裸域名）。
 */
@Serializable
data class RemoteRouteConfig(
    val version: Int = 0,
    val updated_at: String = "",
    val port: Int = 0,
    val lines: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
    /** JM 专用线路；与 lines 分开维护，避免串用。 */
    val lines2: List<String> = emptyList(),
    /** JM 专用图片域名。 */
    val sources2: List<String> = emptyList(),
    /** PicACG 专用线路（远端配置可选字段）。 */
    val lines3: List<String> = emptyList(),
    val sources3: List<String> = emptyList(),
    /** 主机 -> IP 列表；桌面第一步不消费，保留原始结构以便后续接 DNS 策略。 */
    val rule: JsonObject = JsonObject(emptyMap()),
    /**
     * 解析时发现的、本版本不认识的顶层字段（如以后的 `lines4`）。
     *
     * 不参与序列化，只用来在设置页提示「配置里多了新东西」——否则新平台上线后
     * 用户只会看到「线路/图源数量没变」，不知道是程序没适配。
     */
    @kotlinx.serialization.Transient
    val unknownFields: List<String> = emptyList(),
) {
    /** 带协议的接口线路列表；裸域名补 https://。 */
    val normalizedLines: List<String>
        get() = normalize(lines)

    val normalizedLines2: List<String>
        get() = normalize(lines2)

    val normalizedLines3: List<String>
        get() = normalize(lines3)

    /** PicACG 图源：裸域名，去掉空白与尾斜杠（没有就回落到内置池）。 */
    val normalizedSources3: List<String>
        get() = sources3.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct()

    companion object {
        /** 本版本认识的顶层字段；其余一律算「未知字段」。 */
        val KNOWN_FIELDS: Set<String> = setOf(
            "version", "updated_at", "port",
            "lines", "sources",
            "lines2", "sources2",
            "lines3", "sources3",
            "rule",
        )

        fun parse(json: String): RemoteRouteConfig {
            // 先按 JsonObject 解析一次，才能看到被 ignoreUnknownKeys 丢掉的字段
            val root = runCatching { ZyJson.parseToJsonElement(json) as? JsonObject }.getOrNull()
                ?: return ZyJson.decodeFromString(json)
            val config = ZyJson.decodeFromJsonElement(serializer(), root)
            val unknown = root.keys.filterNot { it in KNOWN_FIELDS }.sorted()
            return if (unknown.isEmpty()) config else config.copy(unknownFields = unknown)
        }

        private fun normalize(raw: List<String>): List<String> = raw
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() }
            .map { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
            .distinct()
    }
}
