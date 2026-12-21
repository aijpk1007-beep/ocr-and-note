package kr.ocrnote.core.note

enum class PenAction(val label: String) {
    ERASE("지우개"), MENU("빠른 메뉴"), LASSO("올가미"), MARK("형광펜"), NONE("없음")
}

enum class PenPress { SINGLE, LONG, DOUBLE }

// Only hover presses can become shortcuts. Contact owns the button until release.
class PenButton {
    private var held = false
    private var start: Long? = null
    private var released: Long? = null
    val deadline get() = start?.plus(500L) ?: released?.plus(300L)

    fun tick(now: Long): PenPress? {
        if (now < (deadline ?: return null)) return null
        val result = if (start != null) PenPress.LONG else PenPress.SINGLE
        start = null
        released = null
        return result
    }

    fun update(now: Long, down: Boolean, contact: Boolean): PenPress? {
        if (contact) {
            held = down
            start = null
            released = null
            return null
        }
        val due = tick(now)
        if (held == down) return due
        held = down
        if (down) start = now
        else if (start != null) {
            start = null
            if (released != null) {
                released = null
                return PenPress.DOUBLE
            }
            released = now
        }
        return due
    }
}

fun panelPosition(center: Int, top: Int, bottom: Int, width: Int, height: Int,
                  panelWidth: Int, panelHeight: Int): Pair<Int, Int> {
    val x = (center - panelWidth / 2).coerceIn(0, (width - panelWidth).coerceAtLeast(0))
    val y = if (bottom + panelHeight <= height || height - bottom >= top) bottom else top - panelHeight
    return x to y.coerceIn(0, (height - panelHeight).coerceAtLeast(0))
}
