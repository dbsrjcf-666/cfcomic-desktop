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
}
