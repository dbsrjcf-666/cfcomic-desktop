package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 小说/漫画拆分的第一层：小说状态与持久化归 [NovelSession]，
 * AppState 不再自己声明这些字段，两者互不干扰。
 */
class NovelSessionSplitTest {

    private fun state(): Pair<AppState, LibraryStore> {
        val dir = Files.createTempDirectory("zy-novel-session")
        val store = LibraryStore(dir.resolve("library.db"))
        return AppState(store) to store
    }

    @Test
    fun `小说状态由 NovelSession 持有`() {
        val (state, _) = state()
        assertTrue(state.novel is NovelSession)
        // 漫画与小说各自独立：写小说排版不影响漫画侧状态
        state.novel.fontSize = 22
        state.novel.theme = NovelTheme.DARK
        assertEquals(22, state.novel.fontSize)
        assertEquals(NovelTheme.DARK, state.novel.theme)
        assertEquals(NovelTheme.PAPER, NovelSession().theme)
    }

    @Test
    fun `排版设置写入存储并在重启后恢复`() {
        val (state, store) = state()
        state.novel.switchNovelFontSize(2) // 18 -> 20，并落盘
        state.novel.lineHeight = 2.0f
        state.novel.margin = 64
        state.novel.theme = NovelTheme.SEPIA
        state.novel.serif = false
        state.novel.persistSettings()

        val reloaded = NovelSession().apply { loadFrom(store) }
        assertEquals(20, reloaded.fontSize)
        assertEquals(2.0f, reloaded.lineHeight)
        assertEquals(64, reloaded.margin)
        assertEquals(NovelTheme.SEPIA, reloaded.theme)
        assertEquals(false, reloaded.serif)
    }

    @Test
    fun `书源规则与选中下标一起持久化`() {
        val (state, store) = state()
        val rules = state.novel.rules
        state.novel.activeRuleIndex = (rules.size - 1).coerceAtLeast(0)
        state.novel.persistRules()

        val reloaded = NovelSession().apply { loadFrom(store) }
        assertEquals(rules.size, reloaded.rules.size)
        assertEquals(state.novel.activeRuleIndex, reloaded.activeRuleIndex)
    }

    @Test
    fun `小说进度与书签独立持久化`() {
        val (state, store) = state()
        state.novel.progressMap = mapOf(
            "https://book/1" to NovelProgress(chapterIndex = 3, chapterUrl = "c4", chapterName = "第4章", percent = 42),
        )
        state.novel.bookmarks = listOf(
            Bookmark(
                id = "n1", mangaId = "https://book/1", mangaTitle = "书一",
                chapterId = "c4", chapterName = "第4章", page = 42,
            ),
        )
        state.novel.persistProgress()
        state.novel.persistBookmarks()

        val reloaded = NovelSession().apply { loadFrom(store) }
        assertEquals(3, reloaded.progressMap["https://book/1"]?.chapterIndex)
        assertEquals(42, reloaded.progressMap["https://book/1"]?.percent)
        assertEquals(listOf("n1"), reloaded.bookmarks.map { it.id })
    }

    @Test
    fun `重启后 AppState 的小说书架仍按类型过滤`() {
        val (_, store) = state()
        store.addToShelf(
            com.zycomic.app.storage.ShelfItem(mangaId = "c1", title = "漫画", source = "manwa"),
        )
        store.addToShelf(
            com.zycomic.app.storage.ShelfItem(mangaId = "n1", title = "小说", source = "novel"),
        )
        val restart = AppState(store)
        assertEquals(listOf("n1"), restart.novel.shelfItems.map { it.mangaId })
        assertEquals(listOf("c1"), restart.shelfItems.map { it.mangaId })
    }
}
