package android.text

/** JVM 垫片：文本排版相关类型。 */

open class TextPaint : android.graphics.Paint()

open class Layout {
    enum class Alignment { ALIGN_NORMAL, ALIGN_CENTER, ALIGN_OPPOSITE }

    open val width: Int = 0
    open val height: Int = 0
    open fun getLineCount(): Int = 0
}

open class StaticLayout private constructor() : Layout() {
    class Builder(text: CharSequence?, start: Int, end: Int, paint: TextPaint?, width: Int) {
        fun setAlignment(alignment: Alignment?): Builder = this
        fun setIncludePad(value: Boolean): Builder = this
        fun setLineSpacing(add: Float, mult: Float): Builder = this
        fun build(): StaticLayout = StaticLayout()
    }
}