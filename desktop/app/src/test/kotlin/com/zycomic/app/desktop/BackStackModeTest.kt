package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 两个模式的返回栈必须互不影响。 */
class BackStackModeTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-back").resolve("library.db")))

    @Test
    fun `漫画里返回只回漫画上一页`() {
        val state = newState()
        state.go(Screen.Shelf)
        assertTrue(state.canGoBack)
        state.back()
        assertEquals(Screen.Browse, state.screen)
        assertFalse(state.canGoBack)
    }

    @Test
    fun `切到小说后返回不会跳回漫画`() {
        val state = newState()
        state.go(Screen.Shelf)
        state.switchAppMode(AppMode.NOVEL)
        assertIs<Screen.NovelBrowse>(state.screen)
        assertFalse(state.canGoBack)
        state.back()
        assertIs<Screen.NovelBrowse>(state.screen)
    }

    @Test
    fun `切回漫画仍能回到漫画上次页面`() {
        val state = newState()
        state.go(Screen.Shelf)
        state.switchAppMode(AppMode.NOVEL)
        state.switchAppMode(AppMode.COMIC)
        assertEquals(Screen.Shelf, state.screen)
        state.back()
        assertEquals(Screen.Browse, state.screen)
    }

    @Test
    fun `小说里返回只回小说上一页`() {
        val state = newState()
        state.switchAppMode(AppMode.NOVEL)
        val info = com.zycomic.app.novel.NovelInfo(url = "https://example/9", title = "书")
        state.go(Screen.NovelDetail(info))
        assertTrue(state.canGoBack)
        state.back()
        assertIs<Screen.NovelBrowse>(state.screen)
    }

    @Test
    fun `小说模式点击书架历史设置不会被切回漫画`() {
        val state = newState()
        state.switchAppMode(AppMode.NOVEL)
        state.root(Screen.Shelf)
        assertEquals(AppMode.NOVEL, state.appMode)
        state.root(Screen.History)
        assertEquals(AppMode.NOVEL, state.appMode)
        state.root(Screen.Settings)
        assertEquals(AppMode.NOVEL, state.appMode)
    }

    @Test
    fun `漫画模式点击书架也保持漫画`() {
        val state = newState()
        state.root(Screen.Shelf)
        assertEquals(AppMode.COMIC, state.appMode)
    }

    @Test
    fun `漫画里打开小说详情会切到小说模式`() {
        val state = newState()
        val info = com.zycomic.app.novel.NovelInfo(url = "https://example/7", title = "书")
        state.go(Screen.NovelDetail(info))
        assertEquals(AppMode.NOVEL, state.appMode)
    }
}