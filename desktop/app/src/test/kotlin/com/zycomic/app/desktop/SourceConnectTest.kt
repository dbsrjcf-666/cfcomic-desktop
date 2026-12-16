package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 阶段 D：每个源自己实现 `connect()`，`bootstrap()` 不再按源分支。
 */
class SourceConnectTest {

    private fun state(): AppState {
        val dir = Files.createTempDirectory("zy-connect")
        return AppState(LibraryStore(dir.resolve("library.db")))
    }

    @Test
    fun `五个源都实现了 connect`() {
        val state = state()
        ContentSource.entries.forEach { target ->
            val api = state.apiForTest(target)
            assertEquals(target, api.id)
        }
    }

    @Test
    fun `本地源由 LocalSourceApi 连接`() = runBlocking {
        val state = state()
        state.switchSource(ContentSource.LOCAL)
        assertTrue(state.isBooted, "本地源不需要网络也应直接进入主界面")
        assertTrue(state.error.orEmpty().contains("还没有选择本地目录"), "没设目录时要给出提示：${state.error}")
    }

    @Test
    fun `插件源由 PluginSourceApi 连接`() = runBlocking {
        val state = state()
        state.switchSource(ContentSource.PLUGIN)
        // 有没有装插件取决于机器：没插件时报错进主界面，有插件时直接列出，两者都必须 booted
        assertTrue(state.isBooted)
        if (state.activePlugin == null) {
            assertTrue(state.error.orEmpty().contains("没有可用的插件源"), "没有插件时要给出提示：${state.error}")
        }
    }

    @Test
    fun `本地源刷新走 refreshOffline 而不是网络`() = runBlocking {
        val state = state()
        state.switchSource(ContentSource.LOCAL)
        state.error = null
        state.refreshBrowse()
        // 走的是重新扫描（目录为空 → 列表为空），不应产生网络错误
        assertTrue(state.rank.isEmpty())
    }

    @Test
    fun `本地漫画不支持下载`() = runBlocking {
        val state = state()
        state.switchSource(ContentSource.LOCAL)
        val manga = com.zycomic.app.data.dto.Manga(id = "local-1", name = "本地")
        state.downloadChapter(manga, com.zycomic.app.data.dto.Chapter(id = "c1", name = "第1话"))
        assertTrue(state.error.orEmpty().contains("本地漫画不需要下载"))
    }
}
