package exh.log

import okhttp3.OkHttpClient

/**
 * JVM 垫片：原实现会给客户端挂上 EH 专用的日志拦截器。
 * 桌面端不需要，直接原样返回。
 */
fun OkHttpClient.Builder.maybeInjectEHLogger(): OkHttpClient.Builder = this