package com.zycomic.app.desktop

import com.zycomic.app.novel.NovelRule
import com.zycomic.app.novel.NovelRuleJson
import org.junit.Test
import kotlin.test.assertTrue

/** 打包的推荐书源能被解析。 */
class NovelPresetResourceTest {

    @Test
    fun `资源里的推荐源可以解析`() {
        val stream = javaClass.getResourceAsStream("/novel_sources_presets.json")
        assertTrue(stream != null, "资源不存在")
        val text = stream!!.bufferedReader().use { it.readText() }
        val rules = NovelRuleJson.decodeFromString<List<NovelRule>>(text)
        assertTrue(rules.size >= 2, "推荐源数量不足: ${rules.size}")
        assertTrue(rules.any { it.name.contains("搬山") })
    }
}