package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppState
import com.zycomic.app.download.DownloadStore
import com.zycomic.app.storage.LibraryStore
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 书架「隐藏」的界面行为：占位显示、解锁弹框、多选批量隐藏、历史页同步遮住。 */
@OptIn(ExperimentalTestApi::class)
class ShelfHideScreenTest {

    private val key = ByteArray(32) { 7 }

    private fun newState(password: String? = "1234", hidden: Boolean = true): AppState {
        val dir = Files.createTempDirectory("zy-hide-ui")
        val store = LibraryStore(dir.resolve("library.db"))
        store.addToShelf(ShelfItem(mangaId = "1", title = "秘密的作品", source = "manwa", onShelf = true))
        // 注入临时下载目录，避免书架扫到用户真实的 %APPDATA%\ZYComic\downloads
        val state = AppState(
            store,
            downloadStore = DownloadStore(dir.resolve("downloads")),
            secretKeyProvider = { key },
        )
        password?.let { state.setShelfHidePassword(it) }
        if (hidden) state.hideShelfItems(listOf("1"))
        return state
    }

    @Test
    fun `隐藏的书在书架里只显示占位`() = runComposeUiTest {
        val state = newState()
        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithText(HIDDEN_SHELF_TITLE).assertIsDisplayed()
        onNodeWithText("秘密的作品").assertDoesNotExist()
        onNodeWithText(HIDDEN_SHELF_HINT).assertIsDisplayed()
        // 顶上要有解锁入口
        onNodeWithTag("shelf-hide-toggle").assertIsDisplayed()
    }

    @Test
    fun `点被隐藏的书要先输入口令`() = runComposeUiTest {
        val state = newState()
        var resumed: ShelfItem? = null
        setContent { MaterialTheme { ShelfScreen(state = state, onResume = { resumed = it }) } }

        waitForIdle()
        onNodeWithText(HIDDEN_SHELF_TITLE).performClick()
        onNodeWithText("输入隐藏口令").assertIsDisplayed()

        onNodeWithTag("shelf-hide-unlock-input").performTextInput("0000")
        onNodeWithText("解锁").performClick()
        waitForIdle()
        onNodeWithText("口令不对").assertIsDisplayed()
        assertNull(resumed, "错口令不能打开")

        onNodeWithTag("shelf-hide-unlock-input").performTextReplacement("1234")
        onNodeWithText("解锁").performClick()
        waitForIdle()
        assertEquals("1", resumed?.mangaId, "解锁后应当继续打开这本书")
    }

    @Test
    fun `没设口令时首次隐藏会先让设口令`() = runComposeUiTest {
        val state = newState(password = null, hidden = false)
        setContent {
            MaterialTheme {
                ShelfScreen(state = state, onResume = {})
                ShelfHideHost(state)
            }
        }

        waitForIdle()
        // 右键/多选点「隐藏」都会走 AppState.requestHideShelfItems：没口令时挂起，弹设置口令框
        state.requestHideShelfItems(listOf("1"))
        waitForIdle()
        // 顶栏也有「设置隐藏口令」按钮，所以用输入框确认弹框开的是哪一个
        onNodeWithTag("shelf-hide-fresh").assertIsDisplayed()
        assertTrue(state.isShelfHidden("1").not(), "还没设口令，不该先隐藏")

        onNodeWithTag("shelf-hide-fresh").performTextInput("abcd")
        onNodeWithTag("shelf-hide-confirm").performTextInput("abcd")
        onNodeWithText("保存并上锁").performClick()
        waitForIdle()

        assertTrue(state.hasShelfHidePassword, "应当设好口令")
        assertTrue(state.isShelfHidden("1"), "设完口令后要把刚才点的那本隐藏掉")
    }

    @Test
    fun `多选里可以批量隐藏`() = runComposeUiTest {
        val state = newState(hidden = false)
        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithText("多选").performClick()
        waitForIdle()
        onNodeWithText("秘密的作品").performClick()
        waitForIdle()
        onNodeWithText("已选 1 本").assertIsDisplayed()

        onNodeWithTag("shelf-bulk-hide").performClick()
        waitForIdle()
        assertTrue(state.isShelfHidden("1"))
        assertEquals(1, state.hiddenShelfCount)
    }

    @Test
    fun `顶栏一直有隐藏入口，没设口令时也能找到`() = runComposeUiTest {
        val state = newState(password = null, hidden = false)
        setContent { MaterialTheme { ShelfScreen(state = state, onResume = {}) } }

        waitForIdle()
        onNodeWithTag("shelf-hide-toggle").assertIsDisplayed()
        onNodeWithTag("shelf-hide-password").assertIsDisplayed()
    }

    @Test
    fun `历史页同样遮住被隐藏的书`() = runComposeUiTest {
        var maskedClicks = 0
        val items = listOf(ShelfItem(mangaId = "1", title = "秘密的作品", source = "manwa", onShelf = true))

        setContent {
            MaterialTheme {
                HistoryScreen(
                    items = items,
                    onOpen = {},
                    onClear = {},
                    maskedIds = setOf("1"),
                    onMaskedOpen = { maskedClicks++ },
                )
            }
        }

        waitForIdle()
        onNodeWithText(HIDDEN_SHELF_TITLE).assertIsDisplayed()
        onNodeWithText("秘密的作品").assertDoesNotExist()
        onNodeWithText(HIDDEN_SHELF_TITLE).performClick()
        assertEquals(1, maskedClicks, "点被遮住的条目要去验口令，不能直接打开")
    }
}
