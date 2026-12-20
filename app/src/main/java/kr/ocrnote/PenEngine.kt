package kr.ocrnote

import android.graphics.Matrix
import androidx.core.view.doOnPreDraw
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

internal fun Nib.inkColor(color: Int) =
    when (this) {
        Nib.PENCIL -> (color and 0xffffff) or (155 shl 24)
        Nib.HIGHLIGHT -> (color and 0xffffff) or (105 shl 24)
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
        if (taper < 1f) {
            size(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, 1.2f, taper, 1f)
            size(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, 2f, taper, 1f)
        }
    }
    val tip = when (this) {
        Nib.FOUNTAIN -> BrushTip(scaleY = .62f, rotationDegrees = -35f, cornerRounding = .65f, behaviors = effects)
        Nib.HIGHLIGHT -> BrushTip(scaleX = .58f, cornerRounding = .5f, behaviors = effects)
        Nib.MARKER -> BrushTip(scaleX = .48f, cornerRounding = .18f, rotationDegrees = 20f, behaviors = effects)
        else -> BrushTip(behaviors = effects)
    }
    return BrushFamily(tip, inputModel = BrushFamily.SlidingWindowModel(5L + smoothing / 3, 240))
}

private val families = android.util.LruCache<Pair<Nib, Int>, BrushFamily>(32)

private fun Nib.pen(width: Float, color: Int, smoothing: Int): Brush {
    val key = this to smoothing
    val family = families.get(key) ?: family(smoothing).also { families.put(key, it) }
    return Brush.createWithColorIntArgb(family, inkColor(color), width * scale, minOf(.04f, width * .04f))
}

private class PenInputs(val nib: Nib, val sensitivity: Int) {
    var elapsed = 0L
    fun input(p: InkPoint, prediction: Boolean = false): StrokeInput {
        val time = elapsed + p.dt.coerceAtLeast(1)
        if (!prediction) elapsed = time
        return StrokeInput().apply {
            update(p.x, p.y, time, InputToolType.STYLUS,
                pressure = nib.normalized(p, sensitivity, time), tiltRadians = p.tilt)
        }
    }
}

internal class LivePen(private val view: InProgressStrokesView, private val nib: Nib, sensitivity: Int,
    private val origin: IntOffset) {
    private val stream = PenInputs(nib, sensitivity)
    private var id: InProgressStrokeId? = null

    fun append(point: InkPoint, previous: InkPoint?, width: Float, color: Int, smoothing: Int, zoom: Float) {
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

    // The document owns the final stroke, including shape substitutions and undo.
    fun handoff() {
        val stroke = id ?: return
        id = null
        // Retain the prediction until the frame containing the committed path is ready.
        view.doOnPreDraw { view.cancelStroke(stroke) }
        view.invalidate()
    }

    fun clear() {
        id?.let { view.cancelStroke(it) }
        id = null
    }
}

// Both Android Path and PDF use these same nonzero-winding contours.
internal fun Stroke.outlines(move: (Float, Float) -> Unit, line: (Float, Float) -> Unit, close: () -> Unit) {
    val nib = points.nib ?: return
    val brush = nib.pen(width, color, points.smoothing)
    val vertex = MutableVec()
    for (path in points.paths(width)) {
        if (path.isEmpty()) continue
        val batch = MutableStrokeInputBatch()
        val stream = PenInputs(nib, points.sensitivity)
        for (p in path) batch.add(stream.input(p))
        val mesh = androidx.ink.strokes.Stroke(brush, batch).shape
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
