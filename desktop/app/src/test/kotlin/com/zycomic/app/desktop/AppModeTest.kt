package com.zycomic.app.desktop

import com.zycomic.app.novel.NovelChapter
import com.zycomic.app.novel.NovelInfo
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Comic / Novel 模式切换：各自记住最后所在页面。 */
class AppModeTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-mode").resolve("library.db")))

    @Test
    fun `默认漫画模式`() {
        assertEquals(AppMode.COMIC, newState().appMode)
    }

    @Test
    fun `切到小说再切回漫画会回到各自最后页面`() {
        val state = newState()
        state.go(Screen.Shelf)
        state.switchAppMode(AppMode.NOVEL)
        assertIs<Screen.NovelBrowse>(state.screen)

        state.switchAppMode(AppMode.COMIC)
        assertEquals(Screen.Shelf, state.screen)
    }

    @Test
    fun `小说详情也会被记住`() {
        val state = newState()
        val info = NovelInfo(url = "https://example/1", title = "测试小说")
        state.switchAppMode(AppMode.NOVEL)
        state.go(Screen.NovelDetail(info))
        state.switchAppMode(AppMode.COMIC)
        assertEquals(Screen.Browse, state.screen)
        state.switchAppMode(AppMode.NOVEL)
        assertIs<Screen.NovelDetail>(state.screen)
    }

    @Test
    fun `没有正文缓存时不会进阅读器`() {
        val state = newState()
        val info = NovelInfo(url = "https://example/2", title = "书")
        val chapters = listOf(NovelChapter("第1章", "https://example/2/1"))
        state.go(Screen.NovelReader(info, chapters, 0))
        state.switchAppMode(AppMode.COMIC)
        state.switchAppMode(AppMode.NOVEL)
        assertIs<Screen.NovelBrowse>(state.screen)
    }
}