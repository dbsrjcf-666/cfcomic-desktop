package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Manga
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 全局搜索跨源跳转。
 *
 * 回归：在 JM 里用全局搜索，点一条漫蛙的结果，详情/章节会拿漫蛙的 id 去打 JM 接口，
 * 看起来就是「跳到了别的源」。原因是 `currentSourceApi` 只认 `source`，忽略了
 * `overrideSource`。
 */
class GlobalSearchCrossSourceTest {

    private fun state(): AppState {
        val dir = Files.createTempDirectory("zy-cross")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `当前接口跟随来源覆盖`() {
        val state = state()
        state.link.selected = ContentSource.JM
        assertEquals(ContentSource.JM, state.currentSourceIdForTest())
        state.overrideSourceForTest(ContentSource.MANWA)
        assertEquals(ContentSource.MANWA, state.currentSourceIdForTest())
    }

    @Test
    fun `打开别源的结果后详情走那一个源`() = runBlocking {
        val state = state()
        state.link.selected = ContentSource.JM
        // 本地源不需要联网，用它来模拟「点了一条别的源的结果」
        val manga = Manga(id = "local-1", name = "本地作品")
        state.openGlobalHit(SearchHit(manga, ContentSource.LOCAL))

        assertEquals(ContentSource.LOCAL, state.overrideValueForTest())
        assertTrue(state.screen is Screen.Detail)
        assertEquals(ContentSource.LOCAL, state.currentSourceIdForTest())
    }

    @Test
    fun `回到列表页时来源覆盖失效`() {
        val state = state()
        state.link.selected = ContentSource.JM
        state.go(Screen.Detail(Manga(id = "m1", name = "作品")))
        state.overrideSourceForTest(ContentSource.MANWA)

        state.back()
        assertNull(state.overrideValueForTest())
        assertEquals(ContentSource.JM, state.currentSourceIdForTest(), "回到列表后必须用回当前源")

        state.overrideSourceForTest(ContentSource.MANWA)
        state.root(Screen.Browse)
        assertNull(state.overrideValueForTest())
    }
}
