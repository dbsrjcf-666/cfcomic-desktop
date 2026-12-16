package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Chapter
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 上一话/下一话：漫蛙的章节接口会带 prev/next，JM 的接口从来不给，
 * 没有兜底时阅读器顶栏就永远没有翻话按钮（下一话预热也跟着失效）。
 */
class ChapterNeighborTest {

    private fun newState(): AppState =
        AppState(LibraryStore(Files.createTempDirectory("zy-neighbor").resolve("library.db")))

    private fun chapter(id: String, name: String) = Chapter(id = id, name = name)

    private fun pages() = SourceChapterPages(urls = listOf("https://cdn-msp.example/media/photos/1.jpg"))

    @Test
    fun `源不给相邻章节时按目录补上上一话下一话`() = runBlocking {
        val state = newState()
        state.pagesForTest = { pages() }
        state.chaptersForTest = { listOf(chapter("c1", "第1话"), chapter("c2", "第2话"), chapter("c3", "第3话")) }

        state.openChapter("m1", "书", "", "c2", "第2话")

        val reader = state.screen as Screen.Reader
        assertEquals("c1", reader.prevChapterId)
        assertEquals("c3", reader.nextChapterId)
    }

    @Test
    fun `首话没有上一话，末话没有下一话`() = runBlocking {
        val state = newState()
        state.pagesForTest = { pages() }
        state.chaptersForTest = { listOf(chapter("c1", "第1话"), chapter("c2", "第2话")) }

        state.openChapter("m1", "书", "", "c1", "第1话")
        val first = state.screen as Screen.Reader
        assertNull(first.prevChapterId)
        assertEquals("c2", first.nextChapterId)

        state.openChapter("m1", "书", "", "c2", "第2话")
        val last = state.screen as Screen.Reader
        assertEquals("c1", last.prevChapterId)
        assertNull(last.nextChapterId)
    }

    @Test
    fun `接口给了 prev 和 next 时不覆盖`() = runBlocking {
        val state = newState()
        state.pagesForTest = {
            SourceChapterPages(
                urls = listOf("https://cdn-msp.example/media/photos/1.jpg"),
                prevChapterId = "api-prev",
                nextChapterId = "api-next",
            )
        }
        state.chaptersForTest = { error("接口已经给出了相邻章节，不该再去拉目录") }

        state.openChapter("m1", "书", "", "c2", "第2话")

        val reader = state.screen as Screen.Reader
        assertEquals("api-prev", reader.prevChapterId)
        assertEquals("api-next", reader.nextChapterId)
    }

    @Test
    fun `详情页带来的目录直接用来算相邻章节，不再请求目录`() = runBlocking {
        val state = newState()
        state.pagesForTest = { pages() }
        state.chaptersForTest = { error("手上有目录时不该再请求") }

        val manga = Manga(
            id = "m1",
            name = "书",
            picx = "",
            chapterList = listOf(chapter("c1", "第1话"), chapter("c2", "第2话"), chapter("c3", "第3话")),
        )
        state.openReader(manga, chapter("c3", "第3话"))

        val reader = state.screen as Screen.Reader
        assertEquals("c2", reader.prevChapterId)
        assertNull(reader.nextChapterId)
    }

    @Test
    fun `目录按章节号排序，不按站点给的顺序`() = runBlocking {
        val state = newState()
        state.pagesForTest = { pages() }
        // JM 有时把新话排在前面：直接按数组顺序算「下一话」会翻到错的方向
        state.chaptersForTest = {
            listOf(chapter("c10", "第10话"), chapter("c2", "第2话"), chapter("c9", "第9话"))
        }

        state.openChapter("m1", "书", "", "c9", "第9话")

        val reader = state.screen as Screen.Reader
        assertEquals("c2", reader.prevChapterId)
        assertEquals("c10", reader.nextChapterId)
        assertTrue(state.chaptersOf("m1").map { it.id } == listOf("c2", "c9", "c10"), "目录顺序也要一致")
    }
}
