package com.zycomic.app.core

/**
 * Base64 解码为字符串。
 *
 * Android 原实现用 `android.util.Base64.decode(text, DEFAULT)`；桌面端用 `java.util.Base64`。
 * 放在 expect/actual 里，是为了让依赖它的 DTO 序列化器能留在 commonMain，
 * 后续与 Android 共享同一份代码（Android 侧也可以 actual 成 android.util.Base64）。
 *
 * @return 解码后的 UTF-8 字符串；输入不是合法 Base64 时返回 null。
 */
internal expect fun base64DecodeToStringOrNull(text: String): String?
