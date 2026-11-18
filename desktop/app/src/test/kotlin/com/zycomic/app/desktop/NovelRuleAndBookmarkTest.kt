package com.zycomic.app.desktop

import com.zycomic.app.novel.BUILTIN_BQG_RULE
import com.zycomic.app.novel.NovelRule
import com.zycomic.app.novel.NovelRuleJson
import com.zycomic.app.novel.NovelSelector
import com.zycomic.app.novel.TxtChapterSplitter
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 书源规则、TXT 切章、书签。 */
class NovelRuleAndBookmarkTest {

    @Test
    fun `规则 JSON 能往返`() {
        val json = NovelRuleJson.encodeToString(BUILTIN_BQG_RULE)
        val back = NovelRuleJson.decodeFromString<NovelRule>(json)
        assertEquals(BUILTIN_BQG_RULE.name, back.name)
        assertEquals(BUILTIN_BQG_RULE.baseUrls, back.baseUrls)
    }

    @Test
    fun `选择器拆分 css 和属性`() {
        assertEquals("#list dd a" to "text", NovelSelector.split("#list dd a"))
        assertEquals("a" to "href", NovelSelector.split("a@href"))
        assertEquals(".cover img" to "src", NovelSelector.split(".cover img@src"))
    }

    @Test
    fun `TXT 能按章节标题切分`() {
        val text = """
            第一章 开始
            正文一
            第二章 继续
            正文二
        """.trimIndent()
        val chapters = TxtChapterSplitter.split(text)
        assertEquals(2, chapters.size)
        assertEquals("第一章 开始", chapters[0].first)
        assertTrue(chapters[0].second.contains("正文一"))
    }

    @Test
    fun `没有章节标题时整体算一章`() {
        val chapters = TxtChapterSplitter.split("就是一段普通文字\n没有任何标题")
        assertEquals(1, chapters.size)
        assertTrue(chapters[0].second.contains("普通文字"))
    }

    @Test
    fun `书签能加能取消`() {
        val state = AppState(LibraryStore(Files.createTempDirectory("zy-bm").resolve("library.db")))
        val reader = Screen.Reader(
            mangaId = "m1",
            mangaTitle = "书",
            coverUrl = "",
            chapterId = "c1",
            chapterName = "第1话",
            pages = emptyList(),
            startPage = 0,
        )
        assertNull(state.bookmarkFor("m1", "c1", 0))
        state.toggleBookmark(reader, 0)
        assertNotNull(state.bookmarkFor("m1", "c1", 0))
        state.toggleBookmark(reader, 0)
        assertNull(state.bookmarkFor("m1", "c1", 0))
    }
}