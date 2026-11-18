package com.zycomic.app.plugin

/**
 * 桌面端图源插件契约。
 *
 * 与 Android 的 `source-api` 是两套东西：那边是编译进 APK、跑在 Dalvik 上的扩展；
 * 这里是普通 JVM jar，用 [java.util.ServiceLoader] 加载。
 *
 * 实现类需要：
 * 1. 有一个无参构造器；
 * 2. 在 jar 的 `META-INF/services/com.zycomic.app.plugin.DesktopSource` 里登记全限定类名。
 *
 * **安全提示**：插件与宿主同一 JVM，能访问文件系统和网络，没有沙箱。
 * 只安装你信任的插件。
 */
interface DesktopSource {

    /** 唯一标识（建议反向域名），用于持久化"当前使用哪个插件源"。 */
    val id: String

    /** 显示名。 */
    val name: String

    /** 语言代码（en/zh/ja…）；未知返回空串。 */
    val language: String get() = ""

    /** 是否支持搜索（不支持时搜索会回退到浏览第一页）。 */
    val supportsSearch: Boolean get() = true

    /** 浏览某一页（页码 1 基）。 */
    suspend fun browse(page: Int): List<PluginManga>

    /** 搜索。 */
    suspend fun search(query: String, page: Int): List<PluginManga> = emptyList()

    /** 详情；返回 null 表示找不到。 */
    suspend fun detail(mangaId: String): PluginManga?

    /** 章节列表（按 [PluginChapter.order] 升序）。 */
    suspend fun chapters(mangaId: String): List<PluginChapter>

    /** 某一话的图片 URL（https 或 file）。 */
    suspend fun pages(chapterId: String): List<String>
}

/** 插件返回的漫画。 */
data class PluginManga(
    val id: String,
    val name: String,
    val author: String = "",
    val coverUrl: String = "",
    val description: String = "",
)

/** 插件返回的章节。 */
data class PluginChapter(
    val id: String,
    val name: String,
    val order: Int = 0,
)