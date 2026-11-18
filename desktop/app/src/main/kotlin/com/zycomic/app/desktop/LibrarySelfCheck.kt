package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Manga
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.system.exitProcess

/**
 * 书架/进度自检（无界面）。
 *
 * 跑的是 UI 真实调用的那条路径：`AppState.recordProgress` -> `LibraryStore` -> 落盘 -> 重新读盘。
 * 阅读器滚动时触发的就是 [AppState.recordProgress]，所以这里能验证"读到第几页下次能接着读"。
 *
 * 用法：`java -cp <runtimeClasspath> com.zycomic.app.desktop.LibrarySelfCheckKt`
 */
fun main(): Unit = runBlocking {
    var passed = 0
    var failed = 0

    fun check(name: String, ok: Boolean, detail: String = "") {
        if (ok) {
            passed++
            println("  PASS  $name")
        } else {
            failed++
            println("  FAIL  $name${if (detail.isEmpty()) "" else " -> $detail"}")
        }
    }

    val dir = Files.createTempDirectory("zycomic-app-state")
    val store = LibraryStore(dir.resolve("library.db"))
    val state = AppState(store)

    val reader = Screen.Reader(
        mangaId = "42",
        mangaTitle = "测试漫画",
        coverUrl = "https://example.test/cover.webp",
        chapterId = "c1",
        chapterName = "第 1 话",
        pages = List(30) { "https://example.test/p$it.webp" },
    )

    println("[1/14] 记录进度")
    state.recordProgress(reader, 7)
    check("内存状态已刷新", state.recentItems.any { it.mangaId == "42" })

    println("[2/14] 重新读盘")
    val reloaded = LibraryStore(dir.resolve("library.db"))
    val saved = reloaded.get("42")
    check("进度落盘", saved?.lastPage == 7, "${saved?.lastPage}")
    check("总页数落盘", saved?.lastPageTotal == 30, "${saved?.lastPageTotal}")
    check("章节信息落盘", saved?.lastChapterId == "c1" && saved?.lastChapterName == "第 1 话")
    check("封面落盘", saved?.coverUrl == "https://example.test/cover.webp")
    check("未收藏时在历史里", saved?.onShelf == false)

    println("[3/14] 加入书架不影响进度")
    val withShelf = AppState(reloaded)
    withShelf.toggleShelf(
        com.zycomic.app.data.dto.Manga(id = "42", name = "测试漫画"),
    )
    check("已加入书架", withShelf.isOnShelf("42"))
    check("进度仍在", withShelf.shelfItems.first { it.mangaId == "42" }.lastPage == 7)

    println("[4/14] 恢复阅读位置")
    val resumeItem = withShelf.recentItems.first { it.mangaId == "42" }
    check("resume 参数正确", resumeItem.lastChapterId == "c1" && resumeItem.lastPage == 7)

    println("[5/14] 阅读模式持久化")
    withShelf.switchReaderMode(ReaderMode.PAGED)
    check("模式写入数据库", LibraryStore(dir.resolve("library.db")).getState("reader_mode") == "paged")
    check("重启后恢复分页模式", AppState(LibraryStore(dir.resolve("library.db"))).readerMode == ReaderMode.PAGED)

    println("[6/14] 设置：固定线路")
    withShelf.pinLine("https://example.test")
    check("固定线路已写入", LibraryStore(dir.resolve("library.db")).getState("pinned_line") == "https://example.test")
    check("当前线路已切换", withShelf.line == "https://example.test")

    println("[7/14] 内容源持久化")
    LibraryStore(dir.resolve("library.db")).putState("content_source", "jm")
    check("重启后恢复 JM 源", AppState(LibraryStore(dir.resolve("library.db"))).source == ContentSource.JM)

    println("[8/14] 窗口几何持久化")
    withShelf.saveWindowBounds(x = 120, y = 80, width = 1440, height = 900, maximized = false)
    val restored = AppState(LibraryStore(dir.resolve("library.db"))).windowBounds
    check("位置已保存", restored.x == 120 && restored.y == 80, "${restored.x},${restored.y}")
    check("尺寸已保存", restored.width == 1440 && restored.height == 900, "${restored.width}x${restored.height}")
    check("最大化状态已保存", restored.maximized == false)
    withShelf.saveWindowBounds(x = 0, y = 0, width = 800, height = 600, maximized = true)
    check("最大化标记可读回", AppState(LibraryStore(dir.resolve("library.db"))).windowBounds.maximized)

    println("[9/14] 书架分类")
    val catStore = LibraryStore(dir.resolve("library.db"))
    val catId = catStore.createCategory("收藏夹A")
    check("新建分类返回 id", catId != null && catId > 0, "$catId")
    check("重名不重复创建", catStore.createCategory("收藏夹A") == catId)
    check("分类列表可见", catStore.categories().any { it.name == "收藏夹A" })
    catStore.addToShelf(ShelfItem(mangaId = "m-cat", title = "分类测试"))
    catStore.setCategory("m-cat", catId!!)
    check("归类后出现在该分类", catStore.shelfIn(catId).any { it.mangaId == "m-cat" })
    check("未分类里不再有它", catStore.shelfIn(0).none { it.mangaId == "m-cat" })
    catStore.deleteCategory(catId)
    check("删分类后书回到未分类", catStore.shelfIn(0).any { it.mangaId == "m-cat" })
    check("分类已删除", catStore.categories().none { it.id == catId })

    println("[10/14] 老库升级（回归：缺 shelf_category 表会在读分类时崩）")
    val oldDb = dir.resolve("old-schema.db")
    java.sql.DriverManager.getConnection("jdbc:sqlite:${oldDb.toAbsolutePath()}").use { conn ->
        conn.createStatement().use { st ->
            st.executeUpdate(
                "CREATE TABLE shelf_item (manga_id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL DEFAULT '', " +
                    "cover_url TEXT NOT NULL DEFAULT '', author TEXT NOT NULL DEFAULT '', " +
                    "on_shelf INTEGER NOT NULL DEFAULT 0, added_at INTEGER NOT NULL DEFAULT 0, " +
                    "last_read_at INTEGER NOT NULL DEFAULT 0, last_chapter_id TEXT NOT NULL DEFAULT '', " +
                    "last_chapter_name TEXT NOT NULL DEFAULT '', last_page INTEGER NOT NULL DEFAULT 0, " +
                    "last_page_total INTEGER NOT NULL DEFAULT 0)",
            )
            st.executeUpdate("CREATE TABLE app_state (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL DEFAULT '')")
            st.executeUpdate("INSERT INTO shelf_item(manga_id, title, on_shelf) VALUES ('old-1', '老书', 1)")
        }
    }
    val upgraded = LibraryStore(oldDb)
    check("升级后能读分类（原本会抛 no such table）", runCatching { upgraded.categories() }.isSuccess)
    check("老数据还在", upgraded.shelf().any { it.mangaId == "old-1" })
    check("老条目落在未分类", upgraded.shelfIn(0).any { it.mangaId == "old-1" })
    check("升级后能写分类", upgraded.createCategory("升级分类") != null)

    println("[11/14] 备份导出 / 导入 / 统计")
    val srcStore = LibraryStore(dir.resolve("backup-src.db"))
    srcStore.addToShelf(ShelfItem(mangaId = "b1", title = "备份书", onShelf = true, lastChapterId = "c1", lastPage = 5, lastPageTotal = 20))
    val cid = srcStore.createCategory("备份分类")!!
    srcStore.setCategory("b1", cid)
    val backupText = srcStore.exportBackup()
    check("导出不是空串", backupText.length > 20, "${backupText.length} 字节")

    val dstStore = LibraryStore(dir.resolve("backup-dst.db"))
    val imported = runCatching { dstStore.importBackup(backupText) }
    check("导入成功", imported.isSuccess, imported.exceptionOrNull()?.message ?: "")
    check("导入条数正确", imported.getOrNull() == 1, "${imported.getOrNull()}")
    val restoredItem = dstStore.get("b1")
    check("条目内容一致", restoredItem?.title == "备份书" && restoredItem?.lastPage == 5, "${restoredItem?.title}/${restoredItem?.lastPage}")
    check("分类被重建并关联", dstStore.categories().any { it.name == "备份分类" } && (restoredItem?.categoryId ?: 0) > 0)
    check("坏数据不崩", runCatching { dstStore.importBackup("{not json") }.isFailure)

    val stats = dstStore.readStats()
    check("统计：书架数", stats.shelfCount == 1, "${stats.shelfCount}")
    check("统计：分类数", stats.categories == 1, "${stats.categories}")

    println("[12/14] 来源与章节数（更新检查依赖）")
    val updStore = LibraryStore(dir.resolve("update.db"))
    updStore.addToShelf(ShelfItem(mangaId = "u1", title = "更新测试", onShelf = true, source = "jm", knownChapters = 5))
    val u1 = updStore.get("u1")
    check("来源已保存", u1?.source == "jm", u1?.source ?: "")
    check("已知章节数已保存", u1?.knownChapters == 5, "${u1?.knownChapters}")
    updStore.setKnownChapters("u1", 9)
    check("章节数可更新", updStore.get("u1")?.knownChapters == 9, "${updStore.get("u1")?.knownChapters}")

    println("[13/14] 本地漫画库（CBZ / 文件夹）")
    val localRoot = Files.createTempDirectory("zycomic-local")
    // 造一个 3 页的 cbz
    val cbz = localRoot.resolve("我的漫画.cbz")
    java.util.zip.ZipOutputStream(Files.newOutputStream(cbz)).use { zip ->
        listOf("001.png", "002.png", "003.png").forEach { name ->
            zip.putNextEntry(java.util.zip.ZipEntry(name))
            zip.write(byteArrayOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte()))
            zip.closeEntry()
        }
        // 混入非图片与 macOS 垃圾，应被忽略
        zip.putNextEntry(java.util.zip.ZipEntry("readme.txt")); zip.write("hi".toByteArray()); zip.closeEntry()
        zip.putNextEntry(java.util.zip.ZipEntry("__MACOSX/._001.png")); zip.write(byteArrayOf(1)); zip.closeEntry()
    }
    // 再造一个 2 页的图片文件夹
    val folder = localRoot.resolve("图片文件夹")
    Files.createDirectories(folder)
    listOf("a.jpg", "b.jpg").forEach { Files.write(folder.resolve(it), byteArrayOf(0xFF.toByte(), 0xD8.toByte())) }


    val entries = com.zycomic.app.local.LocalLibrary.scan(localRoot)
    check("扫描到 2 本", entries.size == 2, "${entries.size}")
    check("压缩包 3 页（忽略非图片）", entries.firstOrNull { it.title == "我的漫画" }?.pageCount == 3, "${entries.map { it.title to it.pageCount }}")
    check("文件夹 2 页", entries.firstOrNull { it.title == "图片文件夹" }?.pageCount == 2)

    val cache = dir.resolve("localcache")
    val archivePages = com.zycomic.app.local.LocalLibrary.pages(cbz.toString(), cache)
    check("解压出 3 页", archivePages.size == 3, "${archivePages.size}")
    check("页是 file://", archivePages.all { it.startsWith("file:") })
    check("重复取页命中缓存", com.zycomic.app.local.LocalLibrary.pages(cbz.toString(), cache) == archivePages)
    check("文件夹页数为 2", com.zycomic.app.local.LocalLibrary.pages(folder.toString(), cache).size == 2)

    println("[14/14] 换源迁移")
    val mStore = LibraryStore(dir.resolve("migrate.db"))
    mStore.addToShelf(ShelfItem(mangaId = "old-id", title = "旧书", onShelf = true, source = "manwa", knownChapters = 3))
    val migrator = AppState(mStore)
    migrator.applyMigration(
        "old-id",
        com.zycomic.app.desktop.SearchHit(
            Manga(id = "new-id", name = "新书", author = "作者"),
            com.zycomic.app.desktop.ContentSource.JM,
        ),
    )
    check("旧条目已移除", mStore.get("old-id") == null)
    check("新条目已加入", mStore.get("new-id")?.onShelf == true)
    check("新条目来源为 jm", mStore.get("new-id")?.source == "jm", mStore.get("new-id")?.source ?: "")
    check("新条目标题正确", mStore.get("new-id")?.title == "新书")

    println()
    println("自检结果: $passed 通过 / $failed 失败")
    exitProcess(if (failed == 0) 0 else 1)
}
