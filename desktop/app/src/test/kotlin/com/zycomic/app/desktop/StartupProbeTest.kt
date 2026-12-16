package com.zycomic.app.desktop

import com.zycomic.app.net.RemoteRouteConfig
import com.zycomic.app.net.RouteSelector.ProbeResult
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 启动测速：快测缓存、平台开关、只测启用平台（全部离线）。 */
class StartupProbeTest {

    private class FakeProber(
        private val manwa: List<ProbeResult> = emptyList(),
        private val jm: List<ProbeResult> = emptyList(),
        private val picacg: List<ProbeResult> = emptyList(),
        private val image: Pair<String, Long>? = "img.example" to 5L,
    ) : PlatformProber {
        var manwaCalls = 0
        var jmCalls = 0
        var picacgCalls = 0

        override suspend fun probeManwa(lines: List<String>, timeoutMs: Long): List<ProbeResult> {
            manwaCalls++
            return manwa
        }

        override suspend fun probeJm(
            lines: List<String>,
            imageHost: String,
            timeoutMs: Long,
        ): List<ProbeResult> {
            jmCalls++
            return jm
        }

        override suspend fun probePicacg(lines: List<String>, timeoutMs: Long): List<ProbeResult> {
            picacgCalls++
            return picacg
        }

        override suspend fun pickImageHost(hosts: List<String>, timeoutMs: Long): Pair<String, Long>? = image
    }

    private val now = 1_700_000_000_000L

    private fun config() = RemoteRouteConfig(
        version = 7,
        lines = listOf("https://manwa-a.example", "https://manwa-b.example"),
        sources = listOf("img-manwa.example"),
        lines2 = listOf("https://jm-a.example", "https://jm-b.example"),
        sources2 = listOf("img-jm.example"),
        lines3 = listOf("https://picacg-a.example"),
        sources3 = listOf("img-picacg.example"),
    )

    private fun newState(store: LibraryStore, prober: PlatformProber = FakeProber()) = AppState(
        store = store,
        platformProber = prober,
        clock = { now },
        routeConfigLoader = { config() },
    )

    private fun tempStore(): Pair<java.nio.file.Path, LibraryStore> {
        val dir = Files.createTempDirectory("zy-startup-probe")
        return dir to LibraryStore(dir.resolve("library.db"))
    }

    @Test
    fun `快测缓存命中时不调用探测`() = runBlocking {
        val (_, store) = tempStore()
        store.putState("last_full_probe_at", now.toString())
        store.putState("plan_manwa", "https://manwa-a.example")
        store.putState("plan_jm", "https://jm-a.example")
        store.putState("plan_picacg", "https://picacg-a.example")
        store.putState(
            "probe_history",
            listOf(
                "https://manwa-a.example=10=$now",
                "https://jm-a.example=20=$now",
                "https://picacg-a.example=30=$now",
            ).joinToString("\n"),
        )
        val prober = FakeProber()
        val state = newState(store, prober)

        assertTrue(state.fastProbeCacheFresh(now))
        state.prepareRoutes()

        assertTrue(state.link.lastProbeWasCached)
        assertTrue(state.link.routesReady)
        assertEquals(0, prober.manwaCalls + prober.jmCalls + prober.picacgCalls)
        assertEquals(3, state.link.routeSteps.count { it.cached && it.picked.isNotBlank() })
        assertTrue(state.link.routeSteps.all { it.detail.isNotBlank() })
    }

    @Test
    fun `重新完整测速会忽略快测缓存`() = runBlocking {
        val (_, store) = tempStore()
        store.putState("last_full_probe_at", now.toString())
        store.putState("plan_manwa", "https://manwa-a.example")
        store.putState("plan_jm", "https://jm-a.example")
        store.putState("plan_picacg", "https://picacg-a.example")
        store.putState(
            "probe_history",
            listOf(
                "https://manwa-a.example=10=$now",
                "https://jm-a.example=20=$now",
                "https://picacg-a.example=30=$now",
            ).joinToString("\n"),
        )
        val prober = FakeProber(
            manwa = listOf(ProbeResult("https://manwa-fast.example", true, 100)),
            jm = listOf(ProbeResult("https://jm-fast.example", true, 50)),
            picacg = listOf(ProbeResult("https://picacg-fast.example", true, 70)),
        )
        val state = newState(store, prober)

        assertTrue(state.fastProbeCacheFresh(now))
        state.reprobeRoutes(forceFull = true)
        state.prepareRoutes()

        assertFalse(state.link.lastProbeWasCached)
        assertEquals(1, prober.manwaCalls)
        assertEquals(1, prober.jmCalls)
        assertEquals(1, prober.picacgCalls)
        assertEquals("https://manwa-fast.example", state.link.planManwa)
    }

    @Test
    fun `缓存过期时完整测速并写回`() = runBlocking {
        val (_, store) = tempStore()
        store.putState("last_full_probe_at", (now - ProbeCachePolicy.TTL_MS - 1).toString())
        store.putState("plan_manwa", "https://stale.example")
        store.putState("plan_jm", "https://stale-jm.example")
        store.putState("plan_picacg", "https://stale-picacg.example")
        store.putState(
            "probe_history",
            listOf(
                "https://stale.example=10=${now - ProbeCachePolicy.TTL_MS - 1}",
                "https://stale-jm.example=20=${now - ProbeCachePolicy.TTL_MS - 1}",
                "https://stale-picacg.example=30=${now - ProbeCachePolicy.TTL_MS - 1}",
            ).joinToString("\n"),
        )
        val prober = FakeProber(
            manwa = listOf(
                ProbeResult("https://manwa-fast.example", true, 100),
                ProbeResult("https://manwa-slow.example", false, 200),
            ),
            jm = listOf(ProbeResult("https://jm-fast.example", true, 50)),
            picacg = listOf(ProbeResult("https://picacg-fast.example", true, 70)),
        )
        val state = newState(store, prober)

        assertFalse(state.fastProbeCacheFresh(now))
        state.prepareRoutes()

        assertFalse(state.link.lastProbeWasCached)
        assertEquals(1, prober.manwaCalls)
        assertEquals(1, prober.jmCalls)
        assertEquals(1, prober.picacgCalls)
        assertEquals("https://manwa-fast.example", state.link.planManwa)
        assertEquals("https://jm-fast.example", state.link.planJm)
        assertEquals("https://picacg-fast.example", state.link.planPicacg)
        assertEquals("img.example", state.link.planManwaImage)
        assertEquals(now, state.link.lastFullProbeAt)
        assertTrue(state.fastProbeCacheFresh(now), "完整测速后应写入可复用的快测缓存")

        val manwa = state.link.routeSteps.first { it.name == "漫蛙" }
        // 线路池只算配置里的 lines（图源域名不再混进来），所以是 2 条而不是 3 条
        assertEquals(2, manwa.total, "线路池 = 配置里的 2 条 lines")
        assertEquals(1, manwa.ok)
        assertEquals(1, manwa.failed)
        assertEquals("线路 2/2（可用 1，失败 1）", manwa.summary)
    }

    @Test
    fun `只测启用的平台`() = runBlocking {
        val (_, store) = tempStore()
        store.putState("jm_enabled", "0")
        store.putState("picacg_enabled", "0")
        val prober = FakeProber(
            manwa = listOf(ProbeResult("https://manwa-fast.example", true, 100)),
        )
        val state = newState(store, prober)

        state.prepareRoutes()

        assertEquals(1, prober.manwaCalls)
        assertEquals(0, prober.jmCalls)
        assertEquals(0, prober.picacgCalls)
        assertTrue(state.link.routeSteps.first { it.name == "漫蛙" }.enabled)
        assertFalse(state.link.routeSteps.first { it.name == "JM" }.enabled)
        assertFalse(state.link.routeSteps.first { it.name == "哔咔" }.enabled)
        assertEquals("已禁用", state.link.routeSteps.first { it.name == "JM" }.summary)
        assertTrue(state.fastProbeCacheFresh(now), "只要求启用平台有新鲜缓存")
    }

    @Test
    fun `关闭漫蛙后启动回退到 JM`() {
        val (_, store) = tempStore()
        store.putState("manwa_enabled", "0")
        val state = newState(store)
        assertEquals(ContentSource.JM, state.source)
        assertFalse(state.isSourceEnabled(ContentSource.MANWA))
        assertTrue(state.isSourceEnabled(ContentSource.JM))
    }

    @Test
    fun `至少保留一个平台`() = runBlocking {
        val (_, store) = tempStore()
        val state = newState(store)

        assertTrue(state.setSourceEnabled(ContentSource.MANWA, false))
        assertTrue(state.setSourceEnabled(ContentSource.JM, false))
        assertFalse(state.setSourceEnabled(ContentSource.PICACG, false))
        assertTrue(state.isSourceEnabled(ContentSource.PICACG))
        assertEquals(ContentSource.PICACG, state.source)
    }

    @Test
    fun `全部关闭的坏数据恢复漫蛙`() {
        val (_, store) = tempStore()
        store.putState("manwa_enabled", "0")
        store.putState("jm_enabled", "0")
        store.putState("picacg_enabled", "0")
        val state = newState(store)
        assertTrue(state.isSourceEnabled(ContentSource.MANWA))
        assertEquals(ContentSource.MANWA, state.source)
    }
}
