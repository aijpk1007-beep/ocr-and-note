package kr.ocrnote.ui.note

import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.data.Element
import kr.ocrnote.ui.PaperColors
import java.util.UUID
import kotlin.math.hypot

// A single fill keeps a marker translucent even where its round segments overlap.
private class Trace(val width: Float, val sensitivity: Int, tool: InkTool, color: Int) {
    val path = Path()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        if (tool == InkTool.HIGHLIGHTER) alpha = 105
    }

    fun append(a: InkPoint, b: InkPoint) {
        val r = segmentWidth(width, sensitivity, a, b) / 2
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = hypot(dx, dy)
        path.addCircle(a.x, a.y, r, Path.Direction.CW)
        if (length == 0f) return
        val x = dy * r / length
        val y = -dx * r / length
        path.moveTo(a.x + x, a.y + y)
        path.lineTo(b.x + x, b.y + y)
        path.lineTo(b.x - x, b.y - y)
        path.lineTo(a.x - x, a.y - y)
        path.close()
        path.addCircle(b.x, b.y, r, Path.Direction.CW)
    }
}

private fun Stroke.trace() = Trace(width, points.sensitivity, tool, color).apply {
    val list = points.samples
    for (i in list.indices) append(list[maxOf(0, i - 1)], list[i])
}

private class Session(val sheet: Sheet, settings: InkSettings, val erase: Boolean) {
    val brush = settings.brush
    val radius = settings.radius
    val whole = settings.whole
    val trace = Trace(brush.width, brush.sensitivity, brush.tool, brush.color)
    val samples = ArrayList<InkPoint>()
    var changed by mutableStateOf<List<Stroke>?>(null)
    var tip by mutableStateOf<InkPoint?>(null)
    private var lastTime = 0L

    fun add(scale: PageScale, pos: Offset, pressure: Float, time: Long) {
        val dt = if (lastTime == 0L) 0 else (time - lastTime).coerceAtLeast(0).toInt()
        lastTime = time
        val raw = InkPoint(scale.points(pos.x), scale.points(pos.y), pressure, dt)
        val previous = tip
        if (erase) {
            val current = changed ?: sheet.strokes
            var edits: MutableList<Stroke>? = null
            for ((index, stroke) in current.withIndex()) {
                val pieces = if (stroke.layerId != sheet.activeId) null else
                    eraseInk(stroke.points, stroke.width, previous ?: raw, raw, radius, whole)
                if (pieces == null) {
                    edits?.add(stroke)
                } else {
                    if (edits == null) edits = current.subList(0, index).toMutableList()
                    for (part in pieces) edits.add(stroke.copy(id = UUID.randomUUID().toString(), points = part))
                }
            }
            if (edits != null) changed = edits
            tip = raw
        } else {
            val point = stabilize(previous, raw, brush.smoothing)
            samples.add(point)
            trace.append(previous ?: point, point)
            tip = point
        }
    }

    fun finish(model: NotesModel) {
        if (!erase) {
            val stroke = Stroke(layerId = sheet.activeId, z = sheet.nextZ(), tool = brush.tool,
                color = brush.color, width = brush.width, points = InkPoints(samples, brush.sensitivity))
            model.commitInk(sheet.page.id, sheet.activeId, emptyList(), listOf(stroke))
        } else {
            val after = changed ?: return
            val ids = after.mapTo(hashSetOf()) { it.id }
            val original = sheet.strokes.mapTo(hashSetOf()) { it.id }
            model.commitInk(sheet.page.id, sheet.activeId,
                sheet.strokes.filterNot { it.id in ids }, after.filterNot { it.id in original })
        }
    }
}

internal class PageInk {
    private var live by mutableStateOf<Session?>(null)
    private var sideButton = false
    private var canceled = false

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun Modifier.inkInput(pageId: String, scale: PageScale, model: NotesModel): Modifier {
        val transform by rememberUpdatedState(scale)
        val focus = LocalFocusManager.current
        return motionEventSpy {
            sideButton = it.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
            canceled = it.actionMasked == MotionEvent.ACTION_CANCEL ||
                (android.os.Build.VERSION.SDK_INT >= 33 && it.actionMasked == MotionEvent.ACTION_POINTER_UP &&
                    it.flags and MotionEvent.FLAG_CANCELED != 0 && it.getToolType(it.actionIndex) != MotionEvent.TOOL_TYPE_FINGER)
        }.pointerInput(pageId) {
            try {
                awaitPointerEventScope {
                    var writing: PointerId? = null
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pen = event.changes.firstOrNull { it.isPen() && it.pressed }
                        val finger = pen == null && event.changes.none { it.isPen() }
                        if (writing != null && finger && event.changes.count { it.pressed } > 1) {
                            live = null
                            writing = null
                            continue
                        }
                        val start = pen ?: event.changes.singleOrNull()?.takeIf {
                            model.ink.finger && it.type == PointerType.Touch && !it.isConsumed
                        }
                        if (start != null && start.changedToDownIgnoreConsumed()) {
                            writing = start.id
                            live = null
                            model.ink.panel = false
                            model.selected = null
                            focus.clearFocus()
                            val sheet = model.document?.sheets?.find { it.page.id == pageId }
                            if (sheet != null && !model.busy && model.importing == null && model.writable(sheet)) {
                                live = Session(sheet, model.ink, model.ink.erasing ||
                                    start.type == PointerType.Eraser || sideButton)
                            }
                        }
                        val change = event.changes.find { it.id == writing } ?: continue
                        // Compose dispatches a consumed synthetic up on Android ACTION_CANCEL.
                        val interrupted = canceled || (!change.pressed && change.isConsumed)
                        event.changes.forEach { it.consume() }
                        val session = live
                        if (session != null && !interrupted) {
                            val pressure = if (change.isPen()) change.pressure.coerceIn(0f, 1f) else .5f
                            for (past in change.historical) {
                                session.add(transform, past.position, pressure, past.uptimeMillis)
                            }
                            if (change.pressed || change.position != change.previousPosition) {
                                session.add(transform, change.position, pressure, change.uptimeMillis)
                            }
                            if (!change.pressed) session.finish(model)
                        }
                        if (!change.pressed || interrupted) {
                            live = null
                            writing = null
                        }
                    }
                }
            } finally {
                live = null
            }
        }
    }

    @Composable
    fun Content(scope: BoxScope, sheet: Sheet, scale: PageScale, element: @Composable (Element) -> Unit) = with(scope) {
        val current = live
        val strokes = current?.changed ?: sheet.strokes
        val cache = remember { mutableMapOf<String, Trace>() }
        val traces = remember(strokes) {
            cache.keys.retainAll(strokes.mapTo(hashSetOf()) { it.id })
            strokes.associate { it.id to cache.getOrPut(it.id) { it.trace() } }
        }
        for (layer in sheet.layers.filter { it.visible }) key(layer.id) {
            val items = remember(sheet.elements, layer.id) {
                sheet.elements.filter { it.layerId == layer.id }.sortedBy { it.z }
            }
            val lines = remember(strokes, layer.id) {
                strokes.filter { it.layerId == layer.id }.sortedBy { it.z }
            }
            // Images keep their z. Between images put the marker under handwriting and text.
            val active = current?.takeIf { it.sheet.activeId == layer.id && !it.erase }
            var line = 0
            var item = 0
            while (item < items.size || line < lines.size || active != null) {
                val start = item
                while (item < items.size && items[item].type == BlockType.TEXT) item++
                val image = items.getOrNull(item)
                val first = line
                while (line < lines.size && (image == null || lines[line].z < image.z)) line++
                val group = lines.subList(first, line)
                val last = if (image == null) active else null
                Vectors(group.filter { it.tool == InkTool.HIGHLIGHTER }, traces, scale,
                    last?.takeIf { it.brush.tool == InkTool.HIGHLIGHTER })
                val pens = group.filter { it.tool == InkTool.PEN }
                var cursor = 0
                for (i in start until item) {
                    val entry = items[i]
                    val from = cursor
                    while (cursor < pens.size && pens[cursor].z < entry.z) cursor++
                    Vectors(pens.subList(from, cursor), traces, scale)
                    key(entry.id) { element(entry) }
                }
                Vectors(pens.subList(cursor, pens.size), traces, scale, last?.takeIf { it.brush.tool == InkTool.PEN })
                if (image == null) break
                key(image.id) { element(image) }
                item++
            }
        }
        if (current?.erase == true) Canvas(Modifier.matchParentSize()) {
            val tip = current.tip ?: return@Canvas
            drawCircle(PaperColors.selection, scale.screen(current.radius),
                Offset(scale.screen(tip.x), scale.screen(tip.y)), style = Outline(1.dp.toPx()))
        }
    }
}

@Composable
private fun BoxScope.Vectors(lines: List<Stroke>, traces: Map<String, Trace>, transform: PageScale, live: Session? = null) {
    if (lines.isNotEmpty()) Canvas(Modifier.matchParentSize()) {
        scale(transform.pixelsPerPoint, pivot = Offset.Zero) {
            for (line in lines) {
                val trace = traces.getValue(line.id)
                drawContext.canvas.nativeCanvas.drawPath(trace.path, trace.paint)
            }
        }
    }
    if (live != null) Canvas(Modifier.matchParentSize()) {
        if (live.tip != null) scale(transform.pixelsPerPoint, pivot = Offset.Zero) {
            drawContext.canvas.nativeCanvas.drawPath(live.trace.path, live.trace.paint)
        }
    }
}

internal fun PointerInputChange.isPen() = type == PointerType.Stylus || type == PointerType.Eraser
