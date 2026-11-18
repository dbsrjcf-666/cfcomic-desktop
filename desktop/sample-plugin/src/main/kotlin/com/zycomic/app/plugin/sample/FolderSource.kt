package com.zycomic.app.plugin.sample

import com.zycomic.app.plugin.DesktopSource
import com.zycomic.app.plugin.PluginChapter
import com.zycomic.app.plugin.PluginManga

/**
 * 示例插件：把指定目录当成一个图源。
 *
 * 用途是给"自己写源"的人一个可运行的样板：目录来自环境变量
 * `ZYCOMIC_SAMPLE_DIR`，未设置时用临时目录（下面会自动生成占位内容）。
 *
 * 真正的第三方源可以照这个结构，把 browse/search/detail/chapters/pages
 * 换成目标站点的 HTTP 请求（插件里可以自由使用 OkHttp 等库，只要打进 jar）。
 */
class FolderSource : DesktopSource {

    override val id: String = "com.zycomic.sample.folder"
    override val name: String = "示例：文件夹源"

    private val root: java.nio.file.Path by lazy {
        val configured = System.getenv("ZYCOMIC_SAMPLE_DIR")
        if (!configured.isNullOrBlank()) {
            java.nio.file.Path.of(configured)
        } else {
            java.nio.file.Files.createTempDirectory("zycomic-sample-source")
        }
    }

    override suspend fun browse(page: Int): List<PluginManga> = if (page > 1) emptyList() else listOf(folderManga())

    override suspend fun search(query: String, page: Int): List<PluginManga> =
        listOf(folderManga()).filter { it.name.contains(query, ignoreCase = true) }

    override suspend fun detail(mangaId: String): PluginManga? = folderManga()

    override suspend fun chapters(mangaId: String): List<PluginChapter> =
        listOf(PluginChapter(id = mangaId, name = "全部图片", order = 1))

    override suspend fun pages(chapterId: String): List<String> = runCatching {
        java.nio.file.Files.list(root).use { stream ->
            stream.toList()
                .filter { java.nio.file.Files.isRegularFile(it) }
                .filter { it.fileName.toString().substringAfterLast('.', "").lowercase() in IMAGES }
                .sortedBy { it.fileName.toString() }
                .map { it.toUri().toString() }
        }
    }.getOrDefault(emptyList())

    private fun folderManga(): PluginManga = PluginManga(
        id = root.toString(),
        name = "示例源 · ${root.fileName}",
        author = "plugin",
        description = "由 JVM 插件提供；目录：$root",
    )

    private companion object {
        val IMAGES = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    }
}