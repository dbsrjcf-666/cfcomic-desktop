package com.zycomic.app.desktop.ui

import com.zycomic.app.download.ChapterMeta
import com.zycomic.app.storage.ShelfItem

/** 书架阅读状态筛选：默认全部，偏好只在本次会话内生效（不落库）。 */
internal enum class ShelfReadFilter { ALL, UNREAD, READ }

/** 书架下载状态筛选：默认全部，偏好只在本次会话内生效（不落库）。 */
internal enum class ShelfDownloadFilter { ALL, DOWNLOADED, NOT_DOWNLOADED }

/** 已下载章节元信息 ➜ 有下载的漫画 id 集合。 */
internal fun downloadedMangaIdsOf(metas: List<ChapterMeta>): Set<String> =
    metas.mapNotNullTo(mutableSetOf()) { meta -> meta.mangaId.takeIf { it.isNotBlank() } }

/**
 * 是否已读：有阅读进度记录（章节/时间/读到末页）或该漫画有已读章节标记。
 * 判定口径与手机端书架筛选用的一致，拆成纯函数便于单测。
 */
internal fun isShelfItemRead(item: ShelfItem, readChapterIds: Set<String> = emptySet()): Boolean =
    item.lastChapterId.isNotBlank() ||
        item.lastReadAt > 0L ||
        // lastPage 是 0 基页码（阅读器写入 pageIndex），读到最后一张即 lastPage + 1 == lastPageTotal
        (item.lastPageTotal > 0 && item.lastPage + 1 >= item.lastPageTotal) ||
        readChapterIds.isNotEmpty()

/** 单个书架条目是否命中全部筛选条件（关键词/更新/来源/已读/下载/仅已下载）。 */
internal fun matchesShelfFilter(
    item: ShelfItem,
    keyword: String,
    onlyUpdated: Boolean,
    updatedMangaIds: Set<String>,
    sourceFilter: String?,
    readFilter: ShelfReadFilter,
    downloadFilter: ShelfDownloadFilter,
    onlyDownloaded: Boolean,
    downloadedMangaIds: Set<String>,
    masked: Boolean,
    readChapterIds: Set<String> = emptySet(),
): Boolean {
    // 被隐藏的书不参与关键词匹配，否则搜书名就能把隐藏的书筛出来（等于漏了真名）
    val textMatch = keyword.isBlank() ||
        (!masked && (item.title.contains(keyword, ignoreCase = true) ||
            item.author.contains(keyword, ignoreCase = true)))
    val sourceMatch = sourceFilter == null ||
        if (sourceFilter == "novel") item.source.startsWith("novel", ignoreCase = true)
        else item.source.equals(sourceFilter, ignoreCase = true)
    val read = isShelfItemRead(item, readChapterIds)
    val readMatch = when (readFilter) {
        ShelfReadFilter.ALL -> true
        ShelfReadFilter.READ -> read
        ShelfReadFilter.UNREAD -> !read
    }
    val downloaded = item.mangaId in downloadedMangaIds
    val downloadMatch = when (downloadFilter) {
        ShelfDownloadFilter.ALL -> true
        ShelfDownloadFilter.DOWNLOADED -> downloaded
        ShelfDownloadFilter.NOT_DOWNLOADED -> !downloaded
    }
    return textMatch &&
        (!onlyUpdated || item.mangaId in updatedMangaIds) &&
        sourceMatch &&
        readMatch &&
        downloadMatch &&
        (!onlyDownloaded || downloaded)
}

/** 对整份书架做组合筛选，语义与顺序沿用原 ShelfScreen 里的内联逻辑。 */
internal fun filterShelfItems(
    items: List<ShelfItem>,
    keyword: String,
    onlyUpdated: Boolean,
    updatedMangaIds: Set<String>,
    sourceFilter: String?,
    readFilter: ShelfReadFilter,
    downloadFilter: ShelfDownloadFilter,
    onlyDownloaded: Boolean,
    downloadedMangaIds: Set<String>,
    maskedIds: Set<String>,
    chapterReadMap: Map<String, Set<String>>,
): List<ShelfItem> = items.filter { item ->
    matchesShelfFilter(
        item = item,
        keyword = keyword,
        onlyUpdated = onlyUpdated,
        updatedMangaIds = updatedMangaIds,
        sourceFilter = sourceFilter,
        readFilter = readFilter,
        downloadFilter = downloadFilter,
        onlyDownloaded = onlyDownloaded,
        downloadedMangaIds = downloadedMangaIds,
        masked = item.mangaId in maskedIds,
        readChapterIds = chapterReadMap[item.mangaId].orEmpty(),
    )
}

/** 是否有任意筛选条件生效（含新增的三组），决定面板入口高亮与空态文案。 */
internal fun isShelfFilterActive(
    keyword: String,
    onlyUpdated: Boolean,
    sourceFilter: String?,
    readFilter: ShelfReadFilter,
    downloadFilter: ShelfDownloadFilter,
    onlyDownloaded: Boolean,
): Boolean = keyword.isNotBlank() ||
    onlyUpdated ||
    sourceFilter != null ||
    readFilter != ShelfReadFilter.ALL ||
    downloadFilter != ShelfDownloadFilter.ALL ||
    onlyDownloaded
