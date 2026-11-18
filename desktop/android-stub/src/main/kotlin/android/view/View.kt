package android.view

/** JVM 垫片：`View`，只当类型用。 */
open class View(private val ctx: android.content.Context? = null) {
    open fun getContext(): android.content.Context? = ctx
    open fun invalidate() = Unit
    open fun post(action: Runnable): Boolean { action.run(); return true }
}