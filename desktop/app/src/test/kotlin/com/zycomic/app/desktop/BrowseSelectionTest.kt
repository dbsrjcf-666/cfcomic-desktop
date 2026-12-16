package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Manga
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 浏览页多选：切换、清空、批量加入书架。 */
class BrowseSelectionTest {

    private fun newState(): AppState {
        val dir = Files.createTempDirectory("zy-browse-select")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `多选开关会清空已选`() {
        val state = newState()
        state.toggleBrowseSelectionMode()
        assertTrue(state.browseSelectionMode)
        state.toggleBrowseSelection("a")
        assertEquals(setOf("a"), state.browseSelection)

        state.toggleBrowseSelectionMode()
        assertFalse(state.browseSelectionMode)
        assertTrue(state.browseSelection.isEmpty(), "退出多选应清空选择")
    }

    @Test
    fun `点第二次取消选中`() {
        val state = newState()
        state.toggleBrowseSelection("a")
        state.toggleBrowseSelection("b")
        assertEquals(setOf("a", "b"), state.browseSelection)
        state.toggleBrowseSelection("a")
        assertEquals(setOf("b"), state.browseSelection)
        state.clearBrowseSelection()
        assertTrue(state.browseSelection.isEmpty())
    }

    @Test
    fun `批量加入书架会跳过已有条目`() {
        val state = newState()
        val one = Manga(id = "m1", name = "作品一", author = "作者一")
        val two = Manga(id = "m2", name = "作品二")

        assertEquals(2, state.addMangasToShelf(listOf(one, two)))
        // 再加一次：都在书架里了，应该 0 新增
        assertEquals(0, state.addMangasToShelf(listOf(one, two)))
        assertTrue(state.shelfItems.any { it.mangaId == "m1" })
        assertTrue(state.shelfItems.any { it.mangaId == "m2" })
    }

    @Test
    fun `空选择不做任何事`() {
        val state = newState()
        assertEquals(0, state.addMangasToShelf(emptyList()))
        assertTrue(state.shelfItems.isEmpty())
        assertTrue(state.selectedBrowseMangas().isEmpty())
    }
}
