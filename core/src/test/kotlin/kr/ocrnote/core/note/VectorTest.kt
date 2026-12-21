package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlin.math.*

class VectorTest {
    @Test fun elementInput() {
        assertTrue(isElementTap(8f, 300))
        assertFalse(isElementTap(8.1f, 30))
        assertFalse(isElementTap(0f, 301))
        val box = PaperBox(50f, 50f, 200f, 100f)
        for (zoom in listOf(1f, 5f)) {
            val scale = PageScale(zoom)
            assertEquals(0, box.elementHandle(InkPoint(50f - 48f / zoom, 50f), scale, 2f))
            assertNull(box.elementHandle(InkPoint(50f - 49f / zoom, 50f), scale, 2f))
            assertEquals(-1, box.elementHandle(InkPoint(150f, 100f), scale, 2f))
        }
        assertEquals(PaperBox(100f, 50f, 150f, 50f), box.crop(PixelBox(25,0,100,25),100,50))
        assertEquals(PaperBox(50f, 166f, 200f, LINE), box.textBelow("한글"))
    }
    @Test fun concaveSelectionAndRatio() {
        fun p(x: Int, y: Int) = InkPoint(x.toFloat(), y.toFloat())
        val lasso = Lasso(listOf(p(0,0), p(10,0), p(10,10), p(5,5), p(0,10)))
        assertFalse(lasso.contains(5f,8f))
        assertTrue(lasso.selects(PaperBox(-1f,-1f,8f,8f)))
        assertTrue(lasso.selects(InkPoints(listOf(p(5,5), p(12,14)))))
        assertFalse(lasso.selects(InkPoints(listOf(p(5,3), p(11,1), p(5,8)))))
        assertFalse(Lasso(emptyList()).selects(InkPoints(listOf(p(0,0)))))
    }

    @Test fun transformAnchorsAndKeepsPressure() {
        val box = PaperBox(10f,20f,20f,10f)
        val transform = box.drag(2,20f,10f,100f,100f)
        assertEquals(box.copy(w = 40f, h = 20f), transform.apply(box))
        val ink = InkPoints(listOf(InkPoint(15f,25f,.8f,33)), 75)
        assertEquals(InkPoint(20f,30f,.8f,33), transform.apply(ink).samples.single())
        assertEquals(box.copy(x = 0f, y = 90f), box.drag(-1,-40f,90f,100f,100f).apply(box))
        assertEquals(PaperBox(0f,0f,10f,5f), box.paste(10f,5f).apply(box))
        for (i in 0..3) {
            val fixed = (i + 2) % 4
            val actual = box.drag(i,5f,0f,100f,100f).apply(box).corners()[fixed]
            assertEquals(box.corners()[fixed].x, actual.x, .0001f)
            assertEquals(box.corners()[fixed].y, actual.y, .0001f)
        }
    }

    @Test fun pauseOnHandwritingDoesNotStraightenIt() {
        val start = InkPoint(10f, 10f)
        assertNull(recognizeShape(listOf(start, InkPoint(10f, 38f))))
        assertNull(recognizeShape(shapePoints(ShapeKind.OVAL, start, InkPoint(30f, 30f)).samples))
        assertNotNull(recognizeShape(listOf(start, InkPoint(10f, 100f))))
    }

    @Test fun straighten() {
        val a = InkPoint(0f,0f)
        val b = InkPoint(100f,80f)
        val circle = List(61) {
            val angle = it * PI / 30
            val r = 50 + it % 4
            InkPoint((r * cos(angle)).toFloat(), (r * sin(angle)).toFloat())
        }
        val oval = recognizeShape(circle)!!.samples
        assertEquals(129, oval.size)
        assertEquals(inkBounds(oval).w, inkBounds(oval).h, .001f)
        val rect = listOf(InkPoint(52f,2f), InkPoint(99f,1f), InkPoint(100f,40f), InkPoint(98f,80f),
            InkPoint(50f,78f), InkPoint(1f,79f), InkPoint(0f,44f), InkPoint(2f,0f), InkPoint(50f,1f))
        assertEquals(shapePoints(ShapeKind.RECTANGLE,a,b), recognizeShape(rect))
        assertEquals(4, recognizeShape(shapePoints(ShapeKind.TRIANGLE,a,b).samples)!!.samples.size)
        assertEquals(2, recognizeShape(listOf(a,InkPoint(50f,42f),b))!!.samples.size)
        assertNull(recognizeShape(listOf(a,InkPoint(40f,70f),InkPoint(60f,0f),b)))
        assertEquals(80f, inkBounds(shapePoints(ShapeKind.OVAL,b,a,true).samples).w)
        assertEquals(5, shapePoints(ShapeKind.ARROW,a,b).samples.size)
    }

    @Test fun pages() {
        assertEquals(listOf(0,2,3,4), pageIndices("3-5, 1, 4", 5))
        listOf("", "0", "3-2", "1-", "4,6", "1,,2", "2-3-4").forEach { assertNull(pageIndices(it,5)) }
    }
}
