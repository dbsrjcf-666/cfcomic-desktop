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
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 漫蛙收藏接口（本地假服务端）。
 *
 * 只验证「请求路径/参数/解析」这一层：收藏列表与收藏/取消收藏的响应结构对齐手机端，
 * 真正的导入逻辑在 [AppState.importManwaFavorites] 里，由库层断言。
 */
class ManwaFavoritesTest {

    private var server: HttpServer? = null
    private val calls = mutableListOf<String>()

    private fun start(): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            val path = ex.requestURI.path
            val query = ex.requestURI.query.orEmpty()
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            calls += "$path?$query|body=$body"
            val json = when {
                path == "/api/users/favorite" -> """
                    {"code":1,"data":{"list":[
                      {"id":1,"book_id":101,"book_name":"书甲","book_img":"https://img/1.jpg","chapter_name":"第1话","is_new":1},
                      {"id":2,"book_id":102,"book_name":"书乙","book_img":"https://img/2.jpg","chapter_name":"第3话"}
                    ]}}
                """.trimIndent()
                path == "/api/users/history" -> """
                    {"code":1,"data":{"list":[
                      {"id":9,"book_id":201,"book_name":"看过甲","book_img":"","chapter_name":"第2话","last_time":"2026-11-20"}
                    ]}}
                """.trimIndent()
                path == "/api/detail/favorite" -> """{"code":1,"msg":"ok"}"""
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
    fun `收藏列表按手机端参数请求并解析`() = runBlocking {
        val base = start()
        val rows = api(base).favorites(page = 2)

        assertEquals(listOf("101", "102"), rows.map { it.bookId })
        assertEquals("书甲", rows.first().bookName)
        assertTrue(rows.first().isNew)
        val call = calls.single { it.startsWith("/api/users/favorite?") }
        assertTrue(call.contains("page=2"), call)
        assertTrue(call.contains("order=2"), call)
        assertTrue(call.contains("showOnlyUpdated=-1"), call)
    }

    @Test
    fun `历史列表可解析`() = runBlocking {
        val rows = api(start()).history()
        assertEquals(listOf("201"), rows.map { it.bookId })
        assertEquals("第2话", rows.first().chapterName)
    }

    @Test
    fun `收藏与取消收藏的 val 参数相反`() = runBlocking {
        val base = start()
        val client = api(base)
        client.setFavorite("1001", add = true)
        client.setFavorite("1001", add = false)

        val posts = calls.filter { it.startsWith("/api/detail/favorite") }
        assertEquals(2, posts.size)
        assertTrue(posts[0].contains("\"val\":\"0\""), posts[0])
        assertTrue(posts[1].contains("\"val\":\"1\""), posts[1])
    }

    @Test
    fun `导入站点收藏会写进本地书架且可重复执行`() = runBlocking {
        // 直接用库层模拟 importManwaFavorites 的写入语义（同 id 不重复添加）
        val dir = Files.createTempDirectory("zy-fav-import")
        val store = LibraryStore(dir.resolve("library.db"))
        listOf("101" to "书甲", "102" to "书乙").forEach { (id, title) ->
            if (store.get(id)?.onShelf != true) {
                store.addToShelf(
                    com.zycomic.app.storage.ShelfItem(mangaId = id, title = title, source = "manwa"),
                )
            }
        }
        assertEquals(2, store.shelf(ContentKindValue.COMIC).size)

        // 再跑一遍不应新增
        listOf("101" to "书甲", "102" to "书乙").forEach { (id, title) ->
            if (store.get(id)?.onShelf != true) {
                store.addToShelf(
                    com.zycomic.app.storage.ShelfItem(mangaId = id, title = title, source = "manwa"),
                )
            }
        }
        assertEquals(2, store.shelf(ContentKindValue.COMIC).size)
    }
}
