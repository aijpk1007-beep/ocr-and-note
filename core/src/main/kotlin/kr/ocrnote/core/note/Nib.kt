package kr.ocrnote.core.note

import kotlin.math.hypot
import kotlin.math.pow

enum class Nib(val label: String, val scale: Float, private val gain: Float, private val exponent: Float,
    val taper: Float = 1f) {
    FOUNTAIN("만년필", 1.15f, .86f, .8f, .53f),
    BALL("볼펜", 1f, .08f, 1f),
    SIGN("싸인펜", 1.45f, .24f, .85f),
    BRUSH("붓펜", 1.48f, .97f, 1.3f, .41f),
    PENCIL("연필", .85f, .55f, .75f, .78f),
    MARKER("마커", 1.7f, .14f, 1f),
    HIGHLIGHT("형광펜", 1f, .1f, 1f);

    companion object {
        val pens = entries.filterNot { it == HIGHLIGHT }
    }

    fun response(pressure: Float, sensitivity: Int): Float {
        val p = pressure.coerceIn(0f, 1f)
        return (1 + gain * (2 * p.pow(exponent) - 1) * sensitivity.coerceIn(0, 100) / 50f)
            .coerceIn(.08f, 2.45f)
    }

    fun normalized(p: InkPoint, sensitivity: Int, time: Long): Float {
        val grain = if (this == PENCIL) .92f + (time * 37 % 17) / 100f else 1f
        val pressure = response(p.pressure, sensitivity)
        // The first point is tapered at both ends until the pen moves.
        val size = if (time == 1L && taper < 1f) maxOf(.86f, pressure) else pressure
        return (size * spread(p.tilt) * grain / 2.5f).coerceIn(0f, 1f)
    }

    fun spread(tilt: Float) = if (this == PENCIL) 1f + tilt.coerceIn(0f, 1.5f) else 1f
}

// A short, bounded extrapolation is used only for the transient front buffer.
fun InkPoint.predictFrom(previous: InkPoint): InkPoint? {
    if (dt !in 1..24) return null
    val dx = x - previous.x
    val dy = y - previous.y
    val distance = hypot(dx, dy)
    if (distance < .15f) return null
    val factor = minOf(6f / dt, 3f / distance, 1.5f)
    return copy(x = x + dx * factor, y = y + dy * factor, dt = 6)
}
