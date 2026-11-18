package com.zycomic.app.core

/** Android 目标：同样委托给 [decodeBase64ToString]（API 26+ 自带 java.util.Base64）。 */
internal actual fun base64DecodeToStringOrNull(text: String): String? = decodeBase64ToString(text)