package exh.metadata.metadata

/**
 * JVM 垫片：`MangasPage` 只在类型上引用它（fork 的 SY 扩展字段）。
 *
 * 文件放在 `shims/` 目录而不是 `exh/` 目录下，因为构建时按目录排除了 source-api
 * 里真正依赖 Android 的 exh 包。Kotlin 的包名不要求与目录一致。
 */
open class RaisedSearchMetadata