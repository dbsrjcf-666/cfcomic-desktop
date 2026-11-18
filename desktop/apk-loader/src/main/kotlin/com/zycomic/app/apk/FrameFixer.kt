package com.zycomic.app.apk

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.nio.file.Files
import java.nio.file.Path

/**
 * 处理 dex2jar 产物的字节码校验问题。
 *
 * 做法：**把 class 版本降到 Java 5 (49) 并去掉 StackMapTable**。
 *
 * 原因：ASM 的 `COMPUTE_FRAMES` 不会为**不可达代码**生成栈帧，但 HotSpot 会要求
 * 分支目标处必须有帧（`VerifyError: Expecting a stackmap frame at branch target`）。
 * 而 JVM 只在 class 版本 ≥ 50 时才强制校验 StackMapTable；降到 49 就会回退到
 * 旧的类型推断校验器，那套校验器不依赖帧，能正确推断 dex2jar 生成的字节码。
 *
 * 代价是校验变慢（只影响扩展类，可忽略），换来的是能跑起来。
 */
object FrameFixer {

    /** 强制降级的 class 版本：Java 5，不要求 StackMapTable。 */
    private const val LEGACY_VERSION = Opcodes.V1_5

    fun fixAll(dir: Path, loader: ClassLoader) {
        if (!Files.exists(dir)) return
        Files.walk(dir).use { stream ->
            stream.toList()
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".class") }
                .forEach { file ->
                    runCatching { fix(file) }.onFailure { e ->
                        System.err.println("[FrameFixer] ${file.fileName} 失败: ${e::class.simpleName}: ${e.message}")
                    }
                }
        }
    }

    private fun fix(file: Path) {
        val reader = ClassReader(Files.readAllBytes(file))
        val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)

        val visitor = object : ClassVisitor(Opcodes.ASM9, writer) {
            override fun visit(
                version: Int,
                access: Int,
                name: String,
                signature: String?,
                superName: String?,
                interfaces: Array<out String>?,
            ) {
                // 降版本；旧校验器不需要 StackMapTable
                super.visit(
                    minOf(version, LEGACY_VERSION),
                    access,
                    name,
                    signature,
                    superName,
                    interfaces,
                )
            }
        }

        // SKIP_FRAMES：写进去反而可能和降版本后的校验方式冲突
        reader.accept(visitor, ClassReader.SKIP_FRAMES)
        Files.write(file, writer.toByteArray())
    }
}
