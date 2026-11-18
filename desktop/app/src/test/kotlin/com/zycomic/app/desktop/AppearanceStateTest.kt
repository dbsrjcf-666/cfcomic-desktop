package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 背景强度与自定义主色的持久化。 */
class AppearanceStateTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zycomic-appearance")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `背景强度默认 55 且可调`() {
        val state = newState()
        assertEquals(55, state.backgroundDim)
        state.switchBackgroundDim(80)
        assertEquals(80, state.backgroundDim)
    }

    @Test
    fun `背景强度限制在 0 到 100`() {
        val state = newState()
        state.switchBackgroundDim(-20)
        assertEquals(0, state.backgroundDim)
        state.switchBackgroundDim(200)
        assertEquals(100, state.backgroundDim)
    }

    @Test
    fun `自定义主色可设置与清除`() {
        val state = newState()
        state.switchCustomAccent("#12AB34")
        assertEquals("#12AB34", state.customAccent)
        state.switchCustomAccent("")
        assertEquals("", state.customAccent)
    }
}