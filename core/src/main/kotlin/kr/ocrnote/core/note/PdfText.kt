package kr.ocrnote.core.note

data class PdfBox(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun rotate(angle: Int, width: Float, height: Float) = when (angle) {
        90 -> PdfBox(text, height-bottom, left, height-top, right)
        180 -> PdfBox(text, width-right, height-bottom, width-left, height-top)
        270 -> PdfBox(text, top, width-right, bottom, width-left)
        else -> this
    }
}

data class PdfLine(val bounds: PdfBox, val words: List<PdfBox>)

private fun List<PdfBox>.bounds() = PdfBox(joinToString("") { it.text },
    minOf { it.left }, minOf { it.top }, maxOf { it.right }, maxOf { it.bottom })

fun pdfLines(chars: List<PdfBox>): List<PdfLine> {
    val rows = mutableListOf<MutableList<PdfBox>>()
    for (c in chars.sortedBy { it.bottom }) {
        val anchor = rows.lastOrNull()?.first()
        if (anchor == null || c.bottom - anchor.bottom > (anchor.bottom - anchor.top) * .45f)
            rows.add(mutableListOf())
        rows.last().add(c)
    }
    return rows.mapNotNull { row ->
        val sorted = row.sortedBy { it.left }
        val words = mutableListOf<PdfBox>()
        val part = mutableListOf<PdfBox>()
        fun flush() {
            if (part.isNotEmpty()) words += part.bounds()
            part.clear()
        }
        for (c in sorted) {
            val prev = part.lastOrNull()
            if (c.text.isBlank() || prev != null && c.left - prev.right > (c.bottom - c.top) * .3f) flush()
            if (c.text.isNotBlank()) part += c
        }
        flush()
        if (words.isEmpty()) null else PdfLine(sorted.bounds(), words)
    }
}
