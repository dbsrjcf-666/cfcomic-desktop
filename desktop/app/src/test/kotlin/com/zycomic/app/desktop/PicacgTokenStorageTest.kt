package com.zycomic.app.desktop

import com.zycomic.app.security.SecretStore
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * 哔咔登录态不再明文落库。
 *
 * 之前 `app_state.picacg_token` 是明文，任何 SQLite 工具打开库就能拿走登录态；
 * 现在与密码一样走 AES-GCM，且老库里的明文会在启动时自动迁移。
 */
class PicacgTokenStorageTest {

    private val key = ByteArray(32) { (it + 1).toByte() }

    private fun store(): LibraryStore {
        val dir = Files.createTempDirectory("zy-token")
        return LibraryStore(dir.resolve("library.db"))
    }

    @Test
    fun `密文与明文互不相同且能解回`() {
        val blob = SecretStore.encrypt("token-abc", key)
        assertNotEquals("token-abc", blob)
        assertEquals("token-abc", SecretStore.decrypt(blob, key))
    }

    @Test
    fun `错误密钥解不开`() {
        val blob = SecretStore.encrypt("token-abc", key)
        assertNull(SecretStore.decrypt(blob, ByteArray(32) { 9 }))
    }

    @Test
    fun `老版明文 token 启动时被加密迁移`() {
        val store = store()
        store.putState("picacg_token", "legacy-plain-token")

        // init 里会读取 token，读到明文就顺手加密写回
        AppState(store, secretKeyProvider = { key })

        val raw = store.getState("picacg_token").orEmpty()
        assertNotEquals("legacy-plain-token", raw, "明文 token 必须被替换成密文")
        assertEquals("legacy-plain-token", SecretStore.decrypt(raw, key), "迁移后仍要能解出原值")
    }

    @Test
    fun `空 token 保持为空`() {
        val store = store()
        AppState(store, secretKeyProvider = { key })
        assertEquals("", store.getState("picacg_token").orEmpty())
    }
}
