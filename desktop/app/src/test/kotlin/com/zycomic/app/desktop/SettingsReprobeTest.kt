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

/** 设置页「重新测速线路与图源」：原地测速、更新计划线路与图源，不切回启动页。 */
class SettingsReprobeTest {

    private class FakeProber : PlatformProber {
        var calls = 0
        override suspend fun probeManwa(lines: List<String>, timeoutMs: Long): List<ProbeResult> {
            calls++
            return listOf(ProbeResult("https://manwa-new.example", true, 80))
        }

        override suspend fun probeJm(
            lines: List<String>,
            imageHost: String,
            timeoutMs: Long,
        ): List<ProbeResult> {
            calls++
            return listOf(ProbeResult("https://jm-new.example", true, 60))
        }

        override suspend fun probePicacg(lines: List<String>, timeoutMs: Long): List<ProbeResult> {
            calls++
            return listOf(ProbeResult("https://picacg-new.example", true, 70))
        }

        override suspend fun pickImageHost(hosts: List<String>, timeoutMs: Long): Pair<String, Long> =
            "img-new.example" to 5L
    }

    private val now = 1_700_000_000_000L

    private fun config(version: Int = 9) = RemoteRouteConfig(
        version = version,
        lines = listOf("https://manwa-old.example"),
        sources = listOf("img-manwa.example"),
        lines2 = listOf("https://jm-old.example"),
        sources2 = listOf("img-jm.example"),
        lines3 = listOf("https://picacg-old.example"),
        sources3 = listOf("img-picacg.example"),
    )

    private fun newState(store: LibraryStore, prober: PlatformProber = FakeProber()): AppState = AppState(
        store = store,
        platformProber = prober,
        clock = { now },
        routeConfigLoader = { config() },
    )

    private fun tempStore(): LibraryStore {
        val dir = Files.createTempDirectory("zy-settings-reprobe")
        return LibraryStore(dir.resolve("library.db"))
    }

    @Test
    fun `重新测速会更新计划线路与图源，且不重置启动状态`() = runBlocking {
        val store = tempStore()
        val prober = FakeProber()
        val state = newState(store, prober)
        state.prepareRoutes()
        // 让状态进入「已就绪」，模拟用户已经在主界面
        assertTrue(state.link.routesReady)
        val before = prober.calls

        state.reprobeFromSettings(reconnect = false)

        assertEquals("https://manwa-new.example", state.link.planManwa)
        assertEquals("https://jm-new.example", state.link.planJm)
        assertEquals("https://picacg-new.example", state.link.planPicacg)
        assertEquals("img-new.example", state.link.planManwaImage)
        assertEquals("img-new.example", state.link.planJmImage)
        assertEquals(before + 3, prober.calls, "三个平台各测一次")
        assertEquals(now, state.link.lastFullProbeAt)
        assertTrue(state.link.routesReady, "设置页测速不能把界面踢回启动页")
        assertFalse(state.reprobeBusy)
        assertEquals(9, state.configVersion)
        assertTrue(state.reprobeMessage.isNotBlank())
    }

    @Test
    fun `关闭的平台不参与设置页测速`() = runBlocking {
        val store = tempStore()
        store.putState("jm_enabled", "0")
        store.putState("picacg_enabled", "0")
        val prober = FakeProber()
        val state = newState(store, prober)
        state.prepareRoutes()
        val before = prober.calls

        state.reprobeFromSettings(reconnect = false)

        assertEquals(before + 1, prober.calls, "只测漫蛙")
        assertEquals("https://manwa-new.example", state.link.planManwa)
    }

    @Test
    fun `图源测速明细会记录每个域名（含失败的）`() = runBlocking {
        val store = tempStore()
        val prober = object : PlatformProber {
            override suspend fun probeManwa(lines: List<String>, timeoutMs: Long): List<ProbeResult> =
                listOf(ProbeResult("https://manwa-new.example", true, 80))

            override suspend fun probeJm(
                lines: List<String>,
                imageHost: String,
                timeoutMs: Long,
            ): List<ProbeResult> = emptyList()

            override suspend fun probePicacg(lines: List<String>, timeoutMs: Long): List<ProbeResult> = emptyList()

            override suspend fun pickImageHost(hosts: List<String>, timeoutMs: Long): Pair<String, Long> =
                "img-new.example" to 5L

            override suspend fun probeImageHosts(hosts: List<String>, timeoutMs: Long): List<Pair<String, Long?>> =
                hosts.mapIndexed { index, host -> host to if (index == 1) null else 10L + index }
        }
        store.putState("jm_enabled", "0")
        store.putState("picacg_enabled", "0")
        val twoImageHosts = RemoteRouteConfig(
            version = 9,
            lines = listOf("https://manwa-old.example"),
            sources = listOf("img-a.example", "img-b.example"),
            lines2 = listOf("https://jm-old.example"),
            sources2 = listOf("img-jm.example"),
        )
        val state = AppState(
            store = store,
            platformProber = prober,
            clock = { now },
            routeConfigLoader = { twoImageHosts },
        )

        state.reprobeFromSettings(reconnect = false)

        val probes = state.imageProbesFor("漫蛙")
        assertEquals(2, probes.size, "两个候选都要记录：$probes")
        assertEquals(10L, probes.first().millis)
        assertTrue(probes.any { it.millis == null }, "失败项也要保留：$probes")
        assertTrue(probes.first { it.millis == null }.label.endsWith("超时"))
        assertEquals("img-a.example", state.link.planManwaImage)
    }

    @Test
    fun `配置变化说明会列出改动项`() {
        val before = ConfigSnapshot(version = 83, manwaLines = 12, jmLines = 20, manwaImages = 9, jmImages = 11)
        val after = ConfigSnapshot(version = 84, manwaLines = 14, jmLines = 20, manwaImages = 9, jmImages = 13)

        val text = describeConfigChange(before, after)
        assertTrue(text.contains("v83 → v84"), text)
        assertTrue(text.contains("漫蛙线路 12 → 14"), text)
        assertTrue(text.contains("JM 图源 11 → 13"), text)
        assertTrue(!text.contains("JM 线路"), "没变化的不该出现：$text")
    }

    @Test
    fun `配置无变化时明确说明`() {
        val snapshot = ConfigSnapshot(version = 83, manwaLines = 12, jmLines = 20, manwaImages = 9, jmImages = 11)
        val text = describeConfigChange(snapshot, snapshot.copy())
        assertTrue(text.startsWith("配置无变化"), text)
        assertTrue(text.contains("v83"), text)
    }

    @Test
    fun `哔咔图源未测速时回落到内置域名`() {
        val state = newState(tempStore())
        // 默认取手机端实测可用的官方图源（storage-b.picacomic.com）
        assertEquals("storage-b.picacomic.com", state.link.planPicacgImage)
    }
}
