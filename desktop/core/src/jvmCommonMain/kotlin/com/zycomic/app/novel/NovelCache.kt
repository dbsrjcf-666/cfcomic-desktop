package com.zycomic.app.novel

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path

/** 缓存目录里的一本书的元信息。 */
@Serializable
data class NovelCacheMeta(
    val bookUrl: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val sourceName: String = "",
    val chapters: List<CachedChapter> = emptyList(),
    val updatedAt: Long = 0,
)

@Serializable
data class CachedChapter(val title: String, val url: String)

/**
 * 小说离线缓存。
 *
 * 目录结构：`%APPDATA%\CFComic\novel_cache\<url 哈希>\meta.json` + `<index>.txt`。
 * 阅读时优先读缓存，网络失败也能继续看。
 */
object NovelCache {

    private val dir: Path by lazy {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        Path.of(base, "CFComic", "novel_cache").also { runCatching { Files.createDirectories(it) } }
    }

    private fun key(bookUrl: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(bookUrl.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun bookDir(bookUrl: String): Path = dir.resolve(key(bookUrl))

    /** 某本书的缓存目录（诊断/测试用）。 */
    fun directoryOf(bookUrl: String): Path = bookDir(bookUrl)

    fun hasMeta(bookUrl: String): Boolean = runCatching {
        Files.exists(bookDir(bookUrl).resolve("meta.json"))
    }.getOrDefault(false)

    fun readMeta(bookUrl: String): NovelCacheMeta? = runCatching {
        val file = bookDir(bookUrl).resolve("meta.json")
        if (!Files.exists(file)) return null
        NovelRuleJson.decodeFromString<NovelCacheMeta>(Files.readAllBytes(file).toString(Charsets.UTF_8))
    }.getOrNull()

    fun writeMeta(meta: NovelCacheMeta) = runCatching {
        val dir = bookDir(meta.bookUrl)
        Files.createDirectories(dir)
        writeAtomically(dir.resolve("meta.json"), NovelRuleJson.encodeToString(meta).toByteArray())
    }

    fun readChapter(bookUrl: String, index: Int): String? = runCatching {
        val file = bookDir(bookUrl).resolve("$index.txt")
        if (!Files.exists(file)) null else Files.readAllBytes(file).toString(Charsets.UTF_8)
    }.getOrNull()

    /** 写入一章正文；返回是否真的写成功（失败不抛异常，由调用方统计）。 */
    fun writeChapter(bookUrl: String, index: Int, text: String): Boolean = runCatching {
        val dir = bookDir(bookUrl)
        Files.createDirectories(dir)
        writeAtomically(dir.resolve("$index.txt"), text.toByteArray())
        true
    }.getOrDefault(false)

    /** 先写临时文件再原子替换：进程被杀也不会留下半截文件。 */
    private fun writeAtomically(target: java.nio.file.Path, bytes: ByteArray) {
        val tmp = target.resolveSibling(target.fileName.toString() + ".tmp")
        Files.write(tmp, bytes)
        runCatching {
            Files.move(
                tmp,
                target,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        }.onFailure {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun cachedCount(bookUrl: String): Int = runCatching {
        val dir = bookDir(bookUrl)
        if (!Files.isDirectory(dir)) 0 else Files.list(dir).use { stream ->
            stream.toList().count { it.fileName.toString().endsWith(".txt") }
        }
    }.getOrDefault(0)

    /** 已缓存的章节下标集合（目录里标「已缓存」用）。 */
    fun cachedIndexes(bookUrl: String): Set<Int> = runCatching {
        val dir = bookDir(bookUrl)
        if (!Files.isDirectory(dir)) return emptySet()
        Files.list(dir).use { stream ->
            stream.toList().mapNotNull { path ->
                path.fileName.toString().removeSuffix(".txt").toIntOrNull()
            }.toSet()
        }
    }.getOrDefault(emptySet())

    fun clearBook(bookUrl: String) = runCatching {
        val dir = bookDir(bookUrl)
        if (!Files.isDirectory(dir)) return@runCatching
        Files.list(dir).use { stream -> stream.toList() }.forEach { Files.deleteIfExists(it) }
        Files.deleteIfExists(dir)
    }

    /** 列出所有已缓存的书（小说缓存管理页用）。 */
    fun listBooks(): List<NovelCacheMeta> = runCatching {
        if (!Files.isDirectory(dir)) return emptyList()
        Files.list(dir).use { stream ->
            stream.toList()
                .filter { Files.isDirectory(it) }
                .mapNotNull { folder ->
                    val file = folder.resolve("meta.json")
                    if (!Files.exists(file)) null
                    else runCatching {
                        NovelRuleJson.decodeFromString<NovelCacheMeta>(
                            Files.readAllBytes(file).toString(Charsets.UTF_8),
                        )
                    }.getOrNull()
                }
                .sortedByDescending { it.updatedAt }
        }
    }.getOrDefault(emptyList())

    /** 某本书缓存占用的字节数。 */
    fun sizeOf(bookUrl: String): Long = runCatching {
        val folder = bookDir(bookUrl)
        if (!Files.isDirectory(folder)) return 0L
        Files.walk(folder).use { stream -> stream.toList() }
            .filter { Files.isRegularFile(it) }
            .sumOf { runCatching { Files.size(it) }.getOrDefault(0L) }
    }.getOrDefault(0L)

    fun sizeBytes(): Long = runCatching {
        if (!Files.isDirectory(dir)) return 0L
        Files.walk(dir).use { stream -> stream.toList() }
            .filter { Files.isRegularFile(it) }
            .sumOf { runCatching { Files.size(it) }.getOrDefault(0L) }
    }.getOrDefault(0L)
}

/**
 * 给任意书源套一层离线缓存：先读缓存，读不到再走网络并写回。
 */
class CachedNovelSource(
    private val inner: NovelSource,
    private val bookUrl: String,
) : NovelSource {

    override val id: String = inner.id
    override val name: String = inner.name
    override val baseUrl: String = inner.baseUrl

    override suspend fun search(keyword: String): List<NovelHit> = inner.search(keyword)

    override suspend fun detail(url: String): NovelInfo {
        val remote = runCatching { inner.detail(url) }.getOrNull()
        val meta = NovelCache.readMeta(bookUrl)
        return when {
            remote != null -> remote
            meta != null -> NovelInfo(bookUrl, meta.title, meta.author, meta.cover, "（离线缓存）")
            else -> throw java.io.IOException("没有网络，也没有缓存")
        }
    }

    override suspend fun chapters(url: String): List<NovelChapter> {
        val remote = runCatching { inner.chapters(url) }.getOrDefault(emptyList())
        if (remote.isNotEmpty()) return remote
        val meta = NovelCache.readMeta(bookUrl) ?: return emptyList()
        return meta.chapters.map { NovelChapter(it.title, it.url) }
    }

    override suspend fun content(url: String): String {
        val index = runCatching { inner.chapters(bookUrl) }.getOrNull()
            ?.indexOfFirst { it.url == url }
            ?.takeIf { it >= 0 }
        val cachedIndex = index ?: NovelCache.readMeta(bookUrl)
            ?.chapters?.indexOfFirst { it.url == url }?.takeIf { it >= 0 } ?: -1
        if (cachedIndex >= 0) {
            NovelCache.readChapter(bookUrl, cachedIndex)?.let { return it }
        }
        val text = inner.content(url)
        if (cachedIndex >= 0 && text.isNotBlank()) NovelCache.writeChapter(bookUrl, cachedIndex, text)
        return text
    }
}
