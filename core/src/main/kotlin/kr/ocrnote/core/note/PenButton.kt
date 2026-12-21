package kr.ocrnote.core.note

enum class PenAction(val label: String) {
    MENU("둥근 메뉴"), ERASE("지우개 전환"), NONE("없음")
}

// Only a hover press opens anything, and it does so on the press itself: waiting for a
// long press or a double press would make the menu late. Contact owns the button until release.
class PenButton {
    private var held = false

    /** True exactly when the button goes down while the pen hovers. */
    fun update(down: Boolean, contact: Boolean): Boolean {
        if (contact) {
            held = down
            return false
        }
        if (held == down) return false
        held = down
        return down
    }

    fun reset() {
        held = false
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
