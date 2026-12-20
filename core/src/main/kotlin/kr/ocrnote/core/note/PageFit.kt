package kr.ocrnote.core.note

// Zoom is relative to the usable width of one pane, in dp.
data class PageFit(val width: Float, val wholeZoom: Float)

fun pageFit(width: Float, height: Float, pageWidth: Float, pageHeight: Float): PageFit {
    val shadow = 3f
    val available = (width - 2 * shadow).coerceAtLeast(1f)
    val vertical = height - 2 * shadow
    val zoom = if (minOf(vertical, pageWidth, pageHeight) <= 0f) 1f
        else minOf(1f, (vertical / pageHeight) * (pageWidth / available))
    return PageFit(available, zoom)
}
