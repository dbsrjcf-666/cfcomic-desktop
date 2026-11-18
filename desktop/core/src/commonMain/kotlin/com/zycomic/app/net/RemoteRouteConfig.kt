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
) {
    /** 带协议的接口线路列表；裸域名补 https://。 */
    val normalizedLines: List<String>
        get() = normalize(lines)

    val normalizedLines2: List<String>
        get() = normalize(lines2)

    companion object {
        fun parse(json: String): RemoteRouteConfig = ZyJson.decodeFromString(json)

        private fun normalize(raw: List<String>): List<String> = raw
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() }
            .map { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
            .distinct()
    }
}
