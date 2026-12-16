package com.zycomic.app.net

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 漫蛙登录态 Cookie 容器。
 *
 * 站点用 cookie 维持会话（登录后服务端下发 `uid` 等 cookie，后续请求靠它认人），
 * 而线路域名天天换，所以**不按 host 区分**：任何线路请求都带上同一份 cookie，
 * 换到新域名也照样有效（对应 Android 端 `GlobalCookieJar` 的做法）。
 *
 * 持久化交给上层（AppState 写 `app_state.manwa_cookies`），这样核心模块不依赖存储实现。
 */
class ManwaCookieJar(
    private val clock: () -> Long = System::currentTimeMillis,
    /** cookie 有变化时回调（用于落盘）。 */
    private val onChange: (String) -> Unit = {},
) : CookieJar {

    private val store = CopyOnWriteArrayList<Pair<String, Cookie>>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        cookies.forEach { cookie ->
            store.removeAll { it.first == cookie.name }
            if (cookie.expiresAt > clock()) store += cookie.name to cookie
        }
        onChange(serialize())
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = clock()
        val alive = store.filter { it.second.expiresAt == Long.MAX_VALUE || it.second.expiresAt > now }
        if (alive.size != store.size) {
            store.clear()
            store.addAll(alive)
            onChange(serialize())
        }
        // 不按 host 过滤：线路域名会变，但会话是同一个
        return alive.map { it.second }
    }

    @Synchronized
    fun clear() {
        store.clear()
        onChange("")
    }

    /** 当前是否持有指定名字的 cookie（用于判断"看起来已登录"）。 */
    fun has(name: String): Boolean = store.any { it.first == name }

    /** 读一个 cookie 的值。 */
    fun value(name: String): String? = store.firstOrNull { it.first == name }?.second?.value

    /** 序列化成 `name\tvalue\tdomain\texpiresAt` 每行一条，便于存进 KV 表。 */
    @Synchronized
    fun serialize(): String = store.joinToString("\n") { (_, c) ->
        "${c.name}\t${c.value}\t${c.domain}\t${c.expiresAt}"
    }

    /** 从 [serialize] 的输出恢复。 */
    @Synchronized
    fun restore(text: String?) {
        if (text.isNullOrBlank()) return
        val now = clock()
        val parsed = text.split("\n").mapNotNull { row ->
            val parts = row.split("\t")
            if (parts.size < 4) return@mapNotNull null
            val name = parts[0].trim()
            if (name.isEmpty()) return@mapNotNull null
            val value = parts[1]
            val domain = parts[2].ifBlank { "manwa" }
            val expires = parts[3].trim().toLongOrNull() ?: Long.MAX_VALUE
            if (expires != Long.MAX_VALUE && expires <= now) return@mapNotNull null
            val cookie = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(domain)
                    .path("/")
                    .expiresAt(expires)
                    .build()
            }.getOrNull() ?: return@mapNotNull null
            name to cookie
        }
        store.clear()
        store.addAll(parsed)
    }
}
