package com.zycomic.app.download

import com.zycomic.app.image.ImagePipeline
import com.zycomic.app.image.JmImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

/** 下载状态。 */
enum class DownloadState { QUEUED, RUNNING, DONE, FAILED, CANCELED }

/** 一个章节的下载任务。 */
data class DownloadTask(
    val mangaId: String,
    val chapterId: String,
    val mangaTitle: String,
    val chapterName: String,
    val total: Int,
    val done: Int = 0,
    val state: DownloadState = DownloadState.QUEUED,
    val error: String? = null,
    val bytes: Long = 0,
    /** 页列表：失败重试时用（不落盘）。 */
    val pages: List<String> = emptyList(),
    /** 已自动重试次数。 */
    val attempts: Int = 0,
) {
    val progress: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * 下载队列。
 *
 * 对应 Android 端的 `DownloadManager` + WorkManager 队列（含前台通知、失败重试、队列落库）。
 * 桌面版第一版只做必要部分：
 * - 并发 2 个任务，避免把线路打满；
 * - **按页续传**：已存在的页文件直接跳过，中断后重新入队会从断点继续；
 * - 下载时就解密落盘，离线阅读不需要再解密；
 * - 队列状态只在内存里，重启后由文件系统推导"哪些章节已下载"。
 *
 * 尚未做（P4 继续）：重试策略与退避、线程池配额、失败章节自动重排、磁盘配额告警。
 */
class DownloadManager(
    private val store: DownloadStore = DownloadStore(),
    scope: CoroutineScope,
    concurrency: Int = 2,
) {

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    /** 同时下载的章节数（1..8，可在设置页调整）。 */
    var concurrency: Int = concurrency.coerceIn(1, 8)
        private set

    private var semaphore = Semaphore(concurrency)

    /** 队列暂停：已在跑的继续，排队的等着。 */
    var paused: Boolean = false
        private set

    fun pauseQueue() {
        paused = true
    }

    fun resumeQueue() {
        paused = false
    }

    /** 重试一个失败任务（复用入队时保存的页列表）。 */
    fun retry(task: DownloadTask) {
        if (task.pages.isEmpty()) return
        upsert(task.copy(attempts = 0))
        enqueue(task.mangaId, task.mangaTitle, task.chapterId, task.chapterName, task.pages)
    }

    /** 重试所有失败任务。 */
    fun retryAllFailed(): Int {
        val failed = _tasks.value.filter { it.state == DownloadState.FAILED }
        failed.forEach { retry(it) }
        return failed.size
    }

    /** 调整并发；已排队的任务按新并发继续，正在跑的不受影响。 */
    fun setConcurrency(value: Int) {
        concurrency = value.coerceIn(1, 8)
        semaphore = Semaphore(concurrency)
    }
    private val jobs = ConcurrentHashMap<String, Job>()

    private companion object {
        /** 失败后自动重试次数。 */
        const val MAX_AUTO_RETRY = 2
    }
    private val workerScope = scope

    init {
        // 重启后恢复未完成的下载队列（页列表和重试次数都存过盘）
        runCatching {
            store.loadQueue()
                .filterNot { store.isComplete(it.mangaId, it.chapterId) }
                .filter { it.pages.isNotEmpty() }
                .forEach { task ->
                    if (task.state == "FAILED" || task.state == "CANCELED") {
                        // 上次失败的不要每次开机自动重跑，保留条目让用户点「重试」
                        upsert(
                            DownloadTask(
                                mangaId = task.mangaId,
                                chapterId = task.chapterId,
                                mangaTitle = task.mangaTitle,
                                chapterName = task.chapterName,
                                pages = task.pages,
                                total = task.pages.size,
                                attempts = task.attempts,
                                state = if (task.state == "FAILED") DownloadState.FAILED else DownloadState.CANCELED,
                                error = if (task.state == "FAILED") "上次未完成，可点重试" else "已取消",
                            ),
                        )
                    } else {
                        enqueue(task.mangaId, task.mangaTitle, task.chapterId, task.chapterName, task.pages)
                    }
                }
        }
    }

    /** 把未完成任务（排队/进行中/失败）写盘，重启后能接着下。 */
    private fun persistQueue() {
        runCatching {
            store.saveQueue(
                _tasks.value
                    .filter { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING || it.state == DownloadState.FAILED }
                    .map {
                        QueuedTask(
                            mangaId = it.mangaId,
                            mangaTitle = it.mangaTitle,
                            chapterId = it.chapterId,
                            chapterName = it.chapterName,
                            pages = it.pages,
                            attempts = it.attempts,
                            state = it.state.name,
                        )
                    },
            )
        }
    }

    // ---------- 查询 ----------

    fun isDownloaded(mangaId: String, chapterId: String): Boolean = store.isComplete(mangaId, chapterId)

    fun localPages(mangaId: String, chapterId: String): List<java.nio.file.Path> =
        if (store.isComplete(mangaId, chapterId)) store.localPages(mangaId, chapterId) else emptyList()

    fun downloadedChapters(): List<ChapterMeta> = store.downloadedChapters()

    fun totalBytes(): Long = store.totalBytes()

    fun taskFor(chapterId: String): DownloadTask? = _tasks.value.firstOrNull { it.chapterId == chapterId }

    // ---------- 操作 ----------

    /** 入队一个章节。已下载、已在队列、页列表为空时直接忽略。 */
    fun enqueue(
        mangaId: String,
        mangaTitle: String,
        chapterId: String,
        chapterName: String,
        pages: List<String>,
    ) {
        if (pages.isEmpty()) return
        if (jobs.containsKey(chapterId)) return
        if (store.isComplete(mangaId, chapterId)) return

        upsert(
            DownloadTask(
                mangaId = mangaId,
                chapterId = chapterId,
                mangaTitle = mangaTitle,
                chapterName = chapterName,
                total = pages.size,
                state = DownloadState.QUEUED,
                pages = pages,
            ),
        )

        jobs[chapterId] = workerScope.launch {
            var attempt = 0
            try {
                while (true) {
                    try {
                        // 暂停等待放在拿许可之前，否则会占着并发槽
                        while (paused) kotlinx.coroutines.delay(300)
                        semaphore.withPermit {
                            runTask(mangaId, mangaTitle, chapterId, chapterName, pages)
                        }
                        break
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        if (attempt >= MAX_AUTO_RETRY) {
                            upsert(
                                taskFor(chapterId)?.copy(
                                    state = DownloadState.FAILED,
                                    error = error.message ?: error::class.simpleName,
                                ) ?: return@launch,
                            )
                            persistQueue()
                            break
                        }
                        attempt++
                        upsert(
                            (taskFor(chapterId) ?: return@launch).copy(
                                state = DownloadState.QUEUED,
                                attempts = attempt,
                                error = "自动重试 $attempt/$MAX_AUTO_RETRY：" +
                                    (error.message ?: error::class.simpleName),
                            ),
                        )
                        persistQueue()
                        // 重要：在当前协程里等待后重试，不能重新 enqueue（jobs 里还有自己，会被忽略）
                        kotlinx.coroutines.delay(if (attempt == 1) 3_000L else 10_000L)
                    }
                }
            } catch (cancel: CancellationException) {
                taskFor(chapterId)?.let { upsert(it.copy(state = DownloadState.CANCELED)) }
                persistQueue()
                throw cancel
            } finally {
                jobs.remove(chapterId)
            }
        }
        persistQueue()
    }

    fun cancel(chapterId: String) {
        jobs.remove(chapterId)?.cancel()
        taskFor(chapterId)?.let { upsert(it.copy(state = DownloadState.CANCELED)) }
        persistQueue()
    }

    /** 清掉已完成的任务条目（不动磁盘文件）。 */
    fun clearFinished() {
        _tasks.update { list -> list.filter { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING } }
        persistQueue()
    }

    /** 清空所有已下载章节，返回删除的章节数。 */
    fun deleteAll(): Int {
        val all = store.downloadedChapters()
        all.forEach {
            cancel(it.chapterId)
            store.removeChapter(it.mangaId, it.chapterId)
        }
        _tasks.update { list -> list.filter { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING } }
        return all.size
    }
    /** 删除已下载的章节（任务列表里同步移除）。 */
    fun deleteDownload(mangaId: String, chapterId: String) {
        cancel(chapterId)
        store.removeChapter(mangaId, chapterId)
        _tasks.update { list -> list.filterNot { it.chapterId == chapterId } }
    }

    // ---------- 内部 ----------

    private suspend fun runTask(
        mangaId: String,
        mangaTitle: String,
        chapterId: String,
        chapterName: String,
        pages: List<String>,
    ) {
        upsert(taskFor(chapterId)?.copy(state = DownloadState.RUNNING) ?: return)

        // 先写 meta，让"下载了一半"的章节也能被识别（pageCount 已知，但页不齐 -> 不算完成）
        store.writeMeta(
            ChapterMeta(
                mangaId = mangaId,
                chapterId = chapterId,
                mangaTitle = mangaTitle,
                chapterName = chapterName,
                pageCount = pages.size,
                bytes = 0,
                updatedAt = System.currentTimeMillis(),
            ),
        )

        var done = 0
        var bytes = 0L

        pages.forEachIndexed { index, url ->
            currentCoroutineContext().ensureActive()

            val existing = store.pageFile(mangaId, chapterId, index)
            if (Files.exists(existing)) {
                bytes += Files.size(existing)
            } else {
                // JM 的正文图要走图床请求头 + gzip + 条带还原，否则存下来的是花图
                val decoded = if (JmImageLoader.isJmImageUrl(url)) {
                    JmImageLoader.load(url)
                } else {
                    ImagePipeline.decode(ImagePipeline.download(url))
                }
                store.writePage(mangaId, chapterId, index, decoded)
                bytes += decoded.size
            }

            done++
            upsert(
                taskFor(chapterId)?.copy(
                    done = done,
                    bytes = bytes,
                    state = DownloadState.RUNNING,
                ) ?: return,
            )
        }

        store.writeMeta(
            ChapterMeta(
                mangaId = mangaId,
                chapterId = chapterId,
                mangaTitle = mangaTitle,
                chapterName = chapterName,
                pageCount = pages.size,
                bytes = bytes,
                updatedAt = System.currentTimeMillis(),
            ),
        )

        upsert(taskFor(chapterId)?.copy(done = done, bytes = bytes, state = DownloadState.DONE) ?: return)
        persistQueue()
    }

    private fun upsert(task: DownloadTask) {
        _tasks.update { list ->
            val index = list.indexOfFirst { it.chapterId == task.chapterId }
            if (index >= 0) {
                list.toMutableList().also { it[index] = task }
            } else {
                list + task
            }
        }
    }
}
