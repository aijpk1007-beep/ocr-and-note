package kr.ocrnote.ui.note

import kr.ocrnote.core.note.InkPoint
import kr.ocrnote.core.note.InkPoints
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
}
