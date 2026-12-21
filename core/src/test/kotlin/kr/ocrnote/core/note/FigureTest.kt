package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FigureTest {
    private val a = InkPoint(10f,10f)
    private val b = InkPoint(110f,110f)

    @Test fun hitAndTransform() {
        val oval = shapePoints(ShapeKind.OVAL,a,b).editable()
        assertTrue(oval.hitsShape(InkPoint(60f,60f),2f))
        assertFalse(oval.hitsShape(a,2f))
        val cross = shapePoints(ShapeKind.CROSS,a,b)
        val gap = InkPoint(60f,110f)
        assertFalse(cross.hitsShape(gap,2f))
        assertNull(eraseInk(cross,2f,gap,gap,1f,true))
        assertTrue(cross.hitsShape(InkPoint(60f,60f),1f))
        val moved = cross.dragShape(-1,a,b,300f,300f)
        assertEquals(b,moved.samples.first())
        assertEquals(150f,inkBounds(cross.dragShape(2,b,InkPoint(160f,160f),300f,300f).samples).w)
        val rotated = cross.dragShape(4,InkPoint(60f,0f),InkPoint(120f,60f),300f,300f)
        assertEquals(110f,rotated.samples.first().x,.001f)
    }

    @Test fun curvesAndHeads() {
        val legacy = shapePoints(ShapeKind.ARROW,a,b)
        val line = decodeInk(encodeInk(legacy)).editable()
        assertEquals(listOf(a,b,InkPoint(60f,60f)),line.grips(0f))
        val m = InkPoint(30f,90f)
        val bent = line.dragShape(2,line.samples[32],m,200f,200f)
        assertTrue(bent.hitsShape(m,1f))
        assertEquals(2, bent.shapeHandle(m,8f))
        assertNull(bent.shapeHandle(InkPoint(100f,10f),8f))
        assertFalse(bent.hitsShape(InkPoint(60f,60f),1f))
        for (head in ArrowHead.entries) {
            val updated = bent.changeHead(head).copy(style = LineStyle.WAVE)
            assertEquals(listOf(a,b,m),updated.grips(0f))
            assertEquals(updated,decodeInk(encodeInk(updated)))
            assertEquals(when (head) { ArrowHead.NONE -> 1; ArrowHead.BOTH -> 3; else -> 2 },updated.paths(2f).size)
        }
        assertEquals(m,bent.dragShape(0,a,m,200f,200f).samples.first())
    }

    @Test fun vectorRoundTrip() {
        for (kind in ShapeKind.entries) {
            val ink = shapePoints(kind,b,a).editable()
            val filled = ink.copy(figure = ink.figure!!.copy(fill = 0x690000ff))
            assertEquals(filled,decodeInk(encodeInk(filled)))
            assertEquals(ink.closedShape,filled.interior(0) != null)
            assertTrue(ink.samples.all { it.x.isFinite() && it.y.isFinite() })
        }
        for (n in 3..8) assertEquals(n+1,shapePoints(ShapeKind.POLYGON,a,b,vertices=n).samples.size)
        assertEquals(15,shapePoints(ShapeKind.STAR,a,b,vertices=7).samples.size)
    }
}
