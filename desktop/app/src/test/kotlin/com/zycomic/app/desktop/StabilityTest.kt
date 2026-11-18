package com.zycomic.app.desktop

import com.zycomic.app.novel.NovelCache
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.download.QueuedTask
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 稳定性加固：数据库每日备份、小说缓存原子写入。 */
class StabilityTest {

    @Test
    fun `再次打开数据库会生成备份`() {
        val dir = Files.createTempDirectory("zy-backup")
        val db = dir.resolve("library.db")
        LibraryStore(db).addToShelf(ShelfItem(mangaId = "m-1", title = "备份测试", onShelf = true))
        // 第二次打开：库已存在且大于 4KB，应触发每日备份
        LibraryStore(db)
        val backupDir = dir.resolve("backup")
        assertTrue(Files.isDirectory(backupDir), "没有创建 backup 目录")
        val backups = Files.list(backupDir).use { stream ->
            stream.toList().filter { it.fileName.toString().startsWith("library-") }
        }
        assertTrue(backups.isNotEmpty(), "没有生成备份文件")
    }

    @Test
    fun `小说缓存写入可读回且不留临时文件`() {
        val bookUrl = "test://cfcomic-atomic-" + System.nanoTime()
        try {
            assertTrue(NovelCache.writeChapter(bookUrl, 7, "第七章正文"))
            assertEquals("第七章正文", NovelCache.readChapter(bookUrl, 7))
            assertTrue(7 in NovelCache.cachedIndexes(bookUrl))
            val dir = Files.list(NovelCache.directoryOf(bookUrl)).use { it.toList() }
            assertFalse(
                dir.any { it.fileName.toString().endsWith(".tmp") },
                "残留了 .tmp 临时文件：$dir",
            )
        } finally {
            runCatching { NovelCache.clearBook(bookUrl) }
        }
    }
    @Test
    fun `下载队列能持久化并读回`() {
        val root = Files.createTempDirectory("zy-dl-queue")
        val store = DownloadStore(root)
        store.saveQueue(
            listOf(
                QueuedTask(
                    mangaId = "m-1",
                    mangaTitle = "测试漫画",
                    chapterId = "c-1",
                    chapterName = "第1话",
                    pages = listOf("https://a/1.webp", "https://a/2.webp"),
                    attempts = 1,
                ),
            ),
        )
        val back = store.loadQueue()
        assertEquals(1, back.size)
        assertEquals("测试漫画", back[0].mangaTitle)
        assertEquals(listOf("https://a/1.webp", "https://a/2.webp"), back[0].pages)
        assertEquals(1, back[0].attempts)
        assertFalse(Files.exists(root.resolve("queue.json.tmp")), "queue.json.tmp 没清理")
    }
}