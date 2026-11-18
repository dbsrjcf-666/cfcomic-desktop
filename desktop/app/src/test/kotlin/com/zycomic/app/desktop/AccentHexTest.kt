package com.zycomic.app.desktop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 自定义主色解析。 */
class AccentHexTest {

    @Test
    fun `带井号的六位十六进制`() {
        assertEquals(0xFF6B81L, parseAccentHex("#FF6B81"))
    }

    @Test
    fun `不带井号也认`() {
        assertEquals(0x5AA9FFL, parseAccentHex("5AA9FF"))
    }

    @Test
    fun `首尾空白忽略`() {
        assertEquals(0x4ECB8DL, parseAccentHex("  #4ECB8D  "))
    }

    @Test
    fun `非法输入返回 null`() {
        assertNull(parseAccentHex(""))
        assertNull(parseAccentHex("#FFF"))
        assertNull(parseAccentHex("#GGGGGG"))
        assertNull(parseAccentHex("FF6B811"))
    }
}