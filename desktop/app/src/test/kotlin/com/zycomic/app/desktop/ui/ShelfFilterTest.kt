package com.zycomic.app.desktop.ui

import com.zycomic.app.download.ChapterMeta
import com.zycomic.app.storage.ShelfItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 书架智能筛选的纯函数单测：未读/已读、已下载、组合条件与空列表。 */
class ShelfFilterTest {

    private fun item(
        id: String,
        title: String = "作品$id",
        author: String = "",
        source: String = "manwa",
        lastReadAt: Long = 0,
        lastChapterId: String = "",
        lastPage: Int = 0,
        lastPageTotal: Int = 0,
    ) = ShelfItem(
        mangaId = id,
        title = title,
        author = author,
        source = source,
        onShelf = true,
        lastReadAt = lastReadAt,
        lastChapterId = lastChapterId,
        lastPage = lastPage,
        lastPageTotal = lastPageTotal,
    )

    @Test
    fun `已读判定覆盖各个边界`() {
        assertTrue(isShelfItemRead(item("1", lastChapterId = "c1")), "有 lastChapterId 即已读")
        assertTrue(isShelfItemRead(item("2", lastReadAt = 1L)), "有阅读时间即已读")
        assertTrue(
            isShelfItemRead(item("3", lastPage = 9, lastPageTotal = 10)),
            "0 基页码读到最后一页（第 10 页 = 索引 9）即已读",
        )
        assertTrue(
            isShelfItemRead(item("3b", lastPage = 0, lastPageTotal = 1)),
            "单页章节读完第 1 页即已读",
        )
        assertFalse(
            isShelfItemRead(item("4", lastPage = 8, lastPageTotal = 10)),
            "没读到末页不算已读",
        )
        assertFalse(
            isShelfItemRead(item("4b", lastPage = 0, lastPageTotal = 2)),
            "两页章节只读到第 1 页不算已读",
        )
        assertFalse(isShelfItemRead(item("5")), "全空算未读")
        assertTrue(
            isShelfItemRead(item("6"), readChapterIds = setOf("c9")),
            "有已读章节标记也算已读",
        )
        assertFalse(
            isShelfItemRead(item("7"), readChapterIds = emptySet()),
            "空已读集合不算已读",
        )
    }

    @Test
    fun `已下载章节元信息聚合为漫画 id 集合`() {
        val metas = listOf(
            ChapterMeta(mangaId = "m1", chapterId = "c1"),
            ChapterMeta(mangaId = "m1", chapterId = "c2"),
            ChapterMeta(mangaId = "m2", chapterId = "c3"),
            ChapterMeta(mangaId = "", chapterId = "c4"),
        )
        assertEquals(setOf("m1", "m2"), downloadedMangaIdsOf(metas))
        assertEquals(emptySet(), downloadedMangaIdsOf(emptyList()))
    }

    @Test
    fun `按未读已读筛选书架`() {
        val items = listOf(
            item("1", lastChapterId = "c1"),
            item("2"),
            item("3", lastReadAt = 5L),
            item("4", lastPage = 19, lastPageTotal = 20),
        )
        val unread = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.UNREAD,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("2"), unread.map { it.mangaId })

        val read = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.READ,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("1", "3", "4"), read.map { it.mangaId })

        val withChapterRead = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.READ,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = emptySet(),
            chapterReadMap = mapOf("2" to setOf("c1")),
        )
        assertTrue(withChapterRead.any { it.mangaId == "2" }, "chapterReadMap 可作为已读补充依据")
    }

    @Test
    fun `按下载状态与仅显示已下载筛选书架`() {
        val items = listOf(item("1"), item("2"), item("3"))
        val downloaded = setOf("1", "3")

        val downloadedOnly = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.DOWNLOADED,
            onlyDownloaded = false,
            downloadedMangaIds = downloaded,
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("1", "3"), downloadedOnly.map { it.mangaId })

        val notDownloaded = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.NOT_DOWNLOADED,
            onlyDownloaded = false,
            downloadedMangaIds = downloaded,
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("2"), notDownloaded.map { it.mangaId })

        val onlyDownloadedFlag = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = true,
            downloadedMangaIds = downloaded,
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("1", "3"), onlyDownloadedFlag.map { it.mangaId }, "仅显示已下载等价于要求已下载")

        val contradiction = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.NOT_DOWNLOADED,
            onlyDownloaded = true,
            downloadedMangaIds = downloaded,
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertTrue(contradiction.isEmpty(), "未下载 + 仅显示已下载应无结果")
    }

    @Test
    fun `与关键词来源只看更新和阅读下载组合筛选`() {
        val items = listOf(
            item("1", title = "海贼王", author = "尾田", source = "manwa", lastChapterId = "c1"),
            item("2", title = "海贼王外传", source = "jm"),
            item("3", title = "火影忍者", source = "manwa"),
            item("4", title = "海贼王小说", source = "novel", lastChapterId = "c1"),
        )
        val result = filterShelfItems(
            items = items,
            keyword = "海贼",
            onlyUpdated = true,
            updatedMangaIds = setOf("1", "2", "4"),
            sourceFilter = "manwa",
            readFilter = ShelfReadFilter.READ,
            downloadFilter = ShelfDownloadFilter.DOWNLOADED,
            onlyDownloaded = true,
            downloadedMangaIds = setOf("1", "3"),
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("1"), result.map { it.mangaId })

        val novelSource = filterShelfItems(
            items = items,
            keyword = "海贼",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = "novel",
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(listOf("4"), novelSource.map { it.mangaId })
    }

    @Test
    fun `被隐藏的书不能被关键词搜出来`() {
        val items = listOf(item("1", title = "秘密的作品"))
        val hit = filterShelfItems(
            items = items,
            keyword = "秘密",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = setOf("1"),
            chapterReadMap = emptyMap(),
        )
        assertTrue(hit.isEmpty(), "隐藏条目仍需保持遮罩语义")

        val noKeyword = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = setOf("1"),
            chapterReadMap = emptyMap(),
        )
        assertEquals(1, noKeyword.size, "不输入关键词时隐藏条目照常留在列表里")
    }

    @Test
    fun `空列表与默认筛选保持原样`() {
        val empty = filterShelfItems(
            items = emptyList(),
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertTrue(empty.isEmpty())

        val items = listOf(item("1"), item("2"))
        val all = filterShelfItems(
            items = items,
            keyword = "",
            onlyUpdated = false,
            updatedMangaIds = emptySet(),
            sourceFilter = null,
            readFilter = ShelfReadFilter.ALL,
            downloadFilter = ShelfDownloadFilter.ALL,
            onlyDownloaded = false,
            downloadedMangaIds = emptySet(),
            maskedIds = emptySet(),
            chapterReadMap = emptyMap(),
        )
        assertEquals(items, all, "默认全部筛选不改变书架内容")
    }

    @Test
    fun `筛选生效判定包含新三组条件`() {
        assertFalse(
            isShelfFilterActive(
                keyword = "",
                onlyUpdated = false,
                sourceFilter = null,
                readFilter = ShelfReadFilter.ALL,
                downloadFilter = ShelfDownloadFilter.ALL,
                onlyDownloaded = false,
            ),
        )
        assertTrue(
            isShelfFilterActive(
                keyword = "",
                onlyUpdated = false,
                sourceFilter = null,
                readFilter = ShelfReadFilter.UNREAD,
                downloadFilter = ShelfDownloadFilter.ALL,
                onlyDownloaded = false,
            ),
        )
        assertTrue(
            isShelfFilterActive(
                keyword = "",
                onlyUpdated = false,
                sourceFilter = null,
                readFilter = ShelfReadFilter.ALL,
                downloadFilter = ShelfDownloadFilter.DOWNLOADED,
                onlyDownloaded = false,
            ),
        )
        assertTrue(
            isShelfFilterActive(
                keyword = "",
                onlyUpdated = false,
                sourceFilter = null,
                readFilter = ShelfReadFilter.ALL,
                downloadFilter = ShelfDownloadFilter.ALL,
                onlyDownloaded = true,
            ),
        )
    }
}
