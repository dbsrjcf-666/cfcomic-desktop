package tachiyomi.core.common.util.system

import logcat.LogPriority

/**
 * JVM 垫片：替代 core:common 的 androidMain 实现。
 *
 * 原实现走 `android.util.Log`；这里退化成 stdout，保证扩展里的 `logcat(...)` 调用能编译且不炸。
 */
fun logcat(priority: LogPriority = LogPriority.DEBUG, error: Throwable? = null, message: () -> String) {
    System.err.println("[${priority.name}] ${message()}" + (error?.let { " | ${it.message}" } ?: ""))
}