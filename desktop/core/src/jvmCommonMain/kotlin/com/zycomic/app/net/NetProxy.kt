package com.zycomic.app.net

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 全局 HTTP 代理设置。
 *
 * 有些源在特定网络下必须走代理（公司网、校园网、需要翻墙的域名），
 * 这里提供一个进程级的代理地址，所有 OkHttp 客户端创建时读取它。
 *
 * 支持两种写法：
 * - `host:port`            → HTTP 代理
 * - `http://host:port`     → HTTP 代理
 * - `socks5://host:port`   → SOCKS 代理
 *
 * 留空表示不使用代理（走系统默认）。
 */
object NetProxy {

    /** 当前配置的代理；空串表示不用代理。修改后需要重建客户端（见 AppState.applyProxy）。 */
    @Volatile
    var url: String = ""

    /** 解析后的代理；非法或为空时返回 null。 */
    fun resolve(raw: String = url): Proxy? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val (scheme, rest) = when {
            text.contains("://") -> text.substringBefore("://").lowercase() to text.substringAfter("://")
            else -> "http" to text
        }
        val hostPort = rest.substringBefore('/')
        val host = hostPort.substringBeforeLast(':', hostPort)
        val port = hostPort.substringAfterLast(':', "0").toIntOrNull() ?: return null
        if (host.isBlank() || port !in 1..65535) return null
        val type = when (scheme) {
            "socks", "socks5", "socks4" -> Proxy.Type.SOCKS
            "http", "https" -> Proxy.Type.HTTP
            else -> return null
        }
        return Proxy(type, InetSocketAddress.createUnresolved(host, port))
    }

    /** 给 OkHttp 用的 ProxySelector；没有配置时返回空列表选择器（OkHttp 会回退到直连/系统）。 */
    fun selector(raw: String = url): ProxySelector? {
        val proxy = resolve(raw) ?: return null
        return object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(proxy)

            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: java.io.IOException?) = Unit
        }
    }

    /** 配置是否合法（界面用来提示）。 */
    fun isValid(raw: String): Boolean = raw.isBlank() || resolve(raw) != null
}

/** 给 OkHttp 客户端挂上当前代理（没有配置时就保持默认行为）。 */
fun okhttp3.OkHttpClient.Builder.applyProxy(selector: ProxySelector? = NetProxy.selector()): okhttp3.OkHttpClient.Builder =
    if (selector != null) proxySelector(selector) else this

/**
 * 图片客户端的复用池。
 *
 * 以前每张图都 `OkHttpClient.Builder()…build()` 新建一个客户端，连接池随之作废：
 * 封面/正文图每张都要重新做 TCP + TLS 握手（慢的话一张多等 1 秒）。
 * 这里按「代理设置」缓存客户端，连接可以 keep-alive 复用。
 */
object ImageClientPool {

    private val lock = Any()
    private var proxyKey: String? = null
    private val clients = mutableMapOf<String, okhttp3.OkHttpClient>()

    fun get(key: String, build: () -> okhttp3.OkHttpClient): okhttp3.OkHttpClient = synchronized(lock) {
        val current = NetProxy.url
        if (proxyKey != current) {
            clients.clear()
            proxyKey = current
        }
        clients.getOrPut(key) { build() }
    }
}

/** 图片下载用的 Dispatcher：并发比默认的 5/主机 高一些，网格一屏能同时拉更多封面。 */
fun imageDispatcher(): okhttp3.Dispatcher = okhttp3.Dispatcher().apply {
    maxRequests = 64
    maxRequestsPerHost = 8
}