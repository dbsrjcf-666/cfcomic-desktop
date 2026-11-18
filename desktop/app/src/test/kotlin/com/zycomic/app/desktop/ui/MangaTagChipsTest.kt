package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Test
import kotlin.test.assertEquals

/**
 * 详情页标签条的界面测试：标签要能点，并且把标签名回传出去（用于跳转分类页）。
 */
@OptIn(ExperimentalTestApi::class)
class MangaTagChipsTest {

    @Test
    fun `标签渲染并可点击回传标签名`() = runComposeUiTest {
        val clicked = mutableListOf<String>()
        setContent {
            MaterialTheme {
                MangaTagChips(
                    tags = listOf("热血", "校园", "治愈"),
                    onTagClick = { clicked += it },
                )
            }
        }

        onNodeWithText("热血").assertExists()
        onNodeWithText("校园").assertExists()
        onNodeWithText("治愈").assertExists()

        onNodeWithText("校园").performClick()
        assertEquals(listOf("校园"), clicked)
    }

    @Test
    fun `多个标签各自独立回调`() = runComposeUiTest {
        val clicked = mutableListOf<String>()
        setContent {
            MaterialTheme {
                MangaTagChips(tags = listOf("冒险", "奇幻"), onTagClick = { clicked += it })
            }
        }

        onNodeWithText("冒险").performClick()
        onNodeWithText("奇幻").performClick()
        assertEquals(listOf("冒险", "奇幻"), clicked)
    }
}
