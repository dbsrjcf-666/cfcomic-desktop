package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 漫画 / 小说的搜索历史互不影响。 */
class SearchHistoryModeTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-hist").resolve("library.db")))

    @Test
    fun `漫画和小说的搜索历史分开记录`() {
        val state = newState()
        state.recordSearchHistory("斗破苍穹")
        assertEquals(listOf("斗破苍穹"), state.comicSearchHistory)
        assertTrue(state.novel.searchHistory.isEmpty())

        state.switchAppMode(AppMode.NOVEL)
        state.recordSearchHistory("万古神帝")
        assertEquals(listOf("万古神帝"), state.novel.searchHistory)
        assertEquals(listOf("斗破苍穹"), state.comicSearchHistory)

        state.switchAppMode(AppMode.COMIC)
        assertEquals(listOf("斗破苍穹"), state.searchHistory)
    }

    @Test
    fun `清空只影响当前模式`() {
        val state = newState()
        state.recordSearchHistory("漫画词")
        state.switchAppMode(AppMode.NOVEL)
        state.recordSearchHistory("小说词")
        state.clearSearchHistory()
        assertTrue(state.novel.searchHistory.isEmpty())
        assertEquals(listOf("漫画词"), state.comicSearchHistory)
    }

    @Test
    fun `删除单条也只影响当前模式`() {
        val state = newState()
        state.recordSearchHistory("a")
        state.recordSearchHistory("b")
        state.switchAppMode(AppMode.NOVEL)
        state.recordSearchHistory("c")
        state.removeSearchHistory("c")
        assertTrue(state.novel.searchHistory.isEmpty())
        assertEquals(listOf("b", "a"), state.comicSearchHistory)
    }
}