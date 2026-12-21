package kr.ocrnote.core.note

// 화면 가장자리와 쪽 사이의 여백(dp). 그림자가 보일 만큼만 둔다.
const val PAGE_GUTTER = 4f

// "이 기기 화면에 맞춤" 종이의 세로 방향 높이(쪽 좌표). 너비는 A4와 같아 줄 간격(mm)이 그대로다.
fun screenPaperHeight(screenWidth: Int, screenHeight: Int): Float {
    val short = minOf(screenWidth, screenHeight)
    if (short <= 0) return PAGE_HEIGHT
    return PAGE_WIDTH * maxOf(screenWidth, screenHeight) / short
}

// 두 손가락으로 짧게 두 번 톡 치기. 끌거나 벌리거나 펜이 닿은 접촉은 호출하는 쪽에서 moved로 알린다.
class TwoFingerTaps(private val tapTime: Long = 300, private val interval: Long = 400) {
    private var last: Long? = null

    // 손가락을 모두 뗄 때마다 부른다. 두 번째 톡이면 true.
    fun finished(down: Long, up: Long, fingers: Int, moved: Boolean): Boolean {
        if (fingers != 2 || moved || up - down > tapTime) {
            last = null
            return false
        }
        val previous = last
        val double = previous != null && down - previous <= interval
        last = if (double) null else up
        return double
    }
}

// Zoom is relative to the usable width of one pane, in dp.
data class PageFit(val width: Float, val wholeZoom: Float)

fun pageFit(width: Float, height: Float, pageWidth: Float, pageHeight: Float): PageFit {
    val shadow = PAGE_GUTTER
    val available = (width - 2 * shadow).coerceAtLeast(1f)
    val vertical = height - 2 * shadow
    val zoom = if (minOf(vertical, pageWidth, pageHeight) <= 0f) 1f
        else minOf(1f, (vertical / pageHeight) * (pageWidth / available))
    return PageFit(available, zoom)
}
