package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PenButtonTest {
    @Test fun shortPressFiresOnRelease() {
        val button = PenButton()
        assertFalse(button.update(false, false, 0))
        assertFalse(button.update(true, false, 10))
        assertFalse(button.update(true, false, 100))
        assertTrue(button.update(false, false, 10 + PEN_SHORT_PRESS_MS))
        assertFalse(button.update(false, false, 400))
    }

    @Test fun longPressDoesNothing() {
        val button = PenButton()
        button.update(true, false, 0)
        assertFalse(button.update(false, false, PEN_SHORT_PRESS_MS + 1))
    }

    @Test fun contactUsesUpThePress() {
        val button = PenButton()
        // press, then touch
        button.update(true, false, 0)
        button.update(true, true, 10)
        assertFalse(button.update(false, false, 20))
        // touch, then press
        button.update(false, true, 30)
        button.update(true, true, 40)
        assertFalse(button.update(false, false, 50))
        // released as the pen lands
        button.update(true, false, 60)
        assertFalse(button.update(false, true, 70))
        // the next press is fresh
        button.update(true, false, 80)
        assertTrue(button.update(false, false, 90))
    }

    @Test fun usedPressDoesNothing() {
        val button = PenButton()
        button.update(true, false, 0)
        button.use()
        assertFalse(button.update(false, false, 10))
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

class PenWidthTest {
    @Test fun mmConversion() {
        assertEquals(0.3528f, pointsToMm(1f), 1e-6f)
        assertEquals(1f, mmToPoints(0.3528f), 1e-5f)
        assertEquals(23, mmToTenths(0.8f))
        assertEquals(0.8f, tenthsToMm(23), 1e-6f)
        for (i in 2..60) {
            val mm = i * MM_STEP
            assertEquals(mm, tenthsToMm(mmToTenths(mm)), 1e-5f)
        }
        assertEquals(0.35f, tenthsToMm(10), 1e-6f)
    }

    @Test fun rangesClampAndSnap() {
        assertEquals(0.1f, WidthKind.PEN.clamp(0f), 1e-6f)
        assertEquals(3f, WidthKind.PEN.clamp(9f), 1e-6f)
        assertEquals(15f, WidthKind.HIGHLIGHTER.fromFraction(1f), 1e-6f)
        assertEquals(0.85f, WidthKind.PEN.clamp(0.8333f), 1e-6f)
    }

    @Test fun presetsAreSavedPerSlot() {
        val saved = savePreset(WidthKind.PEN.defaults, 1, 1.23f, WidthKind.PEN)
        assertEquals(1.25f, saved[1], 1e-6f)
        assertEquals(WidthKind.PEN.defaults[0], saved[0])
        assertEquals(WidthKind.PEN.defaults, savePreset(WidthKind.PEN.defaults, 9, 1f, WidthKind.PEN))
        assertEquals(saved, decodePresets(encodePresets(saved), WidthKind.PEN))
        assertEquals(WidthKind.PEN.defaults, decodePresets("1,2", WidthKind.PEN))
        assertEquals(WidthKind.PEN.defaults, decodePresets(null, WidthKind.PEN))
    }

    @Test fun menuOpensCentredOnThePenAndStaysOnScreen() {
        assertEquals(400 to 300, roundMenuCenter(400, 300, 200, 1000, 800))
        assertEquals(100 to 100, roundMenuCenter(5, 5, 200, 1000, 800))
        assertEquals(900 to 700, roundMenuCenter(999, 799, 200, 1000, 800))
    }

    @Test fun menuClosesWhenThePenLeaves() {
        assertFalse(menuFarAway(100f, 100f, 100f, 100f, 88f))
        assertFalse(menuFarAway(100f + 130f, 100f, 100f, 100f, 88f))
        assertTrue(menuFarAway(100f + 133f, 100f, 100f, 100f, 88f))
    }

    @Test fun zeroSmoothingKeepsEveryPoint() {
        val points = List(20) { InkPoint(it * 3f, (it % 3) * 2f, .4f, 4) }
        var previous: InkPoint? = null
        val out = points.map { p -> stabilize(previous, p, 0).also { previous = it } }
        assertEquals(points, out)
    }
}

class RadialMenuStateTest {
    @Test fun farHoverClosesNearHoverKeeps() {
        val menu = RadialMenuState()
        menu.open(200f, 200f, 70f)
        assertFalse(menu.hover(250f, 220f))
        assertTrue(menu.open)
        assertTrue(menu.hover(200f + 106f, 200f))
        assertFalse(menu.open)
    }

    @Test fun writingOutsideClosesButMenuTapsKeepItOpen() {
        val menu = RadialMenuState()
        menu.open(200f, 200f, 70f)
        assertFalse(menu.penDown(true))
        assertTrue(menu.open)
        assertTrue(menu.penDown(false))
        assertFalse(menu.open)
        assertFalse(menu.penDown(false))
    }
}
