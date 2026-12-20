package kr.ocrnote.core.note

import kotlin.math.ceil

data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun pixels(width: Int, height: Int) = PixelBox(
        (left * width).toInt(), (top * height).toInt(),
        ceil(right * width).toInt(), ceil(bottom * height).toInt())

    fun contains(p: Point) = p.x in left..right && p.y in top..bottom

    fun text(rows: List<List<PdfBox>>, width: Float, height: Float) = rows.map { row ->
        row.filter { contains(Point((it.left + it.right) / (2 * width), (it.top + it.bottom) / (2 * height))) }
            .joinToString("") { it.text }
    }.filter { it.isNotBlank() }.joinToString("\n")

    companion object {
        fun between(a: Point, b: Point) = Region(
            minOf(a.x,b.x).coerceIn(0f,1f), minOf(a.y,b.y).coerceIn(0f,1f),
            maxOf(a.x,b.x).coerceIn(0f,1f), maxOf(a.y,b.y).coerceIn(0f,1f))
    }
}

fun PaperBox.drop(p: Point): Point? {
    if (w <= 0 || h <= 0) return null
    val u = (p.x - x) / w
    val v = (p.y - y) / h
    return if (u in 0f..1f && v in 0f..1f) Point(u,v) else null
}

fun linkPlacement(at: Point, width: Float, height: Float, text: String, ratio: Float?): PaperBox {
    val w = minOf(width * .72f, 380f)
    val h = (if (ratio == null) textHeight(text, w) else w / ratio).coerceAtMost(height * .8f)
    return PaperBox((at.x * width).coerceIn(0f,width-w),
        (at.y * height).coerceIn(0f,(height-h-42f).coerceAtLeast(0f)), w, h)
}

data class ThreadCurve(val start: Point, val first: Point, val second: Point, val end: Point)

fun railPosition(index: Int, count: Int, height: Float, touch: Float): Float {
    val inset = minOf(height, touch) / 2
    return if (count <= 1) height / 2 else inset + (height - inset * 2) * index / (count - 1)
}

// All coordinates are in the same viewport. Off-page links use the tick instead of the page.
fun threadPath(source: PaperBox?, tick: Point, chip: Point, horizontal: Boolean, gutter: Float,
               divider: Float): List<ThreadCurve> {
    val start = when {
        source == null -> tick
        horizontal -> Point(source.x + source.w, source.y + source.h / 2)
        else -> Point(source.x + source.w / 2, source.y + source.h)
    }
    if (horizontal) {
        val mid = (start.x + chip.x) / 2
        return listOf(ThreadCurve(start, Point(mid,start.y), Point(mid,chip.y), chip))
    }
    val bend = Point(gutter,divider)
    return listOf(
        ThreadCurve(start, Point(start.x,divider), bend, bend),
        ThreadCurve(bend, Point(gutter,chip.y), Point(gutter,chip.y), chip)
    )
}

fun suggestionKey(source: String, destination: String, element: String?, at: Point): String =
    "$source/$destination/" + (element ?: "ink/${(at.x*6).toInt()}/${(at.y*10).toInt()}")

fun suggestLink(text: String?, pageText: String, dismissed: Boolean): Boolean {
    if (dismissed) return false
    if (text == null) return true // handwriting
    fun normalize(value: String) = value.filter { it.isLetterOrDigit() }.lowercase()
    val query = normalize(text)
    if (query.length < 2) return false
    val page = normalize(pageText)
    return query in page || text.split(Regex("\\s+")).map(::normalize).any { it.length >= 3 && it in page }
}

fun Region.inPage(page: PaperBox) = PaperBox(page.x + left*page.w, page.y + top*page.h,
    (right-left)*page.w, (bottom-top)*page.h)

fun linkScroll(at: Point, scale: Float, width: Int, height: Int) =
    Point((at.x * scale - width * .2f).coerceAtLeast(0f), at.y * scale - height * .5f)

// Distribute touch targets between ticks, grouping pages only where they cannot fit.
fun railGroups(indices: Collection<Int>, count: Int, height: Float, touch: Float): List<List<Int>> {
    val groups = mutableListOf<MutableList<Int>>()
    for (i in indices.sorted()) {
        val previous = groups.lastOrNull()
        if (previous == null || railPosition(i,count,height,touch) -
            railPosition(previous.first(),count,height,touch) >= touch) groups.add(mutableListOf(i))
        else previous.add(i)
    }
    return groups
}

// Keep the endpoint in the textbook pane even for page-wide links while zoomed in.
fun PaperBox.clipTo(view: PaperBox): PaperBox {
    val left = x.coerceIn(view.x,view.x+view.w)
    val top = y.coerceIn(view.y,view.y+view.h)
    return PaperBox(left,top,(x+w).coerceIn(left,view.x+view.w)-left,
        (y+h).coerceIn(top,view.y+view.h)-top)
}
