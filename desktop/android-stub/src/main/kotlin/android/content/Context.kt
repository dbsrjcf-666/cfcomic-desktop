package android.content

/** JVM 垫片：只提供 `getSharedPreferences`，按名字返回内存实例。 */
open class Context {
    private val prefs = mutableMapOf<String, SharedPreferences>()

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        prefs.getOrPut(name) { MemorySharedPreferences() }

    companion object {
        const val MODE_PRIVATE: Int = 0
    }
}