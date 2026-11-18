package androidx.preference

/** JVM 垫片：多选列表偏好。 */
open class MultiSelectListPreference(context: android.content.Context? = null) : DialogPreference(context) {
    var values: Set<String> = emptySet()
}