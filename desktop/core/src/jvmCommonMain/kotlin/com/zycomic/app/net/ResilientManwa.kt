package com.zycomic.app.net

/**
 * 带线路故障转移的 API 会话。
 *
 * 背景：站点线路池常年只有一半可用（实测 12 条 6 条可用，其余被 RST、DNS 污染或返回拦截页），
 * 用户手动重试的成本很高。这里把"失败 -> 重选线路 -> 重试一次"包成一次调用。
 *
 * 设计取舍：
 * - **只重试一次**：连续失败说明是网络/服务端整体问题，再重试只是拖慢报错；
 * - 换线时排除当前线路，避免选回刚失败的那条；
 * - 线路切换通过 [onLineChange] 回调暴露给上层（用于持久化"上次可用线路"和刷新 UI）；
 * - 首次失败时如果找不到备选线路，抛原始异常，保留真实错误信息。
 *
 * 对应 Android 端 `RouteManager` 的故障转移部分（那边还叠了测速快照、DNS 规则、SNI 策略）。
 */
class ResilientManwa(
    private val lines: List<String>,
    initialLine: String,
    private val onLineChange: (String) -> Unit = {},
    /** 登录态 cookie：所有线路共用同一份会话。 */
    private val cookieJar: ManwaCookieJar? = null,
) {

    var currentLine: String = initialLine
        private set

    /** 换线次数，便于诊断。 */
    var failovers: Int = 0
        private set

    private fun api(): ManwaApi = ManwaApi(
        baseUrl = { currentLine },
        client = ManwaClients.api(cookieJar = cookieJar),
    )

    /**
     * 执行一次 API 调用；失败时换一条线路重试一次。
     *
     * @throws Exception 两次都失败时抛出**第二次**的异常（更能反映当前可用性）
     */
    suspend fun <T> call(block: suspend (ManwaApi) -> T): T {
        var lastError: Throwable? = null
        val tried = linkedSetOf(currentLine)

        while (true) {
            try {
                return block(api())
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                lastError = error
            }

            if (tried.size >= MAX_ATTEMPTS) break
            val untried = lines.filter { it !in tried }
            if (untried.isEmpty()) break

            // 先测速挑一条最快的（3 秒内）；测不到就直接按顺序硬试，避免探测本身拖太久
            val probe = runCatching { RouteSelector.pickFastest(untried.take(PROBE_LIMIT), 3_000) }.getOrNull()
            val next = probe?.line ?: untried.first()
            tried += next
            currentLine = next
            failovers++
            onLineChange(currentLine)
        }

        throw lastError ?: IllegalStateException("请求失败且没有可用备选线路")
    }

    private companion object {
        /** 最大尝试次数（含首次）。 */
        const val MAX_ATTEMPTS = 3

        /** 每次换线时最多同时探测的线路数。 */
        const val PROBE_LIMIT = 8
    }
}
