package kr.ocrnote.core.note

const val PAGE_WIDTH = 595f
const val PAGE_HEIGHT = 842f
const val MARGIN = 48f
const val LINE = 28f
private const val INNER = PAGE_WIDTH - 2 * MARGIN
private const val BODY = PAGE_HEIGHT - 2 * MARGIN

data class PageScale(val pixelsPerPoint: Float) {
    fun screen(pt: Float) = pt * pixelsPerPoint
    fun points(px: Float) = px / pixelsPerPoint
}

// pixels: 그림 원본의 가로 픽셀(모르면 0). 작은 그림을 억지로 키우지 않는 데 쓴다.
data class Content(val text: String = "", val path: String? = null, val ratio: Float = 4f / 3, val pixels: Int = 0)

// 그림을 처음 넣을 때 쪽 너비의 40%까지만 쓴다. 픽셀 하나를 0.5pt(약 144dpi)로 보고, 원래 작은 그림은 그대로 둔다.
const val PICTURE_SHARE = .4f
const val POINTS_PER_PIXEL = .5f

fun pictureSize(ratio: Float, pixels: Int, pageWidth: Float, pageHeight: Float): Pair<Float, Float> {
    val shape = ratio.takeIf { it.isFinite() && it > 0 } ?: (4f / 3)
    var w = pageWidth * PICTURE_SHARE
    if (pixels > 0) w = minOf(w, pixels * POINTS_PER_PIXEL)
    w = minOf(w, pageHeight * PICTURE_SHARE * shape).coerceAtLeast(1f)
    return w to w / shape
}

// 보이는 화면의 가운데(쪽 안 비율)에 그림을 놓되 쪽 밖으로 나가지 않게 한다.
fun centeredBox(w: Float, h: Float, pageWidth: Float, pageHeight: Float, fx: Float = .5f, fy: Float = .5f) =
    PaperBox((fx.coerceIn(0f, 1f) * pageWidth - w / 2).coerceIn(0f, maxOf(0f, pageWidth - w)),
        (fy.coerceIn(0f, 1f) * pageHeight - h / 2).coerceIn(0f, maxOf(0f, pageHeight - h)), w, h)
data class Placement(val page: Int, val y: Float, val w: Float, val h: Float, val content: Content)

// 한글 전각 기준으로 보수적으로 추정한다. UTF-16 서로게이트 쌍은 분리하지 않는다.
private fun columns(width: Float) = (width / 20).toInt().coerceAtLeast(1)
fun textHeight(text: String, width: Float): Float {
    val count = columns(width)
    return LINE * text.lineSequence().sumOf {
        val length = it.codePointCount(0, it.length)
        maxOf(1, (length + count - 1) / count)
    }
}

private fun paragraphs(text: String): Sequence<String> = sequence {
    val limit = (BODY / LINE).toInt()
    var start = 0
    var rows = 1
    var column = 0
    var boundary = 0
    var i = 0
    while (i < text.length) {
        val newline = text[i] == '\n' || text[i] == '\r'
        if (newline || column == columns(INNER)) {
            if (++rows > limit) {
                start = (if (boundary > start) boundary else i).also { yield(text.substring(start, it)) }
                i = start
                rows = 1
                column = 0
                continue
            }
            column = 0
        }
        if (newline) {
            if (text.startsWith("\r\n", i)) i++
            boundary = ++i
        } else {
            column++
            i += Character.charCount(text.codePointAt(i))
        }
    }
    yield(text.substring(start))
}

fun layoutPaper(items: List<Content>, top: Float = MARGIN): List<Placement> = buildList {
    var page = 0
    var y = top
    fun place(item: Content, width: Float, height: Float) {
        if (y + height > PAGE_HEIGHT - MARGIN) {
            page++
            y = MARGIN
        }
        add(Placement(page, y, width, height, item))
        y += height + 16
    }
    for (item in items) {
        if (item.path != null) {
            val (w, h) = pictureSize(item.ratio, item.pixels, PAGE_WIDTH, PAGE_HEIGHT)
            place(item, w, h)
        } else for (part in paragraphs(item.text)) {
            place(item.copy(text = part), INNER, textHeight(part, INNER))
        }
    }
}

data class PaperBox(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun move(dx: Float, dy: Float, width: Float, height: Float) = copy(
        x = (x + dx).coerceIn(0f, maxOf(0f, width - w)),
        y = (y + dy).coerceIn(0f, maxOf(0f, height - h)),
    )

    // 그림은 원래 비율로, 글상자는 새 폭에서 필요한 줄 수로 높이를 정한다.
    fun resize(dx: Float, text: String?, width: Float, height: Float): PaperBox {
        val limit = if (text == null) minOf(width - x, (height - y) * w / h) else width - x
        val next = (w + dx).coerceIn(minOf(72f, limit), limit)
        return copy(w = next, h = if (text == null) h * next / w else textHeight(text, next))
    }
}

// 아래쪽에 공간이 부족하면 옮긴 요소 사이의 빈 곳도 찾는다.
fun availableTop(boxes: List<PaperBox>, needed: Float): Float {
    val bottom = boxes.maxOfOrNull { it.y + it.h + 16 } ?: MARGIN
    if (bottom + needed <= PAGE_HEIGHT - MARGIN) return maxOf(bottom, MARGIN)
    var y = MARGIN
    for (box in boxes.sortedBy { it.y }) {
        if (y + needed + 16 <= box.y) break
        y = maxOf(y, box.y + box.h + 16)
    }
    return y
}
