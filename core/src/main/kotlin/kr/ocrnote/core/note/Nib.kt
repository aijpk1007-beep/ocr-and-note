package kr.ocrnote.core.note

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

// startSize/endSize are the width factors at the two ends; the lengths are in brush sizes.
enum class Nib(val label: String, val scale: Float, private val gain: Float, private val exponent: Float,
    val taper: Float = 1f, val startSize: Float = taper, val startLength: Float = 1.2f,
    val endLength: Float = 2f) {
    // Subtle pressure, a soft entry and a short exit.
    FOUNTAIN("만년필", 1.15f, .75f, .8f, .45f, startSize = .78f, startLength = .8f),
    // A flat nib swept along the points; see [Chisel].
    CALLIGRAPHY("서예펜", 1.6f, .25f, 1f),
    BALL("볼펜", 1f, .05f, 1f),
    SIGN("싸인펜", 1.45f, .24f, .85f),
    // A slightly heavy head and a long, thin tail.
    BRUSH("붓펜", 1.48f, .97f, 1.3f, .18f, startSize = 1.15f, startLength = 1f, endLength = 3.5f),
    // A big round brush for drawing: pressure and speed change the width.
    PAINT("브러시", 3.2f, .8f, 1.1f, .6f),
    PENCIL("연필", .85f, .55f, .75f, .78f),
    MARKER("마커", 1.7f, .14f, 1f),
    HIGHLIGHT("형광펜", 1f, .1f, 1f);

    companion object {
        const val MIN_DIRECTION = 1.5f
        val pens = entries.filterNot { it == HIGHLIGHT }
    }

    fun response(pressure: Float, sensitivity: Int): Float {
        val p = pressure.coerceIn(0f, 1f)
        return (1 + gain * (2 * p.pow(exponent) - 1) * sensitivity.coerceIn(0, 100) / 50f)
            .coerceIn(.08f, 2.45f)
    }

    /**
     * Extra width factor (0..1] for the segment a→b: direction for the calligraphy nib,
     * speed for the brush. Short segments carry no direction, so they return [fallback].
     */
    fun dynamics(a: InkPoint, b: InkPoint, fallback: Float = 1f, angleDegrees: Float = Chisel.DEFAULT_ANGLE.toFloat()): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val distance = hypot(dx, dy)
        return when (this) {
            CALLIGRAPHY -> if (distance < MIN_DIRECTION) fallback else {
                val turn = atan2(dy, dx) - angleDegrees * PI.toFloat() / 180f
                maxOf(Chisel.THICKNESS, abs(sin(turn)))
            }
            PAINT -> if (b.dt <= 0 || distance < .01f) fallback else
                (1.1f - .45f * (distance / b.dt / 3f).coerceIn(0f, 1f))
            else -> 1f
        }
    }

    /** Stroke diameter in paper units for the segment a→b (used by the vector renderer and eraser). */
    fun diameter(width: Float, sensitivity: Int, a: InkPoint, b: InkPoint,
        angle: Int = Chisel.DEFAULT_ANGLE): Float {
        val pressure = (a.pressure + b.pressure) / 2
        val factor = if (this == CALLIGRAPHY) Chisel.pressureScale(pressure, sensitivity)
            else response(pressure, sensitivity)
        return width * scale * factor * spread((a.tilt + b.tilt) / 2) *
            dynamics(a, b, angleDegrees = angle.toFloat())
    }

    fun normalized(p: InkPoint, sensitivity: Int, time: Long, dynamics: Float = 1f): Float {
        val grain = if (this == PENCIL) .92f + (time * 37 % 17) / 100f else 1f
        val pressure = response(p.pressure, sensitivity)
        // The first point is tapered at both ends until the pen moves.
        val size = if (time == 1L && taper < 1f) maxOf(.86f, pressure) else pressure
        return (size * spread(p.tilt) * grain * dynamics.coerceIn(0f, 1.1f) / 2.5f).coerceIn(0f, 1f)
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
