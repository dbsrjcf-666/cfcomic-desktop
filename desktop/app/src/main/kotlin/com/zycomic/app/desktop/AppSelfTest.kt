package com.zycomic.app.desktop

import com.zycomic.app.image.ImagePipeline
import com.zycomic.app.net.Crypto
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 应用内自检（`ZYComicDesktop.exe --selftest`）。
 *
 * 与 `:desktop:cli:offlineCheck` 的区别：这一段跑在**打包后的精简运行时**里，
 * 能验证 jpackage 裁掉的 JDK 模块是否够用（例如 `java.sql` 缺失时 SQLite 会直接崩）。
 * 结果同时打印并写入 `%APPDATA%\ZYComic\selftest.txt`，方便在无控制台的 GUI 进程里取证。
 *
 * @return 0 全部通过；1 有失败项。
 */
fun runAppSelfTest(): Int {
    val lines = mutableListOf<String>()
    var passed = 0
    var failed = 0

    fun check(name: String, ok: Boolean, detail: String = "") {
        if (ok) {
            passed++
            lines += "  PASS  $name"
        } else {
            failed++
            lines += "  FAIL  $name${if (detail.isEmpty()) "" else " -> $detail"}"
        }
    }

    lines += "ZYComic Desktop 打包版自检"
    lines += "java.version = ${System.getProperty("java.version")}"
    lines += "java.home    = ${System.getProperty("java.home")}"
    lines += ""

    // 1. 加密：接口响应用 AES-256-ECB，图片用 AES/CBC/NOPADDING
    lines += "[1/4] 加密"
    check("MD5 已知值", Crypto.md5Hex("abc") == "900150983cd24fb0d6963f7d28e17f72")
    run {
        val ts = "1700000000000"
        val plain = """{"code":1,"data":{}}"""
        val keyHex = Crypto.md5Hex(ts + Crypto.RESPONSE_SALT)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyHex.toByteArray(Charsets.UTF_8), "AES"))
        val encrypted = Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray()))
        check("响应解密往返", Crypto.decryptResponse(encrypted, ts) == plain)
    }

    // 2. 图片解密（合成数据，不联网）
    lines += "[2/4] 图片解密"
    run {
        val header = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val payload = ByteArray(64).also { header.copyInto(it) }
        val key = Crypto.IMG_KEY.toByteArray(Charsets.UTF_8)
        val enc = Cipher.getInstance("AES/CBC/NOPADDING").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), javax.crypto.spec.IvParameterSpec(key))
        }.doFinal(payload)
        check("密文被识别为加密图", Crypto.isEncryptedImage(enc))
        check("解密后是 JPEG", ImagePipeline.detectMime(Crypto.decryptImage(enc)) == "image/jpeg")
    }

    // 3. 线路配置：打包版读不到工作目录的 config/，必须能命中 jar 内置快照
    lines += "[3/4] 线路配置"
    run {
        val config = kotlinx.coroutines.runBlocking {
            runCatching { com.zycomic.app.net.RouteConfigLoader.load() }.getOrNull()
        }
        check("能加载到线路配置", config != null && config.normalizedLines.isNotEmpty(), "${config?.normalizedLines?.size} 条线路")
        check("内置配置含 JM 线路", config != null && config.normalizedLines2.isNotEmpty(), "${config?.normalizedLines2?.size} 条")
        lines += "        配置版本: ${config?.version}, 线路 ${config?.normalizedLines?.size} / JM ${config?.normalizedLines2?.size}"
    }

    // 4. SQLite：这一段是打包运行时最容易缺模块的地方（java.sql / java.transaction.xa）
    lines += "[4/4] SQLite 存储"
    run {
        val dir = Files.createTempDirectory("zycomic-pkg-selftest")
        val dbPath = dir.resolve("library.db")
        runBlocking {
            val store = LibraryStore(dbPath)
            store.addToShelf(com.zycomic.app.storage.ShelfItem(mangaId = "1", title = "自检"))
            store.recordProgress("1", "自检", "", "c1", "第1话", 3, 10)
        }
        val reopened = LibraryStore(dbPath)
        check("读写落盘", reopened.get("1")?.lastPage == 3, "${reopened.get("1")?.lastPage}")
        check("书架可见", reopened.shelf().any { it.mangaId == "1" })
        check("键值表可用", runCatching { reopened.putState("k", "v"); reopened.getState("k") == "v" }.getOrDefault(false))
        runCatching {
            Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }

    lines += ""
    lines += "自检结果: $passed 通过 / $failed 失败"

    val report = lines.joinToString("\n")
    println(report)
    runCatching {
        val dataDir = System.getenv("APPDATA")?.let { Path.of(it, "ZYComic") }
        if (dataDir != null) {
            Files.createDirectories(dataDir)
            Files.writeString(dataDir.resolve("selftest.txt"), report)
        }
    }

    return if (failed == 0) 0 else 1
}
