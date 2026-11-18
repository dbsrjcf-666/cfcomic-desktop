package com.zycomic.app.desktop

import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import kotlin.system.exitProcess

/**
 * 流程级自检（联网，手动运行，**不进 CI**）。
 *
 * 与 `cli` 里的冒烟不同：那些测的是**协议层**（直接调 API），这里测的是**状态机层**——
 * 用户真实走的路径：
 *
 *   bootstrap → 浏览列表 → 打开详情 → 打开阅读器 → 记录进度 → 从书架续读 → 下载 → 离线打开
 *
 * 这类检查能抓到"CLI 全绿但界面点下去没反应"的问题（例如曾经 JM 切源后浏览页空白）。
 *
 * 用法：
 * `java -cp <runtimeClasspath> com.zycomic.app.desktop.FlowSelfCheckKt [manwa|jm] [--skip-download]`
 */
fun main(args: Array<String>): Unit = runBlocking {
    val source = when (args.firstOrNull { !it.startsWith("--") }?.lowercase()) {
        "jm" -> ContentSource.JM
        "manwa", null -> ContentSource.MANWA
        else -> {
            System.err.println("用法: FlowSelfCheckKt [manwa|jm] [--skip-download]")
            exitProcess(2)
        }
    }
    val skipDownload = args.any { it == "--skip-download" }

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

    val dir = Files.createTempDirectory("zycomic-flow")
    val store = LibraryStore(dir.resolve("library.db"))
    store.putState("content_source", if (source == ContentSource.JM) "jm" else "manwa")
    val downloads = DownloadStore(dir.resolve("downloads"))
    val state = AppState(
        store = store,
        downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        downloadStore = downloads,
    )

    println("内容源: ${state.source}")

    println("[1/7] 引导")
    state.bootstrap()
    check("引导无错误", state.error == null, state.error ?: "")
    check("浏览页有内容", state.rank.isNotEmpty(), "${state.rank.size} 条")
    val manga = state.rank.firstOrNull() ?: return@runBlocking

    // JM 专有：四种浏览模式都要能切出内容（这是状态机层面的验证，CLI 冒烟测不到）
    if (source == ContentSource.JM) {
        println("[JM] 浏览模式切换")
        for (mode in listOf(JmBrowseMode.CATEGORY, JmBrowseMode.SERIALIZATION, JmBrowseMode.WEEK)) {
            state.selectJmMode(mode)
            check(
                "模式 $mode 有内容",
                state.rank.isNotEmpty(),
                "${state.rank.size} 条 · ${state.error ?: "-"}",
            )
        }

        state.selectJmDay(3)
        check("切换到周三仍有内容", state.rank.isNotEmpty(), "${state.rank.size} 条")

        val secondWeek = state.jmWeeks.getOrNull(1)
        if (secondWeek != null) {
            state.selectJmWeek(secondWeek.id)
            check("切换到第 2 期仍有内容", state.rank.isNotEmpty(), "${state.rank.size} 条")
        } else {
            println("  SKIP  只有一期，跳过期号切换")
        }

        state.selectJmMode(JmBrowseMode.PROMOTE)
        check("切回推荐仍有内容", state.rank.isNotEmpty(), "${state.rank.size} 条")
    }
    println("[2/7] 详情")
    val detail = state.detailOf(manga)
    check("详情可打开", detail != null, state.error ?: "")
    val chapters = detail?.chapterList.orEmpty()
    check("详情有章节", chapters.isNotEmpty(), "${chapters.size} 章")
    val chapter = chapters.firstOrNull() ?: return@runBlocking

    println("[3/7] 打开阅读器")
    state.openReader(detail ?: manga, chapter)
    val reader = state.screen as? Screen.Reader
    check("进入阅读器", reader != null, state.error ?: "screen=${state.screen::class.simpleName}")
    check("有图片页", reader != null && reader.pages.isNotEmpty(), "${reader?.pages?.size} 页")
    reader ?: return@runBlocking

    println("[4/7] 记录进度")
    state.recordProgress(reader, 3)
    val saved = LibraryStore(dir.resolve("library.db")).get(manga.id)
    check("进度已落盘", saved?.lastPage == 3, "${saved?.lastPage}")
    check("历史里可见", state.recentItems.any { it.mangaId == manga.id })

    println("[5/7] 从书架续读")
    val resumeItem = state.recentItems.firstOrNull { it.mangaId == manga.id }
    check("有可续读记录", resumeItem != null)
    if (resumeItem != null) {
        state.resume(resumeItem)
        val resumed = state.screen as? Screen.Reader
        check("续读回到阅读器", resumed != null, state.error ?: "")
        check("恢复到第 4 页", resumed?.startPage == 3, "${resumed?.startPage}")
    }

    if (!skipDownload) {
        println("[6/7] 下载整章")
        state.downloadChapter(detail ?: manga, chapter)
        val finished = withTimeoutOrNull(180_000) {
            var task = state.downloads.taskFor(chapter.id)
            while (task == null || task.state == com.zycomic.app.download.DownloadState.QUEUED ||
                task.state == com.zycomic.app.download.DownloadState.RUNNING
            ) {
                kotlinx.coroutines.delay(300)
                task = state.downloads.taskFor(chapter.id)
            }
            task
        }
        check("下载完成", finished?.state == com.zycomic.app.download.DownloadState.DONE, "${finished?.state}")
        check("落盘完整", state.downloads.isDownloaded(manga.id, chapter.id))

        println("[7/7] 离线打开")
        val meta = state.downloads.downloadedChapters().firstOrNull { it.chapterId == chapter.id }
        check("已下载列表可见", meta != null)
        if (meta != null) {
            state.openDownloaded(meta)
            val offline = state.screen as? Screen.Reader
            check("进入离线阅读", offline != null, state.error ?: "")
            check("页面是本地文件", offline?.pages?.firstOrNull()?.startsWith("file:") == true, offline?.pages?.firstOrNull() ?: "")
        }
    } else {
        println("[6/7] 下载整章 —— 已跳过")
        println("[7/7] 离线打开 —— 已跳过")
    }

    runCatching {
        Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
    }

    println()
    println("流程自检: $passed 通过 / $failed 失败")
    exitProcess(if (failed == 0) 0 else 1)
}
