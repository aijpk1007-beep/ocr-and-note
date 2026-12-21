package kr.ocrnote.core.note

import kotlin.math.abs

/** 레이저 포인터 색. [RAINBOW]는 그어지는 동안 색이 흐른다. */
enum class LaserColor(val argb: Int) {
    RED(0xFFFF2D2D.toInt()), GREEN(0xFF2DFF5A.toInt()), BLUE(0xFF2D7DFF.toInt()),
    YELLOW(0xFFFFE62D.toInt()), WHITE(0xFFFFFFFF.toInt()), RAINBOW(0xFFFF2D2D.toInt())
}

/** 레이저 모양: 점 하나(꼬리 없음) 또는 사라지는 선. */
enum class LaserShape { DOT, TRAIL }

/** 사라지는 시간. [millis]가 0이면 펜을 뗄 때까지 남는다. */
enum class LaserFade(val millis: Long) { HALF(500), ONE(1000), TWO(2000), UNTIL_LIFT(0) }

data class LaserPoint(val x: Float, val y: Float, val at: Long)

/** 색상환 각도(0~360)를 밝은 ARGB 색으로 바꾼다. */
fun hueColor(hue: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f / 60f
    val x = 1f - abs(h % 2f - 1f)
    val (r, g, b) = when (h.toInt()) {
        0 -> Triple(1f, x, 0f); 1 -> Triple(x, 1f, 0f); 2 -> Triple(0f, 1f, x)
        3 -> Triple(0f, x, 1f); 4 -> Triple(x, 0f, 1f); else -> Triple(1f, 0f, x)
    }
    fun c(v: Float) = (v * 255 + .5f).toInt()
    return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
}

/**
 * 그은 레이저 선 하나. 저장하지 않고 화면에만 남는다.
 * [colorAt]은 선이 길어질수록 무지개색이 흐르게 하고, [alphaAt]은 점마다 시간이 지나며 흐려진다.
 */
class LaserTrail(val color: LaserColor, val shape: LaserShape, val fade: LaserFade) {
    private val items = ArrayList<LaserPoint>()
    var lifted = false
        private set
    var liftedAt = 0L
        private set
    val points: List<LaserPoint> get() = items

    fun add(x: Float, y: Float, now: Long) {
        if (!lifted) items.add(LaserPoint(x, y, now))
    }

    fun lift(now: Long) {
        if (!lifted) { lifted = true; liftedAt = now }
    }

    /** [index]번째 점의 색. 무지개는 점 순서로 색상환을 돈다(점 24개에 한 바퀴). */
    fun colorAt(index: Int): Int =
        if (color == LaserColor.RAINBOW) hueColor(index * 15f) else color.argb

    /** 점 [point]의 불투명도(0~1). */
    fun alphaAt(point: LaserPoint, now: Long): Float {
        if (fade == LaserFade.UNTIL_LIFT) return if (!lifted) 1f else 0f
        val age = now - point.at
        return (1f - age.toFloat() / fade.millis).coerceIn(0f, 1f)
    }

    /** 그릴 점들. 점 모양은 마지막 점 하나만 남는다. */
    fun visible(now: Long): List<LaserPoint> {
        val alive = items.filter { alphaAt(it, now) > 0f }
        return if (shape == LaserShape.DOT) alive.takeLast(1) else alive
    }

    /** 이 선을 화면에서 치워도 되는지. */
    fun finished(now: Long): Boolean = lifted && visible(now).isEmpty()
}
