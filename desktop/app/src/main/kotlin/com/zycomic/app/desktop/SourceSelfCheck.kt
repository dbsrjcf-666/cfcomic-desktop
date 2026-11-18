package com.zycomic.app.desktop

import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.system.exitProcess

/**
 * 内容源引导自检（联网，手动运行，**不进 CI**）。
 *
 * 针对一个曾经的真实 bug：`bootstrap()` 的 JM 分支只探测了线路、没有加载浏览页，
 * 导致"切到 JM 源后首页是空的，必须点一下分类才有内容"。这个检查直接验证
 * 「bootstrap 之后 rank 非空」。
 *
 * 用法：
 * `java -cp <runtimeClasspath> com.zycomic.app.desktop.SourceSelfCheckKt [manwa|jm]`
 */
fun main(args: Array<String>): Unit = runBlocking {
    val target = when (args.firstOrNull()?.lowercase()) {
        "manwa" -> ContentSource.MANWA
        "jm" -> ContentSource.JM
        "picacg" -> ContentSource.PICACG
        "local" -> ContentSource.LOCAL
        "plugin" -> ContentSource.PLUGIN
        "plugin" -> ContentSource.PLUGIN
        null -> ContentSource.JM
        else -> {
            System.err.println("用法: SourceSelfCheckKt [manwa|jm|picacg|local|plugin]")
            exitProcess(2)
        }
    }

    val dir = Files.createTempDirectory("zycomic-source-check")
    val store = LibraryStore(dir.resolve("library.db"))
    val key = when (target) {
        ContentSource.MANWA -> "manwa"
        ContentSource.JM -> "jm"
        ContentSource.PICACG -> "picacg"
        ContentSource.LOCAL -> "local"
        ContentSource.PLUGIN -> "plugin"
    }
    store.putState("content_source", key)

    val state = AppState(store)
    if (target == ContentSource.LOCAL) {
        val root = System.getenv("ZYCOMIC_LOCAL_DIR").orEmpty()
        if (root.isNotBlank()) state.useLocalRoot(root)
    }
    println("目标源: ${state.source}")

    val startedAt = System.nanoTime()
    state.bootstrap()
    val elapsed = (System.nanoTime() - startedAt) / 1_000_000

    println("线路: ${state.line}")
    println("耗时: ${elapsed}ms")
    println("错误: ${state.error ?: "-"}")
    println("浏览条目: ${state.rank.size}")
    println("标题样例: ${state.rank.take(2).joinToString { it.name }}")

    var failed = 0

    // PicACG 的所有接口都要登录；未登录时应给出明确提示而不是静默空白
    if (target == ContentSource.PICACG && !state.picacgLoggedIn) {
        val hinted = state.error?.contains("登录") == true
        if (hinted) {
            println("  PASS  未登录时给出登录提示（${state.error}）")
        } else {
            println("  FAIL  未登录但没有登录提示：${state.error ?: "无错误"}")
            failed++
        }
        if (state.rank.isEmpty()) {
            println("  PASS  未登录时不加载内容")
        } else {
            println("  FAIL  未登录却拿到了内容（${state.rank.size} 条）")
            failed++
        }
        println()
        println("引导自检: 通过 ${if (failed == 0) 2 else 2 - failed} / 失败 $failed")
        exitProcess(if (failed == 0) 0 else 1)
    }

    if (state.rank.isEmpty()) {
        println("  FAIL  bootstrap 后浏览页为空")
        failed++
    } else {
        println("  PASS  bootstrap 后浏览页有内容（${state.rank.size} 条）")
    }
    if (state.error != null) {
        println("  FAIL  引导过程报错: ${state.error}")
        failed++
    } else {
        println("  PASS  引导无错误")
    }

    runCatching {
        Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
    }

    exitProcess(if (failed == 0) 0 else 1)
}
