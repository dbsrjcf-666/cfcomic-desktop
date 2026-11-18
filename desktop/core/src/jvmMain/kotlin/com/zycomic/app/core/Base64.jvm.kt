package com.zycomic.app.core

/** JVM 目标：委托给 [decodeBase64ToString]（见 jvmCommonMain）。 */
internal actual fun base64DecodeToStringOrNull(text: String): String? = decodeBase64ToString(text)