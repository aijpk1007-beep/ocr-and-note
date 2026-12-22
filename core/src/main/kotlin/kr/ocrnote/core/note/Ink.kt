package kr.ocrnote.core.note

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class InkPoint(val x: Float, val y: Float, val pressure: Float = .5f, val dt: Int = 0, val tilt: Float = 0f)
data class InkPoints(val samples: List<InkPoint>, val sensitivity: Int = 50, val style: LineStyle = LineStyle.SOLID, val band: Boolean = false,
    val nib: Nib? = null, val smoothing: Int = 20, val figure: Figure? = null,
    // 서예펜 펜촉 각도. 저장할 때는 기본값이 아닐 때만 펜 이름 뒤에 "@각도"로 붙인다.
    val angle: Int = Chisel.DEFAULT_ANGLE) {
    // Compute once when the immutable stroke is loaded or committed. Most eraser
    // moves are far from most strokes, even on a densely written page.
    private val bounds: PaperBox

    init {
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (point in samples) {
            left = minOf(left, point.x)
            top = minOf(top, point.y)
            right = maxOf(right, point.x)
            bottom = maxOf(bottom, point.y)
        }
        bounds = if (samples.isEmpty()) PaperBox(0f, 0f, 0f, 0f)
            else PaperBox(left, top, right - left, bottom - top)
    }

    internal fun near(from: InkPoint, to: InkPoint, margin: Float) =
        maxOf(from.x, to.x) + margin >= bounds.x && minOf(from.x, to.x) - margin <= bounds.x + bounds.w &&
            maxOf(from.y, to.y) + margin >= bounds.y && minOf(from.y, to.y) - margin <= bounds.y + bounds.h
}

// Coordinates have already been stabilized. Keep pressure and its response together
// so changing the current brush never changes old strokes.
fun encodeInk(ink: InkPoints): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(DeflaterOutputStream(bytes)).use { out ->
        out.writeByte(if (ink.figure == null) 3 else 4)
        ink.figure?.let {
            out.writeUTF(it.kind.name)
            out.writeUTF(it.head.name)
            out.writeInt(it.fill)
            out.writeByte(it.breaks.size)
            it.breaks.forEach(out::writeInt)
        }
        val turned = ink.nib == Nib.CALLIGRAPHY && ink.angle != Chisel.DEFAULT_ANGLE
        out.writeUTF(ink.nib?.name.orEmpty() + if (turned) "@${ink.angle}" else "")
        out.writeByte(ink.smoothing)
        out.writeUTF(ink.style.name)
        out.writeBoolean(ink.band)
        out.writeByte(ink.sensitivity)
        out.writeInt(ink.samples.size)
        for (p in ink.samples) {
            out.writeFloat(p.x)
            out.writeFloat(p.y)
            out.writeFloat(p.pressure)
            out.writeInt(p.dt)
            out.writeFloat(p.tilt)
        }
    }
    return bytes.toByteArray()
}

fun decodeInk(bytes: ByteArray): InkPoints =
    DataInputStream(InflaterInputStream(bytes.inputStream())).use { input ->
        val version = input.readUnsignedByte()
        require(version in 1..4)
        val figure = if (version == 4) Figure(ShapeKind.valueOf(input.readUTF()), ArrowHead.valueOf(input.readUTF()),
            input.readInt(), List(input.readUnsignedByte()) { input.readInt() }) else null
        val name = if (version >= 3) input.readUTF() else ""
        val nib = name.substringBefore('@').takeIf { it.isNotEmpty() }?.let(Nib::valueOf)
        val angle = name.substringAfter('@', "").toIntOrNull() ?: Chisel.DEFAULT_ANGLE
        require(angle in 0..90)
        val smoothing = if (version >= 3) input.readUnsignedByte() else 20
        require(smoothing <= 100)
        val style = if (version >= 2) LineStyle.valueOf(input.readUTF()) else LineStyle.SOLID
        val band = version >= 2 && input.readBoolean()
        val sensitivity = input.readUnsignedByte()
        require(sensitivity <= 100)
        val count = input.readInt()
        require(count >= 0)
        val points = buildList {
            repeat(count) {
                add(InkPoint(input.readFloat(), input.readFloat(), input.readFloat(), input.readInt(),
                    if (version >= 3) input.readFloat() else 0f))
            }
        }
        require(input.read() == -1)
        if (figure != null) {
            require(count > 0 && figure.breaks.all { it in 1 until count })
            require(figure.breaks.zipWithNext().all { (a,b) -> a < b })
            if (figure.kind == ShapeKind.ARROW) require((figure.breaks.firstOrNull() ?: count) == 65)
        }
        InkPoints(points, sensitivity, style, band, nib, smoothing, figure, angle)
    }

fun pressureWidth(width: Float, pressure: Float, sensitivity: Int): Float =
    width * (1f + (pressure.coerceIn(0f, 1f) - .5f) * .015f * sensitivity.coerceIn(0, 100))

// Exponential moving average. Relax the filter on fast movements to reduce lag.
fun stabilize(previous: InkPoint?, next: InkPoint, amount: Int): InkPoint {
    if (previous == null || amount <= 0) return next
    val dx = previous.x - next.x
    val dy = previous.y - next.y
    val weight = .8f * amount.coerceAtMost(100) / (100f + dx * dx + dy * dy)
    return next.copy(x = next.x + dx * weight, y = next.y + dy * weight)
}

fun segmentWidth(width: Float, sensitivity: Int, a: InkPoint, b: InkPoint) =
    pressureWidth(width, (a.pressure + b.pressure) * .5f, sensitivity)

// Clip a segment against the swept eraser disk (two caps plus a rectangle).
// The intersection is convex, so only the first and last parameters are needed.
private fun intersection(a: InkPoint, b: InkPoint, from: InkPoint, to: InkPoint, r: Float): ClosedFloatingPointRange<Float>? {
    if (maxOf(a.x, b.x) < minOf(from.x, to.x) - r || minOf(a.x, b.x) > maxOf(from.x, to.x) + r ||
        maxOf(a.y, b.y) < minOf(from.y, to.y) - r || minOf(a.y, b.y) > maxOf(from.y, to.y) + r) return null
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length2 = dx * dx + dy * dy
    var first = 1f
    var last = 0f
    fun include(lo: Float, hi: Float) {
        if (lo <= hi && lo <= 1 && hi >= 0) {
            first = minOf(first, maxOf(0f, lo))
            last = maxOf(last, minOf(1f, hi))
        }
    }
    fun cap(p: InkPoint) {
        val x = p.x - a.x
        val y = p.y - a.y
        if (length2 == 0f) {
            if (x * x + y * y <= r * r) include(0f, 1f)
            return
        }
        val cross = x * dy - y * dx
        val discriminant = r * r * length2 - cross * cross
        if (discriminant < 0) return
        val mid = x * dx + y * dy
        val half = sqrt(discriminant)
        include((mid - half) / length2, (mid + half) / length2)
    }
    cap(from)
    val u = to.x - from.x
    val v = to.y - from.y
    val length = sqrt(u * u + v * v)
    if (length > 0) {
        cap(to)
        var lo = 0f
        var hi = 1f
        fun clip(value: Float, delta: Float, limit: Float) {
            if (delta == 0f) {
                if (abs(value) > limit) lo = 2f
            } else {
                val center = -value / delta
                val half = limit / abs(delta)
                lo = maxOf(lo, center - half)
                hi = minOf(hi, center + half)
            }
        }
        val x = a.x - from.x
        val y = a.y - from.y
        val half = length * length / 2
        clip(x * u + y * v - half, dx * u + dy * v, half)
        clip(x * v - y * u, dx * v - dy * u, r * length)
        include(lo, hi)
    }
    return if (first <= last) first..last else null
}

// null means unchanged, an empty list means deleted.
fun eraseInk(ink: InkPoints, width: Float, from: InkPoint, to: InkPoint, radius: Float, whole: Boolean): List<InkPoints>? {
    val pts = ink.samples
    if (pts.isEmpty() || !ink.near(from, to, radius + width * 2)) return null
    if (ink.figure?.breaks?.isNotEmpty() == true) {
        var changed = false
        val remaining = mutableListOf<InkPoints>()
        for (path in ink.contours()) {
            val piece = ink.copy(samples = path, figure = null)
            val cut = eraseInk(piece, width, from, to, radius, whole)
            if (cut == null) remaining.add(piece) else {
                if (whole) return emptyList()
                changed = true
                remaining.addAll(cut)
            }
        }
        return remaining.takeIf { changed }
    }
    val parts = mutableListOf<InkPoints>()
    var part = mutableListOf<InkPoint>()
    var start = 0
    for (i in 0 until maxOf(1, pts.lastIndex)) {
        val a = pts[i]
        val b = pts.getOrElse(i + 1) { a }
        val diameter = ink.nib?.let { nib ->
            nib.diameter(width, ink.sensitivity, a, b, ink.angle)
        } ?: segmentWidth(width, ink.sensitivity, a, b)
        val hit = intersection(a, b, from, to, radius + diameter / 2) ?: continue
        if (whole || pts.size == 1) return emptyList()
        fun at(t: Float) = InkPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t,
            a.pressure + (b.pressure - a.pressure) * t, (b.dt * t).roundToInt(), a.tilt + (b.tilt - a.tilt) * t)
        if (start <= i) part.addAll(pts.subList(start, i + 1))
        if (hit.start > 0f) part.add(at(hit.start))
        if (part.size >= 2) parts.add(ink.copy(samples = part, figure = null))
        part = mutableListOf()
        if (hit.endInclusive < 1f) {
            val edge = at(hit.endInclusive)
            part.add(edge.copy(dt = 0))
            part.add(b.copy(dt = b.dt - edge.dt))
        }
        start = i + 2
    }
    if (start == 0) return null
    if (start < pts.size) part.addAll(pts.subList(start, pts.size))
    if (part.size >= 2) parts.add(ink.copy(samples = part, figure = null))
    return parts
}

fun InkPoints.hitsTape(point: InkPoint, width: Float): Boolean =
    eraseInk(this, width, point, point, 0.1f, whole = true) != null

fun marginStep(total: Float, margin: Float): Float =
    minOf((total - margin) / 4, (total - margin * 2).coerceAtLeast(0f))

// Tape is horizontal in both fit and straight modes. Keep a single tap visible.
fun InkPoints.tapeOutline(width: Float): List<InkPoint> {
    val a = samples.first()
    val b = samples.last()
    val y = (a.y + b.y) / 2
    val pad = if (a.x == b.x) width / 2 else 0f
    val left = minOf(a.x, b.x) - pad
    val right = maxOf(a.x, b.x) + pad
    return listOf(InkPoint(left, y - width / 2), InkPoint(right, y - width / 2),
        InkPoint(right, y + width / 2), InkPoint(left, y + width / 2))
}
