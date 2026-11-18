package android.net

import java.net.URI

/**
 * JVM 垫片：`android.net.Uri`。
 *
 * 只实现扩展代码实际会用到的那部分（解析、取值、拼串）。行为尽量贴近 Android：
 * [parse] 不抛异常，非法输入返回一个"空串 Uri"。
 */
class Uri private constructor(private val raw: String) {

    fun toStringValue(): String = raw

    override fun toString(): String = raw

    val isHierarchical: Boolean get() = raw.startsWith("/") || raw.contains("://")
    val scheme: String? get() = runCatching { URI(raw).scheme }.getOrNull()
    val host: String? get() = runCatching { URI(raw).host }.getOrNull()
    val path: String? get() = runCatching { URI(raw).path }.getOrNull()
    val encodedPath: String? get() = path
    val query: String? get() = runCatching { URI(raw).query }.getOrNull()
    val lastPathSegment: String?
        get() = path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

    fun getQueryParameter(key: String): String? =
        runCatching { URI(raw).query }.getOrNull()
            ?.split('&')
            ?.firstOrNull { it.substringBefore('=') == key }
            ?.substringAfter('=', "")
            ?.takeIf { it.isNotEmpty() }

    fun buildUpon(): Builder = Builder(raw)

    override fun equals(other: Any?): Boolean = other is Uri && other.raw == raw
    override fun hashCode(): Int = raw.hashCode()

    class Builder(seed: String) {
        private var value = seed
        fun appendPath(segment: String): Builder {
            value = value.trimEnd('/') + "/" + segment.trim('/')
            return this
        }
        fun build(): Uri = Uri(value)
    }

    companion object {
        @JvmStatic
        fun parse(value: String): Uri = Uri(value.trim())

        @JvmStatic
        fun fromFile(path: java.io.File): Uri = Uri(path.toURI().toString())
    }
}