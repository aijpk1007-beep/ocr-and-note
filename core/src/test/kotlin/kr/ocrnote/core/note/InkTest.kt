package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class InkTest {
    @Test fun tapeAndMargins() {
        val tape = InkPoints(listOf(InkPoint(0f, 0f), InkPoint(100f, 0f)), 0)
        assertEquals(listOf(InkPoint(0f, -5f), InkPoint(100f, -5f), InkPoint(100f, 5f), InkPoint(0f, 5f)), tape.tapeOutline(10f))
        assertTrue(tape.hitsTape(InkPoint(50f, 4f), 10f))
        assertFalse(tape.hitsTape(InkPoint(50f, 8f), 10f))
        assertEquals(100f, marginStep(500f, 100f))
        assertEquals(0f, marginStep(800f, 400f))
    }
    @Test fun losslessVectors() {
        for (size in listOf(0, 1, 100_000)) {
            val ink = InkPoints(List(size) { InkPoint(it / 8f, it % 30 + .23f, it % 10 / 10f, it % 16) }, 71)
            val bytes = encodeInk(ink)
            if (size > 100) assertTrue(bytes.size < size * 16)
            assertEquals(ink, decodeInk(bytes))
        }
    }

    @Test fun filterAndPressure() {
        val a = InkPoint(1f, 2f)
        val b = InkPoint(3f, 2f, .8f, 8)
        assertEquals(b, stabilize(null, b, 100))
        assertEquals(b, stabilize(a, b, 0))
        assertTrue(stabilize(a, b, 20).x > stabilize(a, b, 100).x)
        assertEquals(.8f, stabilize(a, b, 100).pressure)
        assertEquals(2f, pressureWidth(2f, 0f, 0))
        assertTrue(pressureWidth(2f, 0f, 100) > 0)
        assertTrue(pressureWidth(2f, .9f, 100) > pressureWidth(2f, .9f, 50))
    }

    @Test fun sweepCutsBetweenSamples() {
        val ink = InkPoints(listOf(InkPoint(0f,0f,0f), InkPoint(100f,0f,1f,100)))
        val a = InkPoint(50f, -40f)
        val b = InkPoint(50f, 40f)
        assertNull(eraseInk(ink, 2f, a, a, 9f, false))
        assertEquals(emptyList<InkPoints>(), eraseInk(ink, 2f, a, b, 9f, true))
        val pieces = eraseInk(ink, 2f, a, b, 9f, false)!!
        assertEquals(2, pieces.size)
        assertEquals(40f, pieces.first().samples.last().x, .001f)
        assertEquals(.6f, pieces.last().samples.first().pressure, .001f)
        assertEquals(40, pieces.last().samples.last().dt)
    }

    @Test fun diskDotsAndMultipleCrossings() {
        val center = InkPoint(0f, 0f)
        val left = InkPoint(-10f, 0f)
        val right = InkPoint(10f, 0f)
        fun cut(vararg p: InkPoint) = eraseInk(InkPoints(p.toList()), 2f, center, center, 2f, false)
        assertNull(cut())
        assertNull(cut(left))
        assertTrue(cut(center)!!.isEmpty())
        assertTrue(cut(center,center)!!.isEmpty())
        val pieces = cut(left, center, right, left)!!
        assertEquals(listOf(listOf(-10f,-3f), listOf(3f,10f,3f), listOf(-3f,-10f)),
            pieces.map { part -> part.samples.map { it.x } })
    }
}
