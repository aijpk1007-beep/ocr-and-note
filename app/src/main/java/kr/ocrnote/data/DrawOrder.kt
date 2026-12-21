package kr.ocrnote.data

import kr.ocrnote.core.note.*

// Both the editor and the PDF draw markers below text and pens, but never
// move a marker across a picture. The last group also hosts the live pen.
internal data class DrawGroup(val markers: List<Stroke>, val pens: List<Stroke>, val texts: List<Element>, val picture: Element?)

internal fun Sheet.drawGroups(id: String, ink: List<Stroke> = strokes): List<DrawGroup> = buildList {
    val items = elements.filter { it.layerId == id }.sortedBy { it.z }
    val lines = ink.filter { it.layerId == id && it.tool != InkTool.TAPE }.sortedBy { it.z }
    var item = 0
    var line = 0
    while (true) {
        val start = item
        while (item < items.size && items[item].type == BlockType.TEXT) item++
        val picture = items.getOrNull(item)
        val first = line
        while (line < lines.size && (picture == null || lines[line].z < picture.z)) line++
        val (markers, pens) = lines.subList(first, line).partition { it.tool == InkTool.HIGHLIGHTER }
        add(DrawGroup(markers, pens, items.subList(start, item), picture))
        if (picture == null) break
        item++
    }
}

internal fun Sheet.tapes(hidden: Boolean = false) = strokes.filter { line ->
    line.tool == InkTool.TAPE && layers.any { it.id == line.layerId && (hidden || it.visible) }
}

// 같은 층의 같은 줄에서 닿은 가리개는 한 묶음이다. 저장 형식은 그대로 두고 그릴 때 계산한다.
internal fun Sheet.tapeGroup(tape: Stroke): Set<String> {
    val boxes = tapes().filter { it.layerId == tape.layerId && it.points.samples.isNotEmpty() }.map {
        val outline = it.points.tapeOutline(it.width)
        TapeBox(it.id, outline.minOf { p -> p.x }, outline.minOf { p -> p.y },
            outline.maxOf { p -> p.x }, outline.maxOf { p -> p.y })
    }
    return tapeGroup(boxes, tape.id)
}
