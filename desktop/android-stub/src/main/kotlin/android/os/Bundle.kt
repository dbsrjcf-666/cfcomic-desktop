package android.os

/** JVM 垫片：`Bundle`，简单键值。 */
open class Bundle {
    private val map = mutableMapOf<String, Any?>()

    fun putString(key: String, value: String?) = apply { map[key] = value }
    fun getString(key: String): String? = map[key] as? String
    fun putInt(key: String, value: Int) = apply { map[key] = value }
    fun getInt(key: String): Int = map[key] as? Int ?: 0
    fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
    fun getBoolean(key: String): Boolean = map[key] as? Boolean ?: false
    fun containsKey(key: String): Boolean = map.containsKey(key)
}

/** JVM 垫片：`Handler`，直接在当前线程执行。 */
open class Handler {
    constructor(looper: Looper? = null)
    fun post(r: Runnable): Boolean { r.run(); return true }
    fun postDelayed(r: Runnable, delayMillis: Long): Boolean { r.run(); return true }
    fun removeCallbacks(r: Runnable) = Unit
}

/** JVM 垫片：`Looper`。 */
class Looper private constructor() {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = main
        @JvmStatic fun prepare() = Unit
        @JvmStatic fun loop() = Unit
    }
}

/** JVM 垫片：`LocaleList`。 */
class LocaleList private constructor() {
    companion object {
        @JvmStatic fun getDefault(): LocaleList = LocaleList()
    }
}