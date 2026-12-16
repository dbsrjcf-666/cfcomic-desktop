package com.zycomic.app.storage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.zycomic.app.core.ZyJson
import com.zycomic.app.storage.db.DesktopDb
import com.zycomic.app.storage.db.Shelf_item
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Comparator

/**
 * 书架上的一条漫画。
 *
 * [onShelf] 区分"书架"和"历史"：
 * - true  → 用户主动收藏，显示在书架上；
 * - false → 只是读过（打开过阅读器），作为"继续阅读"的历史记录。
 *
 * 两者共用一张表，是为了让"继续阅读"不用再维护第二套 ID 映射。
 * Android 端对应 komikku 的 library + history 两张表。
 */
@Serializable
data class ShelfItem(
    val mangaId: String,
    val title: String = "",
    val coverUrl: String = "",
    val author: String = "",
    val onShelf: Boolean = false,
    val addedAt: Long = 0,
    val lastReadAt: Long = 0,
    val lastChapterId: String = "",
    val lastChapterName: String = "",
    val lastPage: Int = 0,
    val lastPageTotal: Int = 0,
    val categoryId: Long = 0,
    /** 来源标识（manwa / jm / picacg / local），更新检查时用。 */
    val source: String = "manwa",
    /** 上次已知的章节数，用来判断"有没有新章节"。 */
    val knownChapters: Int = 0,
    /** 内容类型：漫画还是小说。漫画/小说书架与历史靠它区分，不靠 [source] 前缀。 */
    val kind: String = "",
) {
    val contentKind: ContentKindValue get() = ContentKind.of(kind)
}

/**
 * 内容类型：漫画 / 小说。
 *
 * 两种模式在存储上是同一张 `shelf_item` 表，但用 [kind] 列硬区分；
 * 这样「小说源改了命名」也不会让小说跑到漫画书架上。
 */
object ContentKind {
    const val COMIC = "comic"
    const val NOVEL = "novel"

    /** 由来源标识推断类型（历史数据兼容：`novel:*` 一律算小说）。 */
    fun fromSource(source: String): String =
        if (source.startsWith("novel", ignoreCase = true)) NOVEL else COMIC

    fun of(value: String): ContentKindValue =
        if (value.equals(NOVEL, ignoreCase = true)) ContentKindValue.NOVEL else ContentKindValue.COMIC
}

enum class ContentKindValue(val id: String) {
    COMIC(ContentKind.COMIC),
    NOVEL(ContentKind.NOVEL),
}

/** 书架分类；id=0 表示"未分类"，不会作为一行存在。 */
@Serializable
data class ShelfCategory(
    val id: Long,
    val name: String,
)

/** 旧版 JSON 存储的根结构，只用于一次性迁移。 */
@Serializable
data class LibraryState(
    val version: Int = 1,
    val items: List<ShelfItem> = emptyList(),
)

/**
 * 书架/历史/阅读进度存储（SQLite）。
 *
 * 从 JSON 单文件升级到 SQLite 的原因：
 * - JSON 每次写入都是整文件重写，两个实例同时开会互相覆盖；
 * - 有事务保证，进程中途被杀不会写出半截状态；
 * - 后面要加排序/搜索/分类，SQL 比内存过滤合适。
 *
 * 落盘在 `%APPDATA%\ZYComic\library.db`（Android 端用的是 komikku 自己的数据库，
 * 所以这里用 JDBC 驱动，只放在 jvm 源集）。
 *
 * 首次打开时会检测同目录的 `library.json`，把旧数据导入后改名成 `library.json.migrated`。
 */
class LibraryStore(dbPath: Path = defaultPath()) {

    private val driver: SqlDriver
    private val db: DesktopDb
    private val queries get() = db.libraryQueries

    init {
        val absolute = dbPath.toAbsolutePath()
        Files.createDirectories(absolute.parent)
        backupBeforeOpen(absolute)
        // 打不开 / 结构损坏时：把坏库挪走再建新库，至少保证能启动
        val opened = runCatching { JdbcSqliteDriver("jdbc:sqlite:$absolute") }
        driver = opened.getOrElse {
            runCatching {
                Files.move(
                    absolute,
                    absolute.resolveSibling("library.corrupt-${System.currentTimeMillis()}.db"),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            JdbcSqliteDriver("jdbc:sqlite:$absolute")
        }
        // 多协程同时写库时，WAL + busy_timeout 能避免 "database is locked" 直接抛错
        runCatching { driver.execute(null, "PRAGMA journal_mode=WAL", 0) }
        runCatching { driver.execute(null, "PRAGMA busy_timeout=5000", 0) }
        runCatching { driver.execute(null, "PRAGMA synchronous=NORMAL", 0) }
        db = DesktopDb(driver)
        val initialized = runCatching { queries.countAll().executeAsOne() }.isSuccess
        if (!initialized) {
            runCatching { DesktopDb.Schema.create(driver) }
        } else {
            // 老库升级：SQLite 的 ADD COLUMN / CREATE TABLE 都不幂等，用 IF NOT EXISTS 或吞异常
            // 注意两件事都要做——只补列不建表会在读分类时崩（升级路径踩过）。
            runCatching {
                driver.execute(null, "ALTER TABLE shelf_item ADD COLUMN category_id INTEGER NOT NULL DEFAULT 0", 0)
            }
            runCatching {
                driver.execute(
                    null,
                    "CREATE TABLE IF NOT EXISTS shelf_category (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)",
                    0,
                )
            }
            runCatching {
                driver.execute(null, "ALTER TABLE shelf_item ADD COLUMN source TEXT NOT NULL DEFAULT 'manwa'", 0)
            }
            runCatching {
                driver.execute(null, "ALTER TABLE shelf_item ADD COLUMN known_chapters INTEGER NOT NULL DEFAULT 0", 0)
            }
            // 漫画/小说分离：补 kind 列，并按历史上的 source 前缀回填（可重复执行）
            runCatching {
                driver.execute(null, "ALTER TABLE shelf_item ADD COLUMN kind TEXT NOT NULL DEFAULT 'comic'", 0)
            }
            runCatching {
                driver.execute(
                    null,
                    "UPDATE shelf_item SET kind = 'novel' WHERE source LIKE 'novel%' AND kind <> 'novel'",
                    0,
                )
            }
        }
        migrateLegacyJson(dbPath)
    }

    /** 每天首次启动把库备份到 backup\，只保留最近 5 份。 */
    private fun backupBeforeOpen(dbPath: Path) {
        runCatching {
            if (!Files.exists(dbPath) || Files.size(dbPath) < 4096) return
            val backupDir = dbPath.parent.resolve("backup")
            Files.createDirectories(backupDir)
            val stamp = java.time.LocalDate.now().toString()
            val target = backupDir.resolve("library-$stamp.db")
            if (!Files.exists(target)) {
                Files.copy(dbPath, target, StandardCopyOption.REPLACE_EXISTING)
            }
            Files.list(backupDir).use { stream ->
                val olds = stream.filter { it.fileName.toString().startsWith("library-") }
                    .sorted(Comparator.reverseOrder())
                    .toList()
                olds.drop(5).forEach { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }

    // ==================== 查询 ====================

    fun items(): List<ShelfItem> = queries.selectAll().executeAsList().map { it.toModel() }

    fun shelf(): List<ShelfItem> = queries.selectShelf().executeAsList().map { it.toModel() }

    /** 按内容类型取书架（漫画 / 小说）。 */
    fun shelf(kind: ContentKindValue): List<ShelfItem> =
        queries.selectShelfByKind(kind.id).executeAsList().map { it.toModel() }

    /** 最近读过（含书架项），按阅读时间倒序。 */
    fun recent(limit: Int = 20): List<ShelfItem> =
        queries.selectRecent(limit.toLong()).executeAsList().map { it.toModel() }

    /** 按内容类型取历史（漫画 / 小说各自独立）。 */
    fun recent(kind: ContentKindValue, limit: Int = 20): List<ShelfItem> =
        queries.selectRecentByKind(kind.id, limit.toLong()).executeAsList().map { it.toModel() }

    fun get(mangaId: String): ShelfItem? =
        queries.selectById(mangaId).executeAsOneOrNull()?.toModel()

    fun isOnShelf(mangaId: String): Boolean = get(mangaId)?.onShelf == true

    fun count(): Long = queries.countAll().executeAsOne()

    // ==================== 修改 ====================

    /** 加入书架（已存在则只置位，不覆盖已有进度）。 */
    fun addToShelf(item: ShelfItem) {
        val existing = get(item.mangaId)
        // kind 未显式给定时按 source 推断，保证老调用方（漫画）不用改
        val explicitKind = item.kind.ifBlank { ContentKind.fromSource(item.source) }
        val merged = if (existing == null) {
            item.copy(onShelf = true, addedAt = item.addedAt.takeIf { it > 0 } ?: now(), kind = explicitKind)
        } else {
            existing.copy(
                onShelf = true,
                title = item.title.ifBlank { existing.title },
                coverUrl = item.coverUrl.ifBlank { existing.coverUrl },
                author = item.author.ifBlank { existing.author },
                addedAt = existing.addedAt.takeIf { it > 0 } ?: now(),
                kind = explicitKind,
            )
        }
        upsert(merged)
    }

    /** 移出书架。进度记录保留（变成一条历史）。 */
    fun removeFromShelf(mangaId: String) {
        queries.setOnShelf(onShelf = 0, mangaId = mangaId)
    }

    /** 彻底删除一条记录（书架 + 历史）。 */
    fun forget(mangaId: String) {
        queries.deleteById(mangaId)
    }

    /** 只清阅读进度，保留书架状态。 */
    fun clearProgressOnly(mangaId: String) {
        queries.clearProgress(mangaId)
    }

    /** 清空阅读历史（保留书架上的条目）。 */
    fun clearHistory(): Int {
        val doomed = items().filterNot { it.onShelf }
        doomed.forEach { queries.deleteById(it.mangaId) }
        return doomed.size
    }

    /**
     * 记录阅读进度。不存在就按"历史记录"新建（onShelf 保持原值）。
     *
     * @return true 表示状态确实变了（调用方可以据此决定是否刷新 UI）
     */
    fun recordProgress(
        mangaId: String,
        title: String,
        coverUrl: String,
        chapterId: String,
        chapterName: String,
        page: Int,
        total: Int,
        /** 来源标识（manwa / jm / picacg / local / plugin），历史页据此切源。 */
        source: String = "manwa",
    ): Boolean {
        val existing = get(mangaId)
        val changed = existing == null || existing.lastPage != page || existing.lastChapterId != chapterId

        if (existing == null) {
            upsert(
                ShelfItem(
                    mangaId = mangaId,
                    title = title,
                    coverUrl = coverUrl,
                    onShelf = false,
                    addedAt = now(),
                    lastReadAt = now(),
                    lastChapterId = chapterId,
                    lastChapterName = chapterName,
                    lastPage = page,
                    lastPageTotal = total,
                    source = source,
                    kind = ContentKind.fromSource(source),
                ),
            )
        } else {
            queries.updateProgress(
                title = title.ifBlank { existing.title },
                cover_url = coverUrl.ifBlank { existing.coverUrl },
                last_read_at = now(),
                last_chapter_id = chapterId,
                last_chapter_name = chapterName,
                last_page = page.toLong(),
                last_page_total = total.toLong(),
                manga_id = mangaId,
            )
        }
        // 来源可能在这次阅读时才确定（比如从历史/全局搜索进来的旧记录），补写一次
        if (existing?.source != source) {
            runCatching { queries.updateSource(source = source, manga_id = mangaId) }
        }
        return changed
    }

    /** 修正某条记录的来源（历史里老数据可能标错）。 */
    fun setSource(mangaId: String, source: String) {
        runCatching { queries.updateSource(source = source, manga_id = mangaId) }
        runCatching { queries.setKind(ContentKind.fromSource(source), mangaId) }
    }

    // ==================== 运行期状态（键值） ====================

    /** 阅读统计（从已有数据推导，不额外记流水）。 */
    fun readStats(): ReadStats {
        val all = items()
        return ReadStats(
            shelfCount = all.count { it.onShelf },
            historyCount = all.count { it.lastReadAt > 0 },
            chaptersStarted = all.count { it.lastChapterId.isNotBlank() },
            pagesRead = all.sumOf { it.lastPage.toLong() },
            pagesTotal = all.sumOf { it.lastPageTotal.toLong() },
            categories = categories().size,
        )
    }
    /** 记录某本书当前已知的章节数。 */
    fun setKnownChapters(mangaId: String, count: Int) {
        queries.setKnownChapters(count = count.toLong(), mangaId = mangaId)
    }

    /** 记录来源标识。 */

    /**
     * 导出为 JSON（书架条目 + 分类 + 键值状态）。
     *
     * 不做 protobuf：桌面端只服务自己，JSON 可读、可手改、跨版本容错好。
     * 导入时按 mangaId 覆盖，不删除备份里没有的条目。
     */
    fun exportBackup(): String {
        val payload = BackupPayload(
            version = 1,
            exportedAt = System.currentTimeMillis(),
            items = items(),
            categories = categories(),
            // 备份里不放凭据：token/密码/代理都属于本机隐私，导出的文件可能被分享
            state = queries.selectAllState().executeAsList()
                .filterNot { isSensitiveStateKey(it.key) }
                .associate { it.key to it.value_ },
        )
        return BackupJson.encodeToString(BackupPayload.serializer(), payload)
    }

    /** 导入备份，返回导入的条目数；格式不对抛 [IllegalArgumentException]。 */
    fun importBackup(json: String): Int {
        val payload = runCatching { BackupJson.decodeFromString(BackupPayload.serializer(), json) }
            .getOrElse { throw IllegalArgumentException("备份文件格式不正确：${it.message?.take(80)}") }

        // 分类先按名字对齐，拿到新 id 再映射条目
        val idMap = mutableMapOf<Long, Long>()
        payload.categories.forEach { category ->
            val existing = categories().firstOrNull { it.name.equals(category.name, ignoreCase = true) }
            val id = existing?.id ?: (createCategory(category.name) ?: 0L)
            if (id > 0) idMap[category.id] = id
        }

        payload.items.forEach { item ->
            val mapped = item.copy(categoryId = idMap[item.categoryId] ?: 0L)
            upsert(mapped)
        }
        payload.state.forEach { (key, value) -> putState(key, value) }
        return payload.items.size
    }
    // ==================== 书架分类 ====================

    fun categories(): List<ShelfCategory> =
        queries.selectCategories().executeAsList().map { ShelfCategory(id = it.id, name = it.name) }

    fun createCategory(name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val existing = categories().firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        if (existing != null) return existing.id
        queries.insertCategory(name = trimmed, sort = 0)
        return queries.selectCategories().executeAsList().lastOrNull()?.id
    }

    fun renameCategory(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        queries.renameCategory(name = trimmed, id = id)
    }

    /** 删除分类，条目回到"未分类"（不删书）。 */
    fun deleteCategory(id: Long) {
        queries.clearCategory(categoryId = id)
        queries.deleteCategory(id = id)
    }

    fun setCategory(mangaId: String, categoryId: Long) {
        queries.setCategory(categoryId = categoryId, mangaId = mangaId)
    }

    fun shelfIn(categoryId: Long): List<ShelfItem> =
        if (categoryId == 0L) {
            queries.selectShelfUncategorized().executeAsList().map { it.toModel() }
        } else {
            queries.selectShelfByCategory(categoryId = categoryId).executeAsList().map { it.toModel() }
        }

    fun countInCategory(categoryId: Long): Long = queries.countInCategory(categoryId = categoryId).executeAsOne()
    fun getState(key: String): String? = queries.getState(key).executeAsOneOrNull()

    fun putState(key: String, value: String) {
        queries.putState(key, value)
    }

    // ==================== 内部 ====================

    private fun upsert(item: ShelfItem) {
        queries.upsert(
            manga_id = item.mangaId,
            title = item.title,
            cover_url = item.coverUrl,
            author = item.author,
            on_shelf = if (item.onShelf) 1 else 0,
            added_at = item.addedAt,
            last_read_at = item.lastReadAt,
            last_chapter_id = item.lastChapterId,
            last_chapter_name = item.lastChapterName,
            last_page = item.lastPage.toLong(),
            last_page_total = item.lastPageTotal.toLong(),
            category_id = item.categoryId,
            source = item.source,
            known_chapters = item.knownChapters.toLong(),
            kind = item.kind.ifBlank { ContentKind.fromSource(item.source) },
        )
    }

    private fun Shelf_item.toModel(): ShelfItem = ShelfItem(
        mangaId = manga_id,
        title = title,
        coverUrl = cover_url,
        author = author,
        onShelf = on_shelf != 0L,
        addedAt = added_at,
        lastReadAt = last_read_at,
        lastChapterId = last_chapter_id,
        lastChapterName = last_chapter_name,
        lastPage = last_page.toInt(),
        lastPageTotal = last_page_total.toInt(),
        categoryId = category_id,
        source = source,
        kind = kind.ifBlank { ContentKind.fromSource(source) },
        knownChapters = known_chapters.toInt(),
    )

    /** 把旧版 `library.json` 导入数据库后改名，避免重复导入。 */
    private fun migrateLegacyJson(dbPath: Path) {
        val legacy = dbPath.toAbsolutePath().resolveSibling("library.json")
        if (!Files.exists(legacy)) return

        if (count() == 0L) {
            runCatching {
                val state = ZyJson.decodeFromString<LibraryState>(
                    Files.readAllBytes(legacy).decodeToString(),
                )
                state.items.forEach { upsert(it) }
            }
        }
        runCatching {
            Files.move(
                legacy,
                legacy.resolveSibling("library.json.migrated"),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    companion object {
        fun defaultPath(): Path {
            val appData = System.getenv("APPDATA")
            val base = if (!appData.isNullOrBlank()) {
                Path.of(appData, "ZYComic")
            } else {
                Path.of(System.getProperty("user.home"), ".zycomic")
            }
            return base.resolve("library.db")
        }

        private fun now(): Long = System.currentTimeMillis()
    }
}
