package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import eu.kanade.tachiyomi.network.AndroidCookieJar
import okhttp3.Interceptor
import okhttp3.Response

/**
 * JVM 垫片：`CloudflareInterceptor`。
 *
 * 原实现靠 Android WebView 跑 Cloudflare 的 JS 挑战，桌面端没有 WebView。
 * 但真实扩展会在初始化时断言 `client.interceptors` 里有这个类型，
 * 所以保留同名同构造器的空实现：请求原样透传（遇到真正的 CF 挑战会失败，
 * 这是已知限制）。
 */
class CloudflareInterceptor(
    private val context: Context,
    private val cookieManager: AndroidCookieJar,
    private val defaultUserAgentProvider: () -> String,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
}
