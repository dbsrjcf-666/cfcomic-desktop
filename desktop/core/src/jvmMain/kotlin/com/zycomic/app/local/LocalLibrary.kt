package com.zycomic.app.local

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * 本地漫画库：扫描一个文件夹，把每个 `.cbz` / `.zip` 或图片文件夹当成一本"单话"漫画。
 *
 * 设计取舍：
 * - 不解压到内存：CBZ 动辄几百 MB，改为按页**懒解压**到缓存目录，返回 `file://` URL，
 *   复用已有的图片管道（下载离线阅读也走这条路径）。
 * - 缓存按"文件路径 + 修改时间"哈希分目录，文件变了会重新解压。
 * - 只认图片扩展名；压缩包里忽略目录项和 macOS 的 `__MACOSX`。
 */
object LocalLibrary {

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")

    /** 扫描结果中的一本书。 */
    data class Entry(
        val path: String,
        val title: String,
        val kind: Kind,
        val pageCount: Int,
    ) {
        enum class Kind { ARCHIVE, FOLDER }
    }

    /** 扫描根目录（不递归子目录，除了"图片文件夹"这种本身是一本的情况）。 */
    fun scan(root: Path): List<Entry> {
        if (!Files.isDirectory(root)) return emptyList()
        return Files.list(root).use { stream ->
            stream.toList()
                .mapNotNull { path ->
                    val name = path.fileName?.toString().orEmpty()
                    when {
                        Files.isRegularFile(path) && name.extensionIn(IMAGE_EXTENSIONS) -> null
                        Files.isRegularFile(path) && name.extensionIn(setOf("cbz", "zip")) -> {
                            val count = runCatching { listArchiveEntries(path).size }.getOrDefault(0)
                            if (count == 0) null else Entry(path.toString(), name.substringBeforeLast('.'), Entry.Kind.ARCHIVE, count)
                        }
                        Files.isDirectory(path) -> {
                            val count = listImages(path).size
                            if (count == 0) null else Entry(path.toString(), name, Entry.Kind.FOLDER, count)
                        }
                        else -> null
                    }
                }
                .sortedBy { it.title.lowercase() }
        }
    }

    /** 一本书的页 URL（懒解压到缓存目录）。 */
    fun pages(entryPath: String, cacheRoot: Path): List<String> {
        val path = Path.of(entryPath)
        return when {
            Files.isRegularFile(path) -> extractArchive(path, cacheRoot)
            Files.isDirectory(path) -> listImages(path).map { it.toUri().toString() }
            else -> emptyList()
        }
    }

    /** 封面：第一页。 */
    fun cover(entryPath: String, cacheRoot: Path): String? = pages(entryPath, cacheRoot).firstOrNull()

    // ==================== 内部 ====================

    private fun extractArchive(archive: Path, cacheRoot: Path): List<String> {
        val entries = runCatching { listArchiveEntries(archive) }.getOrDefault(emptyList())
        if (entries.isEmpty()) return emptyList()

        val stamp = runCatching { Files.getLastModifiedTime(archive).toMillis() }.getOrDefault(0L)
        val target = cacheRoot.resolve("${hashOf(archive.toString() + ":" + stamp)}")
        val expected = entries.mapIndexed { index, name -> target.resolve(index.toString().padStart(4, '0') + "." + name.extension()) }

        if (expected.all { Files.exists(it) }) return expected.map { it.toUri().toString() }

        runCatching {
            Files.createDirectories(target)
            ZipFile(archive.toFile()).use { zip ->
                entries.forEachIndexed { index, name ->
                    val file = expected[index]
                    if (Files.exists(file)) return@forEachIndexed
                    zip.getInputStream(zip.getEntry(name)).use { input ->
                        Files.newOutputStream(file).use { output -> input.copyTo(output) }
                    }
                }
            }
        }
        return expected.filter { Files.exists(it) }.map { it.toUri().toString() }
    }

    private fun listArchiveEntries(archive: Path): List<String> = ZipFile(archive.toFile()).use { zip ->
        zip.entries().toList()
            .filter { !it.isDirectory }
            .map { it.name }
            .filterNot { it.contains("__MACOSX") || it.startsWith(".") }
            .filter { name -> name.extensionIn(IMAGE_EXTENSIONS) }

            .sortedWith(compareBy({ it.substringBeforeLast('/') }, { naturalKey(it) }))
    }

    private fun listImages(dir: Path): List<Path> = runCatching {
        Files.list(dir).use { stream ->
            stream.toList()
                .filter { Files.isRegularFile(it) && it.fileName.toString().extensionIn(IMAGE_EXTENSIONS) }
                .sortedWith(compareBy { naturalKey(it.fileName.toString()) })
        }
    }.getOrDefault(emptyList())

    /** 自然排序：`2.jpg` 排在 `10.jpg` 前面。 */
    private fun naturalKey(name: String): String {
        val builder = StringBuilder()
        var index = 0
        while (index < name.length) {
            val ch = name[index]
            if (ch.isDigit()) {
                val start = index
                while (index < name.length && name[index].isDigit()) index++
                builder.append(name.substring(start, index).toLongOrNull()?.toString()?.padStart(12, '0') ?: "")
            } else {
                builder.append(ch.lowercaseChar())
                index++
            }
        }
        return builder.toString()
    }

    private fun String.extensionIn(set: Set<String>): Boolean = substringAfterLast('.', "").lowercase() in set

    private fun String.extension(): String = substringAfterLast('.', "bin").ifBlank { "bin" }

    private fun hashOf(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)

    /** 供 UI 展示：把 Path 转成好读的名字。 */
    fun displayName(entry: Entry): String = File(entry.path).name.substringBeforeLast('.').ifBlank { entry.title }
}
