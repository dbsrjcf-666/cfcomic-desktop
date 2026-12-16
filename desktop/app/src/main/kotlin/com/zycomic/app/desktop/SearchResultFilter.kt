package com.zycomic.app.desktop

import com.zycomic.app.data.dto.Manga

/** 搜索页的结果排序方式。 */
enum class SearchSort { DEFAULT, TITLE, AUTHOR }

/**
 * 客户端筛选 + 排序已加载的搜索结果。
 *
 * 只处理当前内存里的 [items]；分页、空态判断仍以未过滤的 results 为准。
 * 不修改入参列表。
 */
fun filterAndSortSearchResults(
    items: List<Manga>,
    endFilter: String,
    sort: SearchSort,
): List<Manga> {
    val filtered = when (endFilter.trim()) {
        "连载" -> items.filter { it.isOngoing() }
        "完结" -> items.filter { it.isFinished() }
        else -> items
    }
    return when (sort) {
        SearchSort.DEFAULT -> filtered
        SearchSort.TITLE -> sortStableBy(filtered) { it.name }
        SearchSort.AUTHOR -> sortStableBy(filtered) { it.author }
    }
}

/** 当前已加载结果是否带连载状态数据；JM / 本地 / 插件搜索通常全空。 */
fun hasSearchStateData(items: List<Manga>): Boolean =
    items.any { it.state.isNotBlank() || it.end.isNotBlank() }

private fun Manga.isFinished(): Boolean = state.trim() == "完结" || end.trim() == "完结"

private fun Manga.isOngoing(): Boolean {
    if (state.trim() == "连载" || end.trim() == "连载") return true
    // 有些来源不给状态，归到「未完结」更符合用户预期，也避免连载筛选漏条目
    return state.isBlank() && end.isBlank()
}

/** 忽略大小写的稳定排序；空值/空白排在最后，并保持原有相对顺序。 */
private fun sortStableBy(items: List<Manga>, selector: (Manga) -> String): List<Manga> =
    items.withIndex()
        .sortedWith { a, b ->
            val av = selector(a.value).trim()
            val bv = selector(b.value).trim()
            when {
                av.isEmpty() && bv.isEmpty() -> a.index.compareTo(b.index)
                av.isEmpty() -> 1
                bv.isEmpty() -> -1
                else -> {
                    val cmp = av.compareTo(bv, ignoreCase = true)
                    if (cmp != 0) cmp else a.index.compareTo(b.index)
                }
            }
        }
        .map { it.value }
