package com.zycomic.app.reader

import com.zycomic.app.data.dto.ChapterContent
import com.zycomic.app.data.dto.Manga

/**
 * URL 拼接规则。
 *
 * 移植自 Android 端两处逻辑（去掉 RouteManager 依赖，改成显式传参）：
 * - `ReaderRepository.getImageUrls`：章节图片 URL = 图源域名 + piclist 路径；
 * - `ManwaSource.coverUrl`：封面 URL 优先 picx，其次 pic，绝对地址直接返回。
 *
 * Android 端还有"手动 pin 图源 / 用最快图源"的改写分支（RouteManager.imgRewriteTarget），
 * 桌面版暂时不做，等 P1 补 RouteManager 时一起接。
 */
object ChapterUrls {

    /**
     * 把章节内容里的 piclist 拼成完整图片 URL。
     *
     * 优先用服务端推荐的 `_CURRENT_IMG_DOMAIN`，没有则退回 img_domains 第一个。
     * 已经是绝对地址的元素原样返回。
     */
    fun pages(content: ChapterContent, preferredHost: String? = null): List<String> {
        if (content.piclist.isEmpty()) return emptyList()

        val domain = preferredHost?.trim()?.removePrefix("https://")?.removePrefix("http://")?.trimEnd('/')
            ?.takeIf { it.isNotBlank() }
            ?: content.currentImgDomain.ifBlank {
                content.imgDomains.firstOrNull().orEmpty()
            }
        if (domain.isBlank()) {
            // 没有可用图源域名时，只能返回已经是绝对地址的那些
            return content.piclist.filter { it.startsWith("http://") || it.startsWith("https://") }
        }

        val override = preferredHost?.trim()?.removePrefix("https://")?.removePrefix("http://")?.trimEnd('/')
            ?.takeIf { it.isNotBlank() }

        return content.piclist.map { path ->
            when {
                path.startsWith("http://") || path.startsWith("https://") -> {
                    // piclist 里常常已经是绝对地址，且带着服务端写死的域名。
                    // 指定了可用域名时要把 host 换掉，否则"图源故障转移"形同虚设。
                    if (override == null) {
                        path
                    } else {
                        val withoutScheme = path.removePrefix("https://").removePrefix("http://")
                        val slash = withoutScheme.indexOf('/')
                        if (slash <= 0) path else "https://$override${withoutScheme.substring(slash)}"
                    }
                }
                else -> {
                    val host = override ?: domain
                    val sep = if (host.endsWith("/") || path.startsWith("/")) "" else "/"
                    "https://$host$sep$path"
                }
            }
        }
    }

    /** 封面 URL；[fallbackHost] 用于服务端只给相对路径的情况。 */
    fun cover(manga: Manga, fallbackHost: String? = null): String? {
        val raw = manga.picx.ifBlank { manga.pic }
        if (raw.isBlank()) return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val host = fallbackHost?.trim()?.trimEnd('/')?.removePrefix("https://")?.removePrefix("http://")
        if (host.isNullOrBlank()) return null
        val sep = if (raw.startsWith("/")) "" else "/"
        return "https://$host$sep$raw"
    }
}
