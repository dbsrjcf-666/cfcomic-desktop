package com.zycomic.app.desktop

import com.zycomic.app.novel.NovelChapter
import com.zycomic.app.novel.NovelInfo
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 小说动作从 AppState 搬进 [NovelSession] 之后的行为回归。
 *
 * 都通过 `state.novel.*` 调用，验证会话既拿到了状态，也能通过宿主回调
 * （提示、错误、书架刷新）作用到壳层。
 */
class NovelSessionActionsTest {

    private fun setup(): Pair<AppState, LibraryStore> {
        val dir = Files.createTempDirectory("zy-novel-actions")
        val store = LibraryStore(dir.resolve("library.db"))
        return AppState(store) to store
    }

    private fun info(url: String = "https://book/1") =
        NovelInfo(url = url, title = "书一", author = "作者")

    @Test
    fun `导入书源会拒绝同名`() {
        val (state, _) = setup()
        val existing = state.novel.rules.first()
        val error = state.novel.addNovelRule("""{"name":"${existing.name}","baseUrls":["https://a.example"]}""")
        assertNotNull(error)
        assertTrue(error!!.contains("已存在同名书源"))
    }

    @Test
    fun `导入新书源后落盘并能读回`() {
        val (state, store) = setup()
        val before = state.novel.rules.size
        assertNull(state.novel.addNovelRule("""{"name":"我的源","baseUrls":["https://b.example"]}"""))
        assertEquals(before + 1, state.novel.rules.size)

        val reloaded = NovelSession().apply { loadFrom(store) }
        assertTrue(reloaded.rules.any { it.name == "我的源" })
    }

    @Test
    fun `加书签与取消书签都会写库并提示`() {
        val (state, _) = setup()
        val chapter = NovelChapter(title = "第1章", url = "https://book/1/c1")
        val reader = Screen.NovelReader(info(), listOf(chapter), 0)

        assertTrue(state.novel.toggleNovelBookmark(reader))
        assertEquals(1, state.novel.bookmarks.size)
        assertTrue(state.notice.contains("已加小说书签"))

        val saved = state.novel.novelBookmarkFor("https://book/1", chapter.url)
        assertNotNull(saved)
        state.novel.updateNovelBookmarkNote(saved!!.id, "笔记")
        assertEquals("笔记", state.novel.bookmarks.single().note)

        assertFalse(state.novel.toggleNovelBookmark(reader))
        assertEquals(0, state.novel.bookmarks.size)
        assertTrue(state.notice.contains("已取消小说书签"))
    }

    @Test
    fun `保存阅读比例会写进进度表`() {
        val (state, _) = setup()
        state.novel.info = info()
        state.novel.chapters = listOf(NovelChapter(title = "第1章", url = "https://book/1/c1"))
        state.novel.chapterIndex = 0

        state.novel.saveNovelFraction(0.5f)

        assertEquals(50, state.novel.progressMap["https://book/1"]?.percent)
        assertEquals("第1章", state.novel.progressMap["https://book/1"]?.chapterName)
    }

    @Test
    fun `切换小说模式会进入小说页`() {
        val (state, _) = setup()
        state.switchAppMode(AppMode.NOVEL)
        assertEquals(AppMode.NOVEL, state.appMode)
        assertTrue(
            state.screen is Screen.NovelBrowse || state.screen is Screen.NovelShelf ||
                state.screen is Screen.NovelHistory || state.screen is Screen.NovelCache,
        )

        state.switchAppMode(AppMode.COMIC)
        assertEquals(AppMode.COMIC, state.appMode)
        assertFalse(
            state.screen is Screen.NovelBrowse || state.screen is Screen.NovelShelf ||
                state.screen is Screen.NovelHistory || state.screen is Screen.NovelCache,
        )
    }

    @Test
    fun `移出小说书架后重启不再出现`() {
        val (_, store) = setup()
        store.addToShelf(ShelfItem(mangaId = "https://book/1", title = "书一", source = "novel"))

        val restart = AppState(store)
        assertTrue(restart.novel.shelfItems.any { it.mangaId == "https://book/1" })

        restart.novel.removeNovelFromShelf("https://book/1")
        assertTrue(restart.novel.shelfItems.none { it.mangaId == "https://book/1" })
        assertTrue(restart.notice.contains("已移出小说书架"))
    }
}
