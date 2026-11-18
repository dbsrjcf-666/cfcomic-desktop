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
        assertEquals(2, state.novelCacheConcurrency)
        state.switchNovelCacheConcurrency(6)
        assertEquals(6, state.novelCacheConcurrency)
        state.switchNovelCacheConcurrency(-1)
        assertEquals(1, state.novelCacheConcurrency)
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
