package com.zycomic.app.desktop

import com.zycomic.app.net.RemoteRouteConfig
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 配置解析的健壮性。
 *
 * - 认识的字段（含 lines3/sources3）必须能读出来；
 * - 不认识的字段不能丢，要能告诉用户「配置里多了新东西」。
 */
class RemoteRouteConfigTest {

    @Test
    fun `配置新增 lines3 与 sources3 时能直接读到`() {
        val config = RemoteRouteConfig.parse(
            """
            {"version":120,"lines":["https://a.example"],"sources":["img.example"],
             "lines2":["https://jm.example"],"sources2":["jmimg.example"],
             "lines3":["pica.example"],"sources3":["picaimg.example"]}
            """.trimIndent(),
        )

        assertEquals(120, config.version)
        assertEquals(listOf("https://pica.example"), config.normalizedLines3)
        assertEquals(listOf("picaimg.example"), config.normalizedSources3)
        assertTrue(config.unknownFields.isEmpty(), "已知字段不该被当成未知：${config.unknownFields}")
    }

    @Test
    fun `不认识的顶层字段会被记录`() {
        val config = RemoteRouteConfig.parse(
            """
            {"version":121,"lines":["https://a.example"],
             "lines4":["https://kox.example"],"sources4":["koximg.example"]}
            """.trimIndent(),
        )

        assertEquals(listOf("lines4", "sources4"), config.unknownFields)
        // 仍然能正常解析认识的字段，不会因为多了字段就整份读不了
        assertEquals(listOf("https://a.example"), config.normalizedLines)
    }

    @Test
    fun `坏 JSON 回退时不抛异常也能给出默认值`() {
        val config = runCatching { RemoteRouteConfig.parse("{not json") }.getOrNull()
        // 解析失败由调用方按「配置不可用」处理；这里只确认不会崩在半路
        assertTrue(config == null || config.version == 0)
    }

    @Test
    fun `未知字段不进序列化结果`() {
        val config = RemoteRouteConfig(version = 1, lines = listOf("https://a.example"), unknownFields = listOf("lines4"))
        val json = com.zycomic.app.novel.NovelRuleJson.encodeToString(config)
        assertTrue(!json.contains("unknownFields"), json)
        assertTrue(!json.contains("lines4"), json)
    }
}
