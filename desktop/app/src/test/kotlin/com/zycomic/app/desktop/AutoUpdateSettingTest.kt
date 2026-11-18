package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 自动检查更新间隔的默认值与边界。 */
class AutoUpdateSettingTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-auto").resolve("library.db")))

    @Test
    fun `默认关闭自动检查`() {
        assertEquals(0, newState().autoUpdateHours)
    }

    @Test
    fun `可以设置间隔并夹取范围`() {
        val state = newState()
        state.switchAutoUpdate(6)
        assertEquals(6, state.autoUpdateHours)
        state.switchAutoUpdate(-3)
        assertEquals(0, state.autoUpdateHours)
        state.switchAutoUpdate(99)
        assertEquals(24, state.autoUpdateHours)
    }
}