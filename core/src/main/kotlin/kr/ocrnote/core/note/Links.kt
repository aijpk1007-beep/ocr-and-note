package kr.ocrnote.core.note

import kotlin.math.ceil

data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun pixels(width: Int, height: Int) = PixelBox(
        (left * width).toInt(), (top * height).toInt(),
        ceil(right * width).toInt(), ceil(bottom * height).toInt())

    fun contains(p: Point) = p.x in left..right && p.y in top..bottom

    fun text(rows: List<List<PdfBox>>, width: Float, height: Float) = rows.map { row ->
        row.filter { contains(Point((it.left + it.right) / (2 * width), (it.top + it.bottom) / (2 * height))) }
            .joinToString("") { it.text }
    }.filter { it.isNotBlank() }.joinToString("\n")

    companion object {
        fun between(a: Point, b: Point) = Region(
            minOf(a.x,b.x).coerceIn(0f,1f), minOf(a.y,b.y).coerceIn(0f,1f),
            maxOf(a.x,b.x).coerceIn(0f,1f), maxOf(a.y,b.y).coerceIn(0f,1f))
    }
}

fun PaperBox.drop(p: Point): Point? {
    if (w <= 0 || h <= 0) return null
    val u = (p.x - x) / w
    val v = (p.y - y) / h
    return if (u in 0f..1f && v in 0f..1f) Point(u,v) else null
}

fun linkPlacement(at: Point, width: Float, height: Float, text: String, ratio: Float?): PaperBox {
    val w = minOf(width * .72f, 380f)
    val h = (if (ratio == null) textHeight(text, w) else w / ratio).coerceAtMost(height * .8f)
    return PaperBox((at.x * width).coerceIn(0f,width-w),
        (at.y * height).coerceIn(0f,(height-h-42f).coerceAtLeast(0f)), w, h)
}
