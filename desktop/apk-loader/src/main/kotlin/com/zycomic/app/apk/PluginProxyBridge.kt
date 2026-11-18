package com.zycomic.app.apk

/** 把宿主的代理地址同步给扩展插件使用的默认 OkHttp 客户端。 */
object PluginProxyBridge {
    fun set(url: String) {
        runCatching { eu.kanade.tachiyomi.network.PluginNet.proxyUrl = url }
    }
}