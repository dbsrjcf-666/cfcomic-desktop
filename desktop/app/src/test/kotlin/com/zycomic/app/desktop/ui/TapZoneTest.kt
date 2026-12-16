package com.zycomic.app.desktop.ui

import org.junit.Test
import kotlin.test.assertEquals

/** 分页阅读器点击区动作解析：阈值、边界、RTL 映射。 */
class TapZoneTest {

    private val width = 1000f

    @Test
    fun `左右中三块分别返回对应动作`() {
        assertEquals(
            TapZoneAction.PREV,
            resolveTapZoneAction(100f, width, TapZoneAction.PREV, TapZoneAction.MENU, TapZoneAction.NONE, rtl = false),
        )
        assertEquals(
            TapZoneAction.MENU,
            resolveTapZoneAction(500f, width, TapZoneAction.PREV, TapZoneAction.MENU, TapZoneAction.NONE, rtl = false),
        )
        assertEquals(
            TapZoneAction.NONE,
            resolveTapZoneAction(900f, width, TapZoneAction.PREV, TapZoneAction.MENU, TapZoneAction.NONE, rtl = false),
        )
    }

    @Test
    fun `阈值边界沿用 0点38 与 0点62`() {
        fun zone(x: Float) = resolveTapZoneAction(
            x,
            width,
            TapZoneAction.PREV,
            TapZoneAction.MENU,
            TapZoneAction.NEXT,
            rtl = false,
        )
        assertEquals(TapZoneAction.PREV, zone(370f))
        assertEquals(TapZoneAction.MENU, zone(380f))
        assertEquals(TapZoneAction.MENU, zone(500f))
        assertEquals(TapZoneAction.MENU, zone(620f))
        assertEquals(TapZoneAction.NEXT, zone(630f))
    }

    @Test
    fun `宽度为零或负数返回无动作`() {
        assertEquals(
            TapZoneAction.NONE,
            resolveTapZoneAction(10f, 0f, TapZoneAction.PREV, TapZoneAction.PREV, TapZoneAction.NEXT, rtl = false),
        )
        assertEquals(
            TapZoneAction.NONE,
            resolveTapZoneAction(10f, -5f, TapZoneAction.PREV, TapZoneAction.PREV, TapZoneAction.NEXT, rtl = false),
        )
    }

    @Test
    fun `默认配置左上一页中无右下一页`() {
        fun zone(x: Float) = resolveTapZoneAction(
            x,
            width,
            TapZoneAction.PREV,
            TapZoneAction.NONE,
            TapZoneAction.NEXT,
            rtl = false,
        )
        assertEquals(TapZoneAction.PREV, zone(100f))
        assertEquals(TapZoneAction.NONE, zone(500f))
        assertEquals(TapZoneAction.NEXT, zone(900f))
    }

    @Test
    fun `rtl交换上一页和下一页`() {
        fun zone(x: Float) = resolveTapZoneAction(
            x,
            width,
            TapZoneAction.PREV,
            TapZoneAction.NONE,
            TapZoneAction.NEXT,
            rtl = true,
        )
        assertEquals(TapZoneAction.NEXT, zone(100f))
        assertEquals(TapZoneAction.NONE, zone(500f))
        assertEquals(TapZoneAction.PREV, zone(900f))
    }

    @Test
    fun `rtl不改变菜单与无`() {
        assertEquals(
            TapZoneAction.MENU,
            resolveTapZoneAction(100f, width, TapZoneAction.MENU, TapZoneAction.NONE, TapZoneAction.NONE, rtl = true),
        )
        assertEquals(
            TapZoneAction.NONE,
            resolveTapZoneAction(500f, width, TapZoneAction.MENU, TapZoneAction.NONE, TapZoneAction.MENU, rtl = true),
        )
        assertEquals(
            TapZoneAction.MENU,
            resolveTapZoneAction(900f, width, TapZoneAction.NONE, TapZoneAction.NONE, TapZoneAction.MENU, rtl = true),
        )
    }

    @Test
    fun `四种动作都能配置到任意点击区`() {
        TapZoneAction.entries.forEach { action ->
            assertEquals(
                action,
                resolveTapZoneAction(100f, width, action, TapZoneAction.NONE, TapZoneAction.NONE, rtl = false),
            )
            assertEquals(
                action,
                resolveTapZoneAction(500f, width, TapZoneAction.NONE, action, TapZoneAction.NONE, rtl = false),
            )
            assertEquals(
                action,
                resolveTapZoneAction(900f, width, TapZoneAction.NONE, TapZoneAction.NONE, action, rtl = false),
            )
        }
    }
}
