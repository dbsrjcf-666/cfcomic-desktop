package com.zycomic.app.desktop

import com.zycomic.app.desktop.ui.TapZoneAction
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 阅读器点击区设置：默认值、落库、重启恢复、非法值回退。 */
class ReaderTapZoneStateTest {

    private fun newStore() = LibraryStore(Files.createTempDirectory("zy-tap-zone").resolve("library.db"))

    // 默认 DownloadStore 会读真实用户下载队列并可能自动续下，测试必须落临时目录
    private fun newState(store: LibraryStore) = AppState(
        store,
        downloadStore = DownloadStore(Files.createTempDirectory("zy-tap-zone-dl")),
        secretKeyProvider = { ByteArray(32) { 7 } },
    )

    @Test
    fun `默认点击区为左上一页中无右下一页`() {
        val state = newState(newStore())
        assertEquals(TapZoneAction.PREV, state.readerTapLeft)
        assertEquals(TapZoneAction.NONE, state.readerTapCenter)
        assertEquals(TapZoneAction.NEXT, state.readerTapRight)
    }

    @Test
    fun `切换点击区会落库`() {
        val store = newStore()
        val state = newState(store)
        state.switchReaderTapLeft(TapZoneAction.NEXT)
        state.switchReaderTapCenter(TapZoneAction.MENU)
        state.switchReaderTapRight(TapZoneAction.NONE)
        assertEquals("NEXT", store.getState("reader_tap_left"))
        assertEquals("MENU", store.getState("reader_tap_center"))
        assertEquals("NONE", store.getState("reader_tap_right"))
    }

    @Test
    fun `重建 AppState 后点击区设置保持`() {
        val store = newStore()
        newState(store).apply {
            switchReaderTapLeft(TapZoneAction.NONE)
            switchReaderTapCenter(TapZoneAction.PREV)
            switchReaderTapRight(TapZoneAction.MENU)
        }
        val rebuilt = newState(store)
        assertEquals(TapZoneAction.NONE, rebuilt.readerTapLeft)
        assertEquals(TapZoneAction.PREV, rebuilt.readerTapCenter)
        assertEquals(TapZoneAction.MENU, rebuilt.readerTapRight)
    }

    @Test
    fun `非法存储值回退默认并保留合法值`() {
        val store = newStore()
        store.putState("reader_tap_left", "BOGUS")
        store.putState("reader_tap_center", "menu")
        store.putState("reader_tap_right", "PREV")
        val state = newState(store)
        assertEquals(TapZoneAction.PREV, state.readerTapLeft)
        assertEquals(TapZoneAction.NONE, state.readerTapCenter)
        assertEquals(TapZoneAction.PREV, state.readerTapRight)
    }
}
