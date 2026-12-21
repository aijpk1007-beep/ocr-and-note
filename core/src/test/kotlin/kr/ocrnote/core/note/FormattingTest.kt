package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FormattingTest {
    @Test fun overlapAndRoundTrip() {
        val bold = Formatting(fill = -1, border = -10).apply(1, 5) { it.copy(bold = true) }
        val mixed = bold.apply(2, 4) { it.copy(face = Face.PEN, ink = -300, strike = true) }
        assertEquals(mixed, Formatting.read(mixed.encode(), 6))
        assertEquals(3, mixed.runs.size)
        assertEquals(Letter(), mixed.at(5))
        assertEquals(bold, mixed.apply(2, 4) { Letter(bold = true) })
        assertEquals(Formatting(), Formatting.read(mixed.encode(), 3))
        assertNull(Formatting().encode())
    }

    @Test fun editsKeepSelectionBoundaries() {
        val red = Letter(ink = -300)
        val f = Formatting().apply(1, 2) { red }
        assertEquals(red, f.edited("가가", "가가가", 1, null).at(2))
        assertEquals(red, f.edited("가가", "가", 0, null).at(0))
        assertEquals(red, f.edited("가가", "가각", 1, null).at(1))
        assertEquals(Formatting(), f.edited("가가", "가", 1, null))
        assertEquals(red, f.edited("가가", "가가😀", 2, red).at(3))
    }

    @Test fun listsKeepFormatting() {
        val f = Formatting().apply(2, 3) { it.copy(underline = true) }
        val (text, next) = listParagraphs("가\n나\n다", f, 0, 4, true)
        assertEquals("1. 가\n2. 나\n다", text)
        assertTrue(next.at(8).underline)
        assertEquals("가\n나\n다" to f, listParagraphs(text, next, 0, 10, true))
        assertEquals("• 가\n나\n다", listParagraphs("가\n나\n다", f, 0, 0, false).first)
    }

    @Test fun paragraphMetrics() {
        val f = Formatting().apply(0, 2) { it.copy(size = 30, spacing = 150) }
        assertEquals(73f, f.height("가\n나", 100f))
        assertEquals(118f, f.height("가가\n나", 30f))
        assertTrue(BackupInfo(0, 1, 3).migrationDefaults("Element").containsKey("formatting"))
    }
}
