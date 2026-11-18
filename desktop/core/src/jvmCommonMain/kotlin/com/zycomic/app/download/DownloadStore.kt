package com.zycomic.app.download

import com.zycomic.app.core.ZyJson
import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * 已下载章节的元信息。
 * 存在章节目录下的 `meta.json`，用于离线阅读时恢复章节名与页数。
 */
@Serializable
data class ChapterMeta(
    val mangaId: String = "",
    val chapterId: String = "",
    val mangaTitle: String = "",
    val chapterName: String = "",
    val pageCount: Int = 0,
    val bytes: Long = 0,
    val updatedAt: Long = 0,
)

/**
 * 下载目录管理。
 *
 * 目录布局：
 * ```
 * <root>/<mangaId>/<chapterId>/000.webp, 001.webp, ...
 *                              meta.json
 * ```
 *
 * 用"零填充的序号文件名"而不是原始文件名：原始 URL 的路径里带 book id 和随机名，
 * 直接用会又长又容易撞名；序号还能让"缺页检测"和离线排序变得简单。
 *
 * 对应 Android 端的 `DownloadManager` + `DownloadProvider`（用 SQLite 记录状态）。
 * 桌面版先不建表：状态完全由文件系统推导（有 meta.json 且页数齐 = 已下载），
 * P1 迁 SQLite 时再补"下载中"的持久化状态。
 */
/** 未完成下载任务的持久化记录（重启后恢复队列）。 */
@Serializable
data class QueuedTask(
    val mangaId: String = "",
    val mangaTitle: String = "",
    val chapterId: String = "",
    val chapterName: String = "",
    val pages: List<String> = emptyList(),
    val attempts: Int = 0,
    /** QUEUED / RUNNING / FAILED，重启恢复时决定是否自动重跑 */
    val state: String = "QUEUED",
)

class DownloadStore(private val root: Path = defaultRoot()) {

    private fun queueFile(): Path = root.resolve("queue.json")

    fun saveQueue(tasks: List<QueuedTask>) {
        runCatching {
            Files.createDirectories(root)
            val target = queueFile()
            val tmp = root.resolve("queue.json.tmp")
            Files.write(tmp, ZyJson.encodeToString(tasks).toByteArray())
            runCatching { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
                .onFailure { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING) }
        }
    }

    fun loadQueue(): List<QueuedTask> = runCatching {
        val file = queueFile()
        if (!Files.exists(file)) emptyList()
        else ZyJson.decodeFromString<List<QueuedTask>>(Files.readAllBytes(file).decodeToString())
    }.getOrDefault(emptyList())

    fun root(): Path = root

    fun chapterDir(mangaId: String, chapterId: String): Path = root.resolve(safe(mangaId)).resolve(safe(chapterId))

    fun pageFile(mangaId: String, chapterId: String, index: Int): Path =
        chapterDir(mangaId, chapterId).resolve("%03d.webp".format(index))

    /** 已落盘的页文件，按序号排序。 */
    fun localPages(mangaId: String, chapterId: String): List<Path> {
        val dir = chapterDir(mangaId, chapterId)
        if (!Files.isDirectory(dir)) return emptyList()
        return Files.list(dir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".webp") }
                .sorted()
                .toList()
        }
    }

    fun readMeta(mangaId: String, chapterId: String): ChapterMeta? {
        val meta = chapterDir(mangaId, chapterId).resolve("meta.json")
        if (!Files.exists(meta)) return null
        return runCatching { ZyJson.decodeFromString<ChapterMeta>(Files.readAllBytes(meta).decodeToString()) }.getOrNull()
    }

    fun writeMeta(meta: ChapterMeta) {
        val dir = chapterDir(meta.mangaId, meta.chapterId)
        Files.createDirectories(dir)
        val target = dir.resolve("meta.json")
        val tmp = dir.resolve("meta.json.tmp")
        Files.write(tmp, ZyJson.encodeToString(ChapterMeta.serializer(), meta).toByteArray())
        runCatching { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            .onFailure { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING) }
    }

    fun writePage(mangaId: String, chapterId: String, index: Int, bytes: ByteArray): Path {
        val dir = chapterDir(mangaId, chapterId)
        Files.createDirectories(dir)
        val target = pageFile(mangaId, chapterId, index)
        val tmp = dir.resolve("%03d.webp.tmp".format(index))
        Files.write(tmp, bytes)
        runCatching { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            .onFailure { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING) }
        return target
    }

    /** 是否已完整下载（meta 存在且页数达到 meta.pageCount）。 */
    fun isComplete(mangaId: String, chapterId: String): Boolean {
        val meta = readMeta(mangaId, chapterId) ?: return false
        if (meta.pageCount <= 0) return false
        return localPages(mangaId, chapterId).size >= meta.pageCount
    }

    /** 已完整下载的章节（扫描两级目录）。 */
    fun downloadedChapters(): List<ChapterMeta> {
        if (!Files.isDirectory(root)) return emptyList()
        val result = mutableListOf<ChapterMeta>()
        Files.list(root).use { mangas ->
            mangas.filter { Files.isDirectory(it) }.forEach { mangaDir ->
                Files.list(mangaDir).use { chapters ->
                    chapters.filter { Files.isDirectory(it) }.forEach { chapterDir ->
                        val meta = chapterDir.resolve("meta.json")
                        if (Files.exists(meta)) {
                            runCatching { ZyJson.decodeFromString<ChapterMeta>(Files.readAllBytes(meta).decodeToString()) }
                                .getOrNull()?.let { m ->
                                    if (isComplete(m.mangaId, m.chapterId)) result += m
                                }
                        }
                    }
                }
            }
        }
        return result.sortedByDescending { it.updatedAt }
    }

    fun removeChapter(mangaId: String, chapterId: String): Boolean {
        val dir = chapterDir(mangaId, chapterId)
        if (!Files.exists(dir)) return false
        return runCatching {
            Files.walk(dir).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
            true
        }.getOrDefault(false)
    }

    fun totalBytes(): Long {
        if (!Files.isDirectory(root)) return 0
        return Files.walk(root).use { stream -> stream.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum() }
    }

    /** 防止 mangaId/chapterId 里出现路径分隔符把目录结构打穿。 */
    private fun safe(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "_" }

    companion object {
        fun defaultRoot(): Path {
            val appData = System.getenv("APPDATA")
            val base = if (!appData.isNullOrBlank()) {
                Path.of(appData, "ZYComic")
            } else {
                Path.of(System.getProperty("user.home"), ".zycomic")
            }
            return base.resolve("downloads")
        }
    }
}
