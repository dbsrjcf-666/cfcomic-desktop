package com.zycomic.app.security

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 本机密钥的小工具：用 AES-GCM 加密保存"记住的密码"。
 *
 * 密钥文件放在应用数据目录（`%APPDATA%\ZYComic\secret.key`），首次使用时随机生成。
 * 这是**本机存储加密**，不是密码保险箱：能挡住"直接打开数据库看到明文"，但挡不住
 * 拿到同一台机器同一用户目录的攻击者。界面上也会如实说明。
 */
object SecretStore {

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32

    /** 生成一把随机密钥。 */
    fun generateKey(): ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }

    /** 加密，返回 base64(iv || ciphertext)。 */
    fun encrypt(plain: String, key: ByteArray): String {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + encrypted)
    }

    /** 解密；密钥不对或数据被改动时返回 null（不抛异常，调用方据此回退到手动登录）。 */
    fun decrypt(blob: String, key: ByteArray): String? = runCatching {
        val bytes = Base64.getDecoder().decode(blob)
        if (bytes.size <= IV_BYTES) return null
        val iv = bytes.copyOfRange(0, IV_BYTES)
        val body = bytes.copyOfRange(IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(body), Charsets.UTF_8)
    }.getOrNull()

    /** 密钥文件默认路径。 */
    fun defaultKeyPath(): Path {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home")
        return Paths.get(base, "ZYComic", "secret.key")
    }

    /** 读取密钥，没有就生成并落盘。 */
    fun loadOrCreateKey(path: Path = defaultKeyPath()): ByteArray {
        runCatching {
            if (Files.exists(path)) {
                val bytes = Files.readAllBytes(path)
                if (bytes.size == KEY_BYTES) return bytes
            }
            val key = generateKey()
            Files.createDirectories(path.parent)
            Files.write(path, key)
            return key
        }
        // 落盘失败也不能崩：退化成进程内临时密钥（本次会话仍可记住密码）
        return generateKey()
    }
}
