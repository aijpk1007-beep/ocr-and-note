package kr.ocrnote.ui.note

import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import org.junit.Assert.*
import org.junit.Test

class EditHistoryTest {
    @Test fun fiftyStepsAndBranchAfterUndo() {
        val history = EditHistory()
        val sheet = Note().sheet(0)
        fun step(z: Int) = Edit.Ink(sheet.page.id, sheet.activeId, emptyList(), listOf(
            Stroke(layerId = sheet.activeId, z = z, tool = InkTool.PEN, color = -1, width = 2f,
                points = InkPoints(listOf(InkPoint(1f, 1f))))
        ))
        var current = sheet
        repeat(51) {
            val edit = step(it)
            history.record(edit)
            current = edit.apply(current, false)
        }
        repeat(50) { current = history.take(true)!!.apply(current, true) }
        assertFalse(history.canUndo)
        assertEquals(0, current.strokes.single().z)
        current = history.take(false)!!.apply(current, false)
        assertEquals(listOf(0, 1), current.strokes.map { it.z })
        history.record(step(2))
        assertFalse(history.canRedo)
    }

    @Test fun pickCurrentLayerOnlyAndPreserveTextAfterRedo() {
        val base = Note().sheet(0)
        val other = Layer(pageId = base.page.id, position = 1)
        val image = Element(layerId = base.activeId, z = 0, type = BlockType.IMAGE,
            x = 25f, y = 20f, w = 40f, h = 50f, imagePath = "note-images/test")
        val label = image.copy(id = "label", z = 1, type = BlockType.TEXT, text = "기록", imagePath = null)
        val sheet = base.copy(layers = base.layers + other,
            elements = listOf(image, label, image.copy(id = "other", layerId = other.id)))
        val loop = PaperBox(0f, 0f, 100f, 100f).corners()
        assertNull(sheet.copy(layers = listOf(sheet.layer.copy(visible = false))).pick(loop))
        val picked = sheet.pick(loop)!!.items
        assertEquals(listOf(image, label), picked.elements)
        val duplicate = picked.transfer(sheet, other.id, true)
        assertTrue(duplicate.ids.intersect(picked.ids).isEmpty())
        assertEquals(listOf(1, 2), duplicate.elements.map { it.z })
        val paste = Edit.Group(sheet.page.id, other.id, Picked(), duplicate, other.id)
        val pasted = paste.apply(sheet, false)
        val changed = pasted.copy(elements = pasted.elements.map {
            if (it.id == duplicate.elements.last().id) it.copy(text = "수정") else it
        })
        val undo = paste.apply(changed, true)
        assertEquals(sheet.elements.toSet(), undo.elements.toSet())
        assertEquals(changed, paste.apply(undo, false))
    }
}
