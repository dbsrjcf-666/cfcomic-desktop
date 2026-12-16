package com.zycomic.app.desktop

import com.zycomic.app.net.ManwaApi
import com.zycomic.app.net.ManwaClients
import com.zycomic.app.net.ManwaCookieJar
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 漫蛙账号链路（本地假服务端，不联网）。
 *
 * 覆盖三件事：
 * 1. 登录成功后 cookie 被保存，后续请求会带上（站点就是靠这个认人）；
 * 2. `/users/info` 能拿到账号资料；会话失效时返回 null；
 * 3. cookie 能序列化/恢复（重启后不用重新登录）。
 */
class ManwaAccountTest {

    private var server: HttpServer? = null
    private val hits = mutableListOf<String>()
    private var infoCode = 1

    private fun start(): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex: HttpExchange ->
            val path = ex.requestURI.path
            val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            hits += "$path|cookie=$cookie"
            val body = when (path) {
                "/api/account/login" -> """{"code":1,"msg":"ok","data":{"uid":10086,"nickname":"阿宅","username":"a@b.c","level":3,"point":120,"favorite_count":7}}"""
                "/api/account/logout" -> """{"code":1,"msg":"ok"}"""
                "/api/users/info" -> if (infoCode == 1) {
                    """{"code":1,"data":{"uid":10086,"nickname":"阿宅","username":"a@b.c","level":3,"point":120,"favorite_count":7}}"""
                } else {
                    """{"code":0,"msg":"未登录"}"""
                }
                else -> """{"code":0,"msg":"not found"}"""
            }
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            if (path == "/api/account/login") {
                ex.responseHeaders.add("Set-Cookie", "uid=10086; Path=/; Max-Age=86400")
            }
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

    private fun api(base: String, jar: ManwaCookieJar) =
        ManwaApi(baseUrl = { base }, client = ManwaClients.api(cookieJar = jar))

    @Test
    fun `登录后 cookie 被保存并带到后续请求`() = runBlocking {
        val base = start()
        val jar = ManwaCookieJar()
        val client = api(base, jar)

        val user = client.login("a@b.c", "pw")
        assertEquals("10086", user.uid)
        assertEquals("阿宅", user.displayName)
        assertEquals(7, user.favoriteCount)
        assertEquals("10086", jar.value("uid"), "登录后应当保存服务端下发的 uid cookie")

        // 第二次请求必须带上 cookie（否则站点不认登录态）
        val info = client.userInfo()
        assertNotNull(info)
        assertEquals("10086", info.uid)
        assertTrue(hits.any { it.startsWith("/api/users/info|cookie=") && it.contains("uid=10086") })
    }

    @Test
    fun `会话失效时 userInfo 返回 null`() = runBlocking {
        val base = start()
        val jar = ManwaCookieJar()
        val client = api(base, jar)
        client.login("a@b.c", "pw")

        infoCode = 0
        assertNull(client.userInfo())
    }

    @Test
    fun `登录失败抛出可读错误`() = runBlocking {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            val body = """{"code":0,"msg":"账号或密码错误"}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        s.start()
        server = s
        val base = "http://127.0.0.1:${s.address.port}"

        val error = runCatching { api(base, ManwaCookieJar()).login("a@b.c", "bad") }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error.message.orEmpty().contains("账号或密码错误"), "错误文案要能直接给用户看：${error.message}")
    }

    @Test
    fun `cookie 可以序列化并在重启后恢复`() {
        val jar = ManwaCookieJar(clock = { 1_000_000L })
        jar.restore("uid\t10086\t127.0.0.1\t${9_999_999_999_999L}")
        assertEquals("10086", jar.value("uid"))

        val text = jar.serialize()
        val restored = ManwaCookieJar(clock = { 1_000_000L })
        restored.restore(text)
        assertEquals("10086", restored.value("uid"))
        assertTrue(restored.has("uid"))
    }

    @Test
    fun `过期 cookie 恢复时被丢弃`() {
        val jar = ManwaCookieJar(clock = { 1_000_000L })
        jar.restore("uid\t10086\t127.0.0.1\t999")
        assertNull(jar.value("uid"))
    }

    @Test
    fun `AppState 登录态可持久化并在重启后恢复`() = runBlocking {
        val dir = Files.createTempDirectory("zy-manwa-account")
        val store = com.zycomic.app.storage.LibraryStore(dir.resolve("library.db"))
        store.putState(
            "manwa_user",
            """{"uid":"10086","point":120,"level":3,"favorite_count":7,"nickname":"阿宅","username":"a@b.c"}""",
        )
        val state = AppState(store)
        assertTrue(state.manwaLoggedIn)
        assertEquals("阿宅", state.manwaUser?.displayName)

        state.logoutManwa()
        assertTrue(!state.manwaLoggedIn)
        val restart = AppState(store)
        assertTrue(!restart.manwaLoggedIn, "退出登录后重启不应再显示已登录")
    }
}
