package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PenButtonTest {
    @Test fun hoverPressFiresImmediately() {
        val button = PenButton()
        assertFalse(button.update(false, false))
        assertTrue(button.update(true, false))
        assertFalse(button.update(true, false))
        assertFalse(button.update(false, false))
        assertTrue(button.update(true, false))
    }

    @Test fun contactOwnsTheButton() {
        val button = PenButton()
        assertFalse(button.update(true, true))
        assertFalse(button.update(true, false))
        assertFalse(button.update(false, true))
        assertFalse(button.update(false, false))
        assertTrue(button.update(true, false))
    }

    @Test fun panelFitsAtBothEdges() {
        assertEquals(0 to 50, panelPosition(10, 0, 50, 800, 600, 400, 300))
        assertEquals(400 to 250, panelPosition(790, 550, 600, 800, 600, 400, 300))
    }

    @Test fun roundMenuStaysOnScreen() {
        assertEquals(112 to 112, roundMenuPosition(100, 100, 200, 12, 1000, 800))
        assertEquals(588 to 112, roundMenuPosition(800, 100, 200, 12, 1000, 800))
        assertEquals(0 to 0, roundMenuPosition(0, 0, 200, 12, 150, 150))
        assertEquals(12 to 578, roundMenuPosition(0, 790, 200, 12, 1000, 800))
    }

    @Test fun arcValueClamps() {
        assertEquals(1, arcValue(-2.0, -1.0, 1.0, 100))
        assertEquals(100, arcValue(2.0, -1.0, 1.0, 100))
        assertEquals(51, arcValue(0.0, -1.0, 1.0, 101).let { it })
    }
}
