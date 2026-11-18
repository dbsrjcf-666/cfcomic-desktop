package com.zycomic.app.apk

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.ClassVisitor
import java.nio.file.Files
import java.nio.file.Path

/**
 * 对 dex2jar 产物做**校验器补丁**。
 *
 * dex2jar 偶尔会丢失类型信息，生成类似"把 Object 存进 `w` 类型静态字段"的字节码，
 * JVM 校验阶段直接抛 `VerifyError: Bad type on operand stack`。
 *
 * 由于 DEX 本身是合法的、运行时的值确实属于字段类型，这里在 `PUTSTATIC` / `PUTFIELD`
 * 之前插一条 `CHECKCAST` 到字段类型即可让校验通过；随后再统一重算栈帧。
 */
object BytecodeRepair {

    /** @return 实际改写的类数量 */
    fun repairAll(dir: Path): Int {
        if (!Files.exists(dir)) return 0
        var changed = 0
        Files.walk(dir).use { stream ->
            stream.toList()
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".class") }
                .forEach { file ->
                    runCatching {
                        if (repair(file)) changed++
                    }.onFailure { e ->
                        System.err.println("[BytecodeRepair] ${file.fileName} 失败: ${e.message}")
                    }
                }
        }
        return changed
    }

    private fun repair(file: Path): Boolean {
        val original = Files.readAllBytes(file)
        val reader = ClassReader(original)

        val writer = ClassWriter(0)
        var patched = false

        val visitor = object : ClassVisitor(Opcodes.ASM9, writer) {
            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor {
                val delegate = super.visitMethod(access, name, descriptor, signature, exceptions)
                return object : MethodVisitor(Opcodes.ASM9, delegate) {
                    override fun visitFieldInsn(opcode: Int, owner: String, fieldName: String, fieldDesc: String) {
                        // 只处理写入字段：在校验器看来，栈顶必须是字段声明的类型
                        if (opcode == Opcodes.PUTSTATIC || opcode == Opcodes.PUTFIELD) {
                            val castTarget = runCatching {
                                when {
                                    fieldDesc.startsWith("L") && fieldDesc.endsWith(";") ->
                                        fieldDesc.substring(1, fieldDesc.length - 1)
                                    fieldDesc.startsWith("[") -> fieldDesc
                                    else -> null
                                }
                            }.getOrNull()
                            if (castTarget != null) {
                                super.visitTypeInsn(Opcodes.CHECKCAST, castTarget)
                                patched = true
                            }
                        }
                        super.visitFieldInsn(opcode, owner, fieldName, fieldDesc)
                    }
                }
            }
        }

        reader.accept(visitor, 0)
        if (!patched) return false

        Files.write(file, writer.toByteArray())
        return true
    }
}
