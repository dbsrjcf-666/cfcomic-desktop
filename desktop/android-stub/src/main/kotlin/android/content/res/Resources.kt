package android.content.res

/** JVM 垫片：`Resources`，扩展只在类型上引用。 */
open class Resources {
    open fun getString(id: Int): String = ""
    open fun getString(id: Int, vararg formatArgs: Any?): String = ""
    open fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int = 0
}

/** JVM 垫片：`Configuration`。 */
open class Configuration {
    var locale: java.util.Locale = java.util.Locale.getDefault()
}
