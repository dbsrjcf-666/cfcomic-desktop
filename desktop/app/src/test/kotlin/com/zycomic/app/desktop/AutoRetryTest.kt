package com.zycomic.app.desktop

import com.zycomic.app.download.DownloadTask
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 下载自动重试 / 小说缓存自动续传的默认值。 */
class AutoRetryTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-auto2").resolve("library.db")))

    @Test
    fun `下载任务默认没重试过`() {
        val task = DownloadTask(
            mangaId = "m", chapterId = "c", mangaTitle = "书", chapterName = "第1章", total = 3,
        )
        assertEquals(0, task.attempts)
    }

    @Test
    fun `小说缓存默认开启自动续传`() {
        assertTrue(newState().novel.cacheAutoResume)
    }

    @Test
    fun `自动续传开关可以持久化`() {
        val state = newState()
        state.novel.switchNovelCacheAutoResume(false)
        assertTrue(!state.novel.cacheAutoResume)
        state.novel.switchNovelCacheAutoResume(true)
        assertTrue(state.novel.cacheAutoResume)
    }
}