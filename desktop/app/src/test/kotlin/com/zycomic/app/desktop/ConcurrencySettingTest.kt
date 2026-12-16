package com.zycomic.app.desktop

import com.zycomic.app.download.DownloadManager
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 下载/缓存并发设置。 */
class ConcurrencySettingTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-conc").resolve("library.db")))

    @Test
    fun `下载并发默认 2 设置后夹取到 1 到 8`() {
        val state = newState()
        assertEquals(2, state.downloadConcurrency)
        state.switchDownloadConcurrency(5)
        assertEquals(5, state.downloadConcurrency)
        state.switchDownloadConcurrency(0)
        assertEquals(1, state.downloadConcurrency)
        state.switchDownloadConcurrency(99)
        assertEquals(8, state.downloadConcurrency)
    }

    @Test
    fun `小说缓存并发默认 2 同样夹取`() {
        val state = newState()
        assertEquals(2, state.novel.cacheConcurrency)
        state.novel.switchNovelCacheConcurrency(6)
        assertEquals(6, state.novel.cacheConcurrency)
        state.novel.switchNovelCacheConcurrency(-1)
        assertEquals(1, state.novel.cacheConcurrency)
    }

    @Test
    fun `阅读预取并发与下一页数默认值与夹取`() {
        val state = newState()
        assertEquals(READER_PREFETCH_CONCURRENCY_DEFAULT, state.readerPrefetchConcurrency)
        assertEquals(NEXT_PREFETCH_PAGES_DEFAULT, state.nextChapterPrefetchPages)

        state.switchReaderPrefetchConcurrency(5)
        assertEquals(5, state.readerPrefetchConcurrency)
        state.switchReaderPrefetchConcurrency(0)
        assertEquals(READER_PREFETCH_CONCURRENCY_MIN, state.readerPrefetchConcurrency)
        state.switchReaderPrefetchConcurrency(99)
        assertEquals(READER_PREFETCH_CONCURRENCY_MAX, state.readerPrefetchConcurrency)

        state.switchNextChapterPrefetchPages(20)
        assertEquals(20, state.nextChapterPrefetchPages)
        state.switchNextChapterPrefetchPages(1)
        assertEquals(NEXT_PREFETCH_PAGES_MIN, state.nextChapterPrefetchPages)
        state.switchNextChapterPrefetchPages(999)
        assertEquals(NEXT_PREFETCH_PAGES_MAX, state.nextChapterPrefetchPages)
    }

    @Test
    fun `阅读预取设置重启后保持`() {
        val store = LibraryStore(Files.createTempDirectory("zy-conc-persist").resolve("library.db"))
        val state = AppState(store)
        state.switchReaderPrefetchConcurrency(4)
        state.switchNextChapterPrefetchPages(16)

        val reloaded = AppState(store)
        assertEquals(4, reloaded.readerPrefetchConcurrency)
        assertEquals(16, reloaded.nextChapterPrefetchPages)
    }

    @Test
    fun `manager 的并发也能改`() {
        val manager = DownloadManager(
            store = com.zycomic.app.download.DownloadStore(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        manager.setConcurrency(6)
        assertEquals(6, manager.concurrency)
        manager.setConcurrency(0)
        assertEquals(1, manager.concurrency)
    }
}
