package android.webkit

import android.content.Context

/** JVM 垫片：`WebViewClient`。 */
open class WebViewClient {
    open fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = false
    open fun onPageFinished(view: WebView?, url: String?) = Unit
}

/** JVM 垫片：`WebChromeClient`。 */
open class WebChromeClient

/** JVM 垫片：`WebResourceRequest`。 */
interface WebResourceRequest {
    fun getUrl(): android.net.Uri?
    fun isForMainFrame(): Boolean
}

/** JVM 垫片：`WebView`，桌面端没有真正的 WebView。 */
open class WebView(context: Context? = null) {
    var webViewClient: WebViewClient? = null
    var webChromeClient: WebChromeClient? = null
    open fun loadUrl(url: String?) = Unit
    open fun destroy() = Unit
    open fun stopLoading() = Unit
}

/** JVM 垫片：`CookieManager`。 */
class CookieManager private constructor() {
    fun setCookie(url: String?, value: String?) = Unit
    fun flush() = Unit
    companion object {
        private val instance = CookieManager()
        @JvmStatic fun getInstance(): CookieManager = instance
    }
}