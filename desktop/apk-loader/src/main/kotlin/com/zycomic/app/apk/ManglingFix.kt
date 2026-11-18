package com.zycomic.app.apk

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodInsnNode
import java.nio.file.Files
import java.nio.file.Path

/**
 * 修复 Kotlin 内联类（value class）方法名在 DEX 里的改写。
 *
 * DEX 的方法名不允许 `-`，所以 d8 会把 Kotlin 的 `name-<hash>` 修饰写成 `name_<hash>`。
 * 例如 OkHttp 的 `CacheControl.Builder.maxAge-LRDsOJo(J)` 在 APK 里变成
 * `maxAge_LRDsOJo(J)`；而 JVM 上真实的 OkHttp 仍是带 `-` 的版本，
 * 于是运行时报 `NoSuchMethodError: maxAge_LRDsOJo`。
 *
 * 这里把方法引用里的 `_<7 位 hash>` 尝试还原成 `-<hash>`：只有当目标类上确实存在
 * 带 `-` 的方法时才改写，避免误伤普通方法。
 */
object ManglingFix {

    private val MANGLED = Regex("^([A-Za-z_$][A-Za-z0-9_$]*)_([A-Za-z0-9]{7})$")

    fun fixAll(dir: Path, loader: ClassLoader): Int {
        if (!Files.exists(dir)) return 0
        val owners = mutableMapOf<String, Set<String>>()
        var changed = 0

        fun methodsOf(owner: String): Set<String> = owners.getOrPut(owner) {
            runCatching {
                Class.forName(owner.replace('/', '.'), false, loader)
                    .methods.map { it.name }.toSet()
            }.getOrDefault(emptySet())
        }

        Files.walk(dir).use { stream ->
            stream.toList()
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".class") }
                .forEach { file ->
                    runCatching {
                        val node = ClassNode()
                        ClassReader(Files.readAllBytes(file)).accept(node, 0)
                        var patched = false

                        node.methods.orEmpty().forEach { method ->
                            method.instructions.forEach { insn ->
                                if (insn is MethodInsnNode) {
                                    val m = MANGLED.matchEntire(insn.name) ?: return@forEach
                                    val dashed = "${m.groupValues[1]}-${m.groupValues[2]}"
                                    if (methodsOf(insn.owner).contains(dashed)) {
                                        insn.name = dashed
                                        patched = true
                                    }
                                }
                            }
                        }

                        if (patched) {
                            val writer = ClassWriter(0)
                            node.accept(writer)
                            Files.write(file, writer.toByteArray())
                            changed++
                        }
                    }.onFailure { e ->
                        System.err.println("[ManglingFix] ${file.fileName} 失败: ${e.message}")
                    }
                }
        }
        return changed
    }
}
