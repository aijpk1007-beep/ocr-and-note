package kr.ocrnote.core.scan

import kotlin.math.roundToInt

data class TextBox(val left: Int, val top: Int, val right: Int, val bottom: Int)
data class TextPlacement(val x: Float, val baseline: Float, val fontSize: Float, val horizontalPercent: Float)

class TextLayout(width: Int, height: Int, val pageWidth: Float = 210f * 72 / 25.4f) {
    private val scale = pageWidth / width
    val pageHeight = height * scale

    // PDF 글꼴 폭은 1000분의 1 em 단위. 기준선 아래에 높이의 20%를 남긴다.
    fun place(box: TextBox, widthInFontUnits: Float): TextPlacement? {
        val size = (box.bottom - box.top) * scale
        val width = (box.right - box.left) * scale
        if (size <= 0 || width <= 0 || widthInFontUnits <= 0) return null
        return TextPlacement(
            box.left * scale, pageHeight - box.bottom * scale + size * .2f,
            size, 100f * width / (size * widthInFontUnits / 1000f),
        )
    }
}

fun fitImage(width: Int, height: Int, limit: Int = 2400): Pair<Int, Int> {
    val ratio = minOf(1f, limit.toFloat() / maxOf(width, height))
    return (width * ratio).roundToInt().coerceAtLeast(1) to (height * ratio).roundToInt().coerceAtLeast(1)
}
