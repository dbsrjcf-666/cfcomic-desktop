package android.graphics

/** JVM 垫片：绘图相关类型，扩展只在生成封面/占位图时引用。 */

open class BitmapFactory {
    open class Options {
        var inSampleSize: Int = 1
        var inJustDecodeBounds: Boolean = false
        var outWidth: Int = 0
        var outHeight: Int = 0
    }

    companion object {
        @JvmStatic
        fun decodeByteArray(data: ByteArray?, offset: Int, length: Int, opts: Options? = null): Bitmap? = null
        @JvmStatic
        fun decodeFile(path: String?, opts: Options? = null): Bitmap? = null
    }
}

open class Canvas {
    open fun drawBitmap(bitmap: Bitmap?, left: Float, top: Float, paint: Paint?) = Unit
    open fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?) = Unit
    open fun drawColor(color: Int) = Unit
}

open class Paint {
    var color: Int = 0
    var textSize: Float = 12f
    var strokeWidth: Float = 0f
    var isAntiAlias: Boolean = true

}

open class Typeface private constructor() {
    companion object {
        @JvmField val DEFAULT: Typeface = Typeface()
        @JvmField val DEFAULT_BOLD: Typeface = Typeface()
        @JvmStatic fun create(family: String?, style: Int): Typeface = Typeface()
    }
}
