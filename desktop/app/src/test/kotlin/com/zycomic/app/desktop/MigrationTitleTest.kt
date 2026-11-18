package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/** 换源搜索的标题清洗：去掉 [作者]/【汉化】/分卷等装饰。 */
class MigrationTitleTest {

    @Test
    fun `去掉方括号与作者后缀`() {
        val state = AppState(LibraryStore(Files.createTempDirectory("zy-migrate").resolve("library.db")))
        val cleaned = state.cleanedMigrationTitleForTest("作品名 [作者名] 【汉化组】")
        assertEquals("作品名", cleaned)
    }

    @Test
    fun `去掉全角括号与分卷`() {
        val state = AppState(LibraryStore(Files.createTempDirectory("zy-migrate2").resolve("library.db")))
        val cleaned = state.cleanedMigrationTitleForTest("作品名（第二卷） - 第3话")
        assertEquals("作品名", cleaned)
    }

    @Test
    fun `普通标题原样保留`() {
        val state = AppState(LibraryStore(Files.createTempDirectory("zy-migrate3").resolve("library.db")))
        assertEquals("My Title", state.cleanedMigrationTitleForTest("My Title"))
    }
}