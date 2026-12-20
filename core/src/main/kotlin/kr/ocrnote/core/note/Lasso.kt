package kr.ocrnote.core.note

import kotlin.math.hypot

fun boundsOf(boxes: List<PaperBox>): PaperBox {
    val x = boxes.minOf { it.x }
    val y = boxes.minOf { it.y }
    return PaperBox(x, y, boxes.maxOf { it.x + it.w } - x, boxes.maxOf { it.y + it.h } - y)
}

fun inkBounds(points: List<InkPoint>, margin: Float = 0f): PaperBox {
    val x = points.minOf { it.x } - margin
    val y = points.minOf { it.y } - margin
    return PaperBox(x, y, points.maxOf { it.x } + margin - x, points.maxOf { it.y } + margin - y)
}

class Lasso(private val loop: List<InkPoint>) {
    private val bounds = if (loop.size >= 3) inkBounds(loop) else null

    fun contains(x: Float, y: Float): Boolean {
        val box = bounds ?: return false
        if (x !in box.x..box.x + box.w || y !in box.y..box.y + box.h || box.w * box.h == 0f) return false
        var inside = false
        var a = loop.last()
        for (b in loop) {
            val cross = (x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x)
            if (cross == 0f && x in minOf(a.x,b.x)..maxOf(a.x,b.x) && y in minOf(a.y,b.y)..maxOf(a.y,b.y)) return true
            if ((a.y > y) != (b.y > y) && (cross < 0) == (b.y > a.y)) inside = !inside
            a = b
        }
        return inside
    }

    fun selects(box: PaperBox) = contains(box.x + box.w / 2, box.y + box.h / 2)

    fun selects(ink: InkPoints): Boolean {
        val box = bounds ?: return false
        if (!ink.near(InkPoint(box.x, box.y), InkPoint(box.x + box.w, box.y + box.h), 0f)) return false
        return ink.samples.isNotEmpty() && ink.samples.count { contains(it.x, it.y) } * 2 >= ink.samples.size
    }
}

data class SelectionTransform(val dx: Float, val dy: Float, val scale: Float = 1f) {
    fun apply(box: PaperBox) = PaperBox(box.x * scale + dx, box.y * scale + dy, box.w * scale, box.h * scale)
    fun apply(ink: InkPoints) = ink.copy(samples = ink.samples.map {
        it.copy(x = it.x * scale + dx, y = it.y * scale + dy)
    })
}

fun PaperBox.corners() = listOf(InkPoint(x, y), InkPoint(x + w, y), InkPoint(x + w, y + h), InkPoint(x, y + h))

fun PaperBox.handle(point: InkPoint, radius: Float): Int? {
    val distances = corners().map { hypot(it.x - point.x, it.y - point.y) }
    val closest = distances.indices.minBy { distances[it] }
    return when {
        distances[closest] <= radius && distances[closest] < hypot(w, h) * .4f -> closest
        point.x in x - radius..x + w + radius && point.y in y - radius..y + h + radius -> -1
        else -> null
    }
}

// Project the drag onto the diagonal, keeping the opposite corner fixed.
fun PaperBox.drag(handle: Int, dx: Float, dy: Float, width: Float, height: Float): SelectionTransform {
    if (handle < 0) {
        val next = move(dx, dy, width, height)
        return SelectionTransform(next.x - x, next.y - y)
    }
    val anchor = corners()[(handle + 2) % 4]
    val vx = corners()[handle].x - anchor.x
    val vy = corners()[handle].y - anchor.y
    val ratio = 1f + (dx * vx + dy * vy) / (w * w + h * h).coerceAtLeast(.001f)
    val maxX = if (vx > 0) width - anchor.x else anchor.x
    val maxY = if (vy > 0) height - anchor.y else anchor.y
    val limit = minOf(maxX / w.coerceAtLeast(.001f), maxY / h.coerceAtLeast(.001f)).coerceAtLeast(1f)
    val scale = ratio.coerceIn(minOf(1f, 8f / maxOf(w, h)), limit)
    return SelectionTransform(anchor.x * (1 - scale), anchor.y * (1 - scale), scale)
}

fun PaperBox.paste(width: Float, height: Float): SelectionTransform {
    val scale = minOf(1f, width / w, height / h)
    val next = copy(w = w * scale, h = h * scale).move(16f, 16f, width, height)
    return SelectionTransform(next.x - x * scale, next.y - y * scale, scale)
}

fun pageIndices(input: String, count: Int): List<Int>? {
    val pages = sortedSetOf<Int>()
    for (part in input.split(',')) {
        val range = part.split('-')
        if (range.size > 2) return null
        val from = range.first().trim().toIntOrNull() ?: return null
        val to = range.last().trim().toIntOrNull() ?: return null
        if (from !in 1..count || to !in from..count) return null
        pages.addAll(from - 1 until to)
    }
    return pages.toList()
}

fun isElementTap(maxDistanceDp: Float, elapsedMillis: Long) =
    maxDistanceDp <= 8f && elapsedMillis in 0..300

fun PaperBox.elementHandle(point: InkPoint, scale: PageScale, density: Float): Int? {
    val radius = scale.points(24f * density)
    val corners = corners()
    return corners.indices.filter {
        kotlin.math.abs(point.x - corners[it].x) <= radius &&
            kotlin.math.abs(point.y - corners[it].y) <= radius
    }.minByOrNull { hypot(point.x - corners[it].x, point.y - corners[it].y) }
        ?: (-1).takeIf { containsPoint(point) }
}

fun PaperBox.containsPoint(point: InkPoint) = point.x in x..x + w && point.y in y..y + h

fun PaperBox.crop(box: PixelBox, width: Int, height: Int) = PaperBox(
    x + w * box.left / width, y + h * box.top / height,
    w * (box.right - box.left) / width, h * (box.bottom - box.top) / height,
)

fun PaperBox.textBelow(text: String) = PaperBox(x, y + h + 16f, w, textHeight(text, w))
