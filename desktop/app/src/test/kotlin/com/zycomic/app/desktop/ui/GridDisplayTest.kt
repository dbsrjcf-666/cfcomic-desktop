package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.GridTitlePlace
import com.zycomic.app.desktop.ViewMode
import org.junit.Test
import kotlin.test.assertEquals

/** 显示设置：网格/列表切换、列数自适应、书名位置。 */
@OptIn(ExperimentalTestApi::class)
class GridDisplayTest {

    @Test
    fun `显示条可以切到列表并恢复自适应`() = runComposeUiTest {
        var mode = ViewMode.GRID
        var columns = 4
        setContent {
            MaterialTheme {
                GridDisplaySettings(
                    viewMode = mode,
                    columns = columns,
                    titlePlace = GridTitlePlace.BELOW,
                    titleFull = false,
                    onViewMode = { mode = it },
                    onColumns = { columns = it },
                    onTitlePlace = {},
                    onTitleFull = {},
                )
            }
        }

        onNodeWithText("网格").assertExists()
        onNodeWithText("列表").assertExists()
        onNodeWithText("自适应").assertExists()

        onNodeWithText("列表").performClick()
        assertEquals(ViewMode.LIST, mode)

        onNodeWithText("自适应").performClick()
        assertEquals(0, columns)
    }

    @Test
    fun `选择题名位置会回调`() = runComposeUiTest {
        var place = GridTitlePlace.BELOW
        setContent {
            MaterialTheme {
                GridDisplaySettings(
                    viewMode = ViewMode.GRID,
                    columns = 0,
                    titlePlace = place,
                    titleFull = false,
                    onViewMode = {},
                    onColumns = {},
                    onTitlePlace = { place = it },
                    onTitleFull = {},
                )
            }
        }

        onNodeWithText("压在封面上").performClick()
        assertEquals(GridTitlePlace.OVERLAY, place)
    }
}