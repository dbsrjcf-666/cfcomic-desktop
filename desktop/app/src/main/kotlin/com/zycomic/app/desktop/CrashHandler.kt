package com.zycomic.app.desktop

/**
 * AWT 事件线程的异常处理器（由系统属性 `sun.awt.exception.handler` 指定）。
 *
 * 只写日志，不弹窗；实现 Runnable 是 AWT 的要求。
 */
class CrashHandler : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        // 调试开关：写下所有异常（含被过滤的 Compose 竞态），用于排查窗口操作问题
        runCatching {
            if (System.getenv("CFCOMIC_DEBUG") == "1") {
                val base = System.getenv("APPDATA") ?: System.getProperty("user.home")
                java.io.File(base, "ZYComic/crash-all.log").appendText(
                    "[${java.time.LocalDateTime.now()}] thread=${thread.name}\n" +
                        error.stackTraceToString() + "\n\n",
                )
            }
        }
        // Compose Desktop 在窗口关闭/缩放瞬间偶发的内部竞态，不是真实业务错误
        if (isComposeShutdownRace(error)) return
        runCatching {
            val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
            val dir = java.io.File(base, "ZYComic").apply { mkdirs() }
            java.io.File(dir, "crash.log").appendText(
                "[${java.time.LocalDateTime.now()}] thread=${thread.name} (EDT)\n" +
                    error.stackTraceToString() + "\n\n",
            )
        }
    }

    companion object {
        /** `IllegalArgumentException: RootNodeOwner is already disposed` 这类 Compose 场景销毁竞态。 */
        fun isComposeShutdownRace(error: Throwable): Boolean {
            val text = (error.message ?: "") + " " + error::class.java.name
            if (text.contains("RootNodeOwner", ignoreCase = true)) return true
            if (text.contains("already disposed", ignoreCase = true)) return true
            return false
        }
    }
}
