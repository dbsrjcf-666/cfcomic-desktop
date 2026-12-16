package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Manga
import com.zycomic.app.storage.ContentKind
import com.zycomic.app.storage.ContentKindValue
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 漫画 / 小说在存储上必须硬区分。
 *
 * 之前只靠 `source LIKE 'novel%'` 字符串约定，小说源一改名就会串到漫画书架里。
 */
class ContentKindStorageTest {

    private fun store(): LibraryStore {
        val dir = Files.createTempDirectory("zy-kind")
        return LibraryStore(dir.resolve("library.db"))
    }

    @Test
    fun `按类型取书架与历史互不干扰`() {
        val store = store()
        store.addToShelf(
            ShelfItem(mangaId = "comic-1", title = "漫画甲", source = "manwa", kind = ContentKind.COMIC),
        )
        store.addToShelf(
            ShelfItem(mangaId = "novel-1", title = "小说乙", source = "novel", kind = ContentKind.NOVEL),
        )
        // 只读过、没有收藏
        store.recordProgress(
            mangaId = "comic-2", title = "漫画丙", coverUrl = "", chapterId = "c1",
            chapterName = "第1话", page = 3, total = 10, source = "jm",
        )
        store.recordProgress(
            mangaId = "novel-2", title = "小说丁", coverUrl = "", chapterId = "n1",
            chapterName = "第1章", page = 20, total = 100, source = "novel",
        )

        assertEquals(listOf("comic-1"), store.shelf(ContentKindValue.COMIC).map { it.mangaId })
        assertEquals(listOf("novel-1"), store.shelf(ContentKindValue.NOVEL).map { it.mangaId })

        val comicRecent = store.recent(ContentKindValue.COMIC, 100).map { it.mangaId }.toSet()
        val novelRecent = store.recent(ContentKindValue.NOVEL, 100).map { it.mangaId }.toSet()
        // 只有真正读过（last_read_at > 0）的才进历史
        assertEquals(setOf("comic-2"), comicRecent)
        assertEquals(setOf("novel-2"), novelRecent)
    }

    @Test
    fun `小说来源即使改了前缀也仍算小说`() {
        val store = store()
        store.addToShelf(ShelfItem(mangaId = "n", title = "书", source = "novel|某某小说网"))
        assertEquals("novel", store.get("n")?.kind)
        assertEquals(1, store.shelf(ContentKindValue.NOVEL).size)
        assertEquals(0, store.shelf(ContentKindValue.COMIC).size)
    }

    @Test
    fun `recordProgress 写入的类型与 source 一致`() {
        val store = store()
        store.recordProgress(
            mangaId = "x", title = "t", coverUrl = "", chapterId = "c",
            chapterName = "第1章", page = 1, total = 10, source = "novel",
        )
        assertEquals(ContentKind.NOVEL, store.get("x")?.kind)
    }

    @Test
    fun `加载数据后漫画书架不含小说`() {
        val dir = Files.createTempDirectory("zy-kind-state")
        val store = LibraryStore(dir.resolve("library.db"))
        store.addToShelf(ShelfItem(mangaId = "c1", title = "漫画", source = "manwa"))
        store.addToShelf(ShelfItem(mangaId = "n1", title = "小说", source = "novel"))

        val state = AppState(store)
        assertEquals(listOf("c1"), state.shelfItems.map { it.mangaId })
        assertEquals(listOf("n1"), state.novel.shelfItems.map { it.mangaId })
    }

    @Test
    fun `批量加入书架写入漫画类型`() {
        val dir = Files.createTempDirectory("zy-kind-batch")
        val store = LibraryStore(dir.resolve("library.db"))
        val state = AppState(store)
        state.addMangasToShelf(listOf(Manga(id = "b1", name = "批量")))
        assertEquals(ContentKind.COMIC, store.get("b1")?.kind)
        assertTrue(state.shelfItems.any { it.mangaId == "b1" })
    }
}
