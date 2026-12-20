package kr.ocrnote.core.scan

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TextLayoutTest {
    @Test fun convertsTopLeftToPdfBaselineAndFitsLine() {
        val layout = TextLayout(1000, 1500, 500f)
        assertEquals(750f, layout.pageHeight)
        assertEquals(TextPlacement(50f, 630f, 25f, 80f),
            layout.place(TextBox(100, 200, 260, 250), 4000f))
    }

    @Test fun skipsEmptyLines() {
        val layout = TextLayout(100, 100)
        assertNull(layout.place(TextBox(0, 0, 1, 0), 1000f))
        assertNull(layout.place(TextBox(0, 0, 1, 1), 0f))
    }

    @Test fun preservesAspectWithoutUpscaling() {
        assertEquals(1800 to 2400, fitImage(3000, 4000))
        assertEquals(400 to 300, fitImage(400, 300))
    }
}
