package com.zycomic.app.desktop

import com.zycomic.app.ext.ExtensionMarket
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 扩展商店的纯逻辑：索引解析、已安装识别。
 */
class ExtensionMarketTest {

    private val sample = """
        {
          "extensionList": {
            "extensions": [
              {
                "name": "Mangakakalot",
                "packageName": "eu.kanade.tachiyomi.extension.en.mangakakalot",
                "resources": {
                  "apkUrl": "https://example.test/tachiyomi-en.mangakakalot-v1.6.28.apk",
                  "jarUrl": "https://example.test/tachiyomi-en.mangakakalot-v1.6.28.jar",
                  "iconUrl": "https://example.test/icon.png"
                },
                "versionName": "1.6.28",
                "contentWarning": "CONTENT_WARNING_SAFE",
                "sources": [{"name": "Mangakakalot", "language": "en"}]
              },
              {
                "name": "OnlyApk",
                "packageName": "eu.kanade.tachiyomi.extension.all.onlyapk",
                "resources": {"apkUrl": "https://example.test/tachiyomi-all.onlyapk-v1.0.1.apk"},
                "versionName": "1.0.1",
                "sources": [{"name": "X", "language": "all"}]
              },
              {
                "name": "Broken",
                "resources": {}
              }
            ]
          }
        }
    """.trimIndent()

    @Test
    fun `解析索引并跳过缺包名的条目`() {
        val list = ExtensionMarket.parseIndex(sample)
        assertEquals(2, list.size)
        assertEquals("Mangakakalot", list[0].name)
        assertEquals("1.6.28", list[0].version)
        assertEquals(listOf("en"), list[0].languages)
        assertEquals("https://example.test/icon.png", list[0].iconUrl)
        assertFalse(list[0].isNsfw)
    }

    @Test
    fun `优先选 jar 下载地址`() {
        val list = ExtensionMarket.parseIndex(sample)
        assertTrue(list[0].downloadUrl.endsWith(".jar"))
        assertEquals("tachiyomi-en.mangakakalot-v1.6.28.jar", list[0].fileName)
    }

    @Test
    fun `没有 jar 时退回 apk`() {
        val list = ExtensionMarket.parseIndex(sample)
        assertTrue(list[1].downloadUrl.endsWith(".apk"))
    }

    @Test
    fun `NSFW 分级能识别`() {
        val json = """
            {"extensionList":{"extensions":[{
              "name":"X","packageName":"a.b.c",
              "resources":{"jarUrl":"https://e/x.jar"},
              "versionName":"1","contentWarning":"CONTENT_WARNING_NSFW","sources":[]
            }]}}
        """.trimIndent()
        assertTrue(ExtensionMarket.parseIndex(json).single().isNsfw)
    }

    @Test
    fun `坏 JSON 返回空列表`() {
        assertTrue(ExtensionMarket.parseIndex("not json").isEmpty())
        assertTrue(ExtensionMarket.parseIndex("{}").isEmpty())
    }

    @Test
    fun `文件名能反推包名关键词`() {
        assertEquals("mangakakalot", ExtensionMarket.installedKey("tachiyomi-en.mangakakalot-v1.6.28.jar"))
        assertEquals("onlyapk", ExtensionMarket.installedKey("tachiyomi-all.onlyapk-v1.0.1.apk"))
        assertEquals(null, ExtensionMarket.installedKey("badname.jar"))
    }

    @Test
    fun `已安装判断按包名最后一段匹配`() {
        val entry = ExtensionMarket.parseIndex(sample).first()
        assertTrue(ExtensionMarket.isInstalled(entry, setOf("mangakakalot")))
        assertFalse(ExtensionMarket.isInstalled(entry, setOf("other")))
    }

    @Test
    fun `镜像返回网页而不是压缩包能被拦住`() {
        assertTrue(ExtensionMarket.looksLikeArchive(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00)))
        val html = "<html><body>502 Bad Gateway</body></html>".toByteArray()
        assertFalse(ExtensionMarket.looksLikeArchive(html), "网页不是扩展包")
        assertFalse(ExtensionMarket.looksLikeArchive(ByteArray(0)))
        assertFalse(ExtensionMarket.looksLikeArchive(byteArrayOf(0x50, 0x4B, 0x01, 0x02, 0x03)))
    }

    @Test
    fun `从已装文件名解析版本号并按段比较`() {
        assertEquals("1.6.28", ExtensionMarket.installedVersion("tachiyomi-en.mangakakalot-v1.6.28.jar"))
        assertEquals(null, ExtensionMarket.installedVersion("badname.jar"))
        assertTrue(ExtensionMarket.compareVersions("1.10.0", "1.9.0") > 0, "按数字段比而不是字符串比")
        assertTrue(ExtensionMarket.compareVersions("1.0", "1.0.0") == 0)
        assertTrue(ExtensionMarket.compareVersions("1.6.28", "1.6.30") < 0)
    }

    @Test
    fun `已装目录能认出本地版本`() {
        val entry = ExtensionMarket.parseIndex(sample).first()
        val dir = java.nio.file.Files.createTempDirectory("zy-ext")
        java.nio.file.Files.write(
            dir.resolve("tachiyomi-en.mangakakalot-v1.6.28.jar"),
            byteArrayOf(0x50, 0x4B, 0x03, 0x04),
        )
        assertEquals("1.6.28", ExtensionMarket.localVersionOf(entry, dir))
        assertTrue(ExtensionMarket.compareVersions("1.6.29", ExtensionMarket.localVersionOf(entry, dir)!!) > 0)
    }
}
