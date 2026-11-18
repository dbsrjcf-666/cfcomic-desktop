package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * 启动默认视图：每次打开都应该是「漫蛙 · 一般向 · 分类」。
 *
 * 之前会恢复 `content_source`，于是切到 JM 后重开还是 JM；这里锁住行为。
 */
class StartupDefaultsTest {

    @Test
    fun `默认进入漫蛙一般向分类`() {
        val dir = Files.createTempDirectory("zycomic-startup")
        val store = LibraryStore(dir.resolve("library.db"))
        try {
            // 模拟上次关闭时停在 JM
            store.putState("content_source", "jm")
            val state = AppState(store, downloadStore = com.zycomic.app.download.DownloadStore(dir.resolve("dl")))

            assertEquals(ContentSource.MANWA, state.source)
            assertEquals(ManwaMode.CLASSES, state.manwaMode)
            assertEquals(2, state.manwaGender, "2 = 一般向")
            assertEquals(emptyList(), state.manwaTags)
            assertEquals(Screen.Browse, state.screen)
            // 强调色默认粉色，切换后可持久化
            assertEquals(AccentTheme.PINK, state.accentTheme)
            state.switchAccent(AccentTheme.BLUE)
            assertEquals(AccentTheme.BLUE, state.accentTheme)
        } finally {
            runCatching { java.nio.file.Files.deleteIfExists(dir.resolve("library.db")) }
        }
    }
}
