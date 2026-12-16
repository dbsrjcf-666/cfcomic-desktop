package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.storage.LibraryStore
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 数据安全：漫蛙 cookie 不再明文落库（兼容旧明文并自动加密），扩展安装前有信任提示。
 */
@OptIn(ExperimentalTestApi::class)
class SecurityHardeningTest {

    private val key = ByteArray(32) { 7 }
    private val cookie = "uid\t42\tmanwa\t32503680000000"

    private fun newStore(): LibraryStore =
        LibraryStore(Files.createTempDirectory("zy-security").resolve("library.db"))

    @Test
    fun `漫蛙 cookie 加密落盘，重启后能恢复`() {
        val store = newStore()
        val state = AppState(store, secretKeyProvider = { key })
        state.persistManwaCookies(cookie)

        val raw = store.getState("manwa_cookies").orEmpty()
        assertTrue(raw.isNotBlank(), "cookie 应该写进 app_state")
        assertFalse(raw.contains("uid"), "落库的应是密文而不是明文：$raw")

        val reloaded = AppState(store, secretKeyProvider = { key })
        assertEquals("42", reloaded.manwaCookieValueForTest("uid"), "重启后应能解出 cookie")
    }

    @Test
    fun `旧版明文 cookie 读取后自动改成密文`() {
        val store = newStore()
        store.putState("manwa_cookies", cookie)

        val state = AppState(store, secretKeyProvider = { key })
        assertEquals("42", state.manwaCookieValueForTest("uid"), "旧明文要照常恢复")
        val raw = store.getState("manwa_cookies").orEmpty()
        assertFalse(raw.contains("uid"), "恢复后应就地改成密文：$raw")
    }

    @Test
    fun `扩展安装前有信任提示，确认与取消都生效`() = runComposeUiTest {
        var confirmed = 0
        var dismissed = 0
        setContent {
            MaterialTheme {
                ExtensionTrustContent(onConfirm = { confirmed++ }, onDismiss = { dismissed++ })
            }
        }
        onNodeWithText("只安装你信任来源的扩展", substring = true).assertExists()
        onNodeWithTag("extension-trust-confirm").performClick()
        waitForIdle()
        onNodeWithText("取消").performClick()
        waitForIdle()

        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
    }
}
