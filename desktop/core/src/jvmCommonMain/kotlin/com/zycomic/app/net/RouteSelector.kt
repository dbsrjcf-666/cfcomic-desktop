package com.zycomic.app.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * 单条线路的探测结果。
 *
 * @param line 线路 base URL
 * @param ok 是否拿到合法响应（HTTP 200 + 解密后 code==1）
 * @param millis 端到端耗时（毫秒）
 * @param detail 成功时是 "code=1 items=49"，失败时是异常摘要
 */
data class LineProbe(
    val line: String,
    val ok: Boolean,
    val millis: Long,
    val detail: String,
)

/**
 * 线路选择：并发探测所有线路，按耗时排序。
 *
 * Android 端的对应逻辑在 [com.zycomic.app.net.RouteManager]（含 DNS 规则、SNI 策略、测速落库、
 * 故障转移状态机，1600+ 行）。桌面第一版只保留最小可用部分：并发探测 + 选最快 + 失败可重选。
 * 后续可以把 RouteManager 的测速快照/故障转移策略搬过来，UI 层复用同一套 [LineProbe]。
 */
object RouteSelector {

    /**
     * 并发探测线路。
     *
     * @param lines 带协议的 base URL 列表
     * @param timeoutMs 单条线路的调用超时
     */
    suspend fun probe(lines: List<String>, timeoutMs: Long = 8_000): List<LineProbe> = coroutineScope {
        lines.distinct().map { line ->
            async(Dispatchers.IO) {
                val api = ManwaApi(baseUrl = { line }, client = ManwaClients.api(timeoutMs))
                val startedAt = System.nanoTime()
                runCatching { api.rank(page = 1) }.fold(
                    onSuccess = { response ->
                        LineProbe(
                            line = line,
                            ok = response.code == 1,
                            millis = elapsedMillis(startedAt),
                            detail = "code=${response.code} items=${response.data?.list?.size ?: 0}",
                        )
                    },
                    onFailure = { error ->
                        LineProbe(
                            line = line,
                            ok = false,
                            millis = elapsedMillis(startedAt),
                            detail = error.message ?: error::class.simpleName ?: "unknown error",
                        )
                    },
                )
            }
        }.awaitAll()
    }

    /** 选最快的一条可用线路；全部失败返回 null。 */
    suspend fun pickFastest(lines: List<String>, timeoutMs: Long = 8_000): LineProbe? =
        probe(lines, timeoutMs)
            .filter { it.ok }
            .minByOrNull { it.millis }

    /** 极简结果（桌面端测速界面用：只要"通不通 + 多快"）。 */
    data class ProbeResult(val line: String, val ok: Boolean, val millis: Long)

    /** 与 [probe] 相同，但只回传 [ProbeResult]，供启动测速页统计可用/失败数量。 */
    suspend fun probeTimed(lines: List<String>, timeoutMs: Long = 8_000): List<ProbeResult> =
        probe(lines, timeoutMs).map { ProbeResult(it.line, it.ok, it.millis) }

    private fun elapsedMillis(startedAt: Long): Long = (System.nanoTime() - startedAt) / 1_000_000
}
