package com.zycomic.app.novel

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 「阅读 / Legado」书源 → 本项目的 [NovelRule] 转换器。
 *
 * Legado 的选择器是 CSS 的简写：`class.item.0`、`id.content`、`tag.a.0@href`、
 * 后面可选 `@text` / `@html` / `@href`。这里做静态映射；遇到 JS（`@js:`）、
 * JSONPath（`$.`）、翻页变量（`{{page}}`）等无法静态转换的规则，记入 warnings。
 */
object LegadoConverter {

    data class Result(val rule: NovelRule?, val warnings: List<String> = emptyList())

    fun convertMany(json: String): List<Result> {
        val element = runCatching { NovelRuleJson.parseToJsonElement(json.trim()) }.getOrNull() ?: return emptyList()
        val objects = when (element) {
            is JsonArray -> element.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
            is JsonObject -> listOf(element)
            else -> emptyList()
        }
        return objects.map { convertOne(it) }
    }

    fun convertOne(obj: JsonObject): Result {
        val warnings = mutableListOf<String>()
        val name = obj.str("bookSourceName").ifBlank { obj.str("bookSourceUrl") }
        // bookSourceUrl 可能带 "##分组" 后缀
        val baseUrl = obj.str("bookSourceUrl").substringBefore("##").trim()
        if (baseUrl.isBlank()) {
            return Result(null, listOf("缺少 bookSourceUrl"))
        }

        val searchObj = obj.obj("ruleSearch")
        val infoObj = obj.obj("ruleBookInfo")
        val tocObj = obj.obj("ruleToc")
        val contentObj = obj.obj("ruleContent")

        val searchItem = css(searchObj.str("bookList"), warnings, "搜索列表")
            ?: return Result(null, warnings + "搜索列表规则无法转换（可能是 JS/JSONPath）")

        val searchUrl = obj.str("searchUrl")
        if (searchUrl.isBlank()) warnings += "缺少 searchUrl"

        val rule = NovelRule(
            name = name.ifBlank { "Legado 书源" },
            baseUrls = listOf(baseUrl.trimEnd('/')),
            search = SearchRule(
                url = searchUrl,
                item = searchItem.first,
                title = cssOr(searchObj.str("name"), "a", warnings, "书名"),
                link = cssOr(searchObj.str("bookUrl"), "a@href", warnings, "书链接"),
                author = cssOr(searchObj.str("author"), "", warnings, "作者"),
            ),
            detail = DetailRule(
                title = cssOr(infoObj.str("name"), "", warnings, "详情书名"),
                author = cssOr(infoObj.str("author"), "", warnings, "详情作者"),
                intro = cssOr(infoObj.str("intro"), "", warnings, "简介"),
                cover = cssOr(infoObj.str("coverUrl"), "", warnings, "封面"),
            ),
            chapters = ChaptersRule(
                item = cssOr(tocObj.str("chapterList"), "", warnings, "目录列表"),
                name = cssOr(tocObj.str("chapterName"), "", warnings, "章节名"),
                url = cssOr(tocObj.str("chapterUrl"), "", warnings, "章节链接"),
            ),
            content = ContentRule(
                text = cssOr(contentObj.str("content"), "#content", warnings, "正文"),
            ),
            builtin = false,
        )

        if (rule.chapters.item.isBlank()) warnings += "目录规则为空，可能无法阅读"
        if (rule.content.text.isBlank()) warnings += "正文规则为空"
        return Result(rule, warnings)
    }

    /** 目录里的 `text` / `href` 这类简写 → 本项目可识别的形式。 */
    private fun chapterSelector(value: String): String {
        val clean = value.trim()
        return when {
            clean.isEmpty() -> ""
            clean.equals("text", true) || clean.equals("textNodes", true) -> ""
            clean.equals("html", true) -> "@html"
            clean.startsWith("@") -> clean
            // 纯属性名（href/src/title/value...）
            Regex("^[A-Za-z_-]+$").matches(clean) -> "@" + clean
            else -> cssOr(clean, "", mutableListOf(), "目录字段")
        }
    }

    /** 转成规则里的 "css@attr" 字符串；转换失败用 fallback。 */
    private fun cssOr(selector: String, fallback: String, warnings: MutableList<String>, field: String): String {
        if (selector.isBlank()) return fallback
        val converted = css(selector, warnings, field) ?: return fallback
        return if (converted.second == "text") converted.first else converted.first + "@" + converted.second
    }

    /**
     * Legado 选择器 → (jsoup css, attr)。
     *
     * 支持 `class.x.0`、`id.x`、`tag.a`、`@text/@html/@href/@src`、`||` 备选（取第一个）。
     */
    fun css(selector: String, warnings: MutableList<String>? = null, field: String = ""): Pair<String, String>? {
        var value = selector.trim()
        if (value.isBlank()) return null
        val jsIndex = value.indexOf("@js:")
        if (jsIndex >= 0) {
            val head = value.substring(0, jsIndex).trim()
            val script = value.substring(jsIndex + 4).trim()
            val cssHead = if (head.isBlank()) "" else (css(head, null, field)?.let { (css, attr) ->
                if (attr == "text") css else "$css@$attr"
            } ?: "")
            return (if (cssHead.isBlank()) "@js:$script" else "$cssHead@js:$script") to "text"
        }
        if (value.contains("$.")) {
            warnings?.add("$field 使用 JSONPath（API 书源），暂不支持")
            return null
        }
        if (value.contains("{{page}}") || value.contains("{{searchPage}}")) {
            warnings?.add("$field 依赖翻页变量，暂不支持")
        }
        // `||` 是"或"，静态转换只能取第一条
        value = value.split("||").first().trim()

        // 取属性
        var attr = "text"
        val at = value.lastIndexOf('@')
        if (at > 0) {
            attr = value.substring(at + 1).trim().ifBlank { "text" }
            value = value.substring(0, at).trim()
        }
        if (value.isBlank()) return null

        // 末尾的 .N 是索引
        var index = -1
        val indexMatch = Regex("^(.*)\\.(\\d+)$").find(value)
        if (indexMatch != null) {
            value = indexMatch.groupValues[1]
            index = indexMatch.groupValues[2].toIntOrNull() ?: -1
        }

        val css = when {
            value.startsWith("class.") -> "." + value.removePrefix("class.")
            value.startsWith("id.") -> "#" + value.removePrefix("id.")
            value.startsWith("tag.") -> value.removePrefix("tag.")
            value.startsWith("text.") -> value.removePrefix("text.")
            value.startsWith("children.") -> value.removePrefix("children.")
            else -> value
        }.trim()
        if (css.isBlank()) return null

        val withIndex = if (index >= 0) "$css:eq($index)" else css
        return withIndex to attr
    }

    private fun JsonObject.str(key: String): String =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()

    private fun JsonObject.obj(key: String): JsonObject =
        runCatching { this[key]?.jsonObject }.getOrNull() ?: JsonObject(emptyMap())


}
