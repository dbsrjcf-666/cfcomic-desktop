package eu.kanade.tachiyomi.network

import android.content.Context
import exh.pref.DelegateSourcePreferences
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * JVM 垫片：`AndroidCookieJar`。
 *
 * 原实现把 cookie 存到 Android 的 `CookieManager`；桌面端扩展不共享 WebView 会话，
 * 用一个仅内存（且默认禁用）的 CookieJar 就够。
 */
class AndroidCookieJar : CookieJar {
    private val store = mutableMapOf<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        synchronized(store) {
            val list = store.getOrPut(url.host) { mutableListOf() }
            cookies.forEach { cookie ->
                list.removeAll { it.name == cookie.name }
                list += cookie
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        synchronized(store) { store[url.host]?.toList().orEmpty() }
}

/**
 * JVM 垫片：`NetworkHelper`。
 *
 * 原实现构造 Android 专用客户端（Cloudflare 拦截器、SharedPreferences、缓存文件）；
 * 桌面端只需要一个可直接发请求的 OkHttpClient 和 cookieJar，其余成员保持签名一致。
 */
open class NetworkHelper(
    private val context: Context,
    private val preferences: NetworkPreferences,
    val delegateSourcePreferences: DelegateSourcePreferences,
) {
    // 注意顺序：client 的构造会用到 cookieJar，必须先在前面初始化
    open val cookieJar: AndroidCookieJar = AndroidCookieJar()

    open val client: OkHttpClient = defaultClient()

    open val cloudflareClient: OkHttpClient get() = client

    /** 供 `DelegatedHttpSource` 取用的普通客户端。 */
    open val networkHttpClient: OkHttpClient get() = client

    /** 不跟随 Cloudflare 的基础客户端。 */
    open val baseHttpClient: OkHttpClient get() = client

    /** 默认 User-Agent（原实现读用户偏好，桌面端给一个固定的桌面 UA）。 */
    open fun defaultUserAgentProvider(): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

    private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .apply { PluginNet.proxy()?.let { proxy(it) } }
        // 真实扩展会校验默认客户端里有这些拦截器（Mihon 的约定），顺序也要对
        .addInterceptor(eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor())
        .addInterceptor(eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor(::defaultUserAgentProvider))
        .addInterceptor(
            eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor(context, cookieJar, ::defaultUserAgentProvider),
        )
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .cookieJar(cookieJar)
        .build()
}

/**
 * 插件网络代理：宿主（AppState）设置代理时同步写入这里。
 * 扩展自己 new 的 OkHttpClient 拿不到宿主配置，它们多数用 HttpSource.client，能生效。
 */
object PluginNet {
    @Volatile
    var proxyUrl: String = ""

    fun proxy(): Proxy? {
        val text = proxyUrl.trim()
        if (text.isEmpty()) return null
        val scheme = if (text.contains("://")) text.substringBefore("://").lowercase() else "http"
        val rest = if (text.contains("://")) text.substringAfter("://") else text
        val hostPort = rest.substringBefore('/')
        val host = hostPort.substringBeforeLast(':', hostPort)
        val port = hostPort.substringAfterLast(':', "0").toIntOrNull() ?: return null
        if (host.isBlank() || port !in 1..65535) return null
        val type = if (scheme.startsWith("socks")) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(type, InetSocketAddress(host, port))
    }
}