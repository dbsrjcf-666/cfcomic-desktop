package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 书架「隐藏」（隐身）：隐藏的书仍在书架原位，但没解锁就不显示书名与封面；
 * 口令用本机密钥加密落库，重启后重新上锁。
 */
class ShelfHideTest {

    private val key = ByteArray(32) { 7 }

    private fun newState(store: LibraryStore): AppState = AppState(store, secretKeyProvider = { key })

    private fun storeWith(vararg items: ShelfItem): LibraryStore {
        val store = LibraryStore(Files.createTempDirectory("zy-hide").resolve("library.db"))
        items.forEach { store.addToShelf(it) }
        return store
    }

    @Test
    fun `隐藏后未解锁时遮住，解锁后恢复、上锁又遮住`() {
        val state = newState(storeWith(ShelfItem(mangaId = "m1", title = "收藏的作品", onShelf = true)))

        assertEquals("口令至少 4 位", state.setShelfHidePassword("12"))
        assertFalse(state.hasShelfHidePassword, "太短的口令不该生效")
        assertNull(state.setShelfHidePassword("1234"))
        assertTrue(state.hasShelfHidePassword)

        state.hideShelfItems(listOf("m1"))
        assertTrue(state.isShelfHidden("m1"))
        assertTrue(state.isShelfMasked("m1"), "还没解锁时必须遮住")
        assertEquals(1, state.hiddenShelfCount)
        assertEquals(setOf("m1"), state.maskedShelfIds)

        assertEquals("口令不对", state.unlockShelfHide("9999"))
        assertTrue(state.isShelfMasked("m1"), "错口令不解锁")

        assertNull(state.unlockShelfHide("1234"))
        assertFalse(state.isShelfMasked("m1"), "解锁后应显示真名")
        assertEquals(emptySet(), state.maskedShelfIds)

        state.lockShelfHide()
        assertTrue(state.isShelfMasked("m1"))
        assertEquals(setOf("m1"), state.maskedShelfIds)
    }

    @Test
    fun `隐藏与口令落库，重启后自动重新上锁`() {
        val dir = Files.createTempDirectory("zy-hide-persist")
        val store = LibraryStore(dir.resolve("library.db"))
        store.addToShelf(ShelfItem(mangaId = "m1", title = "收藏的作品", onShelf = true))

        val first = newState(store)
        first.setShelfHidePassword("abcd")
        first.hideShelfItems(listOf("m1"))
        assertNull(first.unlockShelfHide("abcd"))
        assertFalse(first.isShelfMasked("m1"))

        val restart = newState(LibraryStore(dir.resolve("library.db")))
        assertTrue(restart.hasShelfHidePassword, "口令要落库")
        assertTrue(restart.isShelfHidden("m1"), "隐藏标记要落库")
        assertTrue(restart.isShelfMasked("m1"), "重启后应自动上锁")
        assertNull(restart.unlockShelfHide("abcd"))
    }

    @Test
    fun `修改口令要先给原口令`() {
        val state = newState(storeWith(ShelfItem(mangaId = "m1", title = "书", onShelf = true)))
        assertNull(state.setShelfHidePassword("abcd"))

        assertEquals("原口令不对", state.setShelfHidePassword("efgh", old = "nope"))
        assertEquals("口令不对", state.unlockShelfHide("efgh"), "改失败了，新口令不该生效")

        assertNull(state.setShelfHidePassword("efgh", old = "abcd"))
        assertEquals("口令不对", state.unlockShelfHide("abcd"))
        assertNull(state.unlockShelfHide("efgh"))
    }

    @Test
    fun `清除口令会一并取消全部隐藏`() {
        val state = newState(storeWith(ShelfItem(mangaId = "m1", title = "书", onShelf = true)))
        state.setShelfHidePassword("abcd")
        state.hideShelfItems(listOf("m1"))

        assertEquals("原口令不对", state.clearShelfHidePassword("wrong"))
        assertTrue(state.isShelfHidden("m1"), "口令不对不该清掉")

        assertNull(state.clearShelfHidePassword("abcd"))
        assertFalse(state.hasShelfHidePassword)
        assertEquals(0, state.hiddenShelfCount)
        assertFalse(state.isShelfMasked("m1"), "没有口令保护了，就不该再遮着")
    }

    @Test
    fun `移出书架会清掉隐藏标记`() {
        val state = newState(storeWith(ShelfItem(mangaId = "m1", title = "书", onShelf = true)))
        state.setShelfHidePassword("abcd")
        state.hideShelfItems(listOf("m1"))

        state.removeFromShelf("m1")

        assertFalse(state.isShelfHidden("m1"), "移出书架后不该还留着隐藏标记")
        assertEquals(0, state.hiddenShelfCount)
    }

    @Test
    fun `右键继续阅读：有进度就直接开阅读器`() = runBlocking {
        val item = ShelfItem(
            mangaId = "m1",
            title = "书",
            source = "manwa",
            lastChapterId = "c1",
            lastChapterName = "第1话",
            lastPage = 2,
            lastPageTotal = 10,
            onShelf = true,
        )
        val state = newState(storeWith(item))
        // 10 页，这样 lastPage=2 落在有效范围内
        state.pagesForTest = {
            SourceChapterPages(urls = (1..10).map { "https://cdn.example/static/upload3/$it.jpg" })
        }

        state.resumeHistoryItem(item)

        val reader = state.screen as Screen.Reader
        assertEquals("c1", reader.chapterId)
        assertEquals(2, reader.startPage, "应停在上次的页")
    }

    @Test
    fun `右键继续阅读：没有进度就提示并去详情页`() = runBlocking {
        val item = ShelfItem(mangaId = "m2", title = "书二", source = "manwa", onShelf = true)
        val state = newState(storeWith(item))

        state.resumeHistoryItem(item)

        assertTrue(state.notice.contains("还没有阅读进度"), "notice=${state.notice}")
        assertTrue(state.screen is Screen.Detail)
    }

    @Test
    fun `列表滚动位置会记住`() {
        val state = newState(storeWith())
        assertEquals(0, state.scrollIndexOf("browse"))
        state.rememberScrollIndex("browse", 42)
        assertEquals(42, state.scrollIndexOf("browse"))
        assertEquals(0, state.scrollIndexOf("shelf"), "不同 key 互不影响")
    }

    @Test
    fun `命令面板搜书会过滤隐藏条目`() {
        val shelf = listOf(
            ShelfItem(mangaId = "a", title = "赛博英雄传", onShelf = true),
            ShelfItem(mangaId = "b", title = "赛博剑仙", onShelf = true),
            ShelfItem(mangaId = "c", title = "别的书", onShelf = true),
        )
        val hits = com.zycomic.app.desktop.ui.paletteBookHit(shelf, "赛博", hidden = setOf("a"))
        assertEquals(listOf("b"), hits.map { it.mangaId }, "被隐藏的不能出现在命令面板里")
        assertTrue(com.zycomic.app.desktop.ui.paletteBookHit(shelf, "  ", hidden = emptySet()).isEmpty(), "空关键词不给结果")
    }

    @Test
    fun `锁着时取消隐藏要先输口令，解锁后才能取消`() {
        val state = newState(storeWith(ShelfItem(mangaId = "m1", title = "书", onShelf = true)))
        state.setShelfHidePassword("abcd")
        state.hideShelfItems(listOf("m1"))
        assertTrue(state.isShelfMasked("m1"))

        // 还锁着：点取消隐藏只弹口令框，不能直接露出来
        state.requestUnhideShelfItems(listOf("m1"))
        assertTrue(state.shelfHideUnlockPrompt, "应当弹出口令框")
        assertTrue(state.isShelfHidden("m1"), "还没输口令，不该取消隐藏")
        state.dismissShelfHideUnlock()

        state.unlockShelfHide("abcd")
        state.requestUnhideShelfItems(listOf("m1"))
        assertFalse(state.isShelfHidden("m1"), "解锁后取消隐藏应当生效")
        assertFalse(state.shelfHideUnlockPrompt)
    }

    @Test
    fun `浏览页隐藏会先把书加进书架再隐藏`() {
        val state = newState(storeWith())
        state.setShelfHidePassword("abcd")
        val manga = com.zycomic.app.data.dto.Manga(
            id = "x1",
            name = "浏览里的书",
            picx = "https://cdn.example/media/albums/1.jpg",
        )

        state.requestHideManga(manga)

        assertTrue(state.isOnShelf("x1"), "隐藏后要在书架里能看到它（占位）")
        assertTrue(state.isShelfHidden("x1"))
        assertTrue(state.isShelfMasked("x1"))
    }

    @Test
    fun `批量隐藏与取消隐藏`() {
        val state = newState(
            storeWith(
                ShelfItem(mangaId = "m1", title = "书一", onShelf = true),
                ShelfItem(mangaId = "m2", title = "书二", onShelf = true),
                ShelfItem(mangaId = "m3", title = "书三", onShelf = true),
            ),
        )
        state.setShelfHidePassword("abcd")

        state.hideShelfItems(listOf("m1", "m2"))
        assertEquals(2, state.hiddenShelfCount)
        assertTrue(state.isShelfMasked("m1") && state.isShelfMasked("m2"))
        assertFalse(state.isShelfMasked("m3"))

        state.unhideShelfItems(listOf("m1"))
        assertEquals(1, state.hiddenShelfCount)
        assertNotNull(state.maskedShelfIds.singleOrNull(), "只剩 m2 还被遮住")
    }
}
