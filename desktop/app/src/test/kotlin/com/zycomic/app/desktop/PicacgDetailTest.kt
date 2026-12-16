package com.zycomic.app.desktop

import com.zycomic.app.net.PicacgApi
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * PicACG 详情必须翻页拉章节。
 *
 * 线上 `/comics/{id}` 的响应里没有 `eps`，只读详情会得到「共 0 话」；
 * 这里用假客户端验证会继续请求 `/comics/{id}/eps?page=N` 并合并结果（不联网）。
 */
class PicacgDetailTest {

    private val json = "application/json".toMediaType()

    private fun client(handler: (Request) -> String): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val body = handler(chain.request())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody(json))
                .build()
        }
        .build()

    private fun api(client: OkHttpClient) = PicacgApi(
        baseUrl = { "https://picaapi.example/" },
        token = { "token" },
        imageHost = { "storage.example" },
        client = client,
    )

    @Test
    fun `详情会按页补齐章节`() = runBlocking {
        val calls = mutableListOf<String>()
        val client = client { request ->
            val path = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")
            calls += path
            when {
                path.startsWith("/comics/abc/eps") && path.endsWith("page=1") -> """
                    {"code":200,"data":{"eps":{"docs":[
                      {"_id":"e1","title":"第1话","order":1},
                      {"_id":"e2","title":"第2话","order":2}
                    ],"pages":2,"page":1}}}
                """.trimIndent()

                path.startsWith("/comics/abc/eps") && path.endsWith("page=2") -> """
                    {"code":200,"data":{"eps":{"docs":[
                      {"_id":"e3","title":"第3话","order":3}
                    ],"pages":2,"page":2}}}
                """.trimIndent()

                path == "/comics/abc" -> """
                    {"code":200,"data":{"comic":{"_id":"abc","title":"作品","author":"作者",
                     "description":"简介","thumb":{"path":"cover.jpg"},"categories":["全彩"],
                     "finished":false,"totalViews":12}}}
                """.trimIndent()

                else -> """{"code":200,"data":{}}"""
            }
        }

        val comic = api(client).detail("abc")

        assertEquals("作品", comic.title)
        assertEquals(listOf("e1", "e2", "e3"), comic.episodes.map { it.id })
        assertTrue(calls.any { it.contains("page=2") }, "章节第 2 页也应被请求：$calls")
    }

    @Test
    fun `详情内联章节时不再翻页`() = runBlocking {
        var epsCalls = 0
        val client = client { request ->
            val path = request.url.encodedPath
            when {
                path == "/comics/xyz" -> """
                    {"code":200,"data":{"comic":{"_id":"xyz","title":"内联","author":"a",
                     "description":"d","thumb":{"path":"c.jpg"},"categories":[],
                     "finished":true,"totalViews":0,
                     "eps":{"docs":[{"_id":"in1","title":"only","order":1}]}}}}
                """.trimIndent()

                else -> {
                    epsCalls++
                    """{"code":200,"data":{"eps":{"docs":[],"pages":1,"page":1}}}"""
                }
            }
        }

        val comic = api(client).detail("xyz")

        assertEquals(listOf("in1"), comic.episodes.map { it.id })
        assertEquals(0, epsCalls)
    }
}
