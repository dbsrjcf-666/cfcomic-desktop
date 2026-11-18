package android.os

/** JVM 垫片：`android.os.SystemClock`。 */
object SystemClock {
    @JvmStatic
    fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000

    @JvmStatic
    fun uptimeMillis(): Long = System.nanoTime() / 1_000_000

    @JvmStatic
    fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}