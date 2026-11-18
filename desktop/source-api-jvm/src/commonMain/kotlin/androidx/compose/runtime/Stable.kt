package androidx.compose.runtime

/**
 * JVM 垫片：`@Stable` 只是给 Compose 编译器的提示注解。
 * 扩展的 ABI 里会引用它，这里提供一个同名注解即可。
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
annotation class Stable