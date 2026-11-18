package com.zycomic.app.desktop

import com.zycomic.app.security.SecretStore
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 「记住密码」用的本机加密：AES-GCM 往返、错误密钥、损坏数据。
 */
class SecretStoreTest {

    @Test
    fun `加密后能原样解回`() {
        val key = SecretStore.generateKey()
        val blob = SecretStore.encrypt("p@ssw0rd-中文", key)
        assertEquals("p@ssw0rd-中文", SecretStore.decrypt(blob, key))
    }

    @Test
    fun `密文里看不到明文`() {
        val key = SecretStore.generateKey()
        val blob = SecretStore.encrypt("secret123", key)
        assertFalse(blob.contains("secret123"))
        assertTrue(blob.isNotBlank())
    }

    @Test
    fun `换一把密钥解不开`() {
        val blob = SecretStore.encrypt("secret123", SecretStore.generateKey())
        assertNull(SecretStore.decrypt(blob, SecretStore.generateKey()))
    }

    @Test
    fun `损坏或被截断的数据返回 null`() {
        val key = SecretStore.generateKey()
        assertNull(SecretStore.decrypt("not-base64!!!", key))
        assertNull(SecretStore.decrypt("", key))
        val blob = SecretStore.encrypt("secret123", key)
        assertNull(SecretStore.decrypt(blob.take(8), key))
    }

    @Test
    fun `每次加密结果不同（随机 IV）`() {
        val key = SecretStore.generateKey()
        assertFalse(SecretStore.encrypt("same", key) == SecretStore.encrypt("same", key))
    }
}
