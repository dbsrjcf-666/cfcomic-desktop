package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 列表页不要再叠全屏 loading 遮罩。
 *
 * 之前浏览页同时出现「加载排行榜…」（全屏遮罩）和「加载中…」（列表内联），
 * 两个重复提示叠在一起。
 */
class LoadingOverlayTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-overlay")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `浏览页不显示全屏遮罩`() {
        val state = newState()
        state.busy = true
        state.root(Screen.Browse)
        assertFalse(state.showBlockingOverlay, "浏览页有内联加载提示，不该再叠遮罩")
    }

    @Test
    fun `搜索页不显示全屏遮罩`() {
        val state = newState()
        state.busy = true
        state.root(Screen.Search)
        assertFalse(state.showBlockingOverlay)
    }

    @Test
    fun `其它页面仍显示全屏遮罩`() {
        val state = newState()
        state.busy = true
        state.root(Screen.Settings)
        assertTrue(state.showBlockingOverlay)
    }

    @Test
    fun `不忙时任何页面都没有遮罩`() {
        val state = newState()
        state.busy = false
        state.root(Screen.Settings)
        assertFalse(state.showBlockingOverlay)
    }
}
