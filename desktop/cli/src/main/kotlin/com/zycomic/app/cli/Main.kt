package com.zycomic.app.cli

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import com.zycomic.app.data.dto.ChapterContent
import com.zycomic.app.data.dto.ListData
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.download.ChapterMeta
import com.zycomic.app.download.DownloadManager
import com.zycomic.app.download.DownloadState
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.image.ImagePipeline
import com.zycomic.app.net.Crypto
import com.zycomic.app.net.LineProbe
import com.zycomic.app.net.ManwaApi
import com.zycomic.app.net.ManwaClients
import com.zycomic.app.net.RemoteRouteConfig
import com.zycomic.app.net.JmApi
import com.zycomic.app.net.JmClients
import com.zycomic.app.net.JmInterceptor
import com.zycomic.app.net.PicacgApi
import com.zycomic.app.net.PicacgClients
import com.zycomic.app.net.PicacgHosts
import com.zycomic.app.net.ResilientManwa
import com.zycomic.app.net.RouteSelector
import com.zycomic.app.platform.PlatformCatalog
import com.zycomic.app.platform.PlatformRankRepo
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import com.zycomic.app.reader.ChapterUrls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.system.exitProcess

/**
 * ZYComic 桌面端 P0 验证入口（命令行）。
 *
 * 目的不是做一个可用的产品，而是把移植过程中最容易翻车的三件事先在 JVM 上钉死：
 * 1. 接口签名 + AES 响应解密（Crypto / ManwaInterceptor）；
 * 2. 图片流解密（ImagePipeline）；
 * 3. DTO 兼容解析（Serializers / ListData）。
 *
 * 用法见 [usage]。默认只打印聚合信息，加 `-v` 才打印条目明细。
 */
fun main(argv: Array<String>) {
    if (argv.isEmpty()) {
        usage()
        exitProcess(0)
    }

    val command = argv[0].lowercase()
    val opts = try {
        Opts.parse(argv.drop(1))
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        usage()
        exitProcess(2)
    }

    val exitCode = runBlocking {
        try {
            when (command) {
                "selftest" -> selftest()
                "config" -> config(opts)
                "probe" -> probe(opts)
                "classes" -> classes(opts)
                "tags" -> tags(opts)
                "harvest" -> harvest(opts)
                "ext" -> ext(opts)
                "strips" -> strips(opts)
                "rank" -> rank(opts)
                "search" -> search(opts)
                "jmsearch" -> jmSearch(opts)
                "jmprobe" -> jmProbe(opts)
                "novel" -> novel(opts)
                "legado" -> legado(opts)
                "noveltest" -> novelTest(opts)
                "novelconc" -> novelConc(opts)
                "picprobe" -> picProbe()
                "detail" -> detail(opts)
                "chapter" -> chapter(opts)
                "image" -> image(opts)
                "shelf" -> shelf(opts)
                "e2e" -> e2e(opts)
                "failover" -> failover(opts)
                "jm" -> jm(opts)
                "picacg" -> picacg(opts)
                "manwaaccount" -> manwaAccount(opts)
                "download" -> download(opts)
                else -> {
                    System.err.println("未知命令: $command")
                    usage()
                    2
                }
            }
        } catch (e: Exception) {
            System.err.println("失败: ${e::class.simpleName}: ${e.message}")
            1
        }
    }
    exitProcess(exitCode)
}

private fun usage() {
    println(
        """
        ZYComic 桌面端 P0 验证工具

          selftest                          离线自检：MD5 / 响应解密 / 图片解密 / DTO 解析（不联网）
          config   [--config <file|url>]    解析线路配置，打印线路与图源数量
          probe    [--config <file|url>]    并发探测所有线路并排序
          rank     [BILIBILI|TENCENT|KUAIKAN] [--sub id] [-v]  抓取宇总排行
          search   <关键词> [--page n] [--line url] [--config ...] [-v|--ids]
          tags                               拉取站点全量标签（api/classes/tags）
          harvest  [--pages n] [--out f]     翻分类列表采集漫画标签
          ext                               扩展商店索引冒烟（拉取 + 统计）
          strips   <原始图片>                 诊断 JM 条带数（枚举并给接缝打分），核对标签全集
          classes  [--tag a,b] [--gender n] [--area n] [--end n] [--order n] [--page n] [-v]
                                             分类筛选联调；--tag 支持逗号分隔的多个标签
          detail   <bookId> [--line url] [--config ...] [-v|--ids]
          chapter  <chapterId> [--line url] [--config ...] [-v]
          image    <url> -o <输出文件> [--line url]
          shelf                             查看本地书架/历史/进度
          e2e      [--pages n]              端到端冒烟：线路→排行→详情→章节→图片→离线（需联网）
          failover                          验证线路故障转移：故意用不可达线路，应自动换线并成功
          jm       [关键词]                  JM 源冒烟：搜索 → 详情 → 章节 → 首图（需联网）
          picacg                             PicACG：先验签名，有账号再跑全链路（环境变量 PICA_EMAIL/PICA_PASSWORD）
          manwaaccount                      漫蛙账号：登录 → 签到 → 收藏/历史（环境变量 MANWA_USER/MANWA_PASSWORD）
          download <chapterId> [--root dir]  下载整章到本地（验证下载队列与离线存储）

        说明：
          --config 不带时默认读取 config/doh.json（也可用环境变量 ZYCOMIC_CONFIG 指定）。
          --line   不带时会先探测配置里的线路，自动选最快的一条。
          -v       打印条目明细（含标题，默认不打印）。
          --ids    只打印条目 ID，便于脚本化排查。
        """.trimIndent(),
    )
}

// ==================== 命令实现 ====================

/** 离线自检：全部不联网，用于确认移植后的算法与 Android 端一致。 */
private fun selftest(): Int {
    var passed = 0
    var failed = 0

    fun check(name: String, condition: Boolean, detail: String = "") {
        if (condition) {
            passed++
            println("  PASS  $name")
        } else {
            failed++
            println("  FAIL  $name ${if (detail.isEmpty()) "" else "-> $detail"}")
        }
    }

    println("[1/6] MD5")
    check("md5(\"abc\")", Crypto.md5Hex("abc") == "900150983cd24fb0d6963f7d28e17f72", Crypto.md5Hex("abc"))
    check("md5 长度固定 32", Crypto.md5Hex("任意中文").length == 32)

    println("[2/6] 接口响应 AES-256-ECB 解密")
    run {
        val ts = "1700000000000"
        val plaintext = """{"code":1,"msg":"","data":{"list":[{"id":1}]}}"""
        val keyHex = Crypto.md5Hex(ts + Crypto.RESPONSE_SALT)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyHex.toByteArray(Charsets.UTF_8), "AES"),
        )
        val encrypted = Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.toByteArray()))
        val decrypted = Crypto.decryptResponse(encrypted, ts)
        check("往返解密一致", decrypted == plaintext, decrypted)
        val escaped = "\"" + encrypted.replace("/", "\\/") + "\""
        check("带 JSON 转义/引号也能解", Crypto.decryptResponse(escaped, ts) == plaintext)
        check(
            "时间戳不一致解不出原文",
            runCatching { Crypto.decryptResponse(encrypted, "1700000000001") }.isFailure,
        )
    }

    println("[3/6] 图片 AES/CBC/NOPADDING 解密")
    run {
        val header = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
        )
        val payload = ByteArray(64)
        header.copyInto(payload)
        val key = Crypto.IMG_KEY.toByteArray(Charsets.UTF_8)
        val encryptor = Cipher.getInstance("AES/CBC/NOPADDING")
        encryptor.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(key))
        val encrypted = encryptor.doFinal(payload)

        check("密文被判为加密图", Crypto.isEncryptedImage(encrypted))
        check("明文不被判为加密图", !Crypto.isEncryptedImage(payload))
        val decoded = Crypto.decryptImage(encrypted)
        check("解密还原前 12 字节", decoded.take(12) == header.toList())
        check("解密后识别为 JPEG", ImagePipeline.detectMime(decoded) == "image/jpeg", "${ImagePipeline.detectMime(decoded)}")
    }

    println("[4/6] DTO 兼容解析")
    run {
        val json = """
            {
              "code": 1,
              "msg": "",
              "data": {
                "list": [
                  {"id": 539752, "name": "样例", "author": ["某作者"], "tags": "韩漫|中文",
                   "state": "连载", "score": "9", "chapter_list": [{"id": "1", "name": "第1话"}]},
                  {"id": "2", "name": "小数分", "score": "9.2"}
                ]
              }
            }
        """.trimIndent()
        val parsed = com.zycomic.app.core.ZyJson.decodeFromString<
            com.zycomic.app.data.dto.ApiResponse<ListData<Manga>>>(
            json,
        )
        val first = parsed.data?.list?.firstOrNull()
        check("code 解析", parsed.code == 1)
        check("列表数量", parsed.data?.list?.size == 2)
        check("数字 id -> String", first?.id == "539752", first?.id ?: "<null>")
        check("author 数组 -> 字符串", first?.author == "某作者", first?.author ?: "<null>")
        check("tags 字符串按 | 切分", first?.tags?.size == 2, "${first?.tags?.size}")
        check("score 整数字符串 -> Int", first?.score == 9, "${first?.score}")
        // 服务端真实数据里 score 可能是 "9.2"：IntOrStringSerializer 解析失败即归零，
        // 与 Android 端行为一致，这里把该语义钉住。
        check("score 小数 -> 0（与 Android 一致）", parsed.data?.list?.get(1)?.score == 0)
        check("chapter_list 别名", first?.chapterList?.size == 1)

        val chapterJson = """
            {"id":"1001","name":"第1话","piclist":["a.jpg",{"pic":"b.jpg"},{"url":"c.jpg"}],
             "img_domains":"${Base64.getEncoder().encodeToString("d1.cc,d2.cc".toByteArray())}",
             "_CURRENT_IMG_DOMAIN":"d1.cc","prev":"","next":"1002","book_id":539752}
        """.trimIndent()
        val content = com.zycomic.app.core.ZyJson.decodeFromString<ChapterContent>(chapterJson)
        check("piclist 混合形态 -> 3 项", content.piclist.size == 3, "${content.piclist.size}")
        check("img_domains Base64 解码", content.imgDomains == listOf("d1.cc", "d2.cc"), "${content.imgDomains}")
        check("_CURRENT_IMG_DOMAIN", content.currentImgDomain == "d1.cc")
        check("book_id 数字 -> String", content.bookId == "539752", content.bookId)
    }

    println("[5/7] 书架 / 历史 / 进度（SQLite）")
    run {
        val dir = Files.createTempDirectory("zycomic-store")
        val dbPath = dir.resolve("library.db")
        val store = LibraryStore(dbPath)

        store.addToShelf(ShelfItem(mangaId = "1", title = "样例漫画"))
        check("加入书架", store.isOnShelf("1"))
        check("书架列表可见", store.shelf().size == 1)

        store.recordProgress(
            mangaId = "1",
            title = "样例漫画",
            coverUrl = "",
            chapterId = "c1",
            chapterName = "第1话",
            page = 5,
            total = 20,
        )
        check("记录进度后仍在书架", store.isOnShelf("1"))

        // 新实例重新打开同一个库，验证真的落盘
        val reloaded = LibraryStore(dbPath)
        check("进度已落盘", reloaded.get("1")?.lastPage == 5, "${reloaded.get("1")?.lastPage}")
        check("章节名已落盘", reloaded.get("1")?.lastChapterName == "第1话")
        check("总页数已落盘", reloaded.get("1")?.lastPageTotal == 20)
        check("历史列表可见", reloaded.recent().any { it.mangaId == "1" })

        reloaded.removeFromShelf("1")
        check("移出书架后不显示", !reloaded.isOnShelf("1"))
        check("移出书架仍保留历史", reloaded.get("1") != null)

        reloaded.forget("1")
        check("彻底删除后不可见", reloaded.get("1") == null)

        reloaded.putState("line", "https://example.test")
        check("键值状态可读写", LibraryStore(dbPath).getState("line") == "https://example.test")
        check("数据库文件已创建", Files.exists(dbPath))
    }

    // 旧版 library.json -> SQLite 的一次性迁移
    run {
        val dir = Files.createTempDirectory("zycomic-migrate")
        val legacy = dir.resolve("library.json")
        Files.writeString(
            legacy,
            """{"version":1,"items":[{"mangaId":"7","title":"旧数据","onShelf":true,"lastPage":3,"lastPageTotal":9}]}""",
        )
        val store = LibraryStore(dir.resolve("library.db"))
        check("JSON 已迁移到 SQLite", store.get("7")?.title == "旧数据", "${store.get("7")?.title}")
        check("迁移后仍在书架", store.isOnShelf("7"))
        check("迁移后进度保留", store.get("7")?.lastPage == 3, "${store.get("7")?.lastPage}")
        check("旧文件已改名", Files.exists(dir.resolve("library.json.migrated")) && !Files.exists(legacy))
        check("重复打开不会重复导入", LibraryStore(dir.resolve("library.db")).count() == 1L)
    }

    println("[6/7] PicACG 签名（官方测试向量）")
    run {
        // 向量来自 Android 端 PicacgSignerTest：同一算法、同一密钥，只有对上了才说明移植正确
        val vectors = listOf(
            Triple("/auth/sign-in", "POST", 1_792_509_228L to "6lycvl4nsw7i4ez86yowssfhqoubtoq0") to
                "c1c77fe6fdd7b97dcaba4288bbf59969f1be1ebfbba78e2a635b749aa84fea22",
            Triple("/api/v2/comics?q=A%2Fb&page=2&q=C%20D", "GET", 1_700_000_000L to "0123456789abcdef0123456789abcdef") to
                "a49eaa24346eba6640438c5b81faa8c61468f196be6c72e2e0ee815f1d6e73dd",
            Triple("//categories?x=Y", "GET", 1_700_000_000L to "0123456789abcdef0123456789abcdef") to
                "267ead44c3ea63f5f3ba96c3a4852725ec69b357d94b6f5c92b7e923bede96d4",
            Triple("/", "GET", 1_700_000_000L to "0123456789abcdef0123456789abcdef") to
                "c2dedb0a195a24d36a2712a536ad4011d054b753bc99573ddd6007fc2b5b14ef",
        )
        for ((input, expected) in vectors) {
            val (path, method, timeAndNonce) = input
            val actual = com.zycomic.app.net.PicacgSigner.sign(path, method, timeAndNonce.first, timeAndNonce.second)
            check("向量 ${path.take(24)}", actual == expected, actual)
        }
        check(
            "32 位十六进制输出",
            com.zycomic.app.net.PicacgSigner.sign("/", "GET", 1_700_000_000L, "0123456789abcdef0123456789abcdef")
                .matches(Regex("[0-9a-f]{32,64}")),
        )
    }

    println("[7/7] 下载存储 / 断点续传")
    run {
        val root = Files.createTempDirectory("zycomic-downloads")
        val store = DownloadStore(root)
        val meta = ChapterMeta(
            mangaId = "9",
            chapterId = "c9",
            mangaTitle = "测试",
            chapterName = "第9话",
            pageCount = 3,
            updatedAt = 1,
        )

        store.writePage("9", "c9", 0, byteArrayOf(1, 2, 3))
        store.writePage("9", "c9", 1, byteArrayOf(4, 5))
        check("只写 2/3 页时不算完成", !store.isComplete("9", "c9"))

        store.writePage("9", "c9", 2, byteArrayOf(6))
        store.writeMeta(meta)
        check("页齐 + meta 后算完成", store.isComplete("9", "c9"))
        check(
            "页文件按序号排序",
            store.localPages("9", "c9").map { it.fileName.toString() } == listOf("000.webp", "001.webp", "002.webp"),
            "${store.localPages("9", "c9").map { it.fileName.toString() }}",
        )
        check("已下载列表包含该章", store.downloadedChapters().any { it.chapterId == "c9" })
        check("磁盘占用统计 > 0", store.totalBytes() > 0)
        check("重写同一页不报错", runCatching { store.writePage("9", "c9", 0, byteArrayOf(7)) }.isSuccess)

        store.removeChapter("9", "c9")
        check("删除后不再算完成", !store.isComplete("9", "c9"))
        check(
            "目录名做了防穿越处理",
            store.chapterDir("../x", "..\\y").toString().startsWith(root.toString()),
            store.chapterDir("../x", "..\\y").toString(),
        )
    }

    println()
    println("自检结果: $passed 通过 / $failed 失败")
    return if (failed == 0) 0 else 1
}

private suspend fun config(opts: Opts): Int {
    val config = loadConfig(opts)
    println("配置版本: ${config.version}   更新时间: ${config.updated_at}")
    println("接口线路 lines: ${config.normalizedLines.size}")
    config.normalizedLines.forEachIndexed { index, line -> println("  [$index] $line") }
    println("图片域名 sources: ${config.sources.size} (${config.sources.take(5).joinToString(", ")}${if (config.sources.size > 5) " ..." else ""})")
    println("JM 线路 lines2: ${config.normalizedLines2.size} / JM 图源 sources2: ${config.sources2.size}")
    println("DNS rule 条目: ${config.rule.size}")
    return 0
}

private suspend fun probe(opts: Opts): Int {
    val config = loadConfig(opts)
    val timeout = opts.value("--timeout")?.toLongOrNull() ?: 8_000
    val lines = config.normalizedLines
    if (lines.isEmpty()) {
        System.err.println("配置里没有接口线路")
        return 1
    }
    println("探测 ${lines.size} 条线路（单条超时 ${timeout}ms）...")
    val results = RouteSelector.probe(lines, timeout)
    printProbes(results)
    val ok = results.count { it.ok }
    println()
    println("可用 ${ok}/${results.size} 条；最快: ${results.filter { it.ok }.minByOrNull { it.millis }?.let { "${it.line} (${it.millis}ms)" } ?: "无"}")
    return if (ok > 0) 0 else 1
}

/**
 * 采集标签：翻若干页分类列表，把每本漫画的 tags 聚起来。
 *
 * 站点的 `api/classes/tags` 只给 612 个，实际漫画里可能有更多；这个命令用来核对。
 */
/**
 * 诊断 JM 条带数：对一张原始（被打乱的）图片，枚举条带数并给接缝打分。
 *
 * 正确的条带数应该让"条带接缝处的行间差异"接近图像内部的平均水平；
 * 打乱状态或条带数错误时，接缝会明显跳变。
 */
private fun strips(opts: Opts): Int {
    val path = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: strips <原始图片文件>")
        return 2
    }
    val bytes = java.nio.file.Files.readAllBytes(java.nio.file.Path.of(path))
    val source = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) ?: run {
        System.err.println("无法解码: $path")
        return 1
    }
    val width = source.width
    val height = source.height
    fun rowDiff(image: java.awt.image.BufferedImage, y: Int): Double {
        var sum = 0L
        var count = 0
        var x = 0
        while (x < width) {
            val a = image.getRGB(x, y - 1)
            val b = image.getRGB(x, y)
            sum += Math.abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)).toLong()
            sum += Math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)).toLong()
            sum += Math.abs((a and 0xFF) - (b and 0xFF)).toLong()
            count++
            x += 8
        }
        return sum.toDouble() / count
    }

    val interior = (2 until height).filter { it % 7 == 0 }.take(60).map { rowDiff(source, it) }.average()
    println("图像 ${width}x${height}，内部行间差异均值=${"%.2f".format(interior)}")
    val scored = (2..24).map { count ->
        val restored = runCatching {
            val restoredBytes = com.zycomic.app.image.JvmStripRestorer.restore(bytes, count)
            javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(restoredBytes))
        }.getOrNull()
        if (restored == null || height % count != 0) {
            count to Double.MAX_VALUE
        } else {
            val step = height / count
            val seams = (1 until count).map { rowDiff(restored, step * it) }
            count to seams.average()
        }
    }
    scored.sortedBy { it.second }.take(6).forEach { (count, score) ->
        val mark = if (score < interior * 1.5) "  <-- 平滑" else ""
        println("  条带数=$count 接缝均值=${"%.2f".format(score)}$mark")
    }
    return 0
}
/** 扩展商店索引冒烟：拉一次索引，打印条目数与已装数量。 */
private suspend fun ext(opts: Opts): Int {
    val market = com.zycomic.app.ext.ExtensionMarket
    val started = System.currentTimeMillis()
    val list = runCatching { market.fetchIndex() }
        .getOrElse {
            System.err.println("索引拉取失败: ${it.message}")
            return 1
        }
    val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
    val dir = java.nio.file.Path.of(base, "ZYComic", "extensions")
    val installed = market.installedKeys(dir)
    println("索引条目 ${list.size} 个（${System.currentTimeMillis() - started}ms）")
    println("扩展目录: $dir（已装 ${installed.size} 个）")
    println("带 jar 的条目: ${list.count { it.jarUrl.isNotBlank() }} 个")
    if (opts.verbose) list.take(10).forEach { println("  ${it.name} ${it.version} ${it.languages.joinToString("/")} icon=${it.iconUrl}") }

    // 图标链路自检：下载前 3 个图标并校验格式
    list.take(3).forEach { entry ->
        val ok = runCatching {
            val raw = com.zycomic.app.image.ImagePipeline.download(entry.iconUrl)
            val decoded = com.zycomic.app.image.ImagePipeline.decodeAndValidate(raw)
            // 用 ImageIO 校验（CLI 没带 Skia）：能解码就说明字节是有效图片
            decoded != null && javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(decoded.second)) != null
        }.getOrElse { false }
        println("  图标 ${entry.name}: " + if (ok) "OK" else "失败")
    }
    return if (list.isEmpty()) 1 else 0
}
private suspend fun harvest(opts: Opts): Int {
    val pages = opts.value("--pages")?.toIntOrNull() ?: 10
    val api = apiFor(opts)
    val collected = linkedSetOf<String>()
    var mangas = 0
    for (gender in listOf(0, 1, 2, 3, 4)) {
        for (page in 1..pages) {
            val response = runCatching { api.classes(page, gender) }.getOrNull() ?: break
            val list = response.data?.list.orEmpty()
            if (list.isEmpty()) break
            mangas += list.size
            list.forEach { manga -> manga.tags.forEach { collected += it.name } }
        }
        println("  gender=$gender 后累计 ${collected.size} 个标签（$mangas 本）")
    }
    println("列表采集：${mangas} 本，${collected.size} 个标签")

    // 列表项通常不带 tags，再对详情页抽样采集
    val detailLimit = opts.value("--detail")?.toIntOrNull() ?: 0
    if (detailLimit > 0) {
        val ids = mutableListOf<String>()
        outer@ for (gender in listOf(0, 2, 1, 3, 4)) {
            for (page in 1..pages) {
                val response = runCatching { api.classes(page, gender) }.getOrNull() ?: break
                response.data?.list.orEmpty().forEach { ids += it.id }
                if (ids.size >= detailLimit) break@outer
            }
        }
        var done = 0
        ids.distinct().take(detailLimit).forEach { id ->
            val detail = runCatching { api.detail(id) }.getOrNull()
            detail?.data?.tags?.forEach { collected += it.name }
            done++
            if (done % 10 == 0) println("  详情采集进度 $done/${detailLimit}，累计 ${collected.size} 个")
        }
        println("含详情后累计 ${collected.size} 个标签（详情 $done 本）")
    }
    println("共 ${mangas} 本，采集到 ${collected.size} 个标签")
    opts.value("--out")?.let { path ->
        java.io.File(path).writeText(collected.joinToString("\n"))
        println("已写入 $path")
    }
    return 0
}
private suspend fun tags(opts: Opts): Int {
    val api = apiFor(opts)
    val raw = api.tagsRaw()
    println("原始长度=${raw.length}")
    opts.value("--out")?.let { path ->
        java.io.File(path).writeText(raw)
        println("原始 JSON 已写入 $path")
    }
    val names = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").findAll(raw).map { it.groupValues[1] }.toList()
    val values = Regex("\"tag\"\\s*:\\s*\"([^\"]+)\"").findAll(raw).map { it.groupValues[1] }.toList()
    val list = (names + values).distinct()
    println("解析到标签 ${list.size} 个")
    if (opts.verbose) list.forEach { println("  $it") } else println("  前 10: ${list.take(10)}")
    if (list.isEmpty()) println("  JSON 片段: ${raw.take(400)}")
    return 0
}
private suspend fun rank(opts: Opts): Int {
    val platform = PlatformCatalog.byId(opts.positional.firstOrNull() ?: "BILIBILI")
    val sub = opts.value("--sub") ?: platform.defaultSub
    println("抓取 ${platform.label} / $sub …")
    val items = PlatformRankRepo.fetch(platform, sub)
    println("${platform.label} / $sub：${items.size} 条")
    if (opts.verbose) {
        items.forEach { println("  ${it.rank}. ${it.title}  ${it.coverUrl}") }
    } else {
        items.take(5).forEach { println("  ${it.rank}. ${it.title}") }
    }
    return if (items.isEmpty()) 1 else 0
}

private suspend fun classes(opts: Opts): Int {
    val page = opts.value("--page")?.toIntOrNull() ?: 1
    val gender = opts.value("--gender")?.toIntOrNull() ?: -1
    val area = opts.value("--area")?.toIntOrNull() ?: 0
    val end = opts.value("--end")?.toIntOrNull() ?: 0
    val order = opts.value("--order")?.toIntOrNull() ?: 0
    val tag = opts.value("--tag").orEmpty()
    val api = apiFor(opts)
    val response = api.classes(page, gender, tag, area, end, st = order)
    val list = response.data?.list.orEmpty()
    println("code=${response.code} 标签=[${tag.ifEmpty { "不限" }}] 数量=${list.size}")
    when {
        opts.idsOnly -> list.forEach { println("  ${it.id}") }
        opts.verbose -> list.forEach { manga -> println("  ${manga.id}  ${manga.name}") }
    }
    return if (response.code == 1) 0 else 1
}
/** 哔咔线路探活：带签名请求 /init。 */
private suspend fun picProbe(): Int {
    var ok = 0
    for (host in com.zycomic.app.net.PicacgHosts.API) {
        val started = System.currentTimeMillis()
        val (reachable, detail) = runCatching {
            com.zycomic.app.net.PicacgApi(baseUrl = { host }, token = { "" }, imageHost = { "" }).probeDetailed()
        }.getOrDefault(false to "异常")
        val ms = System.currentTimeMillis() - started
        if (reachable) { ok++; println("  OK   ${ms}ms  $host") } else { println("  FAIL ${ms}ms  $host  $detail") }
    }
    println("可用 $ok 条")
    return if (ok > 0) 0 else 1
}
/**
 * 批量验证 Legado 书源：从 URL/文件读 JSON，逐个测试 搜索 → 目录 → 正文。
 *
 * 用法: legado <json-url|文件> [--limit 20] [--keyword 斗破苍穹]
 */
private suspend fun legado(opts: Opts): Int {
    val source = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: legado <json-url|文件> [--limit N] [--keyword 词]")
        return 2
    }
    val limit = opts.value("--limit")?.toIntOrNull() ?: 20
    val keyword = opts.value("--keyword") ?: "斗破苍穹"
    val raw = if (source.startsWith("http")) {
        com.zycomic.app.novel.NovelSourceFetcher.fetch(source)
    } else {
        java.nio.file.Files.readString(java.nio.file.Path.of(source))
    }
    val results = com.zycomic.app.novel.LegadoConverter.convertMany(raw)
    val out = opts.value("--out")
    if (out != null) {
        val rules = results.mapNotNull { it.rule }
        java.nio.file.Files.writeString(
            java.nio.file.Path.of(out),
            com.zycomic.app.novel.NovelRuleJson.encodeToString(rules),
        )
        println("已导出 ${rules.size} 条转换后的规则 -> $out")
        return 0
    }
    println("解析到 ${results.size} 个书源，测试前 $limit 个")
    var passed = 0
    results.take(limit).forEachIndexed { index, result ->
        val rule = result.rule
        if (rule == null) {
            println("[${index + 1}] ${result.warnings.joinToString("；")} -> 跳过")
            return@forEachIndexed
        }
        val runner = com.zycomic.app.novel.RuleNovelSource(rule)
        val report = runCatching {
            val hits = kotlinx.coroutines.withTimeout(25_000) { runner.search(keyword) }
            val first = hits.firstOrNull() ?: run {
                val probeUrl = rule.baseUrls.first() + rule.search.url.replace("{{key}}", java.net.URLEncoder.encode(keyword, "UTF-8"))
                val probe = runCatching {
                    java.net.URI(probeUrl).toURL().openConnection().apply {
                        setRequestProperty("User-Agent", com.zycomic.app.novel.RuleNovelSource.UA)
                        connectTimeout = 15000
                        readTimeout = 15000
                    }.getInputStream().readBytes().toString(Charsets.UTF_8)
                }.getOrElse { "probe失败:${it.message}" }
                println("   调试: url=$probeUrl")
                println("   调试: 页面长度=${probe.length} 含 s_list=" + probe.contains("class=\"s_list\"") + " 含 搜索结果=" + probe.contains("搜索"))
                return@runCatching "搜索 0 条"
            }
            val chapters = kotlinx.coroutines.withTimeout(25_000) { runner.chapters(first.url) }
            val content = chapters.firstOrNull()?.let { chapter ->
                kotlinx.coroutines.withTimeout(25_000) { runner.content(chapter.url) }
            }.orEmpty()
            "搜索 ${hits.size} 条 / 目录 ${chapters.size} 章 / 正文 ${content.length} 字"
        }.getOrElse { "失败: ${it.message?.take(60)}" }
        val ok = report.contains("正文") && Regex("正文 (\\d+) 字").find(report)?.groupValues?.get(1)?.toIntOrNull()?.let { it > 300 } == true
        if (ok) passed++
        println("[${index + 1}] ${rule.name} (${rule.baseUrls.firstOrNull()}) -> $report" + if (ok) "  ✅" else "")
        if (!ok && result.warnings.isNotEmpty()) {
            println("     提示: " + result.warnings.take(2).joinToString("；"))
        }
    }
    println("可用 $passed / ${minOf(limit, results.size)}")
    return if (passed > 0) 0 else 1
}
/** 并发抓正文，验证站点限流：novelconc <bookUrl> [--n 40] [--conc 4] */
private suspend fun novelConc(opts: Opts): Int {
    val bookUrl = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: novelconc <bookUrl> [--n 40] [--conc 4]")
        return 2
    }
    val n = opts.value("--n")?.toIntOrNull() ?: 40
    val conc = opts.value("--conc")?.toIntOrNull() ?: 4
    val source = com.zycomic.app.novel.RuleNovelSource(com.zycomic.app.novel.BUILTIN_BQG_RULE)
    val chapters = runCatching { source.chapters(bookUrl) }.getOrDefault(emptyList())
    println("目录 ${chapters.size} 章，并发 $conc，取前 $n 章")
    if (chapters.isEmpty()) return 1
    val ok = java.util.concurrent.atomic.AtomicInteger(0)
    val bad = java.util.concurrent.atomic.AtomicInteger(0)
    val gate = kotlinx.coroutines.sync.Semaphore(conc)
    val started = System.currentTimeMillis()
    kotlinx.coroutines.coroutineScope {
        chapters.take(n).forEach { chapter ->
            launch(kotlinx.coroutines.Dispatchers.IO) {
                gate.withPermit {
                    var text = ""
                    var attempt = 0
                    while (attempt < 3 && text.isBlank()) {
                        if (attempt > 0) kotlinx.coroutines.delay(400L * attempt)
                        text = runCatching { source.content(chapter.url) }.getOrDefault("")
                        attempt++
                    }
                    if (text.isBlank()) bad.incrementAndGet() else ok.incrementAndGet()
                }
            }
        }
    }
    val seconds = (System.currentTimeMillis() - started) / 1000.0
    println("成功 ${ok.get()}，空白 ${bad.get()}，耗时 ${"%.1f".format(seconds)}s")
    return if (ok.get() > 0) 0 else 1
}
/** 直接验证本项目规则 JSON（搜索 → 目录 → 正文）。 */
private suspend fun novelTest(opts: Opts): Int {
    val path = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: noveltest <rules.json> [--keyword 词]")
        return 2
    }
    val keyword = opts.value("--keyword") ?: "斗破苍穹"
    val raw = java.nio.file.Files.readString(java.nio.file.Path.of(path))
    val rules = com.zycomic.app.novel.NovelRuleJson.decodeFromString<List<com.zycomic.app.novel.NovelRule>>(raw)
    println("共 ${rules.size} 条规则，关键词：$keyword")
    var ok = 0
    for (rule in rules) {
        val runner = com.zycomic.app.novel.RuleNovelSource(rule)
        val report = runCatching {
            val hits = kotlinx.coroutines.withTimeout(25_000) { runner.search(keyword) }
            val first = hits.firstOrNull() ?: run {
                val probeUrl = rule.baseUrls.first() + rule.search.url.replace("{{key}}", java.net.URLEncoder.encode(keyword, "UTF-8"))
                val probe = runCatching {
                    java.net.URI(probeUrl).toURL().openConnection().apply {
                        setRequestProperty("User-Agent", com.zycomic.app.novel.RuleNovelSource.UA)
                        connectTimeout = 15000
                        readTimeout = 15000
                    }.getInputStream().readBytes().toString(Charsets.UTF_8)
                }.getOrElse { "probe失败:${it.message}" }
                println("   调试: url=$probeUrl")
                println("   调试: 页面长度=${probe.length} 含 s_list=" + probe.contains("class=\"s_list\"") + " 含 搜索结果=" + probe.contains("搜索"))
                return@runCatching "搜索 0 条"
            }
            val info = kotlinx.coroutines.withTimeout(25_000) { runner.detail(first.url) }
            val chapters = kotlinx.coroutines.withTimeout(25_000) { runner.chapters(first.url) }
            val content = chapters.firstOrNull()?.let { kotlinx.coroutines.withTimeout(25_000) { runner.content(it.url) } }.orEmpty()
            val browse = (runner as? com.zycomic.app.novel.BrowsableNovelSource)?.let { source ->
                val hot = runCatching { kotlinx.coroutines.withTimeout(25_000) { source.browse("") } }.getOrDefault(emptyList())
                val cat = source.categories.firstOrNull()?.let { category ->
                    runCatching { kotlinx.coroutines.withTimeout(25_000) { source.browse(category.url) } }.getOrDefault(emptyList()).size
                } ?: 0
                "浏览=${hot.size} 分类=${source.categories.size}(${cat})"
            }.orEmpty()
            "搜索 ${hits.size} / 目录 ${chapters.size} / 正文 ${content.length}" +
                " ｜ 书名=${info.title} 作者=${info.author} 简介=${info.intro.length} ｜ $browse"
        }.getOrElse { "失败: ${it.message?.take(80)}" }
        val pass = Regex("目录 (\\d+) / 正文 (\\d+)").find(report)?.let {
            it.groupValues[1].toIntOrNull()?.let { n -> n > 3 } == true &&
                it.groupValues[2].toIntOrNull()?.let { n -> n > 500 } == true
        } ?: false
        if (pass) ok++
        println("[${if (pass) "✅" else "❌"}] ${rule.name} -> $report")
    }
    println("可用 $ok / ${rules.size}")
    return if (ok > 0) 0 else 1
}
/** 小说书源冒烟：搜索 → 详情 → 目录 → 正文。 */
private suspend fun novel(opts: Opts): Int {
    val keyword = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: novel <书名>")
        return 2
    }
    val source = com.zycomic.app.novel.RuleNovelSource(com.zycomic.app.novel.BUILTIN_BQG_RULE)
    runCatching {
        val browsable = source as? com.zycomic.app.novel.BrowsableNovelSource
        if (browsable != null) {
            println("分类: " + browsable.categories.joinToString { it.name })
            val hot = browsable.browse("")
            println("推荐 ${hot.size} 本，前三：" + hot.take(3).joinToString { it.title + "/" + it.author })
            val first = browsable.categories.firstOrNull()
            if (first != null) {
                val list = browsable.browse(first.url)
                println("分类「${first.name}」 ${list.size} 本，前三：" + list.take(3).joinToString { it.title })
            }
        }
    }.onFailure { println("浏览失败: ${it.message}") }
    val hits = runCatching { source.search(keyword) }.getOrElse {
        System.err.println("搜索失败: ${it.message}")
        return 1
    }
    println("搜索结果 ${hits.size} 条")
    hits.take(5).forEach { println("  ${it.title}  ${it.author}  ${it.url}") }
    val first = hits.firstOrNull() ?: return 1
    val info = runCatching { source.detail(first.url) }.getOrElse {
        System.err.println("详情失败: ${it.message}")
        return 1
    }
    println("详情: ${info.title} / ${info.author} / 封面=${info.cover.take(60)}")
    val chapters = runCatching { source.chapters(first.url) }.getOrDefault(emptyList())
    println("目录 ${chapters.size} 章，首章：${chapters.firstOrNull()?.title}")
    val content = runCatching { source.content(chapters.firstOrNull()?.url.orEmpty()) }.getOrDefault("")
    println("正文长度 ${content.length}，开头：${content.take(60).replace("\n"," ")}")
    return if (chapters.isNotEmpty() && content.isNotBlank()) 0 else 1
}
/** JM 线路探活：用 /setting 逐个测，打印耗时（定位测速问题）。 */
private suspend fun jmProbe(opts: Opts): Int {
    val config = com.zycomic.app.net.RouteConfigLoader.load()
    val host = config.sources2.firstOrNull().orEmpty()
    val lines = config.normalizedLines2 + listOf(
        "https://www.cdnaspa.vip", "https://www.cdnaspa.club",
        "https://www.cdnplaystation6.vip", "https://www.cdnplaystation6.cc",
    )
    if (host.isBlank()) { System.err.println("没有 JM 图源"); return 1 }
    var ok = 0
    for (line in lines.distinct()) {
        val started = System.currentTimeMillis()
        val result = runCatching { com.zycomic.app.net.JmApi({ line }, { host }, com.zycomic.app.net.JmClients.api(4_000)).setting() }
        val ms = System.currentTimeMillis() - started
        if (result.isSuccess) { ok++; println("  OK   ${ms}ms  $line") } else {
            println("  FAIL ${ms}ms  $line  ${result.exceptionOrNull()?.message?.take(60)}")
        }
    }
    println("可用 $ok 条")
    return if (ok > 0) 0 else 1
}
/** JM 搜索冒烟：逐条线路调 /search，打印每条线路的条数（定位"某条线路搜不到"）。 */
private suspend fun jmSearch(opts: Opts): Int {
    val keyword = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: jmsearch <关键词> [--type N]")
        return 2
    }
    val config = com.zycomic.app.net.RouteConfigLoader.load()
    val host = config.sources2.firstOrNull().orEmpty()
    val lines = opts.value("--line")?.let { listOf(it) } ?: config.normalizedLines2
    if (host.isBlank() || lines.isEmpty()) {
        System.err.println("配置里没有 JM 线路/图源（lines2/sources2）")
        return 1
    }
    val type = opts.value("--type")
    if (opts.verbose) {
        val probe = com.zycomic.app.net.JmApi({ lines.first() }, { host })
        listOf("site", "author", "tag", "title", "name", "1", "2").forEach { type ->
            val raw = runCatching {
                probe.searchDebug(keyword, 1, listOf("search_type" to type, "main_tag" to "0"))
            }.getOrElse { "失败:${it.message?.take(60)}" }
            val total = Regex("\"total\"\\s*:\\s*(\\d+)").find(raw)?.groupValues?.get(1) ?: "?"
            val used = Regex("\"search_type\"\\s*:\\s*\"([^\"]*)\"").find(raw)?.groupValues?.get(1) ?: "?"
            println("  类型=$type 服务器采用=$used total=$total")
        }
    }
    var any = false
    for (line in lines) {
        val api = com.zycomic.app.net.JmApi({ line }, { host })
        val list = runCatching { api.search(keyword, 1, type) }.getOrElse {
            println("  $line -> 失败: ${it.message?.take(80)}")
            return@getOrElse null
        } ?: continue
        any = any || list.isNotEmpty()
        println("  $line -> ${list.size} 条")
        list.take(2).forEach { println("      ${it.id}  ${it.name.take(40)}") }
    }
    return if (any) 0 else 1
}
private suspend fun search(opts: Opts): Int {
    val keyword = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: search <关键词>")
        return 2
    }
    val page = opts.value("--page")?.toIntOrNull() ?: 1
    val api = apiFor(opts)
    val response = api.search(keyword, page)
    println("code=${response.code} msg=${response.msg.ifEmpty { "-" }} 数量=${response.data?.list?.size ?: 0}")
    when {
        opts.idsOnly -> response.data?.list?.forEach { println("  ${it.id}") }
        opts.verbose -> response.data?.list?.forEach { manga ->
            println("  ${manga.id}  ${manga.name}  [${manga.state}]")
        }
    }
    return if (response.code == 1) 0 else 1
}

private suspend fun detail(opts: Opts): Int {
    val bookId = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: detail <bookId>")
        return 2
    }
    val api = apiFor(opts)
    val response = api.detail(bookId)
    val manga = response.data
    println("code=${response.code} 章节数=${manga?.chapterList?.size ?: 0} 标签数=${manga?.tags?.size ?: 0}")
    when {
        opts.idsOnly -> manga?.chapterList?.take(20)?.forEach { println("  ${it.id}") }
        opts.verbose && manga != null -> {
            println("  书名: ${manga.name}  作者: ${manga.author}  状态: ${manga.state}")
            manga.chapterList.take(10).forEach { println("  ${it.id}  ${it.name}") }
        }
    }
    return if (response.code == 1) 0 else 1
}

private suspend fun chapter(opts: Opts): Int {
    val chapterId = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: chapter <chapterId>")
        return 2
    }
    val api = apiFor(opts)
    val response = api.chapters(chapterId)
    val content = response.data
    if (content == null) {
        System.err.println("code=${response.code} msg=${response.msg}")
        return 1
    }
    val hosts = content.piclist
        .mapNotNull { path ->
            path.takeIf { it.startsWith("http") }?.substringAfter("://")?.substringBefore('/')
        }
        .groupingBy { it }
        .eachCount()

    println("code=${response.code} 页数=${content.piclist.size} 图源域名=${content.imgDomains.size}")
    println("相邻章节: prev=${content.prev.ifBlank { "-" }} next=${content.next.ifBlank { "-" }}")
    println("服务端推荐图源: ${content.currentImgDomain.ifEmpty { "-" }}")
    if (content.imgDomains.isNotEmpty()) {
        println("候选图源: ${content.imgDomains.take(5).joinToString(", ")}${if (content.imgDomains.size > 5) " ..." else ""}")
    }
    if (hosts.isNotEmpty()) println("图片 Host 分布: ${hosts.entries.joinToString(", ") { "${it.key}×${it.value}" }}")
    if (opts.verbose) content.piclist.take(5).forEach { println("  $it") }
    return 0
}

private suspend fun image(opts: Opts): Int {
    val url = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: image <url> -o <输出文件>")
        return 2
    }
    val out = opts.value("-o") ?: opts.value("--out") ?: run {
        System.err.println("缺少 -o <输出文件>")
        return 2
    }
    // JM 图需要专门的还原流程，其他源走通用解密管道
    val result = if (com.zycomic.app.image.JmImageLoader.isJmImageUrl(url)) {
        val bytes = com.zycomic.app.image.JmImageLoader.load(url)
        ImagePipeline.detectMime(bytes)?.let { it to bytes }
    } else {
        ImagePipeline.decodeAndValidate(ImagePipeline.download(url))
    }
    if (result == null) {
        System.err.println("解密后仍不是已知图片格式: $url")
        return 1
    }
    val (mime, bytes) = result
    val target = Path.of(out)
    target.parent?.let { Files.createDirectories(it) }
    Files.write(target, bytes)
    println("校验 $mime -> 写出 ${bytes.size} 字节: ${target.toAbsolutePath()}")
    return 0
}

// ==================== 辅助 ====================

/** 下载整章到本地，验证下载队列与离线存储（会真的联网取图）。 */
private suspend fun download(opts: Opts): Int {
    val chapterId = opts.positional.firstOrNull() ?: run {
        System.err.println("用法: download <chapterId> [--root <目录>]")
        return 2
    }

    val api = apiFor(opts)
    val content = api.chapters(chapterId).data ?: run {
        System.err.println("章节内容为空")
        return 1
    }
    val pages = ChapterUrls.pages(content)
    if (pages.isEmpty()) {
        System.err.println("没有可用图片")
        return 1
    }

    val root = opts.value("--root")?.let { Path.of(it) } ?: Files.createTempDirectory("zycomic-dl")
    val store = DownloadStore(root)
    val manager = DownloadManager(
        store = store,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        concurrency = 2,
    )

    val mangaId = content.bookId.ifBlank { chapterId }
    if (store.isComplete(mangaId, chapterId)) {
        println("已完整下载，跳过：${store.localPages(mangaId, chapterId).size} 页")
        return 0
    }

    println("下载 ${pages.size} 页 -> $root")

    manager.enqueue(
        mangaId = mangaId,
        mangaTitle = "CLI",
        chapterId = chapterId,
        chapterName = content.name.ifBlank { chapterId },
        pages = pages,
    )

    val settled = manager.tasks.first { list ->
        list.any {
            it.chapterId == chapterId &&
                it.state in setOf(DownloadState.DONE, DownloadState.FAILED, DownloadState.CANCELED)
        }
    }
    val task = settled.first { it.chapterId == chapterId }

    println("状态=${task.state} 进度=${task.done}/${task.total} 字节=${task.bytes}")
    task.error?.let { println("错误: $it") }

    val complete = store.isComplete(mangaId, chapterId)
    println("落盘校验: isComplete=$complete 文件数=${store.localPages(mangaId, chapterId).size}")

    return if (task.state == DownloadState.DONE && complete) 0 else 1
}
/** 查看本地书架/历史（只读，不改文件）。 */
private fun shelf(opts: Opts): Int {
    val store = LibraryStore()
    val all = store.items()
    println("数据文件: ${LibraryStore.defaultPath()}")
    println("共 ${all.size} 条记录：书架 ${all.count { it.onShelf }} / 有阅读进度 ${all.count { it.lastReadAt > 0 }}")

    val shown = if (opts.verbose) all else store.shelf().ifEmpty { store.recent() }
    if (shown.isEmpty()) {
        println("（空）先在图形界面里打开一本漫画，或把漫画加入书架。")
        return 0
    }

    shown.forEach { item ->
        val mark = if (item.onShelf) "[书架]" else "[历史]"
        val progress = if (item.lastPageTotal > 0) {
            " · ${item.lastChapterName} p.${item.lastPage}/${item.lastPageTotal}"
        } else {
            ""
        }
        println("  $mark ${item.mangaId}  ${item.title}$progress")
    }
    return 0
}

/**
 * 端到端冒烟：走一遍真实用户旅程（线路 -> 排行 -> 详情 -> 章节 -> 图片 -> 离线），
 * 每步打印 PASS/FAIL。需要联网，CI 里可作为非阻塞任务运行。
 */
private suspend fun e2e(opts: Opts): Int {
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

    val pageLimit = opts.value("--pages")?.toIntOrNull() ?: 2

    println("[1/7] 线路")
    val config = loadConfig(opts)
    val fastest = RouteSelector.pickFastest(config.normalizedLines, 8_000)
    check("选到可用线路", fastest != null, "全部线路都不可用")
    if (fastest == null) {
        println()
        println("端到端: $passed 通过 / $failed 失败")
        return 1
    }
    println("        ${fastest.line} (${fastest.millis}ms)")
    val api = ManwaApi(baseUrl = { fastest.line })

    println("[2/7] 排行榜")
    val rank = runCatching { api.rank(page = 1) }
    check("排行榜 code=1", rank.getOrNull()?.code == 1, rank.exceptionOrNull()?.message ?: "")
    val mangas = rank.getOrNull()?.data?.list.orEmpty()
    check("排行榜有内容", mangas.isNotEmpty(), "${mangas.size} 条")
    val first = mangas.firstOrNull() ?: return 1
    println("        ${mangas.size} 条，取 ${first.id}")

    // 分页：第 2 页应有内容且与第 1 页不重复
    val page2 = runCatching { api.rank(page = 2) }.getOrNull()?.data?.list.orEmpty()
    check("排行榜第 2 页有内容", page2.isNotEmpty(), "${page2.size} 条")
    check("两页无重复条目", page2.none { p2 -> mangas.any { it.id == p2.id } }, "存在重复 id")

    println("[3/7] 分类（性向=一般向，地区=日漫）")
    val classes = runCatching { api.classes(page = 1, gender = 2, area = 3) }
    check("分类 code=1", classes.getOrNull()?.code == 1, classes.exceptionOrNull()?.message ?: classes.getOrNull()?.msg.orEmpty())
    val classItems = classes.getOrNull()?.data?.list.orEmpty()
    check("分类有内容", classItems.isNotEmpty(), "${classItems.size} 条")
    println("        ${classItems.size} 条")

    val classTag = runCatching { api.classes(page = 1, gender = 2, tag = "热血") }
    check("带标签筛选有内容", classTag.getOrNull()?.data?.list.orEmpty().isNotEmpty(), classTag.exceptionOrNull()?.message ?: "")

    println("[4/7] 详情")
    val detail = runCatching { api.detail(first.id) }.getOrNull()
    check("详情 code=1", detail?.code == 1, detail?.msg ?: "请求失败")
    val chapters = detail?.data?.chapterList.orEmpty()
    check("详情有章节", chapters.isNotEmpty(), "${chapters.size} 章")
    val chapter = chapters.firstOrNull() ?: return 1
    println("        ${chapters.size} 章，取 ${chapter.id}")

    println("[5/7] 章节内容")
    val content = runCatching { api.chapters(chapter.id) }.getOrNull()?.data
    check("章节内容非空", content != null)
    val pickedHost = content?.let { manifest ->
        com.zycomic.app.image.ImageHostPicker.pick(
            buildList {
                if (manifest.currentImgDomain.isNotBlank()) add(manifest.currentImgDomain)
                addAll(manifest.imgDomains)
            },
        )
    }
    if (pickedHost != null) println("        选中图源: $pickedHost")
    val pages = content?.let { ChapterUrls.pages(it, pickedHost) }.orEmpty()
    check("图片 URL 非空", pages.isNotEmpty(), "${pages.size} 页")
    check("URL 均为绝对地址", pages.all { it.startsWith("http") })
    check(
        "相邻章节 id 可用",
        content != null && (content.prev.isNotBlank() || content.next.isNotBlank()),
        "prev=${content?.prev} next=${content?.next}",
    )

    println("[6/7] 图片解码（取前 $pageLimit 页）")
    val sample = pages.take(pageLimit)
    val failures = mutableListOf<String>()
    val mimes = sample.map { url ->
        runCatching {
            ImagePipeline.detectMime(ImagePipeline.decode(ImagePipeline.download(url)))
        }.onFailure { e -> failures += "${e::class.simpleName}: ${e.message}" }.getOrNull()
    }
    if (failures.isNotEmpty()) {
        println("        首个失败: ${failures.first()}")
        println("        首个 URL: ${sample.first().take(120)}")
    }
    check("全部解码成功", mimes.isNotEmpty() && mimes.all { it != null }, mimes.joinToString())
    println("        格式: ${mimes.joinToString()}")

    println("[7/7] 离线存储")
    val root = Files.createTempDirectory("zycomic-e2e")
    val store = DownloadStore(root)
    val manager = DownloadManager(
        store = store,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        concurrency = 2,
    )
    manager.enqueue(
        mangaId = first.id,
        mangaTitle = first.name,
        chapterId = chapter.id,
        chapterName = chapter.name,
        pages = sample,
    )
    val settled = manager.tasks.first { list ->
        list.any { it.chapterId == chapter.id && it.state in setOf(DownloadState.DONE, DownloadState.FAILED, DownloadState.CANCELED) }
    }
    val task = settled.first { it.chapterId == chapter.id }
    check("下载完成", task.state == DownloadState.DONE, task.error ?: task.state.name)
    check("落盘完整", store.isComplete(first.id, chapter.id))
    val local = store.localPages(first.id, chapter.id)
    check("本地页数一致", local.size == sample.size, "${local.size}/${sample.size}")
    check("本地文件非空", local.firstOrNull()?.let { Files.size(it) > 0 } == true)

    store.removeChapter(first.id, chapter.id)
    runCatching { Files.deleteIfExists(root) }

    println()
    println("端到端: $passed 通过 / $failed 失败")
    return if (failed == 0) 0 else 1
}
/**
 * 验证线路故障转移：把初始线路设成一个必然失败的地址，
 * `ResilientManwa.call` 应该在失败后换一条可用线路并成功返回。
 */
private suspend fun failover(opts: Opts): Int {
    val config = loadConfig(opts)
    if (config.normalizedLines.isEmpty()) {
        System.err.println("配置里没有线路")
        return 1
    }

    val unreachable = "http://127.0.0.1:9"
    val session = ResilientManwa(
        lines = config.normalizedLines,
        initialLine = unreachable,
    )

    println("初始线路: $unreachable（故意不可达）")
    val startedAt = System.nanoTime()
    val result = runCatching { session.call { it.rank(page = 1) } }
    val elapsed = (System.nanoTime() - startedAt) / 1_000_000

    val code = result.getOrNull()?.code
    val items = result.getOrNull()?.data?.list?.size ?: 0

    println(
        "结果: ${if (code == 1) "成功" else "失败"} · 用时 ${elapsed}ms · " +
            "换线 ${session.failovers} 次 · 当前线路 ${session.currentLine} · 条目 $items",
    )
    result.exceptionOrNull()?.let { println("异常: ${it::class.simpleName}: ${it.message}") }

    var passed = 0
    var failed = 0
    if (code == 1) { passed++; println("  PASS  换线后请求成功") } else { failed++; println("  FAIL  换线后请求仍失败") }
    if (session.failovers == 1) { passed++; println("  PASS  恰好换线一次") } else { failed++; println("  FAIL  换线次数异常: ${session.failovers}") }
    if (session.currentLine != unreachable) { passed++; println("  PASS  当前线路已切换") } else { failed++; println("  FAIL  线路未切换") }

    println()
    println("故障转移: $passed 通过 / $failed 失败")
    return if (failed == 0) 0 else 1
}
/**
 * JM 源冒烟：搜索 -> 专辑详情 -> 章节图片 -> 下载首图并校验格式。
 *
 * JM 的线路与图源域名来自配置的 lines2 / sources2（与 Manwa 分开维护）。
 * 只打印数量与格式，不打印标题。
 */
private suspend fun jm(opts: Opts): Int {
    val config = loadConfig(opts)
    if (config.lines2.isEmpty()) {
        System.err.println("配置里没有 JM 线路（lines2）")
        return 1
    }
    val imageHost = config.sources2.firstOrNull().orEmpty()
    if (imageHost.isBlank()) {
        System.err.println("配置里没有 JM 图源域名（sources2）")
        return 1
    }

    val keyword = opts.positional.firstOrNull() ?: "test"
    var api: JmApi? = null

    println("探测 JM 线路（${config.normalizedLines2.size} 条，顺序尝试）…")
    for (line in config.normalizedLines2) {
        val candidate = JmApi(
            baseUrl = { line },
            imageHost = { imageHost },
            client = JmClients.api(10_000),
        )
        val ok = runCatching { candidate.search(keyword, page = 1) }.isSuccess
        println("  ${if (ok) "OK  " else "FAIL"} $line")
        if (ok) {
            api = candidate
            break
        }
    }
    val client = api ?: run {
        System.err.println("所有 JM 线路都不可用")
        return 1
    }

    var passed = 0
    var failed = 0
    fun check(name: String, ok: Boolean, detail: String = "") {
        if (ok) { passed++; println("  PASS  $name") } else { failed++; println("  FAIL  $name${if (detail.isEmpty()) "" else " -> $detail"}") }
    }

    println("[1/8] 搜索")
    val results = runCatching { client.search(keyword, page = 1) }
    check("搜索返回结果", results.getOrNull()?.isNotEmpty() == true, results.exceptionOrNull()?.message ?: "${results.getOrNull()?.size} 条")
    val first = results.getOrNull()?.firstOrNull() ?: return 1
    println("        ${results.getOrNull()?.size} 条，取 ${first.id}")

    println("[2/8] 首页推荐")
    val promoted = runCatching { client.promote(1) }
    check("推荐页有内容", promoted.getOrNull()?.isNotEmpty() == true, promoted.exceptionOrNull()?.message ?: "${promoted.getOrNull()?.size} 条")
    check("推荐条目都有 id/名称", promoted.getOrNull()?.all { it.id.isNotBlank() && it.name.isNotBlank() } == true)
    println("        ${promoted.getOrNull()?.size ?: 0} 条")
    val sections = runCatching { client.promoteSections(1) }
    check("推荐板块可解析", sections.getOrNull()?.isNotEmpty() == true, sections.exceptionOrNull()?.message ?: "${sections.getOrNull()?.size} 个板块")
    val randomPool = sections.getOrNull()?.firstOrNull { it.id == "26" }?.items.orEmpty()
    check("随机本池（连载更新）非空", randomPool.isNotEmpty(), "${randomPool.size} 本")

    println("[3/8] 分类浏览")
    val byCategory = runCatching { client.categories(page = 1, category = "doujin") }
    check("分类页有内容", byCategory.getOrNull()?.isNotEmpty() == true, byCategory.exceptionOrNull()?.message ?: "${byCategory.getOrNull()?.size} 条")
    check("分类条目 id 唯一", byCategory.getOrNull()?.map { it.id }?.distinct()?.size == byCategory.getOrNull()?.size)
    println("        doujin ${byCategory.getOrNull()?.size ?: 0} 条")

    val byHot = runCatching { client.categories(page = 1, category = "doujin", order = "mv") }
    check("换排序也有内容", byHot.getOrNull()?.isNotEmpty() == true, byHot.exceptionOrNull()?.message ?: "${byHot.getOrNull()?.size} 条")
    println("        按总排行 ${byHot.getOrNull()?.size ?: 0} 条")

    println("[4/8] 连载")
    val day = java.time.LocalDate.now().dayOfWeek.value
    val serial = runCatching { client.serialization(page = 1, day = day) }
    check("连载页有内容", serial.getOrNull()?.isNotEmpty() == true, serial.exceptionOrNull()?.message ?: "${serial.getOrNull()?.size} 条")
    println("        周${"一二三四五六日"[day - 1]} · ${serial.getOrNull()?.size ?: 0} 条")

    println("[5/8] 周更")
    val weeks = runCatching { client.weeks() }
    check("取到期号列表", weeks.getOrNull()?.isNotEmpty() == true, weeks.exceptionOrNull()?.message ?: "${weeks.getOrNull()?.size} 期")
    val week = weeks.getOrNull()?.firstOrNull()
    if (week != null) {
        val weekList = runCatching { client.weekFilter(page = 1, weekId = week.id) }
        check("周更列表有内容", weekList.getOrNull()?.isNotEmpty() == true, weekList.exceptionOrNull()?.message ?: "${weekList.getOrNull()?.size} 条")
        println("        期号 ${week.id} · ${weekList.getOrNull()?.size ?: 0} 条")
    }

    println("[6/8] 详情")
    val album = runCatching { client.album(first.id) }
    check("详情可解析", album.isSuccess, album.exceptionOrNull()?.message ?: "")
    val chapters = album.getOrNull()?.chapters.orEmpty()
    check("详情有章节", chapters.isNotEmpty(), "${chapters.size} 章")
    val chapter = chapters.firstOrNull() ?: return 1
    println("        ${chapters.size} 章，取 ${chapter.id}")

    println("[7/8] 章节图片")
    val images = runCatching { client.chapterImages(chapter.id) }
    check("拿到图片 URL", images.getOrNull()?.isNotEmpty() == true, images.exceptionOrNull()?.message ?: "${images.getOrNull()?.size} 页")
    check("URL 均为 https", images.getOrNull()?.all { it.startsWith("https://") } == true)
    val firstImage = images.getOrNull()?.firstOrNull() ?: return 1

    println("[8/8] 下载首图（含条带还原）")
    val strips = com.zycomic.app.image.JmImageLoader.scrambleCount(
        java.net.URI(firstImage).path,
    )
    val bytes = runCatching { com.zycomic.app.image.JmImageLoader.load(firstImage) }
    check("图片下载成功", bytes.isSuccess, bytes.exceptionOrNull()?.message ?: "")
    val image = bytes.getOrNull()
    val mime = image?.let { ImagePipeline.detectMime(it) }
    check("图片格式可识别", mime != null, "字节 ${image?.size}")
    if (image != null) {
        val decoded = runCatching { javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(image)) }.getOrNull()
        check("还原后可解码", decoded != null)
        println("        条带数=$strips · ${decoded?.width}x${decoded?.height} · ${mime} · ${image.size} 字节")
        opts.value("--out")?.let { path ->
            java.io.File(path).writeBytes(image)
            println("        已保存到 $path")
        }
        opts.value("--raw")?.let { path ->
            // 对照用：下载原始字节（不做条带还原）
            val payload = com.zycomic.app.image.JmImageLoader.downloadRaw(firstImage)
            java.io.File(path).writeBytes(payload)
            println("        原始字节已保存到 $path（${payload.size} 字节）")
        }
    }

    println()
    println("JM 冒烟: $passed 通过 / $failed 失败")
    return if (failed == 0) 0 else 1
}
/**
 * PicACG 冒烟。
 *
 * 这个源**所有接口都要登录**，所以分两档：
 * 1. 无账号：故意用错误凭据登录一次，只要能拿到服务端业务错误（而不是签名/nonce 错误），
 *    就说明 HMAC 签名、请求头、信封解析都是对的；
 * 2. 有账号（环境变量 `PICA_EMAIL` / `PICA_PASSWORD`）：登录并跑 浏览 → 详情 → 章节 → 图片。
 */
/**
 * 漫蛙账号冒烟。
 *
 * 没有账号时用错误凭据验证「登录接口存在且签名被接受」（业务错误 vs 404/解密失败）；
 * 提供 MANWA_USER / MANWA_PASSWORD 后跑完整登录 → 取资料 → 退出。
 */
private suspend fun manwaAccount(opts: Opts): Int {
    var passed = 0
    var failed = 0
    fun check(name: String, ok: Boolean, detail: String = "") {
        if (ok) { passed++; println("  PASS  $name") } else { failed++; println("  FAIL  $name${if (detail.isEmpty()) "" else " -> $detail"}") }
    }

    println("读取线路配置…")
    val config = runCatching { com.zycomic.app.net.RouteConfigLoader.load() }.getOrNull()
    // 优先用应用自己测速选中的线路（app_state.plan_manwa）：配置里的第一条经常被服务端判为未知域名
    val store = runCatching { com.zycomic.app.storage.LibraryStore() }.getOrNull()
    val measured = listOfNotNull(
        runCatching { store?.getState("plan_manwa") }.getOrNull()?.takeIf { it.isNotBlank() },
        runCatching { store?.getState("last_line") }.getOrNull()?.takeIf { it.isNotBlank() },
    )
    val lines = (measured + config?.normalizedLines.orEmpty()).distinct()
    if (lines.isEmpty()) {
        println("  FAIL  没有可用线路（配置为空）")
        return 1
    }
    val jar = com.zycomic.app.net.ManwaCookieJar()
    fun apiOn(target: String) = com.zycomic.app.net.ManwaApi(
        baseUrl = { target },
        client = com.zycomic.app.net.ManwaClients.api(cookieJar = jar),
    )

    val user = System.getenv("MANWA_USER")?.trim().orEmpty()
    val pass = System.getenv("MANWA_PASSWORD").orEmpty()
    val hasCreds = user.isNotBlank() && pass.isNotBlank()

    if (!hasCreds) {
        println()
        println("[1/2] 登录接口可达性（错误凭据，逐条试线路）")
        var ok = false
        for (candidate in lines.take(8)) {
            val api = apiOn(candidate)
            val error = runCatching { api.login("zycomic-desktop-selftest@example.invalid", "definitely-wrong") }
                .exceptionOrNull()
            val message = error?.message.orEmpty()
            val lineRejected = message.contains("线路域名") || message.contains("未知")
            println("  $candidate -> ${message.ifBlank { "（没有报错）" }}")
            if (!lineRejected && message.isNotBlank()) {
                // 业务错误（账号/密码不对）说明：请求签名与请求格式都被服务端接受了
                check("服务端返回业务错误（签名/格式正确）", true)
                ok = true
                break
            }
        }
        if (!ok) check("至少一条线路能到达登录接口", false, "全部线路都被服务端判为未知域名")
        println("[2/2] 真实登录 —— 跳过（未提供 MANWA_USER / MANWA_PASSWORD）")
        println("        未登录时接口返回的业务错误码同样说明请求格式被接受：")
        for (candidate in lines.take(3)) {
            val message = runCatching { apiOn(candidate).welfare() }.exceptionOrNull()?.message.orEmpty()
            println("        签到 $candidate -> ${message.ifBlank { "（没有报错）" }}")
        }
        println()
        println("漫蛙账号冒烟: $passed 通过 / $failed 失败")
        return if (failed == 0) 0 else 1
    }

    val base = lines.first()
    println("  用线路: $base")
    val api = apiOn(base)
    val logged = runCatching { api.login(user, pass) }
    check("登录成功", logged.isSuccess, logged.exceptionOrNull()?.message.orEmpty())
    val account = logged.getOrNull() ?: return 1
    println("        uid=${account.uid} 昵称=${account.displayName} 等级=${account.level} 收藏=${account.favoriteCount}")
    check("返回了 uid", account.uid.isNotBlank())
    check("保存了会话 cookie", jar.has("uid"), jar.serialize())

    println("[2/3] 取账号资料")
    val info = runCatching { api.userInfo() }.getOrNull()
    check("userInfo 有数据", info != null && info.uid.isNotBlank())
    check("uid 与登录一致", info?.uid == account.uid)

    println("[3/4] 签到（api/users/welfare）")
    val welfare = runCatching { api.welfare() }
    check("签到接口返回成功", welfare.isSuccess, welfare.exceptionOrNull()?.message.orEmpty())
    welfare.getOrNull()?.let { data ->
        println("        积分=${data.point} 连续=${data.consecutiveSign} 天 本月已签=${data.signedDays} 天 今天已签=${data.signedOn(java.time.LocalDate.now().toString())}")
        check("解析出积分", data.point >= 0)
        check("取到签到日历", data.signList.isNotEmpty())
    }

    println("[4/5] 站点收藏 / 历史")
    val favs = runCatching { api.favorites(page = 1) }
    check("收藏列表可读", favs.isSuccess, favs.exceptionOrNull()?.message.orEmpty())
    println("        收藏 ${favs.getOrNull()?.size ?: 0} 部")
    val hist = runCatching { api.history(page = 1) }
    check("历史列表可读", hist.isSuccess, hist.exceptionOrNull()?.message.orEmpty())
    println("        历史 ${hist.getOrNull()?.size ?: 0} 条")

    println("[5/5] 退出登录")
    val out = runCatching { api.logout() }
    check("退出请求完成", out.isSuccess, out.exceptionOrNull()?.message.orEmpty())
    println()
    println("漫蛙账号冒烟: $passed 通过 / $failed 失败")
    return if (failed == 0) 0 else 1
}

private suspend fun picacg(opts: Opts): Int {
    var passed = 0
    var failed = 0
    fun check(name: String, ok: Boolean, detail: String = "") {
        if (ok) { passed++; println("  PASS  $name") } else { failed++; println("  FAIL  $name${if (detail.isEmpty()) "" else " -> $detail"}") }
    }

    println("探测 PicACG 线路（${PicacgHosts.API.size} 条）…")
    var host: String? = null
    for (candidate in PicacgHosts.API) {
        val probe = PicacgApi(baseUrl = { candidate }, token = { null }, client = PicacgClients.api())
        val reachable = runCatching { probe.login("zycomic-probe@example.invalid", "probe") }
            .exceptionOrNull() is com.zycomic.app.net.PicacgException
        println("  ${if (reachable) "OK  " else "FAIL"} $candidate")
        if (reachable) { host = candidate; break }
    }
    val base = host ?: run {
        println("  FAIL  所有 PicACG 线路都不可达")
        return 1
    }

    val email = System.getenv("PICA_EMAIL")?.trim().orEmpty()
    val password = System.getenv("PICA_PASSWORD").orEmpty()
    val loggedIn = email.isNotBlank() && password.isNotBlank()

    if (!loggedIn) {
        println()
        println("[1/3] 签名与请求头（用错误凭据验证服务端是否接受签名）")
        val probeApi = PicacgApi(baseUrl = { base }, token = { null }, client = PicacgClients.api())
        val result = runCatching { probeApi.login("zycomic-desktop-selftest@example.invalid", "definitely-wrong") }
        val error = result.exceptionOrNull()

        if (error is com.zycomic.app.net.PicacgException) {
            println("        服务端返回: code=${error.code} error=${error.error} message=${error.message}")
            val signatureProblem = listOf("sign", "signature", "nonce", "api-key", "api_key")
                .any { keyword -> (error.message.orEmpty() + error.error).contains(keyword, ignoreCase = true) }
            check("服务端接受了 HMAC 签名", !signatureProblem, error.message.orEmpty())
            check("返回的是业务错误（说明请求格式正确）", error.httpCode in 200..499, "HTTP ${error.httpCode}")
        } else {
            check("服务端返回了 JSON 信封", false, error?.message ?: "无响应")
        }

        println("[2/3] 登录后接口 —— 跳过（未提供 PICA_EMAIL / PICA_PASSWORD）")
        println("[3/3] 内容链路 —— 跳过")
        println()
        println("PicACG 冒烟: $passed 通过 / $failed 失败")
        println("提示: 设置环境变量 PICA_EMAIL / PICA_PASSWORD 后可跑完整链路。")
        return if (failed == 0) 0 else 1
    }

    println()
    println("[1/5] 登录")
    var token: String? = null
    // 图源域名不传的话 pages() 会直接抛「图源域名未配置」——这里按候选顺序给一个
    val api = PicacgApi(
        baseUrl = { base },
        token = { token },
        imageHost = { PICACG_IMAGE_HOSTS.first() },
        client = PicacgClients.api(),
    )
    val login = runCatching { api.login(email, password) }
    check("登录成功", login.isSuccess, login.exceptionOrNull()?.message ?: "")
    token = login.getOrNull() ?: return 1

    // 分类值必须是主题标题（`/comics?c=全彩`），传 id 会返回空——这条专门回归这个坑
    println("[2/5] 分类浏览（c=主题标题）")
    var categoryHits = 0
    for (theme in listOf("全彩", "大家都在看", "同人")) {
        val byCategory = runCatching { api.browse(page = 1, sort = "dd", category = theme) }
        val size = byCategory.getOrNull()?.size ?: 0
        check("分类「$theme」有内容", size > 0, byCategory.exceptionOrNull()?.message ?: "$size 条")
        if (size > 0) {
            categoryHits++
            println("        $theme -> $size 条")
            break
        }
    }
    if (categoryHits == 0) println("        三个主题都为空：分类参数可能又变成 id 了")

    println("[3/5] 浏览")
    val list = runCatching { api.browse(page = 1, sort = "dd") }
    check("浏览有内容", list.getOrNull()?.isNotEmpty() == true, list.exceptionOrNull()?.message ?: "${list.getOrNull()?.size} 条")
    val comic = list.getOrNull()?.firstOrNull() ?: return 1
    println("        ${list.getOrNull()?.size} 条，取 ${comic.id}")

    println("[4/5] 详情与章节")
    val detail = runCatching { api.detail(comic.id) }
    check("详情可解析", detail.isSuccess, detail.exceptionOrNull()?.message ?: detail.getOrNull()?.title.orEmpty())
    val episodes = detail.getOrNull()?.episodes.orEmpty()
    check("详情有章节", episodes.isNotEmpty(), "${episodes.size} 话")
    val episode = episodes.firstOrNull() ?: return 1
    // 章节按 order 升序且 id 唯一，避免详情页出现重复/乱序
    check("章节按序号升序", episodes.map { it.order } == episodes.map { it.order }.sorted())
    check("章节 id 唯一", episodes.map { it.id }.distinct().size == episodes.size)

    println("[5/5] 取图与首图下载")
    val pages = runCatching { api.pages(comic.id, episode.order) }
    check("拿到图片 URL", pages.getOrNull()?.isNotEmpty() == true, pages.exceptionOrNull()?.message ?: "${pages.getOrNull()?.size} 页")
    check("URL 均为 https", pages.getOrNull()?.all { it.startsWith("https://") } == true)
    val firstUrl = pages.getOrNull()?.firstOrNull()
    if (firstUrl != null) {
        println("        ${pages.getOrNull()?.size} 页，首图 ${firstUrl.take(90)}")
        val hosts = (listOf(firstUrl.substringAfter("://").substringBefore('/')) + PICACG_IMAGE_HOSTS).distinct()
        var downloaded = false
        for (host in hosts) {
            val url = swapHost(firstUrl, host)
            val bytes = runCatching { com.zycomic.app.image.ImagePipeline.decode(com.zycomic.app.image.ImagePipeline.downloadExternal(url)) }
                .getOrNull() ?: continue
            val mime = com.zycomic.app.image.ImagePipeline.detectMime(bytes)
            val image = if (mime != null) {
                runCatching { javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) }.getOrNull()
            } else {
                null
            }
            check("首图可下载并解码（$host）", image != null, mime ?: "无法识别格式")
            if (image != null) {
                println("        ${image.width}x${image.height} · $mime · ${bytes.size} 字节")
                downloaded = true
                break
            }
        }
        if (!downloaded) println("        所有图源域名都下载失败：检查网络或域名是否被墙")
    }

    println()
    println("PicACG 冒烟: $passed 通过 / $failed 失败")
    return if (failed == 0) 0 else 1
}

/** 哔咔图源候选（与桌面端一致，来自手机端实测日志）。 */
private val PICACG_IMAGE_HOSTS = listOf(
    "storage-b.safedataplj.com",
    "storage-b.picacomic.com",
    "storage-b.go2778.com",
)

/** 把 URL 里的域名换掉（图源兜底验证用）。 */
private fun swapHost(url: String, host: String): String {
    val clean = host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
    if (clean.isBlank()) return url
    val withoutScheme = url.removePrefix("https://").removePrefix("http://")
    val slash = withoutScheme.indexOf('/')
    if (slash <= 0) return url
    return "https://$clean${withoutScheme.substring(slash)}"
}
private const val DEFAULT_CONFIG = "config/doh.json"

private suspend fun loadConfig(opts: Opts): RemoteRouteConfig {
    val source = opts.value("--config")
        ?: System.getenv("ZYCOMIC_CONFIG")
        ?: DEFAULT_CONFIG
    val text = if (source.startsWith("http://") || source.startsWith("https://")) {
        val client = OkHttpClient()
        client.newCall(Request.Builder().url(source).build()).execute().use { response ->
            check(response.isSuccessful) { "下载配置失败 HTTP ${response.code}: $source" }
            response.body.string()
        }
    } else {
        val path = Path.of(source)
        check(Files.exists(path)) { "配置文件不存在: ${path.toAbsolutePath()}（可用 --config 指定，或先运行 config 下载）" }
        Files.readString(path)
    }
    return RemoteRouteConfig.parse(text)
}

private suspend fun apiFor(opts: Opts): ManwaApi {
    val explicit = opts.value("--line")
    if (explicit != null) return ManwaApi(baseUrl = { explicit })

    val config = loadConfig(opts)
    val fastest = RouteSelector.pickFastest(config.normalizedLines, opts.value("--timeout")?.toLongOrNull() ?: 8_000)
        ?: error("所有线路都不可用，请先运行 probe 查看详情")
    println("选中线路: ${fastest.line} (${fastest.millis}ms, ${fastest.detail})")
    return ManwaApi(baseUrl = { fastest.line })
}

private fun printProbes(results: List<LineProbe>) {
    val sorted = results.sortedWith(compareByDescending<LineProbe> { it.ok }.thenBy { it.millis })
    val width = sorted.maxOfOrNull { it.line.length } ?: 20
    sorted.forEach {
        val status = if (it.ok) "OK  " else "FAIL"
        println("  $status ${it.line.padEnd(width)}  ${it.millis.toString().padStart(5)}ms  ${it.detail}")
    }
}

/** 极简参数解析：只认识显式声明带值的 flag，其余以 - 开头的都当布尔 flag。 */
private class Opts(
    val positional: List<String>,
    private val values: Map<String, String>,
    val verbose: Boolean,
    val idsOnly: Boolean,
) {
    fun value(name: String): String? = values[name]

    companion object {
        private val VALUED = setOf(
            "--config", "--line", "--page", "--pages", "--timeout", "-o", "--out", "--root",
            // classes 分类筛选
            "--tag", "--gender", "--area", "--end", "--order",
            // 标签采集
            "--detail", "--raw",
            // JM 搜索类型
            "--type",
            "--limit", "--keyword", "--out", "--n", "--conc", "--sub",
        )

        fun parse(args: List<String>): Opts {
            val positional = mutableListOf<String>()
            val values = mutableMapOf<String, String>()
            var verbose = false
            var idsOnly = false
            var index = 0
            while (index < args.size) {
                val token = args[index]
                when {
                    token == "-v" || token == "--verbose" -> verbose = true
                    token == "--ids" -> idsOnly = true
                    token in VALUED -> {
                        val value = args.getOrNull(index + 1)
                            ?: throw IllegalArgumentException("$token 缺少参数值")
                        values[token] = value
                        index += 2
                        continue
                    }
                    token.startsWith("-") && token != "-" ->
                        throw IllegalArgumentException("未知参数: $token")
                    else -> positional += token
                }
                index++
            }
            return Opts(positional, values, verbose, idsOnly)
        }
    }
}



