package kr.ocrnote.ui.note

import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import org.junit.Assert.*
import org.junit.Test

class Task030Test {
    private fun tape(sheet: Sheet, id: String, from: Float, to: Float, y: Float = 20f) =
        Stroke(id = id, layerId = sheet.activeId, z = 0, tool = InkTool.TAPE, color = -1, width = 12f,
            points = InkPoints(listOf(InkPoint(from, y), InkPoint(to, y))))

    @Test fun touchingTapesOnOneLineFormOneGroup() {
        val base = Note().sheet(0)
        val sheet = base.copy(strokes = listOf(tape(base, "a", 10f, 60f), tape(base, "b", 64f, 120f),
            tape(base, "c", 300f, 340f), tape(base, "d", 10f, 60f, 90f)))
        assertEquals(setOf("a", "b"), sheet.tapeGroup(sheet.strokes.first { it.id == "b" }))
        assertEquals(setOf("c"), sheet.tapeGroup(sheet.strokes.first { it.id == "c" }))
        assertEquals(setOf("d"), sheet.tapeGroup(sheet.strokes.first { it.id == "d" }))
    }

    @Test fun resizingATextBoxKeepsTheLetterSize() {
        val box = Element(layerId = "l", z = 0, type = BlockType.TEXT, x = 40f, y = 40f, w = 300f, h = 60f,
            text = "글상자 크기를 바꾸어도 글자는 그대로", textScale = 1.5f)
        val drag = box.box.drag(2, -150f, -30f, 595f, 842f)
        assertTrue(drag.scale < 1f)
        val smaller = Picked(elements = listOf(box)).transform(drag, keepText = true).elements.single()
        assertEquals(1.5f, smaller.textScale, 0f)
        assertTrue(smaller.w < box.w)
        val together = Picked(elements = listOf(box)).transform(drag).elements.single()
        assertEquals(1.5f * drag.scale, together.textScale, .0001f)
    }

    @Test fun insertedPictureIsSmallAndCentredOnTheView() {
        val note = Note()
        val doc = Document(note, listOf(note.sheet(0)))
        val big = doc.insert(0, listOf(Content(path = "big", ratio = 1.5f, pixels = 4000)), .5f to .5f).first
        val e = big.sheets.first().elements.single()
        val page = big.sheets.first().page
        assertEquals(page.width * .4f, e.w, .01f)
        assertEquals(1.5f, e.w / e.h, .001f)
        assertEquals(page.width / 2, e.x + e.w / 2, .01f)
        assertEquals(page.height / 2, e.y + e.h / 2, .01f)
        val small = doc.insert(0, listOf(Content(path = "small", ratio = 1f, pixels = 100))).first.sheets.first().elements.single()
        assertEquals(50f, small.w, .01f)
    }
}
