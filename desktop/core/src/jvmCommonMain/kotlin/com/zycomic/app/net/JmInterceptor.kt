package com.zycomic.app.net

import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * JM 接口拦截器。
 *
 * 迁移自 Android 端的 `JmApiInterceptor`（那边还挂了鉴权 JWT、路由健康记录、错误码清理），
 * 这里只保留能拿到数据的最小集合：
 * 1. 固定请求头（UA / Origin / Referer / X-Requested-With）；
 * 2. `token = md5(秒级时间戳 + REQUEST_SALT)`，`tokenparam = "时间戳,APP_VERSION"`；
 * 3. 响应是 `{code, data, errorMsg}` 信封，`data` 是 AES-256-ECB 加密的字符串，
 *    key = md5(时间戳 + RESPONSE_SALT)，解密后可能带前后杂质，截取到 JSON 边界。
 *
 * 与 Manwa 的协议完全不同：这边是信封 + 密文字段，那边是整体密文响应。
 */
class JmInterceptor(
    private val clock: () -> Long = { System.currentTimeMillis() },
) : Interceptor {

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/130.0.0.0 Mobile Safari/537.36"
        const val ORIGIN = "https://localhost"
        const val REFERER = "https://localhost/"
        const val PACKAGE_NAME = "com.example.app"
        const val APP_VERSION = "2.0.16"

        private const val REQUEST_SALT = "18comicAPPContent"
        private const val RESPONSE_SALT = "185Hcomic3PAPP7R"

        fun md5Hex(value: String): String = MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        /** 解密 `data` 字段；返回其中的 JSON 主体。 */
        fun decryptPayload(base64: String, timestamp: String): String {
            val key = md5Hex(timestamp + RESPONSE_SALT).toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            val bytes = Base64.getMimeDecoder().decode(base64.trim())
            val decrypted = String(cipher.doFinal(bytes), Charsets.UTF_8)

            val startObject = decrypted.indexOf('{').takeIf { it >= 0 } ?: Int.MAX_VALUE
            val startArray = decrypted.indexOf('[').takeIf { it >= 0 } ?: Int.MAX_VALUE
            val start = minOf(startObject, startArray)
            val end = maxOf(decrypted.lastIndexOf('}'), decrypted.lastIndexOf(']'))
            if (start == Int.MAX_VALUE || end < start) throw IOException("JM 解密载荷缺少 JSON 主体")
            return decrypted.substring(start, end + 1)
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val timestamp = (clock() / 1000L).toString()

        val request = chain.request().newBuilder()
            .header("User-Agent", USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", REFERER)
            .header("X-Requested-With", PACKAGE_NAME)
            .header("token", md5Hex(timestamp + REQUEST_SALT))
            .header("tokenparam", "$timestamp,$APP_VERSION")
            .build()

        val response = chain.proceed(request)
        val raw = response.body.string()

        val envelope = runCatching { ZyJsonHolder.json.parseToJsonElement(raw) }.getOrNull()
            ?: throw IOException("JM 响应不是 JSON")
        val obj = runCatching { envelope.asJsonObject() }.getOrNull()
            ?: throw IOException("JM 响应不是 JSON 对象")

        val code = obj["code"]?.let { runCatching { it.asJsonPrimitive().content.toInt() }.getOrNull() } ?: -1
        if (code != 200) {
            val message = obj["errorMsg"]?.let { runCatching { it.asJsonPrimitive().content }.getOrNull() }
            throw IOException("JM 接口返回 code=$code${message?.takeIf { m -> m.isNotBlank() }?.let { ": $it" }.orEmpty()}")
        }

        val encrypted = obj["data"]?.let { runCatching { it.asJsonPrimitive().content }.getOrNull() }
            ?: throw IOException("JM 响应 data 不是字符串")
        val plaintext = decryptPayload(encrypted, timestamp)

        return response.newBuilder()
            .body(plaintext.toResponseBody(response.body.contentType()))
            .build()
    }
}

/** 延迟初始化的 Json 实例，避免拦截器构造时的初始化顺序问题。 */
internal object ZyJsonHolder {
    val json = com.zycomic.app.core.ZyJson
}

private fun kotlinx.serialization.json.JsonElement.asJsonObject() =
    this as? kotlinx.serialization.json.JsonObject
        ?: throw IOException("not an object")

private fun kotlinx.serialization.json.JsonElement.asJsonPrimitive() =
    this as? kotlinx.serialization.json.JsonPrimitive
        ?: throw IOException("not a primitive")
