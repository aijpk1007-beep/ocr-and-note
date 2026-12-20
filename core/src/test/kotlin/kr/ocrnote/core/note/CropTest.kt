package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CropTest {
    @Test fun rotatedAndLetterboxed() {
        val view = CropView(800, 400, 300, 400, 90)
        assertEquals(Point(200f, 50f), view.screen(100, 100))
        val start = view.original(250f, 0f)
        val box = view.drag(view.full, Grip.TL, start, view.original(200f, 50f), 10f)
        assertEquals(PixelBox(100, 100, 800, 400), box)
        for (angle in listOf(0, 90, 180, 270)) {
            val fit = CropView(800, 400, 400, 400, angle)
            val p = fit.screen(200, 300)
            assertEquals(Point(200f, 300f), fit.original(p.x, p.y))
        }
    }

    @Test fun minimumAndBounds() {
        val view = CropView(800, 400, 400, 200)
        val zero = Point(0f, 0f)
        val outside = Point(-900f, -500f)
        val small = view.drag(view.full, Grip.BR, zero, outside, 20f)
        assertEquals(PixelBox(0, 0, 40, 40), small)
        assertEquals(Grip.MOVE, view.grip(small, Point(17f, 18f), 22f))
        assertEquals(Grip.BR, view.grip(small, Point(39f, 39f), 22f))
        assertEquals(null, view.grip(small, Point(-1f, 20f), 22f))
        assertEquals(PixelBox(760, 360, 800, 400), view.drag(small, Grip.MOVE, outside, zero, 20f))
        assertEquals(view.full, view.drag(view.full, Grip.TL, zero, outside, 20f))
    }
}
