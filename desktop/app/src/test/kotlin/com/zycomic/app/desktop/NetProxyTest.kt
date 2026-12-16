package com.zycomic.app.desktop

import com.zycomic.app.net.NetProxy
import org.junit.Test
import java.net.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 代理地址解析：`host:port` / `http://` / `socks5://`，非法输入要返回 null。
 */
class NetProxyTest {

    @Test
    fun `裸 host port 按 HTTP 代理处理`() {
        val proxy = NetProxy.resolve("127.0.0.1:7890")
        assertNotNull(proxy)
        assertEquals(Proxy.Type.HTTP, proxy.type())
        val address = proxy.address() as java.net.InetSocketAddress
        assertEquals("127.0.0.1", address.hostString)
        assertEquals(7890, address.port)
    }

    @Test
    fun `socks5 前缀识别为 SOCKS 代理`() {
        val proxy = NetProxy.resolve("socks5://127.0.0.1:1080")
        assertNotNull(proxy)
        assertEquals(Proxy.Type.SOCKS, proxy.type())
    }

    @Test
    fun `http 前缀与结尾斜杠都能处理`() {
        val proxy = NetProxy.resolve("http://proxy.example:8080/")
        assertNotNull(proxy)
        assertEquals(Proxy.Type.HTTP, proxy.type())
        assertEquals(8080, (proxy.address() as java.net.InetSocketAddress).port)
    }

    @Test
    fun `空串表示不用代理`() {
        assertNull(NetProxy.resolve(""))
        assertNull(NetProxy.resolve("   "))
        assertTrue(NetProxy.isValid(""))
    }

    @Test
    fun `非法输入被判为无效`() {
        assertNull(NetProxy.resolve("没有端口"))
        assertNull(NetProxy.resolve("host:0"))
        assertNull(NetProxy.resolve("host:99999"))
        assertNull(NetProxy.resolve("ftp://host:21"))
        assertFalse(NetProxy.isValid("host:0"))
        assertFalse(NetProxy.isValid("ftp://host:21"))
    }

    @Test
    fun `合法地址能生成选择器`() {
        assertNotNull(NetProxy.selector("127.0.0.1:7890"))
        assertNull(NetProxy.selector(""))
    }

    @Test
    fun `图片客户端按代理缓存并复用`() {
        val before = NetProxy.url
        try {
            NetProxy.url = ""
            val a = com.zycomic.app.net.ManwaClients.image()
            val b = com.zycomic.app.net.ManwaClients.image()
            assertTrue(a === b, "同一代理设置下图片客户端应复用（否则每张图都要重新握手）")
            val j1 = com.zycomic.app.net.JmClients.image()
            val j2 = com.zycomic.app.net.JmClients.image()
            assertTrue(j1 === j2, "JM 图片客户端也应复用")

            // 改代理后必须重建，否则代理设置不生效
            NetProxy.url = "127.0.0.1:7890"
            val c = com.zycomic.app.net.ManwaClients.image()
            assertTrue(a !== c, "换代理后应重建图片客户端")
        } finally {
            NetProxy.url = before
            // 还原缓存，避免影响其它测试
            com.zycomic.app.net.ManwaClients.image()
            com.zycomic.app.net.JmClients.image()
        }
    }
}
