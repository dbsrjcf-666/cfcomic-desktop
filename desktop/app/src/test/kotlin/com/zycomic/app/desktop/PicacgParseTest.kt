package com.zycomic.app.desktop

import com.zycomic.app.net.PicacgApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 哔咔列表响应的结构：`/comics` 返回的是**分页对象**（`comics.docs`），不是数组。
 * 之前按数组解析，导致首页永远 0 条。
 */
class PicacgParseTest {

    private val api = PicacgApi(baseUrl = { "https://example.invalid" })

    @Test
    fun `分页对象结构能解析出条目`() {
        // data 本体才是列表容器，这里直接喂 data
        val data = Json.parseToJsonElement(
            """
            {
              "comics": {
                "docs": [
                  {"_id": "a1", "title": "作品一", "author": "作者一"},
                  {"_id": "a2", "title": "作品二", "author": "作者二"}
                ],
                "total": 2,
                "page": 1,
                "pages": 3
              }
            }
            """.trimIndent(),
        ).jsonObject

        val list = api.parseComicList(data)
        assertEquals(2, list.size)
        assertEquals("a1", list[0].id)
        assertEquals("作品一", list[0].title)
        assertEquals(3, api.pageCount(data))
    }

    @Test
    fun `旧版数组结构仍然兼容`() {
        val data = Json.parseToJsonElement(
            """
            {
              "comics": [
                {"_id": "b1", "title": "旧结构"}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val list = api.parseComicList(data)
        assertEquals(1, list.size)
        assertEquals("b1", list[0].id)
    }

    @Test
    fun `空响应返回空列表而不是崩溃`() {
        val empty = Json.parseToJsonElement("{}").jsonObject
        assertTrue(api.parseComicList(empty).isEmpty())
        assertEquals(1, api.pageCount(empty))
    }
}
/** PicACG 分类解析：过滤网页端分类与停用项。 */
class PicacgCategoryParseTest {

    private val api = PicacgApi(baseUrl = { "https://example.invalid" })

    @Test
    fun `解析分类并过滤 isWeb 与停用项`() {
        val data = Json.parseToJsonElement(
            """
            {
              "categories": [
                {"_id": "c1", "title": "纯爱", "active": true, "isWeb": false},
                {"_id": "c2", "title": "网页专用", "active": true, "isWeb": true},
                {"_id": "c3", "title": "已停用", "active": false, "isWeb": false},
                {"_id": "c4", "title": "热血", "active": true},
                {"title": "缺 id"}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val list = api.parseCategories(data)
        assertEquals(listOf("c1", "c4"), list.map { it.id })
        assertEquals(listOf("纯爱", "热血"), list.map { it.title })
    }

    @Test
    fun `没有 categories 字段时返回空列表`() {
        assertTrue(api.parseCategories(Json.parseToJsonElement("{}").jsonObject).isEmpty())
    }
}
