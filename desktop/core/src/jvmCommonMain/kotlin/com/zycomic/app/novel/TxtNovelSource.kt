package com.zycomic.app.novel

import java.nio.file.Files
import java.nio.file.Path

/**
 * 本地 TXT 书源。
 *
 * 书 id 是 `txt://<绝对路径>`，章节 id 是 `txt://<路径>#<索引>`。
 * 正文按需解析（文件一般几百 KB，解析一次进内存缓存）。
 */
class TxtNovelSource(private val path: String) : NovelSource {

    override val id: String = "txt"
    override val name: String = "本地 TXT"
    override val baseUrl: String = ""

    private var cache: List<Pair<String, String>>? = null

    private fun parsed(): List<Pair<String, String>> {
        cache?.let { return it }
        val bytes = runCatching { Files.readAllBytes(Path.of(path)) }.getOrElse { ByteArray(0) }
        val text = NovelCharset.decode(bytes, null)
        return TxtChapterSplitter.split(text).also { cache = it }
    }

    /** 本地书不出现在在线搜索里。 */
    override suspend fun search(keyword: String): List<NovelHit> = emptyList()

    override suspend fun detail(url: String): NovelInfo {
        val parts = parsed()
        val title = Path.of(path).fileName.toString().substringBeforeLast('.')
        return NovelInfo(
            url = url,
            title = title,
            author = "",
            cover = "",
            intro = "本地 TXT：$path（${parts.size} 章）",
        )
    }

    override suspend fun chapters(url: String): List<NovelChapter> =
        parsed().mapIndexed { index, (title, _) -> NovelChapter(title, chapterUrl(url.substringBefore('#'), index)) }

    override suspend fun content(url: String): String {
        val index = url.substringAfterLast('#', "").toIntOrNull() ?: return ""
        return parsed().getOrNull(index)?.second.orEmpty()
    }

    companion object {
        const val SCHEME = "txt://"

        fun isTxtUrl(url: String): Boolean = url.startsWith(SCHEME)

        fun pathOf(url: String): String = url.removePrefix(SCHEME).substringBefore('#')

        fun bookUrl(path: String): String = SCHEME + Path.of(path).toAbsolutePath().toString()

        fun chapterUrl(bookUrl: String, index: Int): String =
            bookUrl.substringBefore('#') + "#" + index
    }
}