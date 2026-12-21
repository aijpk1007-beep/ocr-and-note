package kr.ocrnote.core.note

/** What the S Pen side button does: [erases] while held on the paper, [opens] the menu on a short press. */
enum class PenButtonMode(val label: String, val erases: Boolean, val opens: Boolean) {
    BOTH("누른 채 쓰기 = 지우개, 짧게 누르기 = 메뉴", true, true),
    ERASE("지우개만", true, false),
    MENU("메뉴만", false, true),
    NONE("끄기", false, false)
}

/** A release after a longer press than this does nothing: the user meant to erase and gave up. */
const val PEN_SHORT_PRESS_MS = 350L

/** A button press reported this soon after the pen touched still turns that stroke into an eraser. */
const val PEN_LATE_BUTTON_MS = 200L

// Nothing happens on the press itself: the same press may be the start of erasing.
// Only the release of a short press that never touched the screen counts.
class PenButton {
    var held = false
        private set
    private var used = false
    private var since = 0L

    /** True exactly when a short press without contact is released. */
    fun update(down: Boolean, contact: Boolean, time: Long): Boolean {
        if (down && !held) {
            held = true
            used = false
            since = time
        }
        if (contact) used = true
        if (down || !held) return false
        held = false
        return !used && time - since <= PEN_SHORT_PRESS_MS
    }

    /** The current press already did something (or was cancelled); releasing it opens nothing. */
    fun use() {
        used = true
    }
}

fun panelPosition(center: Int, top: Int, bottom: Int, width: Int, height: Int,
                  panelWidth: Int, panelHeight: Int): Pair<Int, Int> {
    val x = (center - panelWidth / 2).coerceIn(0, (width - panelWidth).coerceAtLeast(0))
    val y = if (bottom + panelHeight <= height || height - bottom >= top) bottom else top - panelHeight
    return x to y.coerceIn(0, (height - panelHeight).coerceAtLeast(0))
}

/** Top-left of a round menu of [size] opened at the pen tip, kept fully on screen. */
fun roundMenuPosition(x: Int, y: Int, size: Int, gap: Int, width: Int, height: Int): Pair<Int, Int> {
    fun axis(p: Int, limit: Int): Int {
        val max = (limit - size).coerceAtLeast(0)
        val at = when {
            p + gap <= max -> p + gap
            p >= size + gap -> p - size - gap
            else -> p - size / 2
        }
        return at.coerceIn(0, max)
    }
    return axis(x, width) to axis(y, height)
}

/** Slider value 1..max tenths along an arc from [from] to [to] radians. */
fun arcValue(angle: Double, from: Double, to: Double, max: Int): Int =
    (1 + ((angle - from) / (to - from)).coerceIn(0.0, 1.0) * (max - 1)).let { Math.round(it).toInt() }
