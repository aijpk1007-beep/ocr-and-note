package kr.ocrnote.ui.note

import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.data.Element
import kr.ocrnote.ui.PaperColors
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.graphics.PathEffect
import kotlin.math.hypot

// A single fill keeps a marker translucent even where its round segments overlap.
private class Trace(val width: Float, val sensitivity: Int, tool: InkTool, color: Int) {
    val path = Path()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        if (tool == InkTool.HIGHLIGHTER) alpha = 105
        if (tool == InkTool.TAPE) {
            val light = androidx.core.graphics.ColorUtils.blendARGB(color, android.graphics.Color.WHITE, .25f)
            shader = android.graphics.LinearGradient(0f, 0f, 4f, 3f,
                intArrayOf(color, color, light, light), floatArrayOf(0f, .8f, .8f, 1f),
                android.graphics.Shader.TileMode.REPEAT)
        }
    }

    fun outline(corners: List<InkPoint>) {
        path.rewind()
        corners.forEachIndexed { i, point ->
            if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        path.close()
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
    if (tool == InkTool.TAPE) outline(points.tapeOutline(width))
    else if (points.band && points.style == LineStyle.SOLID) outline(points.bandOutline(width))
    else for (list in points.paths(width)) {
        for (i in list.indices) append(list[maxOf(0, i - 1)], list[i])
    }
}

private class Session(val sheet: Sheet, settings: InkSettings, val erase: Boolean, val selection: Picked?, val handle: Int?) {
    val selecting = settings.lasso && !erase
    val shape = settings.shape.takeIf { settings.shapes && !erase }
    private val fixed = settings.fixed
    val recognize = !erase && !selecting && shape == null && settings.brush.tool == InkTool.PEN && settings.straighten
    var anchor by mutableStateOf<InkPoint?>(null)
    var preview by mutableStateOf<Picked?>(null)
    private var snapped by mutableStateOf<InkPoints?>(null)
    val loop = Path()
    private val drawing = Trace(settings.brush.width, settings.brush.sensitivity, settings.brush.tool, settings.brush.color)
    val trace get() = snapped?.let { points ->
        Trace(brush.width, 0, InkTool.SHAPE, brush.color).apply {
            for (list in points.copy(style = brush.style).paths(brush.width)) {
                for (i in 1 until list.size) append(list[i-1], list[i])
            }
        }
    } ?: drawing

    fun straighten() {
        snapped = recognizeShape(samples)
    }

    val brush = settings.brush
    val radius = settings.radius
    val whole = settings.whole
    val samples = ArrayList<InkPoint>()
    var changed by mutableStateOf<List<Stroke>?>(null)
    var tip by mutableStateOf<InkPoint?>(null)
    private var lastTime = 0L

    fun add(scale: PageScale, pos: Offset, pressure: Float, time: Long) {
        val dt = if (lastTime == 0L) 0 else (time - lastTime).coerceAtLeast(0).toInt()
        lastTime = time
        val raw = InkPoint(scale.points(pos.x), scale.points(pos.y), pressure, dt)
        val previous = tip
        if (selecting) {
            if (samples.isEmpty()) samples.add(raw)
            val start = samples.first()
            if (selection != null && handle != null) {
                val change = selection.bounds.drag(handle, raw.x - start.x, raw.y - start.y, sheet.page.width, sheet.page.height)
                preview = selection.transform(change)
            } else if (previous == null) loop.moveTo(raw.x, raw.y)
            else {
                samples.add(raw)
                loop.lineTo(raw.x, raw.y)
            }
            tip = raw
        } else if (shape != null) {
            if (samples.isEmpty()) samples.add(raw)
            snapped = shapePoints(shape, samples.first(), raw, fixed)
            tip = raw
        } else if (erase) {
            val current = changed ?: sheet.strokes
            var edits: MutableList<Stroke>? = null
            for ((index, stroke) in current.withIndex()) {
                val pieces = if (stroke.layerId != sheet.activeId || stroke.tool == InkTool.TAPE) null else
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
            if (recognize) {
                val last = anchor
                if (last == null || hypot(last.x - raw.x, last.y - raw.y) > 3f) {
                    anchor = raw
                    snapped = null
                } else if (snapped != null) return
            }
            val point = stabilize(previous, raw, brush.smoothing)
            samples.add(point)
            if (brush.tool == InkTool.TAPE) {
                drawing.outline(InkPoints(listOf(samples.first(), point)).tapeOutline(brush.width))
            } else drawing.append(previous ?: point, point)
            tip = point
        }
    }

    fun finish(model: NotesModel, rows: List<List<PdfBox>>) {
        if (selecting) {
            if (handle == null) model.picked = sheet.pick(samples)
            else preview?.let { model.replaceSelection(it) }
        } else if (!erase) {
            if (shape != null && snapped?.samples?.distinct()?.size == 1) return
            val stroke = Stroke(layerId = sheet.activeId, z = sheet.nextZ(),
                tool = if (snapped != null) InkTool.SHAPE else brush.tool,
                color = brush.color, width = brush.width, points = snapped ?: InkPoints(samples, brush.sensitivity))
            val ink = stroke.points.copy(style = brush.style)
            val underline = stroke.tool == InkTool.HIGHLIGHTER && brush.mode == MarkerMode.UNDERLINE
            val parts = if (stroke.tool == InkTool.HIGHLIGHTER || stroke.tool == InkTool.TAPE)
                marks(ink, if (underline) brush.width / 8 else brush.width, brush.mode, rows)
            else listOf(Mark(ink, stroke.width))
            val added = parts.mapIndexed { index, mark ->
                Stroke(layerId = stroke.layerId, z = stroke.z + index, color = stroke.color,
                    tool = if (underline) InkTool.PEN else stroke.tool, width = mark.width, points = mark.points)
            }
            model.commitInk(sheet.page.id, sheet.activeId, emptyList(), added)
        } else {
            val after = changed ?: return
            val ids = after.mapTo(hashSetOf()) { it.id }
            val original = sheet.strokes.mapTo(hashSetOf()) { it.id }
            model.commitInk(sheet.page.id, sheet.activeId,
                sheet.strokes.filterNot { it.id in ids }, after.filterNot { it.id in original })
        }
    }
}

private class ElementGesture(
    val down: PointerInputChange, val page: Page, val target: Element?, val handle: Int?, val consume: Boolean,
    val wasSelected: Boolean, val density: Float,
) {
    var tape: Stroke? = null
    var distance = 0f
    fun track(position: Offset) {
        distance = maxOf(distance, (position - down.position).getDistance() / density)
    }
}

internal class PageInk {
    val reading = mutableStateMapOf<String, Boolean>()
    val textRows = mutableMapOf<String, List<List<PdfBox>>>()
    private var moving by mutableStateOf<Element?>(null)
    private var live by mutableStateOf<Session?>(null)
    private var sideButton = false
    private var canceled = false

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun Modifier.inkInput(pageId: String, scale: PageScale, model: NotesModel): Modifier {
        val transform by rememberUpdatedState(scale)
        val focus = LocalFocusManager.current
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val guard = remember(density) { PanelInput(48 * density, 8 * density, Long.MAX_VALUE) }
        return motionEventSpy {
            guard.observe(it)
            sideButton = it.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
            canceled = it.actionMasked == MotionEvent.ACTION_CANCEL ||
                (android.os.Build.VERSION.SDK_INT >= 33 && it.actionMasked == MotionEvent.ACTION_POINTER_UP &&
                    it.flags and MotionEvent.FLAG_CANCELED != 0 && it.getToolType(it.actionIndex) != MotionEvent.TOOL_TYPE_FINGER)
        }.pointerInput(pageId) {
            try {
                awaitPointerEventScope {
                    var writing: PointerId? = null
                    var gesture: ElementGesture? = null
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pen = event.changes.firstOrNull { it.isPen() && it.pressed }
                        val finger = pen == null && event.changes.none { it.isPen() }
                        if (writing != null && finger && event.changes.count { it.pressed } > 1) {
                            live = null
                            writing = null
                            moving = null
                            gesture = null
                            continue
                        }
                        val start = pen ?: event.changes.singleOrNull()?.takeIf {
                            it.type == PointerType.Touch && !it.isConsumed
                        }
                        if (start != null && start.changedToDownIgnoreConsumed()) {
                            writing = start.id
                            live = null
                            moving = null
                            gesture = null
                            val sheet = model.document?.sheets?.find { it.page.id == pageId }
                            if (sheet != null && !model.busy && model.importing == null) {
                                val erase = model.ink.erasing || start.type == PointerType.Eraser || sideButton
                                val point = InkPoint(transform.points(start.position.x), transform.points(start.position.y))
                                val draw = pen != null || model.ink.finger || model.ink.lasso || model.ink.shapes
                                if (!model.ink.lasso && !model.ink.shapes && !sideButton && start.type != PointerType.Eraser) {
                                    val visible = sheet.layers.filter { it.visible && (sheet.page.retryFrom == null || it.id == sheet.activeId) }
                                    val selected = sheet.elements.find { e ->
                                        e.id == model.selected && visible.any { it.id == e.layerId }
                                    }
                                    val grip = selected?.box?.elementHandle(point, transform, density)
                                    if (model.selected != null && grip == null) {
                                        model.clearSelection()
                                        focus.clearFocus()
                                        start.consume()
                                        writing = null
                                        continue
                                    }
                                    val target = if (grip != null) selected else if (erase && draw) null else
                                        visible.asReversed().firstNotNullOfOrNull { layer ->
                                            sheet.elements.filter { it.layerId == layer.id && it.box.containsPoint(point) }
                                                .maxByOrNull { it.z }
                                        }
                                    gesture = ElementGesture(start, sheet.page, target, grip, draw || grip != null,
                                        selected != null, density)
                                    if (!erase) gesture.tape = sheet.tapes().lastOrNull { it.points.hitsTape(point, it.width) }
                                } else model.selected = null
                                focus.clearFocus()
                                model.editing = null
                                if (draw && gesture?.handle == null && model.writable(sheet)) {
                                    val selection = model.picked?.takeIf { model.ink.lasso && !erase &&
                                        it.pageId == sheet.page.id && it.layerId == sheet.activeId }?.items
                                    val handle = selection?.bounds?.handle(point, transform.points(16.dp.toPx()))
                                    if (handle == null) model.picked = null
                                    live = Session(sheet, model.ink, erase, selection, handle)
                                }
                            }
                        }
                        val change = event.changes.find { it.id == writing } ?: continue
                        // Compose dispatches a consumed synthetic up on Android ACTION_CANCEL.
                        val interrupted = canceled || (!change.pressed && change.isConsumed)
                        val action = gesture
                        if (action?.consume != false) event.changes.forEach { it.consume() }
                        if (action != null && !interrupted) {
                            change.historical.forEach { action.track(it.position) }
                            action.track(change.position)
                            val target = action.target
                            val tape = action.tape
                            if (tape != null && !change.pressed && action.distance <= 8f) {
                                live = null
                                val elapsed = change.uptimeMillis - action.down.uptimeMillis
                                if (change.isPen() || !guard.rejectFinger) {
                                    if (elapsed >= viewConfiguration.longPressTimeoutMillis)
                                        model.tapeMenu = pageId to tape
                                    else if (isElementTap(action.distance, elapsed))
                                        model.openedTapes[tape.id] = model.openedTapes[tape.id] != true
                                }
                            } else if (action.handle != null && target != null && action.distance > 8f) {
                                val page = action.page
                                val delta = change.position - action.down.position
                                val drag = target.box.drag(action.handle, transform.points(delta.x),
                                    transform.points(delta.y), page.width, page.height)
                                moving = Picked(elements = listOf(target)).transform(drag).elements.single()
                                if (!change.pressed) model.replaceElement(pageId, target, moving)
                            } else if (!change.pressed && isElementTap(action.distance, change.uptimeMillis - action.down.uptimeMillis)
                                && (target != null || action.wasSelected)) {
                                live = null
                                model.selected = target?.id
                                if (action.handle != null && target?.type == BlockType.TEXT) {
                                    val origin = Offset(transform.screen(target.x), transform.screen(target.y))
                                    model.editing = NotesModel.TextEdit(target.id, action.down.position - origin)
                                }
                            }
                        }
                        val session = live
                        if (session != null && !interrupted) {
                            val pressure = if (change.isPen()) change.pressure.coerceIn(0f, 1f) else .5f
                            for (past in change.historical) {
                                session.add(transform, past.position, pressure, past.uptimeMillis)
                            }
                            if (change.pressed || change.position != change.previousPosition) {
                                session.add(transform, change.position, pressure, change.uptimeMillis)
                            }
                            if (!change.pressed) session.finish(model,
                                if (session.brush.tool != InkTool.PEN) textRows.values.flatten() else emptyList())
                        }
                        if (!change.pressed || interrupted) {
                            live = null
                            moving = null
                            gesture = null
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
    fun Content(scope: BoxScope, model: NotesModel, original: Sheet, scale: PageScale, picked: Picked?, review: TapeReview?, element: @Composable (Element) -> Unit) = with(scope) {
        val current = live
        if (current?.recognize == true) LaunchedEffect(current) {
            snapshotFlow { current.anchor }.collectLatest { anchor ->
                delay(600)
                if (anchor == current.anchor) current.straighten()
            }
        }
        val preview = current?.preview
        val drag = moving
        val sheet = when {
            drag != null -> original.copy(elements = original.elements.map { if (it.id == drag.id) drag else it })
            preview != null && picked != null -> original.replacePicked(picked, preview)
            else -> original
        }
        val strokes = current?.changed ?: sheet.strokes
        val cache = remember { mutableMapOf<String, Pair<Stroke, Trace>>() }
        val traces = remember(strokes) {
            cache.keys.retainAll(strokes.mapTo(hashSetOf()) { it.id })
            strokes.associate { stroke ->
                val entry = cache[stroke.id]
                val trace = if (entry != null && entry.first == stroke) entry.second
                    else stroke.trace().also { cache[stroke.id] = stroke to it }
                stroke.id to trace
            }
        }
        val compare = model.comparing[sheet.page.id] == true
        for (layer in sheet.layers.filter { it.visible || (compare && it.hiddenForRetry) }) key(layer.id) {
            Box(Modifier.matchParentSize().alpha(if (layer.hiddenForRetry) .42f else 1f)) {
                val groups = remember(sheet.elements, strokes, layer.id) { sheet.drawGroups(layer.id, strokes) }
                val active = current?.takeIf { it.sheet.activeId == layer.id && !it.erase && !it.selecting }
                for (group in groups) {
                    val last = if (group.picture == null) active else null
                    Vectors(group.markers, traces, scale, last?.takeIf { it.brush.tool == InkTool.HIGHLIGHTER })
                    val pens = group.pens
                    var cursor = 0
                    for (entry in group.texts) {
                        val from = cursor
                        while (cursor < pens.size && pens[cursor].z < entry.z) cursor++
                        Vectors(pens.subList(from, cursor), traces, scale)
                        key(entry.id) { element(entry) }
                    }
                    Vectors(pens.subList(cursor, pens.size), traces, scale, last?.takeIf { it.brush.tool == InkTool.PEN })
                    group.picture?.let { image -> key(image.id) { element(image) } }
                }
            }
        }
        val tapes = sheet.tapes()
        val (open, closed) = tapes.partition {
            if (review == null) model.openedTapes[it.id] == true else review.revealed && it.id == review.id
        }
        if (open.isNotEmpty()) Canvas(Modifier.matchParentSize()) {
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = PaperColors.ink.copy(alpha = .23f).toArgb()
                strokeWidth = scale.points(1.dp.toPx())
            }
            scale(scale.pixelsPerPoint, pivot = Offset.Zero) {
                for (line in open) drawContext.canvas.nativeCanvas.drawPath(traces.getValue(line.id).path, border)
            }
        }
        Vectors(closed, traces, scale, current?.takeIf { !it.erase && !it.selecting && it.brush.tool == InkTool.TAPE })
        // 같은 쪽의 다른 가리개는 닫아 두고 이번 문제만 표시한다.
        review?.let { traces[it.id] }?.let { target ->
            Canvas(Modifier.matchParentSize()) {
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = PaperColors.selection.toArgb()
                    strokeWidth = scale.points(2.dp.toPx())
                }
                scale(scale.pixelsPerPoint, pivot = Offset.Zero) {
                    drawContext.canvas.nativeCanvas.drawPath(target.path, border)
                }
            }
        }
        if (picked != null || current?.selecting == true) Canvas(Modifier.matchParentSize()) {
            val color = PaperColors.selection
            val weight = scale.points(1.5.dp.toPx())
            scale(scale.pixelsPerPoint, pivot = Offset.Zero) {
                if (current?.selecting == true && current.handle == null && current.tip != null) {
                    drawContext.canvas.nativeCanvas.drawPath(current.loop, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = weight
                        this.color = color.toArgb()
                    })
                }
                (drag?.box ?: (preview ?: picked)?.bounds)?.let { box ->
                    drawRect(color, Offset(box.x, box.y), androidx.compose.ui.geometry.Size(box.w, box.h),
                        style = Outline(weight, pathEffect = PathEffect.dashPathEffect(floatArrayOf(weight * 4, weight * 2))))
                    for (corner in box.corners()) {
                        val pos = Offset(corner.x, corner.y)
                        drawCircle(color, weight * 3.5f, pos)
                        drawCircle(PaperColors.sheet, weight * 2.3f, pos)
                    }
                }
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
            val trace = live.trace
            drawContext.canvas.nativeCanvas.drawPath(trace.path, trace.paint)
        }
    }
}

internal fun PointerInputChange.isPen() = type == PointerType.Stylus || type == PointerType.Eraser

internal fun android.graphics.Canvas.drawMarkers(sheet: Sheet) {
    for (stroke in sheet.strokes) {
        if (stroke.tool != InkTool.HIGHLIGHTER || sheet.layers.none { it.id == stroke.layerId && it.visible }) continue
        val trace = stroke.trace()
        drawPath(trace.path, trace.paint)
    }
}
