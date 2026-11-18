package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 顶栏搜索框的历史下拉：聚焦/输入时弹出，点一条直接搜，可清空。
 */
@OptIn(ExperimentalTestApi::class)
class SearchFieldTest {

    @Test
    fun `输入时弹出历史并点击回填`() = runComposeUiTest {
        var keyword = ""
        var picked: String? = null
        var searched: String? = null

        setContent {
            MaterialTheme {
                SearchFieldWithSuggestions(
                    keyword = keyword,
                    onChange = { keyword = it },
                    onSearch = { searched = it },
                    onGlobalSearch = {},
                    history = listOf("热血", "校园"),
                    onPickHistory = { picked = it },
                )
            }
        }

        // 输入触发下拉
        onNode(hasSetTextAction()).performTextInput("a")
        onNodeWithText("热血").assertExists()
        onNodeWithText("校园").assertExists()

        onNodeWithText("校园").performClick()
        assertEquals("校园", picked)
        assertTrue(searched == null, "点历史项不应额外触发 onSearch（由外层决定）")
    }

    @Test
    fun `清空历史会回调`() = runComposeUiTest {
        var cleared = false
        setContent {
            MaterialTheme {
                SearchFieldWithSuggestions(
                    keyword = "",
                    onChange = {},
                    onSearch = {},
                    onGlobalSearch = {},
                    history = listOf("热血"),
                    onClearHistory = { cleared = true },
                )
            }
        }

        onNode(hasSetTextAction()).performTextInput("x")
        onNodeWithText("清空搜索历史").performClick()
        assertTrue(cleared)
    }

    @Test
    fun `没有历史时不弹出下拉`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                SearchFieldWithSuggestions(
                    keyword = "",
                    onChange = {},
                    onSearch = {},
                    onGlobalSearch = {},
                    history = emptyList(),
                )
            }
        }

        onNode(hasSetTextAction()).performTextInput("a")
        onNodeWithText("清空搜索历史").assertDoesNotExist()
    }
}
