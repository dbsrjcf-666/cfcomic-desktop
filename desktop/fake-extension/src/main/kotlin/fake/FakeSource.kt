package fake

import android.text.Html
import android.util.Base64
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.Request
import org.jsoup.Jsoup
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import android.app.Application
import android.content.Context

/**
 * 测试用假扩展：覆盖真实扩展会走到的几条关键路径。
 *
 * - `client` → `HttpSource.network` → `Injekt.get<NetworkHelper>()`
 * - OkHttp 请求本地 HTTP 服务 + Jsoup 解析
 * - `SharedPreferences` 读写（`ConfigurableSource` 依赖）
 * - `android.util.Base64` 解码
 * - `android.text.Html` 去标签
 * - `setupPreferenceScreen` 使用 `androidx.preference` 控件
 */
class FakeSource : HttpSource(), ConfigurableSource {
    override val name: String = "假扩展"
    override val lang: String = "zh"
    override val supportsLatest: Boolean = false
    override val baseUrl: String = System.getProperty("zycomic.fake.base") ?: "https://example.invalid"

    private fun fetch(path: String): String {
        val request = Request.Builder().url(baseUrl.trimEnd('/') + path).build()
        return client.newCall(request).execute().use { it.body?.string().orEmpty() }
    }

    override suspend fun getPopularManga(page: Int): MangasPage {
        val prefs = Injekt.get<Application>().getSharedPreferences("fake_source", Context.MODE_PRIVATE)
        prefs.edit().putString("last_page", page.toString()).apply()

        // 用 Base64 传一个前缀，验证垫片
        val prefix = String(Base64.decode("5YGHLw==", Base64.DEFAULT))

        val html = fetch("/")
        val titles = Jsoup.parse(html).select("div.item").mapNotNull {
            Html.fromHtml(it.html(), 0).takeIf(String::isNotBlank)
        }

        val mangas = titles.mapIndexed { index, title ->
            SManga.create().apply {
                url = "/manga/$index"
                this.title = prefix + title
            }
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage = getPopularManga(page)

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        getPopularManga(page)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(manga, chapters)

    override suspend fun getPageList(chapter: SChapter): List<Page> =
        listOf(Page(0, "https://example.invalid/1.jpg", "https://example.invalid/1.jpg"))

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val pref = EditTextPreference()
        pref.key = "fake_base"
        pref.title = "假源地址"
        pref.text = baseUrl
        pref.setOnPreferenceChangeListener { _, value ->
            System.setProperty("zycomic.fake.base", value?.toString().orEmpty())
            true
        }
        screen.addPreference(pref)
    }
}