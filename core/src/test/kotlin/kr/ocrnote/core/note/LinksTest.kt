package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LinksTest {
    @Test fun dropAndRotate() {
        val page = PaperBox(100f, 20f, 400f, 800f)
        val p = page.drop(Point(200f,420f))!!
        assertNull(page.drop(Point(99f,420f)))
        assertEquals(p, PaperBox(0f,0f,800f,1600f).drop(Point(200f,800f)))
        val area = Region.between(Point(1.2f,.75f),p)
        assertEquals(PixelBox(100,400,400,600),area.pixels(400,800))
        assertEquals("글",area.text(listOf(listOf(PdfBox("글",100f,400f,120f,420f))),400f,800f))
        val box = linkPlacement(Point(1f,1f),400f,800f,"",2f)
        assertTrue(box.x + box.w <= 400 && box.y + box.h <= 800)
    }
}
