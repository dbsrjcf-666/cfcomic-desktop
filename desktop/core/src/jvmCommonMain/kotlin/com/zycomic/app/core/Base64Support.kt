package com.zycomic.app.core

import java.util.Base64

/**
 * Base64 解码的共用实现。
 *
 * `java.util.Base64` 自 Android API 26 起可用，本项目 minSdk 正好是 26，
 * 所以 JVM 与 Android 可以共用这一份实现，两个叶子的 `actual` 只做委托。
 *
 * 用 MIME 解码器而不是基础解码器，因为服务端下发的 Base64 可能带换行，
 * 与 Android `Base64.DEFAULT` 的容错行为保持一致。
 */
internal fun decodeBase64ToString(text: String): String? {
    if (text.isEmpty()) return null
    return try {
        String(Base64.getMimeDecoder().decode(text), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        try {
            String(Base64.getDecoder().decode(text), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}