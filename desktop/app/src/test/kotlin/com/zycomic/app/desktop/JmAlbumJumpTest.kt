package com.zycomic.app.desktop

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JmAlbumJumpTest {
    @Test
    fun `接受正整数并去掉前导零和空白`() {
        assertEquals("123", JmAlbumJump.albumId("  000123 "))
    }

    @Test
    fun `拒绝零负数非数字和超出 Long 的输入`() {
        assertNull(JmAlbumJump.albumId(""))
        assertNull(JmAlbumJump.albumId("0"))
        assertNull(JmAlbumJump.albumId("-1"))
        assertNull(JmAlbumJump.albumId("12a"))
        assertNull(JmAlbumJump.albumId("999999999999999999999999"))
    }

    @Test
    fun `随机抽取会排除上一本`() {
        val picked = JmAlbumJump.choose(listOf("1", "2", "3"), previousId = "2", random = Random(7))
        assertTrue(picked == "1" || picked == "3")
    }

    @Test
    fun `池里只有上一本时仍可抽到它`() {
        assertEquals("9", JmAlbumJump.choose(listOf("9"), previousId = "9", random = Random(1)))
    }

    @Test
    fun `过滤无效 ID 且空池返回 null`() {
        assertNull(JmAlbumJump.choose(listOf("0", "x", "-2"), random = Random(1)))
        assertTrue(JmAlbumJump.choose(listOf("0", "5", "x"), random = Random(1)) == "5")
    }
}
