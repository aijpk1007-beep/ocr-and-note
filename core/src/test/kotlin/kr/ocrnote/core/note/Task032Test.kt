package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class Task032Test {
    private val box = PaperBox(0f, 0f, 100f, 100f)

    @Test fun everyShapeBuildsAndSurvivesEncoding() {
        for (kind in ShapeKind.entries) {
            val ink = shapePoints(kind, InkPoint(0f, 0f), InkPoint(100f, 80f))
            assertTrue(ink.samples.size >= 2, kind.name)
            assertTrue(ink.samples.all { it.x.isFinite() && it.y.isFinite() }, kind.name)
            if (ink.figure != null) assertEquals(ink, decodeInk(encodeInk(ink)), kind.name)
        }
    }

    @Test fun galleryCoversEveryKindThatIsNotAHelper() {
        val shown = ShapeGroup.entries.flatMap { it.kinds }.toSet()
        assertEquals(ShapeKind.entries.toSet(), shown)
        assertEquals(ShapeGroup.entries.sumOf { it.kinds.size }, shown.size)
    }

    @Test fun solidShapesDrawHiddenEdgesAsDashes() {
        for (kind in SOLID_SHAPES) {
            val contours = shapePoints(kind, InkPoint(0f, 0f), InkPoint(100f, 100f)).contours()
            assertTrue(contours.any { it.size == 2 }, "점선 없음 ${kind.name}")
        }
    }

    @Test fun squareStaysSquare() {
        val ink = shapePoints(ShapeKind.SQUARE, InkPoint(0f, 0f), InkPoint(100f, 60f), fixed = true)
        val b = inkBounds(ink.samples)
        assertEquals(b.w, b.h, .01f)
    }

    @Test fun openShapesCannotBeFilled() {
        val wave = shapePoints(ShapeKind.WAVE, InkPoint(0f, 0f), InkPoint(100f, 40f))
        assertFalse(wave.closedShape)
        assertTrue(shapePoints(ShapeKind.HEXAGON, InkPoint(0f, 0f), InkPoint(100f, 100f)).closedShape)
    }

    @Test fun laserFadesAndRainbowFlows() {
        val trail = LaserTrail(LaserColor.RAINBOW, LaserShape.TRAIL, LaserFade.ONE)
        trail.add(0f, 0f, 0); trail.add(1f, 1f, 600)
        assertEquals(2, trail.visible(700).size)
        assertEquals(1, trail.visible(1100).size)
        assertFalse(trail.finished(1700))
        trail.lift(1700)
        assertTrue(trail.finished(1700))
        assertNotEquals(trail.colorAt(0), trail.colorAt(8))
    }

    @Test fun laserDotKeepsOnlyThePenTipAndHoldsUntilLift() {
        val dot = LaserTrail(LaserColor.RED, LaserShape.DOT, LaserFade.UNTIL_LIFT)
        repeat(5) { dot.add(it.toFloat(), 0f, it * 100L) }
        assertEquals(1, dot.visible(10_000).size)
        assertFalse(dot.finished(10_000))
        dot.lift(10_000)
        assertTrue(dot.finished(10_000))
    }

    @Test fun lruDropsLeastRecentlyUsed() {
        val cache = LruCache<Int, String>(2)
        cache[1] = "a"; cache[2] = "b"; cache[1]; cache[3] = "c"
        assertNull(cache[2]); assertEquals("a", cache[1]); assertEquals(2, cache.size)
    }

    @Test fun previewHelpers() {
        assertEquals(120 to 170, previewSize(595f, 842f))
        assertEquals(listOf(0, 90), staleRequests(listOf(0, 20, 90), 15..25))
        val s = ScrollSettle(100); s.scrolled(1000)
        assertFalse(s.settled(1050)); assertTrue(s.settled(1100))
    }

    @Test fun thousandPagePreviewPlanIsFast() {
        val start = System.nanoTime()
        val visible = 0..11
        val cache = LruCache<Int, Pair<Int, Int>>(200)
        for (page in 0 until 1000) if (page in visible) cache[page] = previewSize(595f, 842f)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(12, cache.size)
        assertTrue(ms < 500, "계획 시간 ${ms}ms")
    }
}
