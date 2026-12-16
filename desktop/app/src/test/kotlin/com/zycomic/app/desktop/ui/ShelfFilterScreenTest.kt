package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.download.ChapterMeta
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/** 书架筛选面板新增的阅读/下载筛选界面行为。 */
@OptIn(ExperimentalTestApi::class)
class ShelfFilterScreenTest {

    private val key = ByteArray(32) { 7 }

    private fun newState(
        items: List<ShelfItem>,
        downloadDir: Path? = null,
    ): AppState {
        val dir = Files.createTempDirectory("zy-shelf-filter")
        val store = LibraryStore(dir.resolve("library.db"))
        items.forEach { store.addToShelf(it) }
        val downloads = DownloadStore(downloadDir ?: dir.resolve("downloads"))
        return AppState(store, downloadStore = downloads, secretKeyProvider = { key })
    }

    private fun seedDownloaded(downloadDir: Path, mangaId: String, chapterId: String) {
        val downloads = DownloadStore(downloadDir)
        downloads.writeMeta(
            ChapterMeta(mangaId = mangaId, chapterId = chapterId, pageCount = 1, bytes = 4),
        )
        downloads.writePage(mangaId, chapterId, 0, byteArrayOf(1, 2, 3, 4))
    }

    @Test
    fun `筛选面板显示新增的阅读与下载筛选控件`() = runComposeUiTest {
        val state = newState(
            listOf(ShelfItem(mangaId = "1", title = "收藏的作品", source = "manwa", onShelf = true)),
        )

        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithTag("shelf-filter-read-all").assertIsDisplayed()
        onNodeWithTag("shelf-filter-read-unread").assertIsDisplayed()
        onNodeWithTag("shelf-filter-read-read").assertIsDisplayed()
        onNodeWithTag("shelf-filter-download-all").assertIsDisplayed()
        onNodeWithTag("shelf-filter-download-downloaded").assertIsDisplayed()
        onNodeWithTag("shelf-filter-download-not-downloaded").assertIsDisplayed()
        onNodeWithTag("shelf-only-downloaded").assertIsDisplayed()
    }

    @Test
    fun `点击未读已读筛选后书架条目变化`() = runComposeUiTest {
        val state = newState(
            listOf(
                ShelfItem(mangaId = "1", title = "已读作品", source = "manwa", onShelf = true, lastChapterId = "c1"),
                ShelfItem(mangaId = "2", title = "未读作品", source = "manwa", onShelf = true),
            ),
        )

        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        // 默认全部显示，行为与改动前一致
        onNodeWithText("已读作品").assertIsDisplayed()
        onNodeWithText("未读作品").assertIsDisplayed()
        onNodeWithText("书架 · 2 本").assertIsDisplayed()

        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithTag("shelf-filter-read-unread").performClick()
        waitForIdle()
        onNodeWithText("未读作品").assertIsDisplayed()
        onNodeWithText("已读作品").assertDoesNotExist()
        onNodeWithText("书架 · 1 本").assertIsDisplayed()

        onNodeWithTag("shelf-filter-read-read").performClick()
        waitForIdle()
        onNodeWithText("已读作品").assertIsDisplayed()
        onNodeWithText("未读作品").assertDoesNotExist()

        onNodeWithTag("shelf-filter-read-all").performClick()
        waitForIdle()
        onNodeWithText("已读作品").assertIsDisplayed()
        onNodeWithText("未读作品").assertIsDisplayed()
    }

    @Test
    fun `点击下载筛选只显示对应作品`() = runComposeUiTest {
        val downloadDir = Files.createTempDirectory("zy-shelf-filter-dl")
        seedDownloaded(downloadDir, mangaId = "2", chapterId = "c1")
        val state = newState(
            items = listOf(
                ShelfItem(mangaId = "1", title = "未下载作品", source = "manwa", onShelf = true),
                ShelfItem(mangaId = "2", title = "已下载作品", source = "manwa", onShelf = true),
            ),
            downloadDir = downloadDir,
        )

        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithText("筛选").performClick()
        waitForIdle()

        // 已下载集合在 IO 协程里扫盘，等它回来再断言
        onNodeWithTag("shelf-filter-download-downloaded").performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("已下载作品").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("未下载作品").assertDoesNotExist()

        onNodeWithTag("shelf-filter-download-not-downloaded").performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("未下载作品").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("已下载作品").assertDoesNotExist()

        onNodeWithTag("shelf-filter-download-all").performClick()
        waitForIdle()
        onNodeWithTag("shelf-only-downloaded").performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("已下载作品").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("未下载作品").assertDoesNotExist()
    }

    @Test
    fun `显式失效后已下载筛选结果随之刷新`() = runComposeUiTest {
        val downloadDir = Files.createTempDirectory("zy-shelf-filter-refresh")
        seedDownloaded(downloadDir, mangaId = "2", chapterId = "c1")
        val state = newState(
            items = listOf(
                ShelfItem(mangaId = "2", title = "已下载作品", source = "manwa", onShelf = true),
            ),
            downloadDir = downloadDir,
        )

        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithTag("shelf-filter-download-downloaded").performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("已下载作品").fetchSemanticsNodes().isNotEmpty()
        }

        // 磁盘删除已下载章节（tasks 列表不变）后靠显式失效信号刷新，不重新挂载也要生效
        DownloadStore(downloadDir).removeChapter("2", "c1")
        state.invalidateDownloads()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("已下载作品").fetchSemanticsNodes().isEmpty()
        }
        onNodeWithText("没有符合条件的漫画").assertIsDisplayed()
    }

    @Test
    fun `重新进入书架会重新扫盘`() = runComposeUiTest {
        val downloadDir = Files.createTempDirectory("zy-shelf-filter-remount")
        seedDownloaded(downloadDir, mangaId = "2", chapterId = "c1")
        val state = newState(
            items = listOf(
                ShelfItem(mangaId = "1", title = "未下载作品", source = "manwa", onShelf = true),
                ShelfItem(mangaId = "2", title = "已下载作品", source = "manwa", onShelf = true),
            ),
            downloadDir = downloadDir,
        )

        var mounted by mutableStateOf(true)
        setContent { if (mounted) MaterialTheme { ShelfScreen(state = state, onResume = {}) } }
        waitForIdle()

        // 切到别的页时从磁盘删掉已下载章节，再回到书架（卸载后重新挂载）
        DownloadStore(downloadDir).removeChapter("2", "c1")
        mounted = false
        waitForIdle()
        mounted = true
        waitForIdle()

        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithTag("shelf-filter-download-downloaded").performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("没有符合条件的漫画").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("已下载作品").assertDoesNotExist()
    }

    @Test
    fun `筛选无结果时显示符合条件空态文案`() = runComposeUiTest {
        val state = newState(
            listOf(ShelfItem(mangaId = "1", title = "未读作品", source = "manwa", onShelf = true)),
        )

        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithText("筛选").performClick()
        waitForIdle()
        onNodeWithTag("shelf-filter-read-read").performClick()
        waitForIdle()

        onNodeWithText("没有符合条件的漫画").assertIsDisplayed()
        onNodeWithText("书架里还没有漫画").assertDoesNotExist()
    }
}
