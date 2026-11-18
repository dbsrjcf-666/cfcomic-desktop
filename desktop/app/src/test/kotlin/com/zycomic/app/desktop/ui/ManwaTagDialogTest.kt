package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.net.ManwaTags
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 「更多标签」面板的界面测试。
 *
 * 重点验证**全量标签都渲染出来了**：之前用固定高度网格，用户以为只有可见的十几项。
 */
@OptIn(ExperimentalTestApi::class)
class ManwaTagDialogTest {

    @Test
    fun `全量标签都参与渲染`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                ManwaTagDialog(initial = emptyList(), onDismiss = {}, onConfirm = {})
            }
        }

        // 列表末尾的标签虽然要滚动才能看到，但必须存在于组合树里
        onNodeWithText(ManwaTags.ALL.last()).assertExists()
        onNodeWithText(ManwaTags.ALL[ManwaTags.ALL.size / 2]).assertExists()
        onNodeWithText("共 ${ManwaTags.ALL.size} 个标签", substring = true).assertExists()
    }

    @Test
    fun `已选标签显示在顶部并可移除`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                ManwaTagDialog(initial = listOf("热血", "校园"), onDismiss = {}, onConfirm = {})
            }
        }

        onNodeWithText("已选 2 个", substring = true).assertExists()
        onNodeWithText("热血 ×").assertExists()
        onNodeWithText("校园 ×").assertExists()
    }

    @Test
    fun `标签数量符合预期`() {
        // 站点接口 612 + 详情采集补充 → 合并后 694；只校验下限，避免采集更新后测试变脆
        assertTrue(ManwaTags.ALL.size >= 690, "标签数量偏少: ${ManwaTags.ALL.size}")
        assertEquals(ManwaTags.ALL.size, ManwaTags.ALL.distinct().size, "标签表有重复项")
        assertEquals(28, ManwaTags.QUICK.size)
        assertTrue(ManwaTags.QUICK.all { ManwaTags.ALL.contains(it) }, "快捷标签不在全量表里")
    }
}
