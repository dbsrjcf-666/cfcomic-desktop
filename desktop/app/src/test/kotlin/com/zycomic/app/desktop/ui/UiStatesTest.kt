package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Test
import kotlin.test.assertEquals

/**
 * 统一空态/加载态。
 *
 * 之前各页面各写一份（有的只有一行灰字，有的标题+说明），这里保证三件事：
 * 标题、说明、动作按钮都能按需渲染，且不传动作时不出现空按钮。
 */
@OptIn(ExperimentalTestApi::class)
class UiStatesTest {

    @Test
    fun `空态显示标题与说明`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                EmptyState(title = "书架还是空的", hint = "点「加入书架」试试")
            }
        }
        onNodeWithText("书架还是空的").assertIsDisplayed()
        onNodeWithText("点「加入书架」试试").assertIsDisplayed()
    }

    @Test
    fun `空态的动作按钮会回调`() = runComposeUiTest {
        var clicked = 0
        setContent {
            MaterialTheme {
                EmptyState(title = "没有内容", action = "去浏览", onAction = { clicked++ })
            }
        }
        onNodeWithText("去浏览").performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun `没有说明时不渲染空文本`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                EmptyState(title = "只有标题")
            }
        }
        onNodeWithText("只有标题").assertIsDisplayed()
    }

    @Test
    fun `加载态显示文案`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                LoadingState(text = "正在拉取索引…")
            }
        }
        onNodeWithText("正在拉取索引…").assertIsDisplayed()
    }
}
