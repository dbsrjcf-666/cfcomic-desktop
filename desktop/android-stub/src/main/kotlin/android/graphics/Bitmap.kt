package android.graphics

/** JVM 垫片：`Bitmap`，扩展只当类型用（桌面端不做图处理）。 */
open class Bitmap {
    open val width: Int = 0
    open val height: Int = 0
    open fun recycle() = Unit

    enum class CompressFormat { JPEG, PNG, WEBP }
}

/** JVM 垫片：`Color`。 */
object Color {
    const val BLACK: Int = -0x1000000
    const val WHITE: Int = -0x1
    const val TRANSPARENT: Int = 0
    @JvmStatic fun parseColor(colorString: String): Int = 0
    @JvmStatic fun rgb(red: Int, green: Int, blue: Int): Int = 0
}