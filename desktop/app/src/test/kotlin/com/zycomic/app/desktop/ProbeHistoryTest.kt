package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 测速历史：记录、排序、清空。 */
class ProbeHistoryTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-probe")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `记录后能查到耗时`() {
        val state = newState()
        state.recordProbeHistory("https://a.example", 120)
        assertEquals(120L, state.probeHistoryOf("https://a.example"))
    }

    @Test
    fun `按历史排序把快的放前面`() {
        val state = newState()
        state.recordProbeHistory("b", 300)
        state.recordProbeHistory("a", 100)
        val ordered = state.orderedByHistory(listOf("c", "b", "a"))
        assertEquals(listOf("a", "b", "c"), ordered)
    }

    @Test
    fun `清空后没有记录`() {
        val state = newState()
        state.recordProbeHistory("x", 50)
        state.clearProbeHistory()
        assertEquals(0, state.link.probeHistoryCount)
        assertTrue(state.orderedByHistory(listOf("x")).isNotEmpty())
    }
}