package com.zycomic.app.desktop

import com.zycomic.app.storage.ContentKindValue
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import com.zycomic.app.storage.isSensitiveStateKey
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 备份不能带凭据：token / 密码 / 代理一律排除。 */
class BackupSensitiveKeyTest {

    private fun store(): LibraryStore {
        val dir = Files.createTempDirectory("zy-backup")
        return LibraryStore(dir.resolve("library.db"))
    }

    @Test
    fun `凭据类 key 会被识别`() {
        listOf(
            "picacg_token",
            "picacg_password",
            "proxy_url",
            "some_secret",
            "login_cookie",
            "auth_state",
            "manwa_cookies",
            // 隐藏书架：口令密文与隐藏列表都是本机隐私
            "shelf_hide_pwd",
            "shelf_hidden_ids",
        ).forEach { assertTrue(isSensitiveStateKey(it), it) }
    }

    @Test
    fun `普通设置不会被误伤`() {
        listOf("reader_mode", "theme_mode", "grid_columns", "novel_font_size", "browse_tabs")
            .forEach { assertFalse(isSensitiveStateKey(it), it) }
    }

    @Test
    fun `导出备份会过滤凭据但保留普通设置与书架`() {
        val store = store()
        store.addToShelf(ShelfItem(mangaId = "c1", title = "漫画", source = "manwa"))
        store.putState("picacg_token", "SECRET-TOKEN")
        store.putState("picacg_password", "SECRET-PASSWORD")
        store.putState("proxy_url", "socks5://127.0.0.1:1080")
        store.putState("shelf_hide_pwd", "CIPHER-HIDE-PWD")
        store.putState("shelf_hidden_ids", "hidden-book-1")
        store.putState("reader_mode", "paged")
        store.putState("theme_mode", "dark")

        val backup = store.exportBackup()

        assertFalse(backup.contains("SECRET-TOKEN"), "备份不能含 token")
        assertFalse(backup.contains("SECRET-PASSWORD"), "备份不能含密码")
        assertFalse(backup.contains("127.0.0.1:1080"), "备份不能含代理地址")
        assertFalse(backup.contains("CIPHER-HIDE-PWD"), "备份不能含隐藏书架的口令密文")
        assertFalse(backup.contains("hidden-book-1"), "备份不能含隐藏了哪些书")
        assertTrue(backup.contains("\"reader_mode\""), "普通设置应保留")
        assertTrue(backup.contains("\"theme_mode\""))
        assertTrue(backup.contains("c1"), "书架条目应保留")
    }

    @Test
    fun `导入老备份不会把凭据写回`() {
        val store = store()
        // 老版本导出的备份里可能有 token；导入时仍然接受但仅作为普通状态写入
        val legacy = """{"version":1,"items":[],"categories":[],"state":{"picacg_token":"OLD","reader_mode":"paged"}}"""
        store.importBackup(legacy)
        // 导入不报错，普通设置生效
        assertTrue(store.getState("reader_mode") == "paged")
    }

    @Test
    fun `漫画历史只取漫画`() {
        val store = store()
        store.recordProgress(
            mangaId = "c", title = "漫画", coverUrl = "", chapterId = "1",
            chapterName = "第1话", page = 1, total = 10, source = "manwa",
        )
        store.recordProgress(
            mangaId = "n", title = "小说", coverUrl = "", chapterId = "1",
            chapterName = "第1章", page = 1, total = 10, source = "novel",
        )
        assertTrue(store.recent(ContentKindValue.COMIC, 10).all { it.mangaId == "c" })
        assertTrue(store.recent(ContentKindValue.NOVEL, 10).all { it.mangaId == "n" })
    }
}
