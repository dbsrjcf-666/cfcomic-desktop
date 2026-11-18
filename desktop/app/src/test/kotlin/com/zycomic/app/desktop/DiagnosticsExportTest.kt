package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertTrue

/** 诊断日志导出。 */
class DiagnosticsExportTest {

    @Test
    fun `能生成诊断文件并包含关键段落`() {
        val state = AppState(LibraryStore(Files.createTempDirectory("zy-diag").resolve("library.db")))
        val path = Path.of(state.exportDiagnostics())
        try {
            assertTrue(Files.exists(path), "文件未生成: $path")
            val text = Files.readAllBytes(path).toString(Charsets.UTF_8)
            assertTrue(text.contains("CFComic 诊断日志"))
            assertTrue(text.contains("配置版本"))
            assertTrue(text.contains("测速历史"))
        } finally {
            Files.deleteIfExists(path)
        }
    }
}