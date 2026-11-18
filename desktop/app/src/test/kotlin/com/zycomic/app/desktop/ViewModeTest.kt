package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 视图模式（网格/列表）的默认值与持久化。 */
class ViewModeTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zycomic-viewmode")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `默认是网格`() {
        assertEquals(ViewMode.GRID, newState().viewMode)
    }

    @Test
    fun `可以切到列表并切回来`() {
        val state = newState()
        state.switchViewMode(ViewMode.LIST)
        assertEquals(ViewMode.LIST, state.viewMode)
        state.switchViewMode(ViewMode.GRID)
        assertEquals(ViewMode.GRID, state.viewMode)
    }

    @Test
    fun `每排列数 0 表示自适应`() {
        val state = newState()
        assertEquals(0, state.gridColumns)
        state.switchGridColumns(5)
        assertEquals(5, state.gridColumns)
        state.switchGridColumns(0)
        assertEquals(0, state.gridColumns)
    }
}