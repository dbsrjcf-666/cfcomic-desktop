package android.app

import android.content.Context
import android.content.Intent

/** JVM 垫片：`Activity`，扩展里通常只用于"打开网页"这类操作。 */
open class Activity : Context() {
    open fun runOnUiThread(action: Runnable) = action.run()
    open fun startActivity(intent: Intent?) = Unit
    open fun finish() = Unit
    open fun getIntent(): Intent = Intent()
}