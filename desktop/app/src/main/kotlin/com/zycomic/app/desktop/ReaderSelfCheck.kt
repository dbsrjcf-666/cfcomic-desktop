package com.zycomic.app.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.zycomic.app.image.ImagePipeline
import com.zycomic.app.net.ManwaApi
import com.zycomic.app.net.RouteConfigLoader
import com.zycomic.app.net.RouteSelector
import com.zycomic.app.reader.ChapterUrls
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Image as SkiaImage
import kotlin.system.exitProcess

/**
 * 阅读器图片链路自检（无界面）。
 *
 * 和 `ReaderScreen` 里的 `loadRemoteImage` 走的是同一条路径：
 * 下载 -> 判断/解密 -> Skia 解码 -> 转成 Compose 的 ImageBitmap。
 * 只打印每页的尺寸与字节数，不落盘、不显示，用于在没有截图的情况下验证阅读器可渲染。
 *
 * 用法：`java -cp <runtimeClasspath> com.zycomic.app.desktop.ReaderSelfCheckKt <chapterId> [页数]`
 */
fun main(args: Array<String>): Unit = runBlocking {
    val chapterId = args.getOrNull(0)
    if (chapterId.isNullOrBlank()) {
        System.err.println("用法: ReaderSelfCheckKt <chapterId> [页数]")
        exitProcess(2)
    }
    val limit = args.getOrNull(1)?.toIntOrNull() ?: 3

    try {
        println("读取线路配置…")
        val config = RouteConfigLoader.load()
        val fastest = RouteSelector.pickFastest(config.normalizedLines, 6_000)
            ?: error("没有可用线路")
        println("线路: ${fastest.line} (${fastest.millis}ms)")

        val api = ManwaApi(baseUrl = { fastest.line })
        val content = api.chapters(chapterId).data ?: error("章节内容为空")
        val pages = ChapterUrls.pages(content)
        println("章节 $chapterId: 页数=${pages.size}, 图源域名=${content.imgDomains.size}, 推荐=${content.currentImgDomain}")

        if (pages.isEmpty()) {
            println("FAIL: 没有可用图片 URL")
            exitProcess(1)
        }

        var ok = 0
        pages.take(limit).forEachIndexed { index, url ->
            val raw = ImagePipeline.download(url)
            val decoded = ImagePipeline.decode(raw)
            val mime = ImagePipeline.detectMime(decoded) ?: "unknown"
            val bitmap = SkiaImage.makeFromEncoded(decoded).toComposeImageBitmap()
            println(
                "  第 ${index + 1} 页: 下载=${raw.size}B 解密后=${decoded.size}B 格式=$mime " +
                    "尺寸=${bitmap.width}x${bitmap.height} ComposeBitmap=OK",
            )
            ok++
        }

        println()
        println("自检结果: $ok/${minOf(limit, pages.size)} 页可解码为 ImageBitmap")
        exitProcess(if (ok > 0) 0 else 1)
    } catch (e: Exception) {
        System.err.println("FAIL: ${e::class.simpleName}: ${e.message}")
        exitProcess(1)
    }
}
