package com.zycomic.app.desktop

import com.zycomic.app.novel.EpubNovelSource
import org.junit.Test
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 本地 EPUB 解析：container.xml → opf → spine → 章节正文。 */
class EpubNovelSourceTest {

    private fun buildEpub(): java.nio.file.Path {
        val file = Files.createTempFile("zy-test", ".epub")
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
            put(
                "META-INF/container.xml",
                """<?xml version="1.0"?><container><rootfiles>
                   <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                   </rootfiles></container>""",
            )
            put(
                "OEBPS/content.opf",
                """<?xml version="1.0"?><package><manifest>
                   <item id="c1" href="chap1.xhtml" media-type="application/xhtml+xml"/>
                   <item id="c2" href="chap2.xhtml" media-type="application/xhtml+xml"/>
                   </manifest><spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>""",
            )
            put("OEBPS/chap1.xhtml", "<html><body><h1>第一章</h1><p>第一段</p><p>第二段</p></body></html>")
            put("OEBPS/chap2.xhtml", "<html><body><h1>第二章</h1><p>第三章内容</p></body></html>")
        }
        return file
    }

    @Test
    fun `解析出两章并按 spine 排序`() {
        val path = buildEpub()
        val chapters = EpubNovelSource.parseEpub(path)
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].first)
        assertTrue(chapters[0].second.contains("第一段"))
        assertEquals("第二章", chapters[1].first)
    }

    @Test
    fun `书源接口能读章节与正文`() = kotlinx.coroutines.runBlocking {
        val path = buildEpub()
        val source = EpubNovelSource(path.toString())
        val bookUrl = EpubNovelSource.bookUrl(path.toString())
        val chapters = source.chapters(bookUrl)
        assertEquals(2, chapters.size)
        assertTrue(source.content(chapters[0].url).contains("第一段"))
    }
}