package com.zycomic.app.desktop

import com.zycomic.app.net.PicacgHosts
import com.zycomic.app.net.RemoteRouteConfig
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 线路池/图源池的取材规则。
 *
 * 只认配置文件里的字段：线路取 `lines`/`lines2`，图源取 `sources`/`sources2`；
 * 图源域名（图片 CDN）绝不能再被当成 API 线路混进池子。
 */
class LinePoolTest {

    private fun config(
        lines: List<String> = emptyList(),
        sources: List<String> = emptyList(),
        lines2: List<String> = emptyList(),
        sources2: List<String> = emptyList(),
        lines3: List<String> = emptyList(),
        sources3: List<String> = emptyList(),
    ) = RemoteRouteConfig(
        version = 1,
        lines = lines,
        sources = sources,
        lines2 = lines2,
        sources2 = sources2,
        lines3 = lines3,
        sources3 = sources3,
    )

    @Test
    fun `线路池只取配置 lines，图源域名不混进线路池`() {
        val link = SourceSession()
        link.applyPools(
            config(
                lines = listOf("https://api.example.com", "api2.example.com/"),
                sources = listOf("img1.example.com", "img2.example.com"),
            ),
        )

        assertEquals(listOf("https://api.example.com", "https://api2.example.com"), link.availableLines)
        assertEquals(listOf("img1.example.com", "img2.example.com"), link.manwaImageCandidates)
    }

    @Test
    fun `JM 线路取 lines2，图源取 sources2`() {
        val link = SourceSession()
        link.applyPools(
            config(
                lines2 = listOf("https://jm1.example.com"),
                sources2 = listOf("cdn.jm.example.com"),
            ),
        )

        assertEquals(listOf("https://jm1.example.com"), link.availableLines2)
        assertEquals(listOf("cdn.jm.example.com"), link.jmImageCandidates)
    }

    @Test
    fun `配置没有哔咔字段时用内置池并标注来源`() {
        val link = SourceSession()
        link.applyPools(config(lines = listOf("https://api.example.com")))

        assertEquals(PicacgHosts.API, link.picacgLines)
        assertFalse(link.picacgFromConfig)
    }

    @Test
    fun `配置带 lines3 与 sources3 时优先用配置`() {
        val link = SourceSession()
        link.applyPools(
            config(
                lines3 = listOf("https://pica.example.com"),
                sources3 = listOf("img.pica.example.com"),
            ),
        )

        assertEquals(listOf("https://pica.example.com"), link.picacgLines)
        assertEquals(listOf("img.pica.example.com"), link.picacgImageCandidates)
        assertTrue(link.picacgFromConfig)
    }

    @Test
    fun `换配置后不在新池子里的计划线路会被清掉`() {
        val link = SourceSession()
        link.applyPools(config(lines = listOf("https://old.example.com"), sources = listOf("img.old.example")))
        link.planManwa = "https://old.example.com"
        link.planManwaImage = "img.old.example"

        // 配置换版：线路和图源都换了域名
        link.applyPools(config(lines = listOf("https://new.example.com"), sources = listOf("img.new.example")))

        assertEquals("", link.planManwa)
        assertEquals("", link.planManwaImage)
    }

    @Test
    fun `计划线路仍在新池子里时保留`() {
        val link = SourceSession()
        val same = config(lines = listOf("https://api.example.com"), sources = listOf("img.example.com"))
        link.applyPools(same)
        link.planManwa = "https://api.example.com"
        link.planManwaImage = "img.example.com"

        link.applyPools(same)

        assertEquals("https://api.example.com", link.planManwa)
        assertEquals("img.example.com", link.planManwaImage)
    }

    @Test
    fun `空配置得到空线路池`() {
        val link = SourceSession()
        link.applyPools(config())
        assertTrue(link.availableLines.isEmpty())
        assertTrue(link.availableLines2.isEmpty())
    }

    @Test
    fun `测速历史只保留当前池里的线路`() {
        val link = SourceSession()
        link.applyPools(config(lines = listOf("https://a.example"), lines2 = listOf("https://jm.example")))
        // 模拟旧版本留下的垃圾记录：图源域名被当成线路测过
        link.recordProbeHistory("https://img1.example", 120)
        link.recordProbeHistory("https://newmwtuyuan1.cc", 90)
        link.recordProbeHistory("https://a.example", 40)
        link.recordProbeHistory("https://jm.example", 60)
        assertEquals(4, link.probeHistoryCount)

        link.applyPools(config(lines = listOf("https://a.example"), lines2 = listOf("https://jm.example")))

        val kept = link.probeHistorySnapshot().keys
        assertEquals(setOf("https://a.example", "https://jm.example"), kept)
        assertEquals(2, link.probeHistoryCount)
    }

    @Test
    fun `配置读失败时不清理测速历史`() {
        val link = SourceSession()
        link.applyPools(config(lines = listOf("https://a.example")))
        link.recordProbeHistory("https://a.example", 40)

        // 池子为空（配置没读到）时不应把历史清光
        link.applyPools(config())

        assertEquals(1, link.probeHistoryCount)
    }
}
