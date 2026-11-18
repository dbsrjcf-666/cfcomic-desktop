package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.data.dto.Chapter
import org.junit.Test
import kotlin.test.assertEquals

/**
 * 阅读器目录的界面测试。
 *
 * 测的是 [ChapterPickerContent]（不是 Dialog 本身）：Compose Desktop 的 `Dialog` 是独立窗口，
 * 测试拿不到里面的节点；内容部分是纯数据驱动，可以直接渲染断言。
 */
@OptIn(ExperimentalTestApi::class)
class ChapterPickerTest {

    private val chapters = listOf(
        Chapter(id = "c1", name = "第 1 话", sort = 1, readed = 1),
        Chapter(id = "c2", name = "第 2 话", sort = 2),
        Chapter(id = "c3", name = "第 3 话", sort = 3),
    )

    @Test
    fun `显示章节总数与条目`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                ChapterPickerContent(chapters = chapters, currentChapterId = "c2", onSelect = {}, onDismiss = {})
            }
        }

        onNodeWithText("目录 · 3 章").assertIsDisplayed()
        onNodeWithText("第 1 话").assertIsDisplayed()
        onNodeWithText("第 2 话").assertIsDisplayed()
        onNodeWithText("第 3 话").assertIsDisplayed()
    }

    @Test
    fun `当前章节有标记`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                ChapterPickerContent(chapters = chapters, currentChapterId = "c2", onSelect = {}, onDismiss = {})
            }
        }
        onNodeWithText("当前").assertIsDisplayed()
    }

    @Test
    fun `点击章节回调正确 id`() = runComposeUiTest {
        var picked: Chapter? = null
        setContent {
            MaterialTheme {
                ChapterPickerContent(
                    chapters = chapters,
                    currentChapterId = "c1",
                    onSelect = { picked = it },
                    onDismiss = {},
                )
            }
        }

        onNodeWithText("第 3 话").performClick()
        assertEquals("c3", picked?.id)
    }

    @Test
    fun `章节为空时显示加载提示`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                ChapterPickerContent(chapters = emptyList(), currentChapterId = "", onSelect = {}, onDismiss = {})
            }
        }
        onNodeWithText("章节加载中…").assertIsDisplayed()
    }

    @Test
    fun `关闭按钮会回调`() = runComposeUiTest {
        var dismissed = false
        setContent {
            MaterialTheme {
                ChapterPickerContent(
                    chapters = chapters,
                    currentChapterId = "c1",
                    onSelect = {},
                    onDismiss = { dismissed = true },
                )
            }
        }

        onNodeWithText("关闭").performClick()
        assertEquals(true, dismissed)
    }
}
