package com.zycomic.app.apk

import com.zycomic.app.plugin.DesktopSource
import com.zycomic.app.plugin.PluginChapter
import com.zycomic.app.plugin.PluginManga
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

/**
 * 把 Android 扩展（`source-api` 的 `Source` 实现）适配成桌面端的 [DesktopSource]。
 *
 * 这样 APK 扩展和 JAR 插件在应用里走同一套界面，不需要两套代码路径。
 */
class ApkSourceAdapter(
    private val source: Source,
    private val apkName: String,
) : DesktopSource {

    override val id: String = "apk:" + (source.id?.toString() ?: source.name)
    override val name: String = "${source.name}（APK）"
    override val language: String =
        runCatching { (source as? eu.kanade.tachiyomi.source.CatalogueSource)?.lang }.getOrNull().orEmpty()

    private val http: HttpSource? get() = source as? HttpSource

    override suspend fun browse(page: Int): List<PluginManga> {
        val catalogue = source as? eu.kanade.tachiyomi.source.CatalogueSource ?: return emptyList()
        val result = catalogue.getPopularManga(page)
        return result.mangas.map(::toPluginManga)
    }

    override suspend fun search(query: String, page: Int): List<PluginManga> {
        val catalogue = source as? eu.kanade.tachiyomi.source.CatalogueSource ?: return emptyList()
        val result = catalogue.getSearchManga(page, query, FilterList())
        return result.mangas.map(::toPluginManga)
    }

    override suspend fun detail(mangaId: String): PluginManga? {
        val manga = SManga.create().apply {
            url = mangaId
            title = mangaId
        }
        val update = runCatching { source.getMangaUpdate(manga, emptyList(), true, false) }.getOrNull()
        return toPluginManga(update?.manga ?: manga)
    }

    override suspend fun chapters(mangaId: String): List<PluginChapter> {
        val manga = SManga.create().apply {
            url = mangaId
            title = mangaId
        }
        val update = runCatching { source.getMangaUpdate(manga, emptyList(), false, true) }.getOrNull()
        return update?.chapters.orEmpty().map { chapter ->
            PluginChapter(
                id = chapter.url,
                name = chapter.name.ifBlank { chapter.url },
                order = chapter.chapter_number.toInt(),
            )
        }
    }

    override suspend fun pages(chapterId: String): List<String> {
        val target = http ?: return emptyList()
        val chapter = SChapter.create().apply {
            url = chapterId
            name = chapterId
        }
        return target.getPageList(chapter).mapNotNull { it.url.ifBlank { it.imageUrl.orEmpty() }.ifBlank { null } }
    }

    private fun toPluginManga(manga: SManga): PluginManga = PluginManga(
        id = manga.url,
        name = manga.title,
        author = manga.author.orEmpty(),
        coverUrl = manga.thumbnail_url.orEmpty(),
        description = manga.description.orEmpty(),
    )

    override fun toString(): String = "$name ← $apkName"
}
