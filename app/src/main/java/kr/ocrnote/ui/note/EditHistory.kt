package kr.ocrnote.ui.note

import androidx.compose.runtime.mutableStateListOf
import kr.ocrnote.data.Element
import kr.ocrnote.data.Sheet
import kr.ocrnote.data.Stroke

// Keep only the changed vectors or bounds. A later title or text edit must survive undo.
internal sealed class Edit(val pageId: String, val layerId: String) {
    abstract fun apply(sheet: Sheet, undo: Boolean): Sheet

    class Ink(page: String, layer: String, private val removed: List<Stroke>, private val added: List<Stroke>) :
        Edit(page, layer) {
        override fun apply(sheet: Sheet, undo: Boolean): Sheet {
            val ids = (if (undo) added else removed).mapTo(hashSetOf()) { it.id }
            return sheet.copy(strokes = (sheet.strokes.filterNot { it.id in ids } +
                if (undo) removed else added).sortedBy { it.z })
        }
    }

    class Move(page: String, val before: Element, val after: Element) : Edit(page, before.layerId) {
        override fun apply(sheet: Sheet, undo: Boolean): Sheet {
            val target = if (undo) before else after
            return sheet.copy(elements = sheet.elements.map {
                if (it.id != target.id) it else it.copy(x = target.x, y = target.y, w = target.w,
                    h = if (it.text == target.text) target.h else kr.ocrnote.core.note.textHeight(it.text, target.w))
            })
        }
    }
}

internal class EditHistory {
    private val past = mutableStateListOf<Edit>()
    private val future = mutableStateListOf<Edit>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(edit: Edit) {
        future.clear()
        if (past.size == 50) past.removeAt(0)
        past.add(edit)
    }

    fun forget(matches: (Edit) -> Boolean) {
        past.removeAll(matches)
        future.removeAll(matches)
    }

    fun take(undo: Boolean): Edit? {
        val source = if (undo) past else future
        if (source.isEmpty()) return null
        return source.removeAt(source.lastIndex).also { (if (undo) future else past).add(it) }
    }
}
