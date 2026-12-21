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

    @Test fun penResponseAndTransientPrediction() {
        for (nib in Nib.entries) {
            assertEquals(nib.response(0f, 0), nib.response(1f, 0))
            assertTrue(nib.response(.2f, 50) < nib.response(.8f, 50))
            assertTrue(nib.response(0f, 100) > 0f)
            assertTrue(nib.normalized(InkPoint(0f, 0f, 1f, 8, 1.55f), 100, 10) in 0f..1f)
        }
        assertTrue(Nib.FOUNTAIN.response(1f, 50) > 1.7f)
        assertTrue(Nib.PENCIL.spread(1f) > Nib.PENCIL.spread(0f))
        val origin = InkPoint(0f, 0f)
        assertNull(origin.predictFrom(origin))
        assertNull(InkPoint(2f, 0f, dt = 80).predictFrom(origin))
        assertEquals(103f, InkPoint(100f, 0f, dt = 4).predictFrom(origin)!!.x)
    }

    private fun meanWidth(nib: Nib, vararg path: Pair<Float, Float>): Float {
        val pts = path.map { InkPoint(it.first, it.second, .5f, 4) }
        return pts.zipWithNext { a, b -> nib.diameter(3f, 50, a, b) }.average().toFloat()
    }

    @Test fun calligraphyIsThickerOnVerticalStrokes() {
        val nib = Nib.CALLIGRAPHY
        val horizontal = meanWidth(nib, *Array(20) { 10f + it * 5 to 5f })
        val vertical = meanWidth(nib, *Array(20) { 5f to 10f + it * 5 })
        val rightDiagonal = meanWidth(nib, *Array(20) { 10f + it * 4 to 10f + it * 4 })
        val leftDiagonal = meanWidth(nib, *Array(20) { 90f - it * 4 to 10f + it * 4 })
        // The default 30 degree nib gives sin(60)/sin(30) = 1.7 times the width.
        assertTrue(vertical >= horizontal * 1.6f, "$vertical vs $horizontal")
        assertTrue(leftDiagonal > rightDiagonal)
        // A ball pen does not care about direction.
        assertEquals(meanWidth(Nib.BALL, *Array(20) { 10f + it * 5 to 5f }),
            meanWidth(Nib.BALL, *Array(20) { 5f to 10f + it * 5 }), 1e-4f)
        // New nibs are stored by name and survive a reload.
        for (n in listOf(Nib.CALLIGRAPHY, Nib.PAINT)) {
            val ink = InkPoints(listOf(InkPoint(0f, 0f), InkPoint(9f, 9f, .7f, 5)), nib = n)
            assertEquals(n, decodeInk(encodeInk(ink)).nib)
        }
    }

    @Test fun tiltedPenSurvivesPartialEraseAndReload() {
        val ink = InkPoints(listOf(InkPoint(0f, 0f), InkPoint(100f, 0f, .8f, 16, 1f)),
            63, nib = Nib.PENCIL, smoothing = 87)
        assertEquals(ink, decodeInk(encodeInk(ink)))
        val at = InkPoint(50f, 0f)
        val parts = eraseInk(ink, 2f, at, at, 5f, false)!!
        assertEquals(2, parts.size)
        for (part in parts) {
            assertEquals(Nib.PENCIL, part.nib)
            assertEquals(87, part.smoothing)
            assertEquals(part, decodeInk(encodeInk(part)))
            for (p in part.samples) assertEquals(p.x / 100, p.tilt, .001f)
        }
    }

    @Test fun previousStyleFormatKeepsLegacyRenderer() {
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(java.util.zip.DeflaterOutputStream(bytes)).use {
            it.writeByte(2)
            it.writeUTF(LineStyle.DOUBLE.name)
            it.writeBoolean(false)
            it.writeByte(70)
            it.writeInt(1)
            it.writeFloat(1f)
            it.writeFloat(2f)
            it.writeFloat(.7f)
            it.writeInt(3)
        }
        assertEquals(InkPoints(listOf(InkPoint(1f, 2f, .7f, 3)), 70, LineStyle.DOUBLE),
            decodeInk(bytes.toByteArray()))
    }
}
