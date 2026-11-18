package com.zycomic.app.novel

import org.jsoup.Jsoup
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * 本地 EPUB 书源。
 *
 * EPUB 本质是 zip：`META-INF/container.xml` 指向 `.opf`，opf 里的 spine 决定章节顺序。
 * 每章从 XHTML 里取标题和正文，按文件名排序兜底。
 */
class EpubNovelSource(private val path: String) : NovelSource {

    override val id: String = "epub"
    override val name: String = "本地 EPUB"
    override val baseUrl: String = ""

    private var cache: List<Pair<String, String>>? = null

    private fun parsed(): List<Pair<String, String>> {
        cache?.let { return it }
        val chapters = runCatching { parseEpub(Path.of(path)) }.getOrDefault(emptyList())
        cache = chapters
        return chapters
    }

    override suspend fun search(keyword: String): List<NovelHit> = emptyList()

    override suspend fun detail(url: String): NovelInfo {
        val parts = parsed()
        val title = Path.of(path).fileName.toString().substringBeforeLast('.')
        return NovelInfo(
            url = url,
            title = title,
            intro = "本地 EPUB：$path（${parts.size} 章）",
        )
    }

    override suspend fun chapters(url: String): List<NovelChapter> =
        parsed().mapIndexed { index, (title, _) -> NovelChapter(title, chapterUrl(url.substringBefore('#'), index)) }

    override suspend fun content(url: String): String {
        val index = url.substringAfterLast('#', "").toIntOrNull() ?: return ""
        return parsed().getOrNull(index)?.second.orEmpty()
    }

    companion object {
        const val SCHEME = "epub://"

        fun isEpubUrl(url: String): Boolean = url.startsWith(SCHEME)

        fun pathOf(url: String): String = url.removePrefix(SCHEME).substringBefore('#')

        fun bookUrl(path: String): String = SCHEME + Path.of(path).toAbsolutePath().toString()

        fun chapterUrl(bookUrl: String, index: Int): String =
            bookUrl.substringBefore('#') + "#" + index

        /** 解析 EPUB：返回 (章节标题, 正文) 列表。 */
        fun parseEpub(file: Path): List<Pair<String, String>> {
            if (!Files.isRegularFile(file)) return emptyList()
            ZipFile(file.toFile()).use { zip ->
                val opfPath = findOpfPath(zip) ?: return emptyList()
                val opf = zip.getEntry(opfPath) ?: return emptyList()
                val opfText = zip.getInputStream(opf).use { it.readBytes().toString(Charsets.UTF_8) }
                val opfDoc = Jsoup.parse(opfText, "", org.jsoup.parser.Parser.xmlParser())
                val baseDir = opfPath.substringBeforeLast('/', "")

                val manifest = mutableMapOf<String, String>()
                opfDoc.select("manifest > item").forEach { item ->
                    val id = item.attr("id")
                    val href = item.attr("href")
                    if (id.isNotBlank() && href.isNotBlank()) manifest[id] = href
                }
                val spineHrefs = opfDoc.select("spine > itemref").mapNotNull { ref ->
                    manifest[ref.attr("idref")]
                }

                val files = if (spineHrefs.isNotEmpty()) {
                    spineHrefs
                } else {
                    // 没有 spine 时按文件名排序兜底
                    zip.entries().toList()
                        .map { it.name }
                        .filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) }
                        .sorted()
                }

                return files.mapNotNull { href ->
                    val entryName = resolve(baseDir, href)
                    val entry = zip.getEntry(entryName) ?: return@mapNotNull null
                    val html = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                    val doc = Jsoup.parse(html)
                    val title = (doc.selectFirst("h1")?.text()
                        ?: doc.selectFirst("h2")?.text()
                        ?: doc.title()).trim().ifBlank { href.substringAfterLast('/') }
                    val body = doc.body() ?: return@mapNotNull null
                    body.select("script, style, nav").remove()
                    val paragraphs = body.select("p")
                    val text = if (paragraphs.isNotEmpty()) {
                        paragraphs.map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
                    } else {
                        body.text().trim()
                    }
                    if (text.isBlank()) null else title to text
                }
            }
        }

        private fun findOpfPath(zip: ZipFile): String? {
            val container = zip.getEntry("META-INF/container.xml")
            if (container != null) {
                val text = zip.getInputStream(container).use { it.readBytes().toString(Charsets.UTF_8) }
                val match = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(text)
                if (match != null) return match.groupValues[1]
            }
            return zip.entries().toList().map { it.name }.firstOrNull { it.endsWith(".opf", true) }
        }

        private fun resolve(baseDir: String, href: String): String {
            val clean = href.substringBefore('#')
            return if (baseDir.isBlank()) clean else "$baseDir/$clean"
        }
    }
}
