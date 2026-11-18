package android.util

/** JVM 垫片：`android.util.Base64`（扩展里非常常见）。 */
object Base64 {
    const val DEFAULT: Int = 0
    const val NO_WRAP: Int = 2
    const val NO_PADDING: Int = 1
    const val URL_SAFE: Int = 8

    @JvmStatic
    fun decode(str: String, flags: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(str.trim())

    @JvmStatic
    fun decode(str: String, offset: Int, len: Int, flags: Int): ByteArray =
        decode(str.substring(offset, offset + len), flags)

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String =
        if (flags == URL_SAFE) {
            java.util.Base64.getUrlEncoder().encodeToString(input)
        } else {
            java.util.Base64.getMimeEncoder().encodeToString(input)
        }

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = java.util.Base64.getMimeEncoder().encode(input)

    @JvmStatic
    fun encode(input: ByteArray, offset: Int, len: Int, flags: Int): ByteArray =
        encode(input.copyOfRange(offset, offset + len), flags)
}