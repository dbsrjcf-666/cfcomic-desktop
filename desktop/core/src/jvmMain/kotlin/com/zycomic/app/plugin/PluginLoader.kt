package com.zycomic.app.plugin

import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.ServiceLoader

/**
 * JVM 插件加载器。
 *
 * 扫描目录下的 `*.jar`，用 [URLClassLoader] 装载，再用 [ServiceLoader] 找到
 * `META-INF/services/com.zycomic.app.plugin.DesktopSource` 里登记的实现。
 *
 * 说明与限制：
 * - **没有沙箱**：插件与宿主同一 JVM，能读写文件、发网络请求。只装信任的插件。
 * - 每个 jar 一个独立的 ClassLoader，插件之间互不可见（除了 JDK 与 plugin-api）。
 * - 加载失败不会拖垮应用：错误按插件收集，返回给调用方展示。
 */
object PluginLoader {

    data class Loaded(
        val source: DesktopSource,
        val jar: String,
    )

    data class Failure(
        val jar: String,
        val reason: String,
    )

    data class Result(
        val loaded: List<Loaded> = emptyList(),
        val failures: List<Failure> = emptyList(),
    )

    /** 默认插件目录：`%APPDATA%\ZYComic\plugins`。 */
    fun defaultDir(): Path {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) {
            Path.of(appData, "ZYComic")
        } else {
            Path.of(System.getProperty("user.home"), ".zycomic")
        }
        return base.resolve("plugins")
    }

    fun load(dir: Path = defaultDir()): Result {
        if (!Files.isDirectory(dir)) return Result()

        val jarFiles = runCatching {
            Files.list(dir).use { stream ->
                stream.toList().filter { it.fileName.toString().endsWith(".jar", ignoreCase = true) }
            }
        }.getOrDefault(emptyList())

        val loaded = mutableListOf<Loaded>()
        val failures = mutableListOf<Failure>()

        jarFiles.forEach { jar ->
            runCatching {
                val classLoader = URLClassLoader(arrayOf(jar.toUri().toURL()), DesktopSource::class.java.classLoader)
                val found = ServiceLoader.load(DesktopSource::class.java, classLoader).toList()
                if (found.isEmpty()) {
                    failures += Failure(jar.fileName.toString(), "jar 里没有登记 DesktopSource 实现")
                } else {
                    found.forEach { source -> loaded += Loaded(source, jar.fileName.toString()) }
                }
            }.onFailure { error ->
                failures += Failure(jar.fileName.toString(), error.message ?: error::class.simpleName.orEmpty())
            }
        }

        return Result(loaded.distinctBy { it.source.id }, failures)
    }
}
