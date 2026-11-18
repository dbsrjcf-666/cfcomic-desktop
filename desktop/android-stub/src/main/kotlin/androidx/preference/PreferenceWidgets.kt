package androidx.preference

/** JVM 垫片：扩展实现 `ConfigurableSource` 时会引用这些控件类型。 */
open class Preference(val context: android.content.Context? = null) {
    var key: String? = null
    var title: String? = null
    var summary: String? = null
    var isEnabled: Boolean = true
    var isVisible: Boolean = true

    fun setOnPreferenceChangeListener(listener: OnPreferenceChangeListener?) { this.listener = listener }
    fun setOnPreferenceClickListener(listener: OnPreferenceClickListener?) { this.clickListener = listener }

    var listener: OnPreferenceChangeListener? = null
    var clickListener: OnPreferenceClickListener? = null

    fun interface OnPreferenceChangeListener {
        fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean
    }

    fun interface OnPreferenceClickListener {
        fun onPreferenceClick(preference: Preference): Boolean
    }
}

open class PreferenceGroup(context: android.content.Context? = null) : Preference(context) {
    private val children = mutableListOf<Preference>()
    fun addPreference(preference: Preference) { children += preference }
    fun getPreferenceCount(): Int = children.size
    fun getPreference(index: Int): Preference = children[index]
}

open class PreferenceCategory(context: android.content.Context? = null) : PreferenceGroup(context)

open class TwoStatePreference(context: android.content.Context? = null) : Preference(context) {
    /** 属性本身就会生成 getChecked/setChecked，不要再写同名函数（JVM 签名会冲突）。 */
    var isChecked: Boolean = false
}

class SwitchPreferenceCompat(context: android.content.Context? = null) : TwoStatePreference(context)

open class DialogPreference(context: android.content.Context? = null) : Preference(context)

open class EditTextPreference(context: android.content.Context? = null) : DialogPreference(context) {
    var text: String? = null
}

open class ListPreference(context: android.content.Context? = null) : DialogPreference(context) {
    var value: String? = null
}
