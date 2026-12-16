package com.zycomic.app.desktop

import kotlin.random.Random

/** 禁漫号校验与随机本抽取（无 IO，方便单测）。 */
object JmAlbumJump {
    /** `/promote` 里「连载更新」板块的 id，随机本只从这个池子里抽。 */
    const val SERIES_UPDATE_SECTION_ID = "26"

    fun albumId(input: String): String? {
        val value = input.trim()
        if (!value.matches(Regex("[0-9]+"))) return null
        return value.toLongOrNull()?.takeIf { it > 0 }?.toString()
    }

    fun choose(ids: List<String>, previousId: String? = null, random: Random = Random.Default): String? {
        val valid = ids.mapNotNull(::albumId).distinct()
        val candidates = valid.filterNot { it == previousId }.ifEmpty { valid }
        return candidates.randomOrNull(random)
    }
}
