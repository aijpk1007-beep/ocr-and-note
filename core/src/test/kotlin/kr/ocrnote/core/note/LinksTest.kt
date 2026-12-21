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

class ThreadTest {
    @Test fun routes() {
        val view = PaperBox(0f,0f,100f,120f)
        assertEquals(view,PaperBox(-5f,-20f,130f,380f).clipTo(view))
        assertEquals(PaperBox(20f,120f,40f,0f),PaperBox(20f,200f,40f,20f).clipTo(view))
        val box = PaperBox(10f,20f,40f,60f)
        val chip = Point(200f,150f)
        val tick = Point(90f,40f)
        fun path(horizontal: Boolean, source: PaperBox? = box) =
            threadPath(source,tick,chip,horizontal,5f,100f)
        assertEquals(Point(50f,50f),path(true).single().start)
        assertEquals(Point(30f,80f),path(false).first().start)
        assertEquals(Point(5f,100f),path(false).last().start)
        for (h in listOf(true,false)) {
            assertEquals(tick,path(h,null).first().start)
            assertEquals(chip,path(h).last().end)
        }
    }

    @Test fun ticks() {
        assertEquals(listOf(listOf(0,1),listOf(50),listOf(99)),railGroups(listOf(99,0,1,50),100,200f,44f))
        assertEquals(Point(0f,80f),linkScroll(Point(5f,90f),2f,100,200))
        assertEquals(PaperBox(10f,40f,50f,100f),Region(0f,.25f,.5f,.75f).inPage(PaperBox(10f,-10f,100f,200f)))
        assertEquals(listOf(22f,100f,178f),(0..2).map { railPosition(it,3,200f,44f) })
        assertEquals(10f,railPosition(0,1,20f,44f))
    }

    @Test fun suggestions() {
        val p = Point(.2f,.3f)
        val key = suggestionKey("a","b",null,p)
        assertEquals(key,suggestionKey("a","b",null,Point(.21f,.31f)))
        assertNotEquals(key,suggestionKey("a","c",null,p))
        assertTrue(suggestLink("중대 명백설","중대명백설",false))
        assertFalse(suggestLink("행정","민법",false))
        assertTrue(suggestLink(null,"",false))
        assertFalse(suggestLink(null,"",true))
        assertFalse(suggestLink("행정","행정",true))
    }
}

class LinkPickingTest {
    private val rows = listOf(
        listOf(PdfBox("가나다.", 0f, 0f, 100f, 10f), PdfBox("라마바", 100f, 0f, 200f, 10f)),
        listOf(PdfBox("사아자.", 0f, 20f, 100f, 30f), PdfBox("차카타", 100f, 20f, 200f, 30f)))

    @Test fun sentenceSpansLines() {
        val r = sentenceRegion(rows, 200f, 100f, Point(.6f, .05f))!!
        assertEquals(0f, r.left, 0f)
        assertEquals(1f, r.right, 1e-6f)
        assertEquals(.3f, r.bottom, 1e-6f)
    }

    @Test fun firstSentenceStopsAtPeriod() {
        val r = sentenceRegion(rows, 200f, 100f, Point(.2f, .05f))!!
        assertEquals(.5f, r.right, 1e-6f)
        assertEquals(.1f, r.bottom, 1e-6f)
    }

    @Test fun pictureHasNoSentence() {
        assertNull(sentenceRegion(rows, 200f, 100f, Point(.5f, .9f)))
        assertNull(sentenceRegion(emptyList(), 200f, 100f, Point(.5f, .5f)))
    }

    @Test fun unionAndBadges() {
        assertEquals(Region(0f, 0f, 1f, 1f), Region(0f, 0f, .5f, .5f).union(Region(.2f, .2f, 1f, 1f)))
        assertEquals("①", badgeLabel(1))
        assertEquals("(21)", badgeLabel(21))
        val numbers = badgeNumbers(listOf(Triple("b", 2, .1f), Triple("a", 1, .9f), Triple("c", 1, .2f)))
        assertEquals(mapOf("c" to 1, "a" to 2, "b" to 3), numbers)
    }
}
