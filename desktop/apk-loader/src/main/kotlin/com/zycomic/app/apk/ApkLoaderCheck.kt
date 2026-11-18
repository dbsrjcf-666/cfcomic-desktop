package com.zycomic.app.apk

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * APK 扩展自检：加载指定 APK，把发现的源实例化并调用 `getPopularManga`。
 *
 * 用法：`ApkLoaderCheckKt <apk 所在目录>`
 */
fun main(args: Array<String>) {
    val dir = Path.of(args.firstOrNull() ?: ApkExtensionLoader.defaultDir().toString())

    // 起一个本地 HTTP 服务，让假扩展真的走 OkHttp 拉页面并用 Jsoup 解析
    val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
    val html = """
        <html><body>
          <div class="item">假漫画一</div>
          <div class="item">假漫画二</div>
        </body></html>
    """.trimIndent()
    server.createContext("/") { exchange ->
        val bytes = html.toByteArray()
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    val base = "http://127.0.0.1:${server.address.port}"
    System.setProperty("zycomic.fake.base", base)
    println("本地服务: $base")
    // 工作目录放在系统临时目录（通常在 C:）：D: 盘上 fsutil 可能因 ACL 被拒，
    // 而"大小写敏感"是转换 R8 混淆产物的必要前提。
    val workDir = Files.createTempDirectory("zycomic-apk-work")
    println("扩展目录: $dir")
    println("工作目录: $workDir")

    // 先做静态引用扫描：即使加载失败，也能看出缺哪些 Android 类
    runCatching {
        java.nio.file.Files.list(dir).use { s ->
            s.toList().filter { it.fileName.toString().endsWith(".apk", true) }
        }.forEach { apk ->
            val report = ApkReferenceScanner.scan(apk, ApkExtensionLoader::class.java.classLoader)
            println("[${apk.fileName}] Android 引用 ${report.referenced.size} 个，缺失 ${report.missing.size} 个")
            report.missing.sorted().take(30).forEach { println("    缺: $it") }
        }
    }

    val (loaded, failures) = ApkExtensionLoader.loadAll(dir, ApkExtensionLoader::class.java.classLoader, workDir)
    failures.forEach { println("  FAIL ${it.apk}: ${it.reason}") }
    println("加载成功 ${loaded.size} 个，失败 ${failures.size} 个")

    var failed = failures.size
    var passed = 0

    loaded.forEach { ext ->

        // 优先用 SourceFactory 创建出来的实例；没有才退回按类名反射
        val instances: List<Any> = ext.sources.ifEmpty {
            ext.sourceClassNames.mapNotNull { ApkExtensionLoader.instantiate(it, ext.classLoader) }
        }
        println("[${ext.apk.fileName}] 源实例: ${instances.size} 个（factory=${ext.sources.size}）")

        // 一个扩展可能含几十个语种的源；自检只验证第一个，避免逐个联网拖到超时
        instances.take(1).forEach { instance ->
            val className = instance::class.java.name
            val source = instance as? HttpSource
            if (source == null) {
                println("  FAIL $className 不是 HttpSource")
                failed++
                return@forEach
            }
            println("  PASS 实例化: ${source.name} / ${source.lang} / ${source.baseUrl}")
            passed++

            val page = runCatching { runBlocking { source.getPopularManga(1) } }
            if (page.isSuccess) {
                val mangas = page.getOrNull()?.mangas.orEmpty()
                println("  PASS 浏览: ${mangas.size} 条 ${mangas.take(2).map { it.title }}")
                passed++

                // 详情 + 章节
                val first = mangas.firstOrNull()
                if (first != null) {
                    val detail = runCatching {
                        runBlocking { source.getMangaUpdate(first, emptyList(), true, true) }
                    }
                    val chapters = detail.getOrNull()?.chapters.orEmpty()
                    if (chapters.isNotEmpty()) {
                        println("  PASS 章节: ${chapters.size} 话，首话《${chapters.first().name}》")
                        passed++

                        val pages = runCatching { runBlocking { source.getPageList(chapters.first()) } }
                        if (pages.isSuccess && pages.getOrNull().orEmpty().isNotEmpty()) {
                            val urls = pages.getOrNull().orEmpty()
                            println("  PASS 图片: ${urls.size} 页，首图 ${urls.first().url.take(80)}")
                            passed++
                        } else {
                            println("  FAIL 图片: ${pages.exceptionOrNull()?.message}")
                            failed++
                        }
                    } else {
                        println("  FAIL 章节: ${detail.exceptionOrNull()?.message ?: "空"}")
                        failed++
                    }
                }
            } else {
                var e = page.exceptionOrNull()
                while (e != null) {
                    println("  FAIL 浏览: ${e::class.simpleName}: ${e.message}")
                    if (e.cause === e) break
                    e = e.cause
                }
                failed++
            }
        }
    }

    server.stop(0)
    println()
    println("APK 自检: $passed 通过 / $failed 失败")
    exitProcess(if (failed == 0 && passed > 0) 0 else 1)
}
/** 单独诊断：把 jar 里每个类加载一遍，打印失败原因。 */
fun diagnose(ext: ApkExtensionLoader.Loaded) {
    val names = if (java.nio.file.Files.isDirectory(ext.jar)) {
        java.nio.file.Files.walk(ext.jar).use { s ->
            s.toList().filter { it.fileName.toString().endsWith(".class") }
                .map { ext.jar.relativize(it).toString().removeSuffix(".class").replace('\\', '.').replace('/', '.') }
        }
    } else {
        java.util.zip.ZipFile(ext.jar.toFile()).use { z ->
            z.entries().toList().filter { it.name.endsWith(".class") }
                .map { it.name.removeSuffix(".class").replace('/', '.') }
        }
    }
    println("  诊断: ${names.size} 个类")
    names.take(40).forEach { name ->
        val result = runCatching { Class.forName(name, false, ext.classLoader) }
        result.onFailure { e ->
            val root = generateSequence(e) { it.cause }.last()
            println("    $name -> ${root::class.simpleName}: ${root.message}")
        }
        result.onSuccess { clazz ->
            println("    $name -> OK, super=${clazz.superclass?.name}")
        }
    }
}
