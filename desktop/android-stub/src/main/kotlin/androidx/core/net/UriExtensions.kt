package androidx.core.net

import android.net.Uri

/** JVM 垫片：`String.toUri()`。 */
fun String.toUri(): Uri = Uri.parse(this)