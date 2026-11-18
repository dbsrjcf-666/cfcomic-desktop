package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 窗口几何保存/恢复：统一按像素存。 */
class WindowBoundsTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-win").resolve("library.db")))

    @Test
    fun `默认几何是 1280x880 且未最大化`() {
        val state = newState()
        assertEquals(1280, state.windowBounds.width)
        assertEquals(880, state.windowBounds.height)
        assertFalse(state.windowBounds.maximized)
    }

    @Test
    fun `保存后能读回像素值`() {
        val state = newState()
        state.saveWindowBounds(x = 300, y = 200, width = 1600, height = 1000, maximized = false)
        val bounds = state.windowBounds
        assertEquals(300, bounds.x)
        assertEquals(200, bounds.y)
        assertEquals(1600, bounds.width)
        assertEquals(1000, bounds.height)
        assertFalse(bounds.maximized)
    }

    @Test
    fun `最大化标记能保存`() {
        val state = newState()
        state.saveWindowBounds(x = 0, y = 0, width = 1920, height = 1080, maximized = true)
        assertTrue(state.windowBounds.maximized)
        state.saveWindowBounds(x = 0, y = 0, width = 1920, height = 1080, maximized = false)
        assertFalse(state.windowBounds.maximized)
    }
}