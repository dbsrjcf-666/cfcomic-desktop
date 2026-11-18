package androidx.preference

/** JVM 垫片：扩展里只把它当类型引用并往里加 preference。 */
open class PreferenceScreen(context: android.content.Context? = null) : PreferenceGroup(context)