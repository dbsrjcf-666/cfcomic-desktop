package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 阶段 C：连接 / 线路 / 测速状态归 [SourceSession]。
 *
 * 之前这些字段散在 AppState 里，平台开关、线路计划、测速历史各写各的落盘代码，
 * 源判断散落在十几个 `source == ContentSource.X` 分支里。
 */
class SourceSessionTest {

    private fun store(): LibraryStore {
        val dir = Files.createTempDirectory("zy-source-session")
        return LibraryStore(dir.resolve("library.db"))
    }

    private fun session(
        store: LibraryStore,
        now: () -> Long = { 1_000_000L },
        notices: MutableList<String> = mutableListOf(),
    ): SourceSession = SourceSession().apply { attach(store, now) { notices += it } }

    @Test
    fun `平台开关落盘并在重启后恢复`() {
        val store = store()
        val link = session(store)
        link.loadSwitches(store)
        assertTrue(link.manwaEnabled)

        assertTrue(link.setEnabled(ContentSource.JM, false))
        assertFalse(link.isSourceEnabled(ContentSource.JM))
        assertEquals(listOf(ContentSource.MANWA, ContentSource.PICACG), link.enabledNetworkSources())
        // 本地/插件没有开关
        assertFalse(link.setEnabled(ContentSource.LOCAL, false))

        val reloaded = SourceSession().apply { loadSwitches(store) }
        assertFalse(reloaded.jmEnabled)
        assertTrue(reloaded.manwaEnabled)
        assertTrue(reloaded.picacgEnabled)
    }

    @Test
    fun `线路与图源计划分开持久化`() {
        val store = store()
        val link = session(store)
        link.setPlan(ContentSource.MANWA, "https://manwa.example")
        link.setImagePlan(ContentSource.MANWA, "img.manwa.example")
        link.setPlan(ContentSource.JM, "https://jm.example")
        link.setImagePlan(ContentSource.JM, "img.jm.example")
        link.setPlan(ContentSource.PICACG, "https://pica.example")
        link.setImagePlan(ContentSource.PICACG, "img.pica.example")

        assertEquals("https://manwa.example", link.planOf(ContentSource.MANWA))
        assertEquals("img.jm.example", link.imagePlanOf(ContentSource.JM))
        // 选中图源后立刻生效（JM 请求要用它）
        assertEquals("img.jm.example", link.jmImageHost)
        assertEquals("img.pica.example", link.picacgImageHost)

        val reloaded = SourceSession().apply {
            attach(store, { 0L }) {}
            planManwa = store.getState("plan_manwa").orEmpty()
            planPicacgImage = store.getState("plan_picacg_image").orEmpty()
            jmImageHost = store.getState("plan_jm_image").orEmpty()
        }
        assertEquals("https://manwa.example", reloaded.planManwa)
        assertEquals("img.pica.example", reloaded.planPicacgImage)
        assertEquals("img.jm.example", reloaded.jmImageHost)
    }

    @Test
    fun `currentLine 只在选中该源时用运行时线路`() {
        val link = session(store())
        link.setPlan(ContentSource.JM, "https://plan.jm")
        link.selected = ContentSource.MANWA
        link.line = "https://live.manwa"

        // 不是当前源 → 用测速缓存
        assertEquals("https://plan.jm", link.currentLine(ContentSource.JM))
        // 正在用漫蛙 → 用运行时线路
        assertEquals("https://live.manwa", link.currentLine(ContentSource.MANWA))
        // 没有计划的源返回空串而不是 null
        assertEquals("", link.currentLine(ContentSource.PICACG))
    }

    @Test
    fun `测速历史按耗时排序并落盘`() {
        val store = store()
        val link = session(store)
        val pool = listOf("https://a", "https://b", "https://c")
        link.recordProbeHistory("https://b", 120)
        link.recordProbeHistory("https://c", 40)

        assertEquals(listOf("https://c", "https://b", "https://a"), link.orderedByHistory(pool))
        assertEquals(40L, link.probeHistoryOf("https://c"))
        assertEquals(2, link.probeHistoryCount)
        // 非法耗时忽略
        link.recordProbeHistory("https://a", 0)
        assertEquals(2, link.probeHistoryCount)

        val reloaded = SourceSession().apply {
            attach(store, { 0L }) {}
            loadProbeHistory(store)
        }
        assertEquals(2, reloaded.probeHistoryCount)
        assertEquals(120L, reloaded.probeHistoryOf("https://b"))
    }

    @Test
    fun `清空测速历史会重置完整测速时间`() {
        val store = store()
        val notices = mutableListOf<String>()
        val link = session(store, { 5_000L }, notices)
        link.recordProbeHistory("https://a", 100)
        link.markFullProbeDone()
        assertEquals(5_000L, link.lastFullProbeAt)

        link.clearProbeHistory()
        assertEquals(0, link.probeHistoryCount)
        assertEquals(0L, link.lastFullProbeAt)
        assertTrue(notices.any { it.contains("测速历史已清空") })
    }

    @Test
    fun `快测缓存要求所有启用平台都有新鲜计划`() {
        val now = 10_000_000L
        val link = session(store(), { now })
        link.manwaEnabled = true
        link.jmEnabled = true
        link.picacgEnabled = false
        assertFalse(link.fastProbeCacheFresh(now), "没有完整测速时间时不算新鲜")

        link.markFullProbeDone()
        link.setPlan(ContentSource.MANWA, "https://manwa")
        link.recordProbeHistory("https://manwa", 80)
        assertFalse(link.fastProbeCacheFresh(now), "JM 还没有计划线路")

        link.setPlan(ContentSource.JM, "https://jm")
        link.recordProbeHistory("https://jm", 90)
        assertTrue(link.fastProbeCacheFresh(now))
        // 关掉的平台不参与判断
        link.picacgEnabled = false
        link.setPlan(ContentSource.PICACG, "")
        assertTrue(link.fastProbeCacheFresh(now))
    }

    @Test
    fun `clearRuntime 清掉连接但不碰计划`() {
        val link = session(store())
        link.setPlan(ContentSource.MANWA, "https://manwa")
        link.line = "https://live"
        link.booted = true

        link.clearRuntime()
        assertNull(link.line)
        assertFalse(link.booted)
        assertFalse(link.hasLiveClient(ContentSource.MANWA))
        assertEquals("https://manwa", link.planOf(ContentSource.MANWA))
    }

    @Test
    fun `AppState 把源状态委托给 link`() {
        val store = store()
        val state = AppState(store)
        assertEquals(ContentSource.MANWA, state.source)
        state.link.manwaEnabled = false
        state.link.jmEnabled = true
        state.link.setPlan(ContentSource.JM, "https://jm")
        assertEquals(false, state.isSourceEnabled(ContentSource.MANWA))
        assertEquals("https://jm", state.link.planJm)
        assertEquals("https://jm", state.currentJmLine)
    }
}
