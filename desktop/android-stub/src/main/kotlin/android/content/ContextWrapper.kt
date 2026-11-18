package android.content

import android.content.res.Resources

/** JVM 垫片：`ContextWrapper`，把调用转给 base。 */
open class ContextWrapper(base: Context?) : Context() {
    private val baseContext: Context? = base

    open fun getBaseContext(): Context? = baseContext

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        baseContext?.getSharedPreferences(name, mode) ?: super.getSharedPreferences(name, mode)

    open fun getResources(): Resources? = null
}
