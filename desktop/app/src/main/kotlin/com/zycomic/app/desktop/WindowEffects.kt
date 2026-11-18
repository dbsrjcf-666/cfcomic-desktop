package com.zycomic.app.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window

/**
 * Windows 窗口亚克力（磨砂）背景。
 *
 * 前提：窗口必须是**无边框**（`undecorated = true`），否则 AWT 不允许透明背景，
 * 系统层也不会做模糊。非 Windows / 调用失败时返回 false，调用方退回应用内磨砂。
 */
object WindowEffects {

    private const val WCA_ACCENT_POLICY = 19
    private const val ACCENT_DISABLED = 0
    private const val ACCENT_ENABLE_BLURBEHIND = 3
    private const val ACCENT_ENABLE_ACRYLICBLURBEHIND = 4

    @Structure.FieldOrder("accentState", "accentFlags", "accentColor", "animationId")
    class AccentPolicy : Structure() {
        @JvmField var accentState: Int = 0
        @JvmField var accentFlags: Int = 0
        @JvmField var accentColor: Int = 0
        @JvmField var animationId: Int = 0
    }

    @Structure.FieldOrder("attribute", "data", "sizeOfData")
    class WindowCompositionAttributeData : Structure() {
        @JvmField var attribute: Int = 0
        @JvmField var data: Pointer? = null
        @JvmField var sizeOfData: Int = 0
    }

    private interface DwmApi : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: com.sun.jna.ptr.IntByReference, size: Int): Int

        companion object {
            val INSTANCE: DwmApi by lazy { Native.load("dwmapi", DwmApi::class.java) }
        }
    }

    private interface User32Ext : StdCallLibrary {
        fun SetWindowCompositionAttribute(hwnd: Pointer, data: WindowCompositionAttributeData): Int

        companion object {
            val INSTANCE: User32Ext by lazy { Native.load("user32", User32Ext::class.java) }
        }
    }

    fun isSupported(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    /**
     * Windows 11 的官方背景材质（Mica / Acrylic）。
     *
     * `DWMWA_SYSTEMBACKDROP_TYPE`：2 = Mica，3 = Acrylic（Transient），4 = Tabbed。
     * Win10 上这个属性会被忽略（返回非 0），调用方据此退回旧接口。
     */
    fun setSystemBackdrop(window: Window?, dark: Boolean, type: Int = 3): Boolean {
        if (window == null || !isSupported()) return false
        return runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return false
            val value = com.sun.jna.ptr.IntByReference(type)
            val result = DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, 38, value, 4)
            if (result != 0) return false
            // 深色模式也跟着走，否则标题栏/边框颜色不一致
            val darkMode = com.sun.jna.ptr.IntByReference(if (dark) 1 else 0)
            DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, 20, darkMode, 4)
            true
        }.getOrDefault(false)
    }

    /** 关掉系统背景材质。 */
    fun clearSystemBackdrop(window: Window?): Boolean {
        if (window == null || !isSupported()) return false
        return runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return false
            val value = com.sun.jna.ptr.IntByReference(1) // DWMSBT_NONE
            DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, 38, value, 4) == 0
        }.getOrDefault(false)
    }

    /**
     * 开关亚克力。
     *
     * @param tint ARGB 蒙版色（AABBGGRR 顺序由系统解释，这里按 ABGR 组装）
     */
    fun setAcrylic(window: Window?, enabled: Boolean, tint: Int = 0x99101012.toInt()): Boolean {
        if (window == null || !isSupported()) return false
        return runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return false
            apply(hwnd, if (enabled) ACCENT_ENABLE_ACRYLICBLURBEHIND else ACCENT_DISABLED, tint)
        }.getOrDefault(false)
    }

    /** 老系统兜底：普通模糊。 */
    fun setBlur(window: Window?, enabled: Boolean): Boolean {
        if (window == null || !isSupported()) return false
        return runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return false
            apply(hwnd, if (enabled) ACCENT_ENABLE_BLURBEHIND else ACCENT_DISABLED, 0)
        }.getOrDefault(false)
    }

    private fun apply(hwnd: Pointer, state: Int, tint: Int): Boolean {
        val policy = AccentPolicy().apply {
            accentState = state
            accentFlags = 2
            accentColor = tint
        }
        policy.write()
        val data = WindowCompositionAttributeData().apply {
            attribute = WCA_ACCENT_POLICY
            this.data = policy.pointer
            sizeOfData = policy.size()
        }
        data.write()
        return User32Ext.INSTANCE.SetWindowCompositionAttribute(hwnd, data) != 0
    }
}