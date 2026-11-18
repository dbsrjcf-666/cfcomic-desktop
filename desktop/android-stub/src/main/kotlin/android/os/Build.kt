package android.os

/** JVM 垫片：扩展偶尔用 Build.VERSION 判断行为，这里报一个较新的版本。 */
object Build {
    object VERSION {
        @JvmField val SDK_INT: Int = 34
        @JvmField val RELEASE: String = "14"
    }

    @JvmField val MANUFACTURER: String = "zycomic"
    @JvmField val MODEL: String = "desktop"
}