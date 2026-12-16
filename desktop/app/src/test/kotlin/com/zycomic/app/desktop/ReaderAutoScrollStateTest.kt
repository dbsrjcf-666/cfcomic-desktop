package com.zycomic.app.desktop

import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 条漫自动滚动速度档：默认值、落库、重启恢复、越界夹取、非法值回退。 */
class ReaderAutoScrollStateTest {

    private fun newStore() = LibraryStore(Files.createTempDirectory("zy-auto-scroll").resolve("library.db"))

    // 默认 DownloadStore 会读真实用户下载队列，测试必须落临时目录
    private fun newState(store: LibraryStore) = AppState(
        store,
        downloadStore = DownloadStore(Files.createTempDirectory("zy-auto-scroll-dl")),
        secretKeyProvider = { ByteArray(32) { 7 } },
    )

    @Test
    fun `自动滚动速度默认 3`() {
        val state = newState(newStore())
        assertEquals(3, state.readerAutoScrollSpeed)
    }

    @Test
    fun `切换速度会落库`() {
        val store = newStore()
        val state = newState(store)
        state.switchReaderAutoScrollSpeed(5)
        assertEquals(5, state.readerAutoScrollSpeed)
        assertEquals("5", store.getState("reader_auto_scroll_speed"))
    }

    @Test
    fun `越界速度夹取后再落库`() {
        val store = newStore()
        val state = newState(store)
        state.switchReaderAutoScrollSpeed(0)
        assertEquals(1, state.readerAutoScrollSpeed)
        assertEquals("1", store.getState("reader_auto_scroll_speed"))

        state.switchReaderAutoScrollSpeed(99)
        assertEquals(5, state.readerAutoScrollSpeed)
        assertEquals("5", store.getState("reader_auto_scroll_speed"))
    }

    @Test
    fun `重建 AppState 后速度保持`() {
        val store = newStore()
        newState(store).switchReaderAutoScrollSpeed(4)
        assertEquals(4, newState(store).readerAutoScrollSpeed)
    }

    @Test
    fun `存储值非法时回退默认 3`() {
        val store = newStore()
        store.putState("reader_auto_scroll_speed", "not-a-number")
        assertEquals(3, newState(store).readerAutoScrollSpeed)
    }

    @Test
    fun `存储值越界时夹取回合法区间`() {
        val store = newStore()
        store.putState("reader_auto_scroll_speed", "99")
        assertEquals(5, newState(store).readerAutoScrollSpeed)
        store.putState("reader_auto_scroll_speed", "-3")
        assertEquals(1, newState(store).readerAutoScrollSpeed)
    }
}
