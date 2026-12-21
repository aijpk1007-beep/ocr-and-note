package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PenButtonTest {
    @Test fun contactCancelsHover() {
        val button = PenButton()
        assertNull(button.update(0, true, false))
        assertNull(button.update(300, true, true))
        assertNull(button.tick(900))
        assertNull(button.update(950, false, false))
        assertNull(button.tick(1500))
    }

    @Test fun shortcutsAreExclusive() {
        val button = PenButton()
        button.update(0, true, false)
        button.update(50, false, false)
        assertNull(button.tick(349))
        assertEquals(PenPress.SINGLE, button.tick(350))
        button.update(400, true, false)
        button.update(450, false, false)
        button.update(500, true, false)
        assertEquals(PenPress.DOUBLE, button.update(550, false, false))
        assertNull(button.tick(900))
        button.update(1000, true, false)
        assertNull(button.tick(1499))
        assertEquals(PenPress.LONG, button.tick(1500))
        assertNull(button.update(1600, false, false))
        assertNull(button.tick(2000))
    }

    @Test fun panelFitsAtBothEdges() {
        assertEquals(0 to 50, panelPosition(10, 0, 50, 800, 600, 400, 300))
        assertEquals(400 to 250, panelPosition(790, 550, 600, 800, 600, 400, 300))
    }
}
