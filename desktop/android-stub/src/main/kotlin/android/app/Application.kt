package android.app

/**
 * JVM 垫片：`Application`。
 *
 * 注意继承链要和 Android 一致：`Application extends ContextWrapper extends Context`。
 * 扩展里常有 `context as ContextWrapper` 这类转换，层级不对会在字节码校验阶段直接
 * 抛 `VerifyError: Bad type on operand stack`。
 */
open class Application : android.content.ContextWrapper(null)