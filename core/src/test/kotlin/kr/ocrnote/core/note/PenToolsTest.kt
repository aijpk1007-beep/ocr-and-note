package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PenToolsTest {
    @Test fun docking() {
        fun drop(x: Float, y: Float) = barPosition(x, y, 100f, 200f, 10f)
        assertEquals(Dock.LEFT, drop(5f, 8f).dock)
        assertEquals(Dock.RIGHT, drop(101f, 50f).dock)
        assertEquals(Dock.TOP, drop(50f, 10f).dock)
        assertEquals(Dock.BOTTOM, drop(50f, 198f).dock)
        assertEquals(BarPosition(Dock.FLOAT, .5f, .25f), drop(50f, 50f))
    }

    @Test fun wheel() {
        assertEquals(270f to 1f, wheelHS(0f, -2f))
        assertEquals(0f to 0f, wheelHS(0f, 0f))
        assertEquals(90f to .5f, wheelHS(0f, .5f))
    }
}
