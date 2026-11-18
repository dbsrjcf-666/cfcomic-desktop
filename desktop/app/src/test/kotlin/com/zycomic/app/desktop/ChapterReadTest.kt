package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 漫画章节已读标记。 */
class ChapterReadTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-read").mkPath("library.db")))

    private fun java.nio.file.Path.mkPath(name: String) = resolve(name)

    @Test
    fun `打开章节后标记为已读`() {
        val state = newState()
        assertFalse(state.isChapterRead("m1", "c1"))
        state.markChapterRead("m1", "c1")
        assertTrue(state.isChapterRead("m1", "c1"))
        assertFalse(state.isChapterRead("m1", "c2"))
        assertFalse(state.isChapterRead("m2", "c1"))
    }

    @Test
    fun `可以手动取消已读`() {
        val state = newState()
        state.markChapterRead("m1", "c1")
        state.toggleChapterRead("m1", "c1")
        assertFalse(state.isChapterRead("m1", "c1"))
        state.toggleChapterRead("m1", "c1")
        assertTrue(state.isChapterRead("m1", "c1"))
    }
}