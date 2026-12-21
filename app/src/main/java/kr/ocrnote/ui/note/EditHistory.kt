package kr.ocrnote.ui.note

import kr.ocrnote.core.note.height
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

    class Group(page: String, layer: String, before: Picked, after: Picked, val destination: String) :
        Edit(page, layer) {
        var before = before
            private set
        var after = after
            private set

        override fun apply(sheet: Sheet, undo: Boolean): Sheet {
            val source = if (undo) after else before
            val target = if (undo) before else after
            // Redoing a paste must also restore text typed since the paste.
            if (target.empty && source.elements.isNotEmpty()) {
                val latest = source.copy(elements = sheet.elements.filter { it.id in source.ids })
                if (undo) after = latest else before = latest
            }
            return sheet.replacePicked(source, target)
        }

        fun keeps(path: String) = before.elements.any { it.imagePath == path } || after.elements.any { it.imagePath == path }
    }

    class Move(page: String, val before: Element, val after: Element) : Edit(page, before.layerId) {
        override fun apply(sheet: Sheet, undo: Boolean): Sheet {
            val target = if (undo) before else after
            return sheet.copy(elements = sheet.elements.map {
                if (it.id != target.id) it else it.copy(x = target.x, y = target.y, w = target.w,
                    h = if (it.text == target.text && it.formatting == target.formatting) target.h
                    else kr.ocrnote.core.note.Formatting.read(it.formatting, it.text.length)
                        .height(it.text, target.w / target.textScale) * target.textScale)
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

    fun keeps(path: String) = (past.toList().asSequence() + future.toList().asSequence()).any { it is Edit.Group && it.keeps(path) }

    fun peek(undo: Boolean) = (if (undo) past else future).lastOrNull()

    fun take(undo: Boolean): Edit? {
        val source = if (undo) past else future
        if (source.isEmpty()) return null
        return source.removeAt(source.lastIndex).also { (if (undo) future else past).add(it) }
    }
}
