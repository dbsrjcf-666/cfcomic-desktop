package com.zycomic.app.desktop

import com.zycomic.app.novel.NovelChapter
import com.zycomic.app.novel.NovelInfo
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 小说书签：加、删、笔记、按模式隔离。 */
class NovelBookmarkTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-nbm").resolve("library.db")))

    private fun reader(): Screen.NovelReader {
        val info = NovelInfo(url = "https://example/book", title = "书")
        val chapters = listOf(NovelChapter("第1章", "https://example/book/1"), NovelChapter("第2章", "https://example/book/2"))
        return Screen.NovelReader(info, chapters, 1)
    }

    @Test
    fun `加书签后能找到，再点取消`() {
        val state = newState()
        val reader = reader()
        state.toggleNovelBookmark(reader)
        assertNotNull(state.novelBookmarkFor("https://example/book", "https://example/book/2"))
        assertEquals(1, state.novelBookmarks.size)
        state.toggleNovelBookmark(reader)
        assertNull(state.novelBookmarkFor("https://example/book", "https://example/book/2"))
    }

    @Test
    fun `笔记能保存`() {
        val state = newState()
        state.toggleNovelBookmark(reader())
        val bookmark = state.novelBookmarks.first()
        state.updateNovelBookmarkNote(bookmark.id, "这段很关键")
        assertEquals("这段很关键", state.novelBookmarks.first().note)
    }

    @Test
    fun `小说书签不会混到漫画书签里`() {
        val state = newState()
        state.toggleNovelBookmark(reader())
        assertTrue(state.bookmarks.isEmpty())
        assertEquals(1, state.novelBookmarks.size)
    }
}