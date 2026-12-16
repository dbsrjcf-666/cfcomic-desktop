package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 哔咔分类：`/comics?c=` 只认主题标题，不是 `/categories` 的 id。 */
class PicacgThemesTest {

    @Test
    fun `主题标题与手机端一致并覆盖常见分类`() {
        assertEquals("大家都在看", PicacgThemes.titles.first())
        assertEquals("重口地帶", PicacgThemes.titles.last())
        assertTrue("圓神領域" in PicacgThemes.titles)
        assertEquals(PicacgThemes.titles.size, PicacgThemes.titles.distinct().size)
    }

    @Test
    fun `只有空串与已知标题算有效`() {
        assertTrue(PicacgThemes.isValid(""))
        assertTrue(PicacgThemes.isValid("全彩"))
        // 老版本存的是 24 位十六进制 id，现在会被判为无效并回到「全部」
        assertFalse(PicacgThemes.isValid("5f3d1c2b9a8e7f6d5c4b3a21"))
        assertFalse(PicacgThemes.isValid("不存在的主题"))
    }

    @Test
    fun `启动时会用主题标题填充分类，并清掉遗留的 id`() {
        val dir = java.nio.file.Files.createTempDirectory("zy-picacg-themes")
        val store = com.zycomic.app.storage.LibraryStore(dir.resolve("library.db"))
        val state = AppState(store)

        assertEquals(PicacgThemes.titles.size, state.picacgCategories.size)
        assertEquals(PicacgThemes.titles.first(), state.picacgCategories.first().id)
    }
}
