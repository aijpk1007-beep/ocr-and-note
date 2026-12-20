package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PaperLayoutTest {
    @Test fun fillGap() {
        val boxes = listOf(PaperBox(20f, 710f, 120f, 80f), PaperBox(48f, 48f, 200f, 60f))
        assertEquals(124f, availableTop(boxes, LINE))
        assertEquals(806f, availableTop(boxes, 600f))
    }
    @Test fun bounds() {
        val box = PaperBox(10f, 20f, 100f, 200f)
        assertEquals(PaperBox(0f, 100f, 100f, 200f), box.move(-30f, 500f, 300f, 300f))
        assertEquals(PaperBox(10f, 20f, 140f, 280f), box.resize(200f, null, 300f, 300f))
        assertEquals(56f, box.resize(-10f, "다섯글자다", 300f, 300f).h)
    }
    @Test fun roundTrip() {
        val scale = PageScale(2.75f)
        assertEquals(123f, scale.points(scale.screen(123f)))
        assertEquals(84f, textHeight("가나다\n라", 40f))
    }

    @Test fun splitWithoutLoss() {
        val source = "첫 문단\r\n" + "가😀".repeat(4000) + "\n".repeat(55)
        val parts = layoutPaper(listOf(Content(source)))
        assertEquals(source, parts.joinToString("") { it.content.text })
        assertEquals("첫 문단\r\n", parts.first().content.text)
        assertTrue(parts.all { it.y + it.h <= 794 && !it.content.text.last().isHighSurrogate() })
    }

    @Test fun imageAndOverflow() {
        val parts = layoutPaper(listOf(Content(path = "a", ratio = .25f), Content("끝")), 100f)
        assertEquals(listOf(1, 2), parts.map { it.page })
        assertEquals(.25f, parts.first().w / parts.first().h)
    }
}
