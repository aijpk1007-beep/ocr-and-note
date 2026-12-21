package kr.ocrnote.core.note

enum class Face(val label: String, val asset: String) {
    GOTHIC("고딕", "fonts/NanumGothic-Regular.ttf"),
    MYEONGJO("명조", "fonts/NanumMyeongjo-Regular.ttf"),
    PEN("손글씨", "fonts/NanumPenScript-Regular.ttf")
}

data class Letter(
    val size: Int = 20, val face: Face = Face.GOTHIC, val ink: Int? = null, val highlight: Int? = null,
    val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false,
    val strike: Boolean = false, val align: Int = 0, val spacing: Int = 140
)
data class StyledRange(val start: Int, val end: Int, val style: Letter)
data class Formatting(val runs: List<StyledRange> = emptyList(), val fill: Int? = null, val border: Int? = null) {
    fun at(i: Int): Letter {
        val index = runs.binarySearch { if (it.end <= i) -1 else if (it.start > i) 1 else 0 }
        return runs.getOrNull(index)?.style ?: Letter()
    }

    // The offsets are UTF-16 indices, like Compose selections. Only non-default ranges are stored.
    private fun normalized(parts: List<StyledRange>): Formatting {
        val result = mutableListOf<StyledRange>()
        for (part in parts) {
            if (part.start >= part.end || part.style == Letter()) continue
            val last = result.lastOrNull()
            if (last?.end == part.start && last.style == part.style)
                result[result.lastIndex] = last.copy(end = part.end)
            else result.add(part)
        }
        return copy(runs = result)
    }

    fun apply(start: Int, end: Int, change: (Letter) -> Letter): Formatting {
        if (end <= start) return this
        val cuts = (runs.flatMap { listOf(it.start, it.end) } + listOf(start, end)).toSortedSet()
        return normalized(cuts.zipWithNext { a, b ->
            val style = at(a)
            StyledRange(a, b, if (a in start until end) change(style) else style)
        })
    }

    fun replace(start: Int, end: Int, length: Int, style: Letter): Formatting {
        val delta = start + length - end
        return normalized(buildList {
            for (r in runs) if (r.start < start) add(r.copy(end = minOf(start, r.end)))
            add(StyledRange(start, start + length, style))
            for (r in runs) if (r.end > end) add(r.copy(start = maxOf(end, r.start) + delta, end = r.end + delta))
        })
    }

    fun edited(old: String, new: String, cursor: Int, typing: Letter?): Formatting {
        if (old == new) return this
        val start = minOf(cursor, old.commonPrefixWith(new).length)
        val tail = minOf(old.length - start, new.length - start, old.commonSuffixWith(new).length)
        val end = old.length - tail
        return replace(start, end, new.length - tail - start,
            typing ?: at(if (end > start || start == 0 || old[start - 1] == '\n') start else start - 1))
    }

    fun encode(): String? {
        if (this == Formatting()) return null
        return buildString {
            append("1,$fill,$border")
            for ((a, b, s) in runs) with(s) {
                append(";$a,$b,$size,${face.ordinal},$ink,$highlight,$bold,$italic,$underline,$strike,$align,$spacing")
            }
        }
    }

    companion object {
        fun read(raw: String?, length: Int): Formatting {
            if (raw == null) return Formatting()
            return runCatching {
                val rows = raw.split(';')
                val header = rows.first().split(',')
                require(header[0] == "1")
                var previous = 0
                val runs = rows.drop(1).map {
                    val v = it.split(',')
                    val a = v[0].toInt()
                    val b = v[1].toInt()
                    require(a >= previous && b > a && b <= length)
                    previous = b
                    StyledRange(a, b, Letter(v[2].toInt().coerceIn(6, 144), Face.entries[v[3].toInt()],
                        v[4].toIntOrNull(), v[5].toIntOrNull(), v[6].toBoolean(), v[7].toBoolean(),
                        v[8].toBoolean(), v[9].toBoolean(), v[10].toInt().coerceIn(0, 2), v[11].toInt().coerceIn(100, 250)))
                }
                Formatting(runs, header[1].toIntOrNull(), header[2].toIntOrNull())
            }.getOrDefault(Formatting())
        }
    }
}

fun paragraphBounds(text: String, start: Int, end: Int): Pair<Int, Int> =
    text.lastIndexOf('\n', start - 1) + 1 to
        text.indexOf('\n', maxOf(start, end - 1)).let { if (it < 0) text.length else it + 1 }

fun listParagraphs(text: String, format: Formatting, start: Int, end: Int, numbered: Boolean): Pair<String, Formatting> {
    val (a, b) = paragraphBounds(text, start, end)
    val starts = listOf(a) + (a until b - 1).filter { text[it] == '\n' }.map { it + 1 }
    val marker = Regex("""^(• |\d+\. )""")
    val existing = starts.map { marker.find(text.substring(it, minOf(it + 16, text.length)))?.value.orEmpty() }
    val remove = existing.all { it.isNotEmpty() && it.startsWith("•") != numbered }
    val result = StringBuilder(text)
    var updated = format
    for (i in starts.indices.reversed()) {
        val pos = starts[i]
        val prefix = if (remove) "" else if (numbered) "${i + 1}. " else "• "
        result.replace(pos, pos + existing[i].length, prefix)
        updated = updated.replace(pos, pos + existing[i].length, prefix.length, format.at(pos))
    }
    return result.toString() to updated
}

fun Formatting.paragraphs(text: String, visit: (Int, Int, Letter, Float) -> Unit) {
    var start = 0
    var index = 0
    while (start < text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it + 1 }
        val first = at(start)
        var largest = first.size
        var pos = start
        while (index < runs.size && runs[index].start < end) {
            val run = runs[index]
            if (run.start > pos) largest = maxOf(largest, 20)
            largest = maxOf(largest, run.style.size)
            pos = run.end
            if (pos > end) break
            index++
        }
        if (pos < end && text[pos] != '\n') largest = maxOf(largest, 20)
        visit(start, end, first, largest * first.spacing / 100f)
        start = end
    }
}

fun Formatting.height(text: String, width: Float): Float {
    if (runs.isEmpty()) return textHeight(text, width)
    var total = if (text.endsWith('\n')) LINE else 0f
    paragraphs(text) { a, b, _, line ->
        var used = 0f
        total += line
        for (i in a until b) {
            if (text[i] == '\n' || text[i].isLowSurrogate()) continue
            val advance = at(i).size.toFloat()
            if (used > 0 && used + advance > width) {
                used = 0f
                total += line
            }
            used += advance
        }
    }
    return total
}
