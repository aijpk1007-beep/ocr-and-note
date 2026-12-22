package kr.ocrnote

import android.graphics.Matrix
import androidx.compose.runtime.mutableStateOf
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.strokes.Stroke as InkStroke
import androidx.compose.ui.unit.IntOffset
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.*
import androidx.ink.brush.BrushBehavior.Source
import androidx.ink.brush.BrushBehavior.Target
import androidx.ink.geometry.MutableVec
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import kr.ocrnote.core.note.*
import kr.ocrnote.data.Stroke

internal const val HIGHLIGHT_ALPHA = 105
private const val PRESSURE_BLEND = .5f

internal fun Nib.inkColor(color: Int) =
    when (this) {
        Nib.PENCIL -> (color and 0xffffff) or (155 shl 24)
        // 형광펜은 불투명으로 그린 뒤 한 획 단위로 한 번만 반투명 처리한다(HIGHLIGHT_ALPHA).
        Nib.HIGHLIGHT -> color or (255 shl 24)
        else -> color
    }

// Ink 1.0.0 exposes custom tips only as an experimental library-group API.
// Keep the version pinned and verify the sample sheet before upgrades.
@Suppress("RestrictedApi")
@OptIn(ExperimentalInkCustomBrushApi::class)
private fun Nib.family(smoothing: Int): BrushFamily {
    val effects = buildList {
        fun size(source: Source, end: Float, from: Float, to: Float) {
            add(BrushBehavior(source, Target.SIZE_MULTIPLIER, 0f, end, from, to))
        }
        size(Source.NORMALIZED_PRESSURE, 1f, 0f, 2.5f)
        if (startSize != 1f) size(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, startLength, startSize, 1f)
        if (taper < 1f) size(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, endLength, taper, 1f)
    }
    val tip = when (this) {
        Nib.FOUNTAIN -> BrushTip(scaleY = .62f, rotationDegrees = -35f, cornerRounding = .65f, behaviors = effects)
        Nib.HIGHLIGHT -> BrushTip(scaleX = .58f, cornerRounding = .5f, behaviors = effects)
        Nib.MARKER -> BrushTip(scaleX = .48f, cornerRounding = .18f, rotationDegrees = 20f, behaviors = effects)
        else -> BrushTip(behaviors = effects)
    }
    // Ink 1.0.0 uses the outline renderer for DISCARD on both live and finished ink.
    // Avoid packed GPU mesh precision artifacts, and never darken where one stroke covers itself.
    // The highlighter is instead merged into one translucent layer per stroke (Trace.draw).
    val overlap = if (this == Nib.HIGHLIGHT) SelfOverlap.ANY else SelfOverlap.DISCARD
    return BrushFamily(tip, paint = BrushPaint(selfOverlap = overlap),
        inputModel = BrushFamily.SlidingWindowModel(5L + smoothing / 3, 240))
}

private val families = android.util.LruCache<Pair<Nib, Int>, BrushFamily>(32)

private fun Nib.pen(width: Float, color: Int, smoothing: Int): Brush {
    val key = this to smoothing
    val family = families.get(key) ?: family(smoothing).also { families.put(key, it) }
    return Brush.createWithColorIntArgb(family, inkColor(color), width * scale, minOf(.04f, width * .04f))
}

internal class PenInputs(private val nib: Nib, private val sensitivity: Int) {
    private var elapsed = 0L
    private var anchor: InkPoint? = null
    private var held = 1f
    private var pressed = -1f
    fun input(p: InkPoint, prediction: Boolean = false, out: StrokeInput = StrokeInput()): StrokeInput {
        val time = elapsed + p.dt.coerceAtLeast(1)
        if (!prediction) elapsed = time
        // Direction/speed need the previous sample; keep the last value over tiny moves.
        val from = anchor
        val dynamics = if (from == null) held else nib.dynamics(from, p.copy(dt = p.dt.coerceAtLeast(1)), held)
        if (!prediction) {
            held = dynamics
            if (from == null || kotlin.math.hypot(p.x - from.x, p.y - from.y) >= Nib.MIN_DIRECTION) anchor = p
        }
        // Blend with the previous width so one noisy sample cannot make a stripe.
        val target = nib.normalized(p, sensitivity, time, dynamics)
        val blended = if (pressed < 0) target else pressed + (target - pressed) * PRESSURE_BLEND
        if (!prediction) pressed = blended
        return out.apply {
            update(p.x, p.y, time, InputToolType.STYLUS, pressure = blended, tiltRadians = p.tilt)
        }
    }
}

// Ink may deliver several pen-ups together, even after an undo or a layer change.
internal class StrokeHandoff<T>(targets: Collection<String>, private val remove: () -> Unit) {
    private val remaining = targets.toMutableSet()
    private val result = mutableStateOf<T?>(null)
    private val finished get() = result.value
    private var removed = false

    fun finish(value: T) {
        result.value = value
        releaseIfReady()
    }

    fun draw(id: String, render: (T) -> Unit) {
        val stroke = finished ?: return
        render(stroke)
        retire(id)
    }

    fun retire(id: String) {
        if (remaining.remove(id)) releaseIfReady()
    }

    private fun releaseIfReady() {
        if (!removed && remaining.isEmpty() && finished != null) {
            removed = true
            remove()
        }
    }
}

internal class PenSurface(val view: InProgressStrokesView) : InProgressStrokesFinishedListener {
    private val waiting = mutableMapOf<InProgressStrokeId, StrokeHandoff<InkStroke>>()
    private val targets = mutableMapOf<String, Pair<Stroke, StrokeHandoff<InkStroke>>>()

    init { view.addFinishedStrokesListener(this) }

    fun finish(id: InProgressStrokeId, input: StrokeInput, added: List<Stroke>) {
        val transfer = StrokeHandoff<InkStroke>(added.map { it.id }) {
            view.removeFinishedStrokes(setOf(id))
            added.forEach { targets.remove(it.id) }
        }
        waiting[id] = transfer
        added.forEach { targets[it.id] = it to transfer }
        view.finishStroke(input, id)
    }

    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, InkStroke>) {
        strokes.forEach { (id, stroke) -> waiting.remove(id)?.finish(stroke) }
    }

    fun draw(line: Stroke, render: (InkStroke?) -> Unit) {
        val pending = targets[line.id]
        if (pending == null) render(null)
        else pending.second.draw(line.id) { render(if (pending.first == line) it else null) }
    }

    fun reconcile(visible: Map<String, Stroke>) {
        // An erased or hidden target no longer needs a visible handoff.
        for ((line, transfer) in targets.values.toList()) {
            if (line.id !in visible) transfer.retire(line.id)
        }
    }
}

// 쓰는 중인 획을 앞 버퍼에 그리는 펜. [samples]는 지금까지의 모든 점이다.
internal interface WetPen {
    fun append(samples: List<InkPoint>, previous: InkPoint?, width: Float, color: Int, smoothing: Int, zoom: Float)
    fun handoff(added: List<Stroke>, samples: List<InkPoint>)
    fun clear()
}

internal class LivePen(private val surface: PenSurface, private val nib: Nib, sensitivity: Int,
    private val origin: IntOffset) : WetPen {
    private val view get() = surface.view
    private val stream = PenInputs(nib, sensitivity)
    private var id: InProgressStrokeId? = null

    override fun append(samples: List<InkPoint>, previous: InkPoint?, width: Float, color: Int, smoothing: Int,
        zoom: Float) {
        val point = samples.last()
        val input = stream.input(point)
        val stroke = id
        if (stroke == null) {
            id = view.startStroke(input, nib.pen(width, color, smoothing), Matrix().apply {
                setScale(zoom, zoom)
                postTranslate(-origin.x.toFloat(), -origin.y.toFloat())
            })
        } else {
            val predicted = MutableStrokeInputBatch()
            if (previous != null) point.predictFrom(previous)?.let { predicted.add(stream.input(it, true)) }
            view.addToStroke(MutableStrokeInputBatch().add(input), stroke, predicted)
        }
    }

    override fun handoff(added: List<Stroke>, samples: List<InkPoint>) {
        val stroke = id ?: return
        id = null
        // 저장할 획이 없으면(도형 맞춤) 시간만 조금 지난 끝점으로 닫는다.
        val end = if (added.isEmpty()) samples.last().copy(dt = 1) else samples.last()
        surface.finish(stroke, stream.input(end), added)
    }

    override fun clear() {
        id?.let { view.cancelStroke(it) }
        id = null
    }
}

// Validate only on a cache miss. A delayed callback can describe a different path
// (e.g. a snapped highlighter), and predictions must never enter the permanent layer.
private fun InkStroke.matches(points: InkPoints, brush: Brush): Boolean {
    if (this.brush != brush || inputs.size != points.samples.size || points.style != LineStyle.SOLID) return false
    val stream = PenInputs(points.nib ?: return false, points.sensitivity)
    val actual = StrokeInput()
    val expected = StrokeInput()
    return points.samples.indices.all { i ->
        inputs.populate(i, actual) == stream.input(points.samples[i], out = expected)
    }
}

// 서예펜은 Ink 붓 대신 우리가 계산한 윤곽선으로 그린다. 젖은 획·저장된 획·PDF가 함께 쓴다.
internal fun Stroke.chiselOutline(): List<List<InkPoint>> = points.paths(width).flatMap {
    Chisel.outline(it, width * Nib.CALLIGRAPHY.scale, points.sensitivity, points.smoothing, points.angle)
}

internal fun Stroke.inkStrokes(finished: InkStroke? = null): List<InkStroke> {
    val nib = points.nib?.takeUnless { it == Nib.CALLIGRAPHY } ?: return emptyList()
    val brush = nib.pen(width, color, points.smoothing)
    if (finished != null && finished.matches(points, brush)) return listOf(finished)
    return points.paths(width).mapNotNull { path ->
        if (path.isEmpty()) return@mapNotNull null
        val batch = MutableStrokeInputBatch()
        val stream = PenInputs(nib, points.sensitivity)
        for (p in path) batch.add(stream.input(p))
        InkStroke(brush, batch)
    }
}

internal fun Stroke.outlines(move: (Float, Float) -> Unit, line: (Float, Float) -> Unit, close: () -> Unit) {
    if (points.nib == Nib.CALLIGRAPHY) {
        for (polygon in chiselOutline()) {
            polygon.forEachIndexed { i, p -> if (i == 0) move(p.x, p.y) else line(p.x, p.y) }
            close()
        }
        return
    }
    val vertex = MutableVec()
    for (stroke in inkStrokes()) {
        val mesh = stroke.shape
        repeat(mesh.getRenderGroupCount()) { group ->
            repeat(mesh.getOutlineCount(group)) { outline ->
                repeat(mesh.getOutlineVertexCount(group, outline)) { i ->
                    mesh.populateOutlinePosition(group, outline, i, vertex)
                    if (i == 0) move(vertex.x, vertex.y) else line(vertex.x, vertex.y)
                }
                close()
            }
        }
    }
}
