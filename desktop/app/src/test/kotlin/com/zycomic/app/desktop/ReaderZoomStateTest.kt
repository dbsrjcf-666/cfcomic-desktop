package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * 阅读缩放的状态层：范围、5% 对齐、步进与持久化。
 *
 * 用户「连续阅读时希望图片小一点」，所以缩放要能低于 100% 并且跨章节/重启保持。
 */
class ReaderZoomStateTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-zoom")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `默认 100% 且按 5% 对齐并有上下限`() {
        val state = newState()
        assertEquals(1f, state.readerZoom)

        state.switchReaderZoom(0.73f)
        assertEquals(0.75f, state.readerZoom, "0.73 应对齐到 0.75")

        state.switchReaderZoom(0.1f)
        assertEquals(READER_ZOOM_MIN, state.readerZoom, "低于下限要夹到 50%（条漫缩小）")

        state.switchReaderZoom(9f)
        assertEquals(READER_ZOOM_MAX, state.readerZoom, "高于上限要夹到 300%")
    }

    @Test
    fun `按步进缩小放大并还原`() {
        val state = newState()
        state.zoomReaderBy(-READER_ZOOM_STEP)
        assertEquals(0.9f, state.readerZoom)
        state.zoomReaderBy(-READER_ZOOM_STEP)
        assertEquals(0.8f, state.readerZoom)
        state.zoomReaderBy(READER_ZOOM_STEP)
        assertEquals(0.9f, state.readerZoom)
        state.resetReaderZoom()
        assertEquals(1f, state.readerZoom)
    }

    @Test
    fun `缩放持久化，重启后保持`() {
        val dir = Files.createTempDirectory("zy-zoom-persist")
        val store = LibraryStore(dir.resolve("library.db"))
        val state = AppState(store)
        state.switchReaderZoom(0.7f)

        val reloaded = AppState(store)
        assertEquals(0.7f, reloaded.readerZoom)
    }
}
