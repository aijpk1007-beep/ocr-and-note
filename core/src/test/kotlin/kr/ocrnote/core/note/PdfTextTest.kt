package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PdfTextTest {
    @Test fun groupsByBaselineAndGap() {
        val a = PdfBox("가", 1f, 2f, 6f, 12f)
        val b = PdfBox("나", 6f, 3f, 11f, 13f)
        val rows = pdfLines(listOf(b, a.copy(top = 23f, bottom = 33f), a, b.copy(left = 20f, right = 25f)))
        assertEquals(2, rows.size)
        assertEquals(listOf("가나", "나"), rows.first().words.map { it.text })
        assertEquals(PdfBox("가나나", 1f, 2f, 25f, 13f), rows.first().bounds)
        assertEquals(PdfBox("가", 38f, 1f, 48f, 6f), a.rotate(90, 30f, 50f))
    }
}
