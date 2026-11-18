package eu.kanade.tachiyomi.util

import rx.Observable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** JVM 版 actual：把 Observable 桥成挂起函数（不依赖 RxJava 的 rx.subjects 等扩展）。 */
actual suspend fun <T> Observable<T>.awaitSingle(): T = suspendCoroutine { cont ->
    subscribe(
        { value -> cont.resume(value) },
        { error -> cont.resumeWithException(error) },
    )
}