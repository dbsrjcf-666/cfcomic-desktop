package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Chapter
import com.zycomic.app.data.dto.Manga

/**
 * 一页内容（浏览或搜索的结果）。
 *
 * @param hasMore 是否还有下一页；本地/插件这类一次给全的源固定 false
 * @param error 这一页要提示给用户的错误（例如本地目录没设置）；null 表示正常
 */
data class SourcePage(
    val items: List<Manga>,
    val hasMore: Boolean,
    val error: String? = null,
)

/** 内容源操作失败，message 直接展示给用户。 */
class SourceException(message: String) : Exception(message)

/**
 * 章节图片与阅读器需要的一并副信息。
 *
 * 漫蛙会在取图接口里顺带给出章节名与上一话/下一话，其它源没有就留空；
 * 统一用这个结构，`openChapter` 就不用再按源分支。
 */
data class SourceChapterPages(
    val urls: List<String>,
    val chapterName: String = "",
    val prevChapterId: String? = null,
    val nextChapterId: String? = null,
)

/**
 * 内容源的统一动作集合。
 *
 * 之前 `AppState` 用 `if (source == ContentSource.X)` 在 10 多个方法里分支，
 * 新增一个源要改十几处、漏一处就静默失效（哔咔分类传 id、详情不翻章节都是这么来的）。
 * 现在每个源实现这套接口，`AppState` 只调接口，不再按源判断。
 *
 * 各平台内部的浏览筛选（漫蛙性别/地区、JM 模式、哔咔分类）仍在实现里读取
 * `AppState` 的筛选状态，行为与重构前一致。
 */
interface SourceApi {
    val id: ContentSource

    /**
     * 建立连接：选线路、探测可达性、必要时登录。
     *
     * 之前这段逻辑是 `bootstrap()` 里的 4 段 `if (source == ContentSource.X)`，
     * 每个源各自知道自己该怎么连；返回 null 表示连上了，否则是给用户看的错误文案。
     */
    suspend fun connect(config: com.zycomic.app.net.RemoteRouteConfig): String?

    /** 本地源不用走下载队列（阅读器直接读文件）。 */
    val supportsDownload: Boolean get() = true

    /**
     * 离线源刷新：本地重新扫描、插件重新加载。
     *
     * @return true 表示这个源自己处理完了刷新，调用方不用再走网络加载
     */
    suspend fun refreshOffline(): Boolean = false

    /** 浏览一页。[type] 仅漫蛙排行榜用（0 人气 / 1 新番 / 2 完结）。 */
    suspend fun browse(page: Int, type: Int = 0): SourcePage

    /** 搜索一页。 */
    suspend fun search(keyword: String, page: Int): SourcePage

    /**
     * 详情（含章节）。
     *
     * @param requireChapters true 时「没有章节」视为失败（用于换源探测某源有没有这本书）
     */
    suspend fun detail(manga: Manga, requireChapters: Boolean = false): Manga?

    /** 章节列表。 */
    suspend fun chapters(mangaId: String): List<Chapter>

    /**
     * 章节图片 URL。
     *
     * 实现里可以顺手写回阅读器需要的副状态（例如备用图源域名、哔咔章节序号映射）。
     */
    suspend fun pages(manga: Manga, chapter: Chapter): SourceChapterPages
}
