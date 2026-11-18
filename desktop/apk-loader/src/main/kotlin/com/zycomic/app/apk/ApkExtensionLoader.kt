package com.zycomic.app.apk

import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.reader.DexFileReader
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Android 扩展 APK 装载器。
 *
 * 流程：
 * 1. 打开 APK（zip），取出 `classes*.dex`；
 * 2. 用 dex-translator 把 DEX 转成 JVM 字节码，写成一个临时 jar；
 * 3. 用 `URLClassLoader` 装载，父加载器暴露 `source-api-jvm` 与 Android 垫片；
 * 4. 扫描转换后的类，挑出 `Source` 的具体实现（无参构造）并实例化。
 *
 * 已知限制：
 * - 扩展里如果调用未垫的 Android API（`Context` 之外的、启动期就要用的），会在类加载/实例化时抛错；
 * - 转换失败按 APK 收集错误，不影响其它扩展；
 * - 没有沙箱，扩展代码与宿主同 JVM。
 */
object ApkExtensionLoader {

    /** 一个成功加载的扩展。 */
    data class Loaded(
        val apk: Path,
        val jar: Path,
        val sourceClassNames: List<String>,
        val classLoader: ClassLoader,
        /** 通过 `SourceFactory` 创建出来的源实例（官方入口，优先使用）。 */
        val sources: List<eu.kanade.tachiyomi.source.Source> = emptyList(),
    )

    data class Result(
        val loaded: List<Loaded> = emptyList(),
        val failures: List<Failure> = emptyList(),
    )

    data class Failure(val apk: String, val reason: String)

    /**
     * 扫描目录并把每个扩展适配成桌面端 [com.zycomic.app.plugin.DesktopSource]。
     *
     * 应用层不用碰 `source-api` 的类型，这里把适配藏起来。
     */
    fun loadDesktopSources(
        dir: Path,
        workDir: Path,
        parent: ClassLoader,
    ): Pair<List<Pair<com.zycomic.app.plugin.DesktopSource, String>>, List<Failure>> {
        val (loaded, failures) = loadAll(dir, parent, workDir)
        val sources = mutableListOf<Pair<com.zycomic.app.plugin.DesktopSource, String>>()

        loaded.forEach { ext ->
            // 优先走官方入口 SourceFactory；失败再退回按类名实例化
            val fromFactory = runCatching {
                createSourcesViaFactory(
                    classDirs = listOf(ext.jar),
                    loader = ext.classLoader,
                    fromJar = ext.apk.fileName.toString().endsWith(".jar", true),
                )
            }.getOrDefault(emptyList())

            if (fromFactory.isNotEmpty()) {
                fromFactory.forEach { source -> sources += ApkSourceAdapter(source, ext.apk.fileName.toString()) to ext.apk.fileName.toString() }
                return@forEach
            }

            ext.sourceClassNames.forEach { className ->
                val instance = instantiate(className, ext.classLoader) ?: return@forEach
                val source = instance as? com.zycomic.app.plugin.DesktopSource
                    ?: (instance as? eu.kanade.tachiyomi.source.Source)?.let {
                        ApkSourceAdapter(it, ext.apk.fileName.toString())
                    }
                if (source != null) sources += source to ext.apk.fileName.toString()
            }
        }
        return sources to failures
    }
    /** 扫描目录下所有 `.apk`，转换并加载，返回可用的源实例。 */
    fun loadAll(dir: Path, parent: ClassLoader, workDir: Path): Pair<List<Loaded>, List<Failure>> {
        if (!Files.isDirectory(dir)) return emptyList<Loaded>() to emptyList()
        // 扩展会在 HttpSource.network / ConfigurableSource 里查 Injekt，先注册好全局对象
        ApkRuntime.ensureReady()
        val apks = runCatching {
            Files.list(dir).use { s ->
                s.toList().filter {
                    val n = it.fileName.toString().lowercase()
                    n.endsWith(".apk") || n.endsWith(".jar")
                }
            }
        }.getOrDefault(emptyList())

        val loaded = mutableListOf<Loaded>()
        val failures = mutableListOf<Failure>()

        // 更新扩展会留下旧版本文件（占用的 jar 删不掉），同一个包只加载最新的
        val newest = apks.groupBy { keyOf(it.fileName.toString()) }.mapValues { (_, files) ->
            files.maxByOrNull { runCatching { Files.getLastModifiedTime(it).toMillis() }.getOrDefault(0L) }
                ?: files.first()
        }.values

        newest.forEach { apk ->
            runCatching { convert(apk, parent, workDir) }
                .onSuccess { loaded += it }
                .onFailure { e -> failures += Failure(apk.fileName.toString(), e.message ?: e::class.simpleName.orEmpty()) }
        }
        return loaded to failures
    }

    /** 扩展文件名里的包名关键词（`tachiyomi-zh.eighteenmanhua-v1.6.4.jar` → `eighteenmanhua`）。 */
    private fun keyOf(fileName: String): String {
        val lower = fileName.lowercase()
        if (!lower.endsWith(".jar") && !lower.endsWith(".apk")) return lower
        val base = fileName.dropLast(4)
        val head = base.substringBeforeLast("-v", base).replace(Regex("-\\d{10,}$"), "")
        val key = head.substringAfter('.', head)
        return key.lowercase().ifBlank { lower }
    }

    /**
     * 把一个 APK 转成 JVM class 并存到 [workDir]，返回转换结果（含发现的源类名）。
     *
     * 源类发现靠反射扫描：扩展不一定带元数据，但一定有一个继承 `Source` 的具体类。
     */
    fun convert(apk: Path, parent: ClassLoader, workDir: Path): Loaded {
        Files.createDirectories(workDir)

        // 有的仓库同时发布 jar，里面已经是 JVM 字节码，直接装载省掉 DEX 转换
        if (apk.fileName.toString().endsWith(".jar", ignoreCase = true)) {
            val loader = URLClassLoader(arrayOf(apk.toUri().toURL()), parent)
            val sources = createSourcesViaFactory(listOf(apk), loader, fromJar = true)
            return Loaded(apk, apk, discoverSourceClasses(listOf(apk), loader, fromJar = true), loader, sources)
        }

        val dexEntries = mutableListOf<ByteArray>()

        ZipFile(apk.toFile()).use { zip ->
            zip.entries().toList()
                .filter { !it.isDirectory && it.name.matches(Regex("classes(\\d*)\\.dex")) }
                .sortedBy { it.name }
                .forEach { entry ->
                    zip.getInputStream(entry).use { input -> dexEntries += input.readBytes() }
                }
        }
        require(dexEntries.isNotEmpty()) { "APK 里没有 classes*.dex" }

        // 每个 APK 一个干净目录：dex2jar 的 doTranslate(Path) 输出的是目录，残留会撞名
        val baseName = apk.fileName.toString().removeSuffix(".apk")
        val apkDir = workDir.resolve(baseName)
        if (Files.exists(apkDir)) {
            Files.walk(apkDir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
        Files.createDirectories(apkDir)
        enableCaseSensitive(apkDir)

        // 多 dex 就逐个转换；dex2jar 的 doTranslate(Path) 输出的是**目录**，
        // 目录本身就能直接当 classpath 条目用，省掉再打包成 jar。
        val classDirs = dexEntries.mapIndexed { index, bytes ->
            val dexFile = apkDir.resolve("$index.dex")
            Files.write(dexFile, bytes)
            val outDir = apkDir.resolve("classes-$index")
            Files.createDirectories(outDir)
            enableCaseSensitive(outDir)
            Dex2jar.from(DexFileReader(dexFile))
                .topoLogicalSort()
                .skipDebug()
                .doTranslate(outDir)
            outDir
        }

        // 先补类型转换（dex2jar 丢失类型的字段写入），再算帧
        classDirs.forEach { BytecodeRepair.repairAll(it) }

        val loader = URLClassLoader(classDirs.map { it.toUri().toURL() }.toTypedArray(), parent)
        // 帧必须在有 loader 之后算，否则类型解析不了会被降级成 Object
        // DEX 里 Kotlin 内联类方法名被改成 `_`，JVM 上仍是 `-`，需要还原
        classDirs.forEach { ManglingFix.fixAll(it, loader) }
        classDirs.forEach { FrameFixer.fixAll(it, loader) }
        val sourceClassNames = discoverSourceClasses(classDirs, loader)
        val sources = createSourcesViaFactory(classDirs, loader, fromJar = false)
        return Loaded(apk, classDirs.first(), sourceClassNames, loader, sources)
    }

    /**
     * 用扩展的 `SourceFactory` 入口创建源实例。
     *
     * Mihon 扩展的正式入口是 `SourceFactory.createSources()`；直接扫 `Source` 子类会漏掉
     * R8 混淆后构造器带参数的情况（实测真实 APK 就是这样）。
     */
    fun createSourcesViaFactory(classDirs: List<Path>, loader: ClassLoader, fromJar: Boolean): List<eu.kanade.tachiyomi.source.Source> {
        val factoryType = runCatching {
            Class.forName("eu.kanade.tachiyomi.source.SourceFactory", false, loader)
        }.getOrNull() ?: return emptyList()

        val candidates = classNames(classDirs, fromJar)
        val result = mutableListOf<eu.kanade.tachiyomi.source.Source>()

        candidates.forEach { name ->
            runCatching {
                val clazz = Class.forName(name, false, loader)
                if (!factoryType.isAssignableFrom(clazz)) return@runCatching
                val ctor = clazz.getDeclaredConstructor()
                ctor.isAccessible = true
                val factory = ctor.newInstance() as eu.kanade.tachiyomi.source.SourceFactory
                result += factory.createSources()
            }.onFailure { e ->
                val root = generateSequence(e) { it.cause }.last()
                System.err.println("[ApkExtensionLoader] factory $name 失败: ${root::class.simpleName}: ${root.message}")
            }
        }
        return result
    }

    private fun classNames(classDirs: List<Path>, fromJar: Boolean): List<String> =
        if (fromJar) {
            classDirs.flatMap { jar ->
                ZipFile(jar.toFile()).use { zip ->
                    zip.entries().toList()
                        .filter { !it.isDirectory && it.name.endsWith(".class") }
                        .map { it.name.removeSuffix(".class").replace('/', '.') }
                }
            }
        } else {
            classDirs.flatMap { root ->
                Files.walk(root).use { stream ->
                    stream.toList()
                        .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".class") }
                        .map { root.relativize(it).toString().removeSuffix(".class").replace('\\', '.').replace('/', '.') }
                }
            }
        }

    /** 扫描 jar 里的类名，返回 `Source` 的具体实现。 */
    private fun discoverSourceClasses(classDirs: List<Path>, loader: ClassLoader, fromJar: Boolean = false): List<String> {
        val marker = Class.forName("eu.kanade.tachiyomi.source.Source", false, loader)
        val names = mutableListOf<String>()

        val names2 = if (fromJar) {
            classDirs.flatMap { jar ->
                ZipFile(jar.toFile()).use { zip ->
                    zip.entries().toList()
                        .filter { !it.isDirectory && it.name.endsWith(".class") }
                        .map { it.name.removeSuffix(".class").replace('/', '.') }
                }
            }
        } else {
            classDirs.flatMap { root ->
                Files.walk(root).use { stream ->
                    stream.toList()
                        .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".class") }
                        .map { root.relativize(it).toString().removeSuffix(".class").replace('\\', '.').replace('/', '.') }
                }
            }
        }

        names2.forEach { name ->
            runCatching {
                val clazz = Class.forName(name, false, loader)
                if (marker.isAssignableFrom(clazz) &&
                    !java.lang.reflect.Modifier.isAbstract(clazz.modifiers) &&
                    clazz.declaredConstructors.any { it.parameterCount == 0 }
                ) {
                    names += name
                }
            }.onFailure { e ->
                System.err.println("[ApkExtensionLoader] 加载 $name 失败: ${e::class.simpleName}: ${e.message}")
            }
        }
        return names
    }

    /** 实例化给定类名的源对象。 */
    fun instantiate(className: String, loader: ClassLoader): Any? =
        runCatching {
            // 扩展多半被 R8 混淆过，源类可能是包私有的：先放开可见性
            val ctor = Class.forName(className, true, loader).getDeclaredConstructor()
            ctor.isAccessible = true
            ctor.newInstance()
        }
            .onFailure { e ->
                val root = generateSequence(e) { it.cause }.last()
                System.err.println("[ApkExtensionLoader] 实例化 $className 失败: ${root::class.simpleName}: ${root.message}")
            }
            .getOrNull()

    /** 默认工作目录：`%APPDATA%\ZYComic\apk-cache`。 */
    fun defaultWorkDir(): Path {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) Path.of(appData, "ZYComic") else Path.of(System.getProperty("user.home"), ".zycomic")
        return base.resolve("apk-cache")
    }

    /** 默认扩展目录：`%APPDATA%\ZYComic\extensions`。 */
    fun defaultDir(): Path {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) Path.of(appData, "ZYComic") else Path.of(System.getProperty("user.home"), ".zycomic")
        return base.resolve("extensions")
    }
}
/**
 * 在 NTFS 上为目录开启大小写敏感。
 *
 * 扩展被 R8 混淆后会同时存在 `A.class` 与 `a.class` 这种只差大小写的类名；
 * Windows 默认大小写不敏感，dex2jar 写目录时后写的会覆盖先写的，
 * 表现为 `NoClassDefFoundError: .../L (wrong name: .../l)`。
 *
 * `fsutil file setCaseSensitiveInfo` 可对单个目录开启（无需管理员），子目录会继承。
 */
private fun enableCaseSensitive(dir: Path) {
    if (!System.getProperty("os.name").orEmpty().lowercase().contains("win")) return
    runCatching {
        val process = ProcessBuilder("fsutil", "file", "setCaseSensitiveInfo", dir.toAbsolutePath().toString(), "enable")
            .redirectErrorStream(true)
            .start()
        process.inputStream.readBytes()
        process.waitFor()
    }.onFailure { e ->
        System.err.println("[ApkExtensionLoader] 开启大小写敏感失败: ${e.message}")
    }
}
