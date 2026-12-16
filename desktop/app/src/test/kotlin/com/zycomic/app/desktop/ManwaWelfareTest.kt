package com.zycomic.app.desktop

import com.sun.net.httpserver.HttpServer
import com.zycomic.app.net.ManwaApi
import com.zycomic.app.net.ManwaClients
import com.zycomic.app.net.ManwaCookieJar
import com.zycomic.app.storage.ContentKindValue
import com.zycomic.app.storage.LibraryStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 漫蛙签到 / 历史导入（本地假服务端）。
 *
 * 验证请求体里的 `date` 是当月 1 号、签到日历的解析，以及「导入历史不覆盖本地进度」的写入语义
 * （对应 [AppState.importManwaHistory]）。
 */
class ManwaWelfareTest {

    private var server: HttpServer? = null
    private val calls = mutableListOf<String>()

    /** 非 null 时所有接口都返回它（模拟未登录）。 */
    private var unauthBody: String? = null
    private var welfareBody = """
        {"code":1,"data":{
          "user_data":{"point":120,"consecutiveDays":3,"availableCount":0},
          "sign_list":[
            {"date":"2026-11-01","status":"signedin","index":1},
            {"date":"%TODAY%","status":"signedin","index":2},
            {"date":"2026-11-30","status":"signedyet","index":3}
          ],
          "consecutive_sign":3,
          "ad_bonus":0,
          "check_ad_bonus_today":0,
          "ad_clicks":2
        }}
    """.trimIndent()

    private fun start(): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            val path = ex.requestURI.path
            val query = ex.requestURI.query.orEmpty()
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            calls += "$path?$query|body=$body"
            val json = unauthBody ?: when (path) {
                "/api/users/welfare" -> welfareBody.replace("%TODAY%", LocalDate.now().toString())
                "/api/users/history" -> """
                    {"code":1,"data":{"list":[
                      {"id":9,"book_id":301,"book_name":"看过甲","book_img":"https://img/301.jpg","chapter_name":"第5话"},
                      {"id":10,"book_id":302,"book_name":"看过乙"}
                    ]}}
                """.trimIndent()
                else -> """{"code":0,"msg":"not found"}"""
            }
            val bytes = json.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @After
    fun tearDown() {
        server?.stop(0)
    }

    private fun api(base: String) = ManwaApi(
        baseUrl = { base },
        client = ManwaClients.api(cookieJar = ManwaCookieJar()),
    )

    @Test
    fun `签到请求带当月一号并解析积分与日历`() = runBlocking {
        val base = start()
        val data = api(base).welfare()

        assertEquals(120, data.point)
        assertEquals(3, data.consecutiveSign)
        assertEquals(2, data.signedDays)
        assertTrue(data.signedOn(LocalDate.now().toString()))
        assertFalse(data.signedOn("2026-11-02"))

        val body = calls.single { it.startsWith("/api/users/welfare") }.substringAfter("body=")
        val expected = LocalDate.now().withDayOfMonth(1).toString()
        assertTrue(body.contains("\"date\":\"$expected\""), body)
    }

    @Test
    fun `未登录时 data 为空数组也要给出服务端提示`() = runBlocking {
        // 真实站点未登录时返回的就是这个形状（data 是 []），不能变成 JSON 解析错误
        unauthBody = """{"code":0,"data":[],"msg":"请先登录"}"""
        val base = start()
        val error = assertFailsWith<IOException> { api(base).welfare() }
        assertTrue(error.message.orEmpty().contains("请先登录"), error.message)

        val favError = assertFailsWith<IOException> { api(base).favorites() }
        assertTrue(favError.message.orEmpty().contains("请先登录"), favError.message)
    }

    @Test
    fun `历史条目可解析`() = runBlocking {
        val rows = api(start()).history()
        assertEquals(listOf("301", "302"), rows.map { it.bookId })
        assertEquals("第5话", rows.first().chapterName)
    }

    @Test
    fun `导入历史只补缺失记录且不覆盖本地进度`() = runBlocking {
        // 库层复现 importManwaHistory：本地已有记录（含进度）一律跳过
        val dir = Files.createTempDirectory("zy-hist-import")
        val store = LibraryStore(dir.resolve("library.db"))
        store.recordProgress(
            mangaId = "301", title = "看过甲", coverUrl = "", chapterId = "c9",
            chapterName = "第9话", page = 7, total = 20, source = "manwa",
        )

        val remote = listOf("301" to "看过甲", "302" to "看过乙")
        var added = 0
        remote.forEach { (id, title) ->
            if (store.get(id) != null) return@forEach
            store.recordProgress(
                mangaId = id, title = title, coverUrl = "", chapterId = "",
                chapterName = "", page = 0, total = 0, source = "manwa",
            )
            added++
        }

        assertEquals(1, added)
        val imported = store.get("302")
        assertEquals(false, imported?.onShelf)
        val kept = store.get("301")
        assertEquals("第9话", kept?.lastChapterName)
        assertEquals(7, kept?.lastPage)
        assertEquals(2, store.recent(ContentKindValue.COMIC, 10).size)
    }
}
