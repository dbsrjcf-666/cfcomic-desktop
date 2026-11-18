package android.content

/** JVM 垫片：`Intent`，只承载几个扩展会读写的字段。 */
open class Intent {
    var action: String? = null
    var data: android.net.Uri? = null
    var flags: Int = 0

    private val extras = mutableMapOf<String, Any?>()

    constructor()
    constructor(action: String?) { this.action = action }
    constructor(action: String?, uri: android.net.Uri?) {
        this.action = action
        this.data = uri
    }

    fun putExtra(key: String, value: Any?) = apply { extras[key] = value }
    fun getStringExtra(key: String): String? = extras[key] as? String
    fun getBooleanExtra(key: String, defaultValue: Boolean): Boolean = extras[key] as? Boolean ?: defaultValue
    fun getIntExtra(key: String, defaultValue: Int): Int = extras[key] as? Int ?: defaultValue
    fun setPackage(value: String?) = apply { }
}

/** JVM 垫片：`ActivityNotFoundException`。 */
class ActivityNotFoundException(message: String? = null) : RuntimeException(message)
