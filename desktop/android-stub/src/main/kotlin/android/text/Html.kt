package android.text

/** JVM 垫片：`Html.fromHtml`，把标签粗粗去掉，够扩展取文本用。 */
object Html {
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun fromHtml(source: String, flags: Int = 0): String =
        source
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .trim()
}