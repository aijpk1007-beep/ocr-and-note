package kr.ocrnote.ui.note

import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import java.util.UUID

internal val Element.box get() = PaperBox(x, y, w, h)

internal data class Picked(val strokes: List<Stroke> = emptyList(), val elements: List<Element> = emptyList()) {
    val empty get() = strokes.isEmpty() && elements.isEmpty()
    val bounds by lazy { boundsOf(elements.map { it.box } + strokes.map { inkBounds(it.points.samples, it.width / 2) }) }
    val ids by lazy { (strokes.map { it.id } + elements.map { it.id }).toSet() }

    // keepText: 글상자 모서리를 끌 때는 상자 크기만 바꾸고 글자 크기는 그대로 둔다(줄바꿈만 다시 한다).
    fun transform(change: SelectionTransform, keepText: Boolean = false) = Picked(
        strokes.map { it.copy(points = change.apply(it.points), width = it.width * change.scale) },
        elements.map {
            val box = change.apply(it.box)
            if (it.type == BlockType.TEXT && keepText) {
                val wrapped = Formatting.read(it.formatting, it.text.length).height(it.text, box.w / it.textScale) * it.textScale
                it.copy(x = box.x, y = box.y, w = box.w, h = maxOf(box.h, wrapped))
            } else it.copy(x = box.x, y = box.y, w = box.w, h = box.h,
                textScale = if (it.type == BlockType.TEXT) it.textScale * change.scale else it.textScale)
        },
    )

    fun transfer(sheet: Sheet, layer: String, duplicate: Boolean): Picked {
        val start = sheet.nextZ(layer)
        val order = (strokes.map { it.z } + elements.map { it.z }).distinct().sorted().withIndex()
            .associate { it.value to start + it.index }
        fun id(original: String) = if (duplicate) UUID.randomUUID().toString() else original
        return Picked(
            strokes.map { it.copy(id = id(it.id), layerId = layer, z = order.getValue(it.z)) },
            elements.map { it.copy(id = id(it.id), layerId = layer, z = order.getValue(it.z)) },
        )
    }
}

internal data class LassoSelection(val pageId: String, val layerId: String, val items: Picked)

internal fun Sheet.pick(loop: List<InkPoint>): LassoSelection? {
    if (!layer.visible) return null
    val lasso = Lasso(loop)
    val items = Picked(strokes.filter { it.layerId == activeId && it.tool != kr.ocrnote.data.InkTool.TAPE && lasso.selects(it.points) },
        elements.filter { it.layerId == activeId && lasso.selects(it.box) })
    return if (items.empty) null else LassoSelection(page.id, activeId, items)
}

internal fun Sheet.replacePicked(source: Picked, target: Picked): Sheet {
    val current = elements.associateBy { it.id }
    val restored = target.elements.map { old ->
        val latest = current[old.id]
        if (latest == null || latest.text == old.text && latest.formatting == old.formatting) old
        else old.withFormatting(latest.text, Formatting.read(latest.formatting, latest.text.length))
    }
    return copy(
        elements = (elements.filterNot { it.id in source.ids } + restored).sortedBy { it.z },
        strokes = (strokes.filterNot { it.id in source.ids } + target.strokes).sortedBy { it.z },
    )
}
