package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.storage.ShelfItem
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 历史页多选：与浏览/书架同一套底部 `SelectionBar`，动作是 隐藏 / 取消隐藏 / 从历史删除。 */
@OptIn(ExperimentalTestApi::class)
class HistorySelectionTest {

    private val items = listOf(
        ShelfItem(mangaId = "1", title = "作品甲", source = "manwa", lastReadAt = System.currentTimeMillis()),
        ShelfItem(mangaId = "2", title = "作品乙", source = "jm", lastReadAt = System.currentTimeMillis() - 1_000),
    )

    @Test
    fun `历史页可以多选并批量删除`() = runComposeUiTest {
        var deleted: List<String>? = null
        var opened: ShelfItem? = null
        setContent {
            MaterialTheme {
                HistoryScreen(
                    items = items,
                    onOpen = { opened = it },
                    onClear = {},
                    viewMode = com.zycomic.app.desktop.ViewMode.LIST,
                    onDeleteMany = { deleted = it },
                )
            }
        }

        waitForIdle()
        onNodeWithText("多选").performClick()
        waitForIdle()
        // 多选态下点卡片是「选中」而不是打开
        onNodeWithText("作品甲").performClick()
        waitForIdle()
        onNodeWithText("已选 1 本").assertIsDisplayed()
        assertNull(opened, "多选时不该打开详情")

        onNodeWithTag("history-bulk-delete").performClick()
        waitForIdle()
        assertEquals(listOf("1"), deleted)
    }

    @Test
    fun `历史页多选条有隐藏与取消隐藏`() = runComposeUiTest {
        var hidden: List<String>? = null
        setContent {
            MaterialTheme {
                HistoryScreen(
                    items = items,
                    onOpen = {},
                    onClear = {},
                    viewMode = com.zycomic.app.desktop.ViewMode.LIST,
                    onHideMany = { hidden = it },
                )
            }
        }

        waitForIdle()
        onNodeWithText("多选").performClick()
        waitForIdle()
        onNodeWithText("全选").performClick()
        waitForIdle()
        onNodeWithText("已选 2 本").assertIsDisplayed()
        onNodeWithTag("history-bulk-hide").performClick()
        waitForIdle()
        assertEquals(listOf("1", "2"), hidden)
    }
}
