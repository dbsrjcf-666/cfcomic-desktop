package com.zycomic.app.apk

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * APK 的 Android API 静态引用扫描。
 *
 * 目的：真实扩展加载失败时，最常见的原因是**引用了我们没垫的 Android 类**。
 * 与其等运行时抛 `NoClassDefFoundError`，不如先把 DEX 里出现的
 * `Landroid/...;` / `Landroidx/...;` 类型描述符全抓出来，再对照当前 classpath
 * 判断哪些还缺。
 *
 * 做法是字节级正则扫描，不做完整的 DEX 解析——够用且不依赖额外库。
 */
object ApkReferenceScanner {

    data class Report(
        /** DEX 里出现的所有 android/androidx 类名（点分）。 */
        val referenced: Set<String> = emptySet(),
        /** 当前 classpath 里找不到的那些。 */
        val missing: Set<String> = emptySet(),
    )

    fun scan(apk: Path, loader: ClassLoader): Report {
        val referenced = mutableSetOf<String>()

        ZipFile(apk.toFile()).use { zip ->
            zip.entries().toList()
                .filter { !it.isDirectory && it.name.matches(Regex("classes(\\d*)\\.dex")) }
                .forEach { entry ->
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    // DEX 的类型描述符是一串以 L 开头、分号结尾的字符串；用 ISO-8859-1 按字节读，
                    // 避免 UTF-8 解码把二进制内容替换掉导致漏匹配。
                    val text = String(bytes, Charsets.ISO_8859_1)
                    Regex("L(android|androidx)/[A-Za-z0-9_$/]*;")
                        .findAll(text)
                        .forEach { match ->
                            referenced += match.value
                                .removePrefix("L")
                                .removeSuffix(";")
                                .replace('/', '.')
                        }
                }
        }

        val missing = referenced.filterNot { loadable(it, loader) }.toSet()
        return Report(referenced = referenced, missing = missing)
    }

    private fun loadable(className: String, loader: ClassLoader): Boolean =
        runCatching { Class.forName(className, false, loader); true }.getOrDefault(false)
}
