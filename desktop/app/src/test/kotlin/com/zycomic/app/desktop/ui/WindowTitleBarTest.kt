package com.zycomic.app.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.zycomic.app.desktop.AppMode
import org.junit.Test
import kotlin.test.assertEquals

/** 标题栏的 Comic / Novel 切换按钮必须存在且可点。 */
@OptIn(ExperimentalTestApi::class)
class WindowTitleBarTest {

    @Test
    fun `标题栏显示模式按钮并能切换`() = runComposeUiTest {
        var mode = AppMode.COMIC
        setContent {
            MaterialTheme {
                WindowTitleBar(
                    title = "ZYComic",
                    maximized = false,
                    onDragStart = {},
                    onDrag = {},
                    onMinimize = {},
                    onMaximize = {},
                    onClose = {},
                    mode = mode,
                    onModeChange = { mode = it },
                )
            }
        }

        onNodeWithText("ZYComic").assertExists()
        onNodeWithText("Comic").assertExists()
        onNodeWithText("Novel").assertExists()

        onNodeWithText("Novel").performClick()
        assertEquals(AppMode.NOVEL, mode)
    }
}