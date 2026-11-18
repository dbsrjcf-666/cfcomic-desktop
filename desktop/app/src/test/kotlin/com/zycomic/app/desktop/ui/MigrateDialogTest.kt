package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.data.dto.Manga
import com.zycomic.app.desktop.ContentSource
import com.zycomic.app.desktop.SearchHit
import org.junit.Test
import kotlin.test.assertEquals

/** 换源对话框的界面测试（测内容部分，不测 Dialog 外壳）。 */
@OptIn(ExperimentalTestApi::class)
class MigrateDialogTest {

    private val candidates = listOf(
        SearchHit(Manga(id = "a", name = "候选甲", author = "作者A"), ContentSource.JM),
        SearchHit(Manga(id = "b", name = "候选乙", author = "作者B"), ContentSource.MANWA),
    )

    @Test
    fun `未选目标源时给出提示`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                MigrateContent(
                    title = "某本书",
                    target = null,
                    searching = false,
                    candidates = emptyList(),
                    onPickSource = {},
                    onPickCandidate = {},
                    onDismiss = {},
                )
            }
        }

        onNodeWithText("换源：某本书").assertIsDisplayed()
        onNodeWithText("先选一个目标源；会用当前标题作为关键词去搜。").assertIsDisplayed()
    }

    @Test
    fun `选择目标源会回调`() = runComposeUiTest {
        var picked: ContentSource? = null
        setContent {
            MaterialTheme {
                MigrateContent(
                    title = "某本书",
                    target = null,
                    searching = false,
                    candidates = emptyList(),
                    onPickSource = { picked = it },
                    onPickCandidate = {},
                    onDismiss = {},
                )
            }
        }

        onNodeWithText("JM").performClick()
        assertEquals(ContentSource.JM, picked)
    }

    @Test
    fun `候选列表可点击`() = runComposeUiTest {
        var picked: SearchHit? = null
        setContent {
            MaterialTheme {
                MigrateContent(
                    title = "某本书",
                    target = ContentSource.JM,
                    searching = false,
                    candidates = candidates,
                    onPickSource = {},
                    onPickCandidate = { picked = it },
                    onDismiss = {},
                )
            }
        }

        onNodeWithText("候选甲").assertIsDisplayed()
        onNodeWithText("候选乙").assertIsDisplayed()
        onNodeWithText("候选乙").performClick()
        assertEquals("b", picked?.manga?.id)
    }

    @Test
    fun `搜索中显示进度文案`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                MigrateContent(
                    title = "某本书",
                    target = ContentSource.MANWA,
                    searching = true,
                    candidates = emptyList(),
                    onPickSource = {},
                    onPickCandidate = {},
                    onDismiss = {},
                )
            }
        }
        onNodeWithText("正在搜索候选…").assertIsDisplayed()
    }
}
