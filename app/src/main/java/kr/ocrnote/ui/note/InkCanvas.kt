package kr.ocrnote.ui.note

import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.ink.authoring.InProgressStrokesView
import kr.ocrnote.HIGHLIGHT_ALPHA
import kr.ocrnote.LivePen
import kr.ocrnote.addPolygon
import kr.ocrnote.PenSurface
import kr.ocrnote.ChiselPen
import kr.ocrnote.ChiselSurface
import kr.ocrnote.WetPen
import android.view.SurfaceView
import android.os.Build
import kr.ocrnote.chiselOutline
import kr.ocrnote.inkStrokes
import android.graphics.Matrix
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke as InkStroke
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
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
import kr.ocrnote.core.note.DIM_ALPHA

// 획을 누를 때 손가락 굵기를 감안한 여유(쪽 좌표).
private const val TAP_SLOP = 14f

// A single fill keeps a marker translucent even where its round segments overlap.
internal class Trace(val width: Float, val sensitivity: Int, tool: InkTool, color: Int, private val softInk: Boolean = false) {
    var interior: Pair<Path, Paint>? = null
    var meshes = emptyList<InkStroke>()
    fun draw(canvas: android.graphics.Canvas, renderer: CanvasStrokeRenderer, matrix: Matrix) {
        interior?.let { (area, brush) -> canvas.drawPath(area, brush) }
        if (meshes.isEmpty()) canvas.drawPath(path, paint)
        else if (softInk) {
            // 불투명하게 그린 획을 한 겹으로 합쳐 한 번만 반투명 처리한다. 한 획 안의 겹침은 진해지지 않는다.
            val layer = canvas.saveLayerAlpha(null, HIGHLIGHT_ALPHA)
            for (mesh in meshes) renderer.draw(canvas, mesh, matrix)
            canvas.restoreToCount(layer)
        } else for (mesh in meshes) renderer.draw(canvas, mesh, matrix)
    }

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

internal class TraceCache {
    private val entries = mutableMapOf<String, Pair<Stroke, Trace>>()

    fun retain(ids: Set<String>) { entries.keys.retainAll(ids) }

    fun get(line: Stroke, finished: InkStroke? = null): Trace {
        val old = entries[line.id]
        if (old != null && old.first == line) return old.second
        return line.trace(finished).also { entries[line.id] = line to it }
    }
}

internal fun Stroke.trace(finished: InkStroke? = null) = Trace(width, points.sensitivity, tool, color, softInk = points.nib == Nib.HIGHLIGHT).apply {
    points.interior(color)?.let { (polygon, argb) ->
        outline(polygon)
        interior = Path(path) to Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = argb }
        path.rewind()
    }
    if (tool == InkTool.TAPE) outline(points.tapeOutline(width))
    else if (points.nib == Nib.CALLIGRAPHY) chiselOutline().forEach(path::addPolygon)
    else if (points.nib != null) {
        meshes = inkStrokes(finished)
    } else if (points.band && points.style == LineStyle.SOLID) outline(points.bandOutline(width))
    else for (list in points.paths(width)) {
        for (i in list.indices) append(list[maxOf(0, i - 1)], list[i])
    }
}

private class Session(val sheet: Sheet, settings: InkSettings, val erase: Boolean, val selection: Picked?, val handle: Int?,
    view: PenSurface?, origin: IntOffset, chisel: ChiselSurface? = null) {
    val selecting = settings.lasso && !erase
    val shape = settings.shape.takeIf { settings.shapes && !erase }
    private val vertices = settings.vertices
    private var target: Stroke? = null
    private var wasSelected = false
    private var grip = -1
    private var tolerance = 0f
    private var moved = false

    fun selectShape(at: InkPoint, settings: InkSettings, radius: Float) {
        if (shape == null) return
        tolerance = radius / 3
        val lines = sheet.strokes.filter { it.tool == InkTool.SHAPE && it.layerId == sheet.activeId && it.points.samples.isNotEmpty() }
        val selected = lines.find { it.id == settings.shapeId }
        grip = selected?.points?.editable()?.shapeHandle(at, radius) ?: -1
        target = if (grip >= 0) selected else lines.filter {
            it.points.editable().hitsShape(at, radius*.6f + it.width/2)
        }.maxByOrNull { it.z }
        wasSelected = selected != null && selected == target
        settings.shapeId = target?.id
    }

    private val fixed = settings.fixed
    val recognize = !erase && !selecting && shape == null && settings.brush.tool == InkTool.PEN && settings.straighten
    var anchor by mutableStateOf<InkPoint?>(null)
    var preview by mutableStateOf<Picked?>(null)
    private var snapped by mutableStateOf<InkPoints?>(null)
    val loop = Path()
    private val previewStroke by lazy {
        Stroke(layerId = sheet.activeId, z = 0, tool = brush.tool, color = brush.color,
            width = brush.width, points = InkPoints(emptyList()))
    }

    private fun points() = snapped ?: InkPoints(samples, brush.sensitivity, nib = brush.activeNib.takeUnless { brush.tool == InkTool.TAPE },
        smoothing = brush.smoothing, angle = brush.angle)

    // 형광펜 글자 맞춤·직선·밑줄은 칠하는 동안에도 최종 결과(줄마다 한 칸)만 보여 준다.
    // 임시 자유 획을 따로 그리면 맞춤 결과와 겹쳐 진하게 보인다.
    val fitting = !erase && !selecting && shape == null && settings.brush.tool == InkTool.HIGHLIGHTER &&
        settings.brush.mode != MarkerMode.FREE
    var rows: () -> List<List<PdfBox>> = { emptyList() }
    private val reach get() = if (brush.tool == InkTool.HIGHLIGHTER) brush.reach else MarkerReach.FULL
    private var cachedTraces: List<Trace> = emptyList()
    private var cachedCount = -1

    val traces: List<Trace> get() {
        if (!fitting || snapped != null) return listOf(trace)
        if (cachedCount != samples.size) {
            cachedCount = samples.size
            val ink = InkPoints(samples.toList(), brush.sensitivity, smoothing = brush.smoothing).copy(style = brush.style)
            val underline = brush.mode == MarkerMode.UNDERLINE
            cachedTraces = marks(ink, if (underline) brush.width / 8 else brush.width, brush.mode, rows(), reach).map { mark ->
                previewStroke.copy(tool = if (underline) InkTool.PEN else InkTool.HIGHLIGHTER,
                    width = mark.width, points = mark.points).trace()
            }
        }
        return cachedTraces
    }

    val trace get() = previewStroke.copy(points = points().copy(style = brush.style), width = brush.drawWidth,
        tool = if (snapped == null) brush.tool else InkTool.SHAPE).trace()

    private var pen: WetPen? = run {
        val brush = settings.brush
        val wet = !erase && !selecting && shape == null && brush.tool != InkTool.TAPE && brush.style == LineStyle.SOLID &&
            !(brush.tool == InkTool.HIGHLIGHTER && brush.mode != MarkerMode.FREE)
        when {
            // 형광펜은 앞 버퍼 대신 일반 그리기로 보여 줘서 젖은 획도 저장된 획과 똑같이 그린다.
            !wet || brush.activeNib == Nib.HIGHLIGHT -> null
            // 서예펜은 Ink 붓이 아니라 윤곽선을 앞 버퍼에 그린다(안드로이드 10 이상).
            brush.activeNib == Nib.CALLIGRAPHY -> if (Build.VERSION.SDK_INT >= 29)
                chisel?.takeIf { it.ready }?.let { ChiselPen(it, brush.sensitivity, brush.angle, origin) } else null
            else -> view?.let { LivePen(it, brush.activeNib, brush.sensitivity, origin) }
        }
    }
    val frontBuffered get() = pen != null && snapped == null
    val editingShape get() = target != null
    fun clear() = pen?.clear()

    fun straighten() {
        snapped = recognizeShape(samples)
    }

    fun previewDrawn() {
        if (snapped == null) return
        pen?.handoff(emptyList(), samples)
        pen = null
    }

    val brush = settings.brush
    val radius = settings.radius
    val whole = settings.whole
    val samples = ArrayList<InkPoint>()
    var changed by mutableStateOf<List<Stroke>?>(null)
    var tip by mutableStateOf<InkPoint?>(null)
    // 지나온 자리. 펜 버튼 신호가 늦게 오면 처음부터 다시 지우는 데 쓴다.
    private val path = ArrayList<InkPoint>()
    private var lastTime = Long.MIN_VALUE

    fun add(scale: PageScale, pos: Offset, pressure: Float, time: Long, tilt: Float = 0f, ending: Boolean = false) {
        if (time < lastTime || !pos.x.isFinite() || !pos.y.isFinite()) return
        val dt = if (lastTime == Long.MIN_VALUE) 0 else (time - lastTime).toInt()
        lastTime = time
        val raw = InkPoint(scale.points(pos.x), scale.points(pos.y), pressure, dt, tilt.coerceIn(0f, 1.5707963f))
        val previous = tip
        path.add(raw)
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
            val start = samples.first()
            val old = target
            if (old != null) {
                if (hypot(raw.x-start.x,raw.y-start.y) > tolerance) moved = true
                if (moved) {
                    val next = old.points.editable().dragShape(grip,start,raw,sheet.page.width,sheet.page.height)
                    changed = sheet.strokes.map { if (it.id == old.id) old.copy(points = next) else it }
                }
            } else snapped = if (shape == ShapeKind.ARROW) arrow(start,raw)
                else shapePoints(shape,start,raw,fixed,vertices).let {
                    if (it.figure == null) it.copy(figure = Figure(shape)) else it
                }
            tip = raw
        } else if (erase) {
            rub(raw)
        } else {
            if (recognize) {
                val last = anchor
                if (last == null || hypot(last.x - raw.x, last.y - raw.y) > 3f) {
                    anchor = raw
                    snapped = null
                } else if (snapped != null) return
            }
            val point = if (brush.tool == InkTool.TAPE) stabilize(previous, raw, brush.smoothing) else raw
            samples.add(point)
            if (!ending) pen?.append(samples, previous, brush.drawWidth, brush.color, brush.smoothing, scale.pixelsPerPoint)
            tip = point
        }
    }

    private fun rub(raw: InkPoint) {
        val previous = tip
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
    }

    /** Erases along everything [other] has drawn so far. */
    fun takeOver(other: Session) {
        for (raw in other.path) {
            path.add(raw)
            rub(raw)
        }
        lastTime = other.lastTime
    }

    fun finish(model: NotesModel, rows: List<List<PdfBox>>) {
        if (selecting) {
            if (handle == null) model.picked = sheet.pick(samples)
            else preview?.let { model.replaceSelection(it) }
        } else if (!erase) {
            target?.let { old ->
                if (!moved) model.ink.shapeMenu = !wasSelected || !model.ink.shapeMenu
                else changed?.find { it.id == old.id }?.let {
                    model.commitInk(sheet.page.id,sheet.activeId,listOf(old),listOf(it))
                }
                return
            }
            if (shape != null && (samples.first().let { it.x == tip?.x && it.y == tip?.y } ||
                    snapped?.samples?.distinct()?.size == 1)) return
            val stroke = Stroke(layerId = sheet.activeId, z = sheet.nextZ(),
                tool = if (snapped != null) InkTool.SHAPE else brush.tool,
                color = brush.color, width = brush.width, points = points())
            val ink = stroke.points.copy(style = brush.style)
            val underline = stroke.tool == InkTool.HIGHLIGHTER && brush.mode == MarkerMode.UNDERLINE
            val parts = if (stroke.tool == InkTool.HIGHLIGHTER || stroke.tool == InkTool.TAPE)
                marks(ink, if (underline) brush.width / 8 else brush.width, brush.mode, rows,
                    if (stroke.tool == InkTool.HIGHLIGHTER) brush.reach else MarkerReach.FULL)
            else listOf(Mark(ink, stroke.width))
            val stamp = model.stamp(samples.map { it.dt })
            val added = parts.mapIndexed { index, mark ->
                Stroke(layerId = stroke.layerId, z = stroke.z + index, color = stroke.color,
                    tool = if (underline) InkTool.PEN else stroke.tool, width = mark.width, points = mark.points,
                    recordingId = stamp?.recordingId, recordingMs = stamp?.ms ?: 0)
            }
            model.commitInk(sheet.page.id, sheet.activeId, emptyList(), added)
            pen?.handoff(added, samples)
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

internal val LocalFrontBuffer = staticCompositionLocalOf { true }

internal class PageInk {
    val reading = mutableStateMapOf<String, Boolean>()
    val textRows = mutableMapOf<String, List<List<PdfBox>>>()
    private var moving by mutableStateOf<Element?>(null)
    private var activeSession by mutableStateOf<Session?>(null)
    private var live: Session?
        get() = activeSession
        set(value) {
            activeSession?.clear()
            activeSession = value
        }
    private var bufferOrigin = IntOffset.Zero
    private var surface: PenSurface? = null
    private var chisel: ChiselSurface? = null
    // Compose owns the page-local coordinates and pointer identity. The spy supplies only
    // stylus metadata. Android pointer IDs are independent of Compose PointerIds.
    private class Axes(val time: Long, val pressure: Float, val tilt: Float)
    private class PenEvent(event: MotionEvent, index: Int) {
        val time = event.eventTime
        val id = event.getPointerId(index)
        val down = index == event.actionIndex && (event.actionMasked == MotionEvent.ACTION_DOWN ||
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)
        val sideButton = event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        val tilt = event.getAxisValue(MotionEvent.AXIS_TILT, index)
        val history = if (event.actionMasked != MotionEvent.ACTION_MOVE) emptyList() else
            List(event.historySize) { h ->
                Axes(event.getHistoricalEventTime(h), event.getHistoricalPressure(index, h).coerceIn(0f, 1f),
                    event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, index, h))
            }
    }

    private var penEvent: PenEvent? = null
    private var canceledUpTime: Long? = null

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun Modifier.inkInput(pageId: String, scale: PageScale, model: NotesModel): Modifier {
        val transform by rememberUpdatedState(scale)
        val focus = LocalFocusManager.current
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val guard = remember(density) { PanelInput(48 * density, 8 * density, Long.MAX_VALUE) }
        val host = LocalView.current
        return motionEventSpy { event ->
            guard.observe(event)
            val index = (0 until event.pointerCount).firstOrNull {
                event.getToolType(it) == MotionEvent.TOOL_TYPE_STYLUS ||
                    event.getToolType(it) == MotionEvent.TOOL_TYPE_ERASER
            }
            penEvent = index?.let { PenEvent(event, it) }
            if (index != null) {
                if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) surface?.view?.eagerInit()
                if (event.actionMasked == MotionEvent.ACTION_DOWN) host.requestUnbufferedDispatch(event)
            }
            canceledUpTime = event.eventTime.takeIf {
                android.os.Build.VERSION.SDK_INT >= 33 && event.actionMasked == MotionEvent.ACTION_POINTER_UP &&
                    event.flags and MotionEvent.FLAG_CANCELED != 0
            }
        }.pointerInput(pageId) {
            try {
                awaitPointerEventScope {
                    var writing: PointerId? = null
                    var androidPenId: Int? = null
                    var downTime = 0L
                    var gesture: ElementGesture? = null
                    var laserTrail: LaserTrail? = null
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val axes = penEvent
                        penEvent = null
                        val canceled = canceledUpTime
                        canceledUpTime = null
                        val pen = event.changes.firstOrNull { it.isPen() && it.pressed }
                        val finger = pen == null && event.changes.none { it.isPen() }
                        if (writing != null && finger && event.changes.count { it.pressed } > 1) {
                            live = null
                            writing = null
                            moving = null
                            gesture = null
                            continue
                        }
                        if (model.ink.laser) {
                            // 레이저 포인터: 저장하지 않고 화면에만 잠깐 그린다.
                            val tip = pen ?: event.changes.firstOrNull { it.type == PointerType.Touch }
                            val board = model.ink.laserBoard
                            if (tip != null) {
                                val now = SystemClock.uptimeMillis()
                                if (laserTrail == null && tip.pressed) laserTrail = board.begin(pageId, model.ink)
                                laserTrail?.let { trail ->
                                    if (tip.pressed) board.add(trail, transform.points(tip.position.x),
                                        transform.points(tip.position.y), now)
                                    else { board.lift(trail, now); laserTrail = null }
                                }
                                event.changes.forEach { it.consume() }
                            } else laserTrail?.let { board.lift(it, SystemClock.uptimeMillis()); laserTrail = null }
                            continue
                        }
                        val start = pen ?: event.changes.singleOrNull()?.takeIf {
                            it.type == PointerType.Touch && !it.isConsumed &&
                                !(guard.rejectFinger && (model.selected != null || model.picked != null || model.ink.shapeMenu))
                        }
                        if (start != null && start.changedToDownIgnoreConsumed()) {
                            writing = start.id
                            val down = axes?.takeIf { start.isPen() && it.down && it.time == start.uptimeMillis }
                            androidPenId = down?.id
                            downTime = start.uptimeMillis
                            val sideButton = down?.sideButton == true && model.ink.penButton.erases
                            live = null
                            moving = null
                            gesture = null
                            val sheet = model.document?.sheets?.find { it.page.id == pageId }
                            if (sheet != null && !model.busy && model.importing == null) {
                                val erase = model.ink.erasing || start.type == PointerType.Eraser || sideButton
                                val point = InkPoint(transform.points(start.position.x), transform.points(start.position.y))
                                val draw = pen != null || (model.ink.finger && !model.player.open) || model.ink.lasso || model.ink.shapes
                                if (!model.ink.lasso && !model.ink.shapes && !sideButton && start.type != PointerType.Eraser) {
                                    val visible = sheet.layers.filter { it.visible && (sheet.page.retryFrom == null || it.id == sheet.activeId) }
                                    val selected = sheet.elements.find { e ->
                                        e.id == model.selected && visible.any { it.id == e.layerId }
                                    }
                                    val grip = selected?.box?.elementHandle(point, transform, density)
                                    // Let BasicTextField handle cursor placement and long-press selection.
                                    if (selected != null && model.editing?.id == selected.id && selected.box.containsPoint(point)) {
                                        writing = null
                                        continue
                                    }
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
                                    live = Session(sheet, model.ink, erase, selection, handle, surface, bufferOrigin, chisel).also {
                                        it.rows = { textRows.values.flatten() }
                                        it.selectShape(point,model.ink,transform.points(16.dp.toPx()))
                                        if (model.ink.shapeId == null) model.ink.shapeMenu = false
                                    }
                                }
                            }
                        }
                        val change = event.changes.find { it.id == writing } ?: continue
                        // Compose dispatches a consumed synthetic up on Android ACTION_CANCEL.
                        // FLAG_CANCELED applies only to the pointer going up, never to a pen
                        // still down in the same event (e.g. Android just rejected a palm).
                        val interrupted = !change.pressed && (change.isConsumed || canceled == change.uptimeMillis)
                        // 닿기가 버튼 누름보다 먼저 온 기기: 곧바로 눌리면 이 획 전체를 지우개로 바꾼다.
                        val drawn = live
                        if (drawn != null && !drawn.erase && !interrupted && model.ink.penButton.erases &&
                            change.isPen() && change.uptimeMillis - downTime <= PEN_LATE_BUTTON_MS &&
                            axes?.let { it.sideButton && it.id == androidPenId && it.time == change.uptimeMillis } == true) {
                            live = Session(drawn.sheet, model.ink, true, null, null, surface, bufferOrigin)
                                .also { it.takeOver(drawn) }
                            gesture = null
                            model.picked = null
                        }
                        val action = gesture
                        if (action?.consume != false) event.changes.forEach { it.consume() }
                        if (action != null && !interrupted) {
                            change.forEachMoveSample { _, past -> action.track(past.position) }
                            action.track(change.position)
                            val target = action.target
                            val tape = action.tape
                            val sheetNow = model.document?.sheets?.find { it.page.id == pageId }
                            if (model.player.open && !change.pressed && target == null && tape == null && sheetNow != null &&
                                isElementTap(action.distance, change.uptimeMillis - action.down.uptimeMillis)) {
                                // 재생 막대가 열려 있으면 획을 눌러 그 시점부터 듣는다.
                                val point = InkPoint(transform.points(change.position.x), transform.points(change.position.y))
                                val hit = sheetNow.strokes.lastOrNull { line ->
                                    line.recordingId != null && line.tool != InkTool.TAPE &&
                                        sheetNow.layers.any { it.id == line.layerId && it.visible } &&
                                        line.points.hitsTape(point, line.width + TAP_SLOP)
                                }
                                if (hit != null) model.player.playAt(hit.recordingId, hit.recordingMs)
                            }
                            // 바로가기: 손가락 탭이나 펜 짧은 탭은 이동하고, 길게 그으면 그대로 필기가 된다.
                            if (!change.pressed && sheetNow != null && target == null && tape == null && action.handle == null &&
                                !model.ink.lasso && !model.ink.shapes && !model.ink.erasing &&
                                (change.isPen() || !guard.rejectFinger) &&
                                isElementTap(action.distance, change.uptimeMillis - action.down.uptimeMillis)) {
                                val doc = model.document
                                val hit = doc?.shortcutAt(sheetNow, transform.points(change.position.x), transform.points(change.position.y))
                                if (hit != null) {
                                    live = null
                                    model.followShortcut(sheetNow, hit)
                                }
                            }
                            if (tape != null && !change.pressed && action.distance <= 8f) {
                                live = null
                                val elapsed = change.uptimeMillis - action.down.uptimeMillis
                                if (change.isPen() || !guard.rejectFinger) {
                                    if (elapsed >= viewConfiguration.longPressTimeoutMillis)
                                        model.tapeMenu = pageId to tape
                                    else if (isElementTap(action.distance, elapsed)) {
                                        val open = model.openedTapes[tape.id] != true
                                        val group = sheetNow?.tapeGroup(tape) ?: setOf(tape.id)
                                        for (id in group) if (open) model.openedTapes[id] = true else model.openedTapes.remove(id)
                                    }
                                }
                            } else if (action.handle != null && target != null && action.distance > 8f) {
                                val page = action.page
                                val delta = change.position - action.down.position
                                val drag = target.box.drag(action.handle, transform.points(delta.x),
                                    transform.points(delta.y), page.width, page.height)
                                moving = Picked(elements = listOf(target)).transform(drag, keepText = true).elements.single()
                                if (!change.pressed) model.replaceElement(pageId, target, moving)
                            } else if (!change.pressed && isElementTap(action.distance, change.uptimeMillis - action.down.uptimeMillis)
                                && (target != null || action.wasSelected)) {
                                live = null
                                if (target?.recordingId != null && model.player.open) model.player.playAt(target.recordingId, target.recordingMs)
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
                            val matched = axes?.takeIf { change.isPen() && it.id == androidPenId && it.time == change.uptimeMillis }
                            val tilt = matched?.tilt ?: session.tip?.tilt ?: 0f
                            change.forEachMoveSample { index, past ->
                                val sample = matched?.history?.getOrNull(index)?.takeIf { it.time == past.uptimeMillis }
                                session.add(transform, past.position, sample?.pressure ?: pressure, past.uptimeMillis,
                                    sample?.tilt ?: tilt)
                            }
                            if (change.pressed || change.position != change.previousPosition || session.frontBuffered) {
                                val stationaryUp = !change.pressed && change.position == change.previousPosition
                                val last = session.tip?.takeIf { stationaryUp }
                                session.add(transform, change.position, last?.pressure ?: pressure, change.uptimeMillis,
                                    last?.tilt ?: tilt, ending = !change.pressed)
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

    // At 5x zoom a page-sized front buffer can exceed the GPU texture limit.
    // Move a window-sized surface with the viewport and translate page coordinates once on down.
    @Composable
    private fun BoxScope.FrontBuffer(calligraphy: Boolean) {
        val host = LocalView.current
        var offset by remember { mutableStateOf(IntOffset.Zero) }
        val modifier = Modifier.matchParentSize().zIndex(-1f)
            .onGloballyPositioned { offset = (-it.positionInRoot()).round() }
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val child = measurable.measure(Constraints.fixed(
                    minOf(width, host.rootView.width.coerceAtLeast(1)), minOf(height, host.rootView.height.coerceAtLeast(1))))
                layout(width, height) {
                    bufferOrigin = IntOffset(offset.x.coerceIn(0, width - child.width),
                        offset.y.coerceIn(0, height - child.height))
                    child.place(bufferOrigin)
                }
            }
        AndroidView(modifier = modifier, factory = { context ->
            InProgressStrokesView(context).also { surface = PenSurface(it) }
        }, onRelease = { if (surface?.view === it) surface = null })
        // 화면 크기 버퍼를 하나 더 쓰므로 서예펜을 고른 동안에만 만든다.
        if (calligraphy && Build.VERSION.SDK_INT >= 29) AndroidView(modifier = modifier, factory = { context ->
            SurfaceView(context).also { chisel = ChiselSurface(it) }
        }, onRelease = { view ->
            chisel?.takeIf { it.view === view }?.let { it.release(); chisel = null }
        })
    }

    @Composable
    fun Content(scope: BoxScope, model: NotesModel, original: Sheet, scale: PageScale, picked: Picked?, interactive: Boolean, review: TapeReview? = null, element: @Composable (Element) -> Unit) = with(scope) {
        val current = live
        if (current?.recognize == true) LaunchedEffect(current) {
            snapshotFlow { current.anchor }.collectLatest { anchor ->
                delay(800)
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
        val cache = remember { TraceCache() }
        val ids = remember(strokes) { strokes.mapTo(hashSetOf()) { it.id } }
        val visible = remember(strokes, sheet.layers) {
            val layers = sheet.layers.filter { it.visible }.mapTo(hashSetOf()) { it.id }
            strokes.filter { it.layerId in layers }.associateBy { it.id }
        }
        SideEffect {
            cache.retain(ids)
            surface?.reconcile(visible)
            if (Build.VERSION.SDK_INT >= 29) chisel?.reconcile(visible.keys)
        }
        val dims = model.player.takeIf { it.open }?.let { player -> player::dims }
        val compare = model.comparing[sheet.page.id] == true
        for (layer in sheet.layers.filter { it.visible || (compare && it.hiddenForRetry) }) key(layer.id) {
            Box(Modifier.matchParentSize().alpha(if (layer.hiddenForRetry) .42f else 1f)) {
                val groups = remember(sheet.elements, strokes, layer.id) { sheet.drawGroups(layer.id, strokes) }
                val active = current?.takeIf { it.sheet.activeId == layer.id && !it.erase && !it.selecting }
                for (group in groups) {
                    val last = if (group.picture == null) active else null
                    Vectors(group.markers, cache, surface, chisel, scale, dims, last?.takeIf { it.brush.tool == InkTool.HIGHLIGHTER })
                    val pens = group.pens
                    var cursor = 0
                    for (entry in group.texts) {
                        val from = cursor
                        while (cursor < pens.size && pens[cursor].z < entry.z) cursor++
                        Vectors(pens.subList(from, cursor), cache, surface, chisel, scale, dims)
                        key(entry.id) { element(entry) }
                    }
                    Vectors(pens.subList(cursor, pens.size), cache, surface, chisel, scale, dims, last?.takeIf { it.brush.tool == InkTool.PEN })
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
                for (line in open) drawContext.canvas.nativeCanvas.drawPath(cache.get(line).path, border)
            }
        }
        Vectors(closed, cache, surface, chisel, scale, dims, current?.takeIf { !it.erase && !it.selecting && it.brush.tool == InkTool.TAPE })
        // 같은 쪽의 다른 가리개는 닫아 두고 이번 문제만 표시한다.
        review?.let { target -> tapes.find { it.id == target.id } }?.let { target ->
            Canvas(Modifier.matchParentSize()) {
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = PaperColors.selection.toArgb()
                    strokeWidth = scale.points(2.dp.toPx())
                }
                scale(scale.pixelsPerPoint, pivot = Offset.Zero) {
                    drawContext.canvas.nativeCanvas.drawPath(cache.get(target).path, border)
                }
            }
        }
        if (interactive && LocalFrontBuffer.current && LocalView.current.isHardwareAccelerated) {
            FrontBuffer(model.ink.brush.activeNib == Nib.CALLIGRAPHY)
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
        if (interactive && model.ink.shapes) strokes.find {
            it.id == model.ink.shapeId && it.layerId == sheet.activeId && it.id in visible
        }?.let { line ->
            Canvas(Modifier.matchParentSize()) {
                val points = line.points.editable()
                val handles = points.grips(scale.points(32.dp.toPx())).map { Offset(scale.screen(it.x),scale.screen(it.y)) }
                val color = PaperColors.selection
                if (handles.size == 5) {
                    for (i in 0..3) drawLine(color,handles[i],handles[(i+1)%4],1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),4.dp.toPx())))
                    drawLine(color,(handles[0]+handles[1])/2f,handles.last(),1.dp.toPx())
                }
                for (pos in handles) {
                    drawCircle(color,7.dp.toPx(),pos)
                    drawCircle(PaperColors.sheet,4.5.dp.toPx(),pos)
                }
            }
        }
        if (interactive) LaserOverlay(model.ink.laserBoard, sheet.page.id, scale)
        if (current?.erase == true) Canvas(Modifier.matchParentSize()) {
            val tip = current.tip ?: return@Canvas
            drawCircle(PaperColors.selection, scale.screen(current.radius),
                Offset(scale.screen(tip.x), scale.screen(tip.y)), style = Outline(1.dp.toPx()))
        }
    }
}

@Composable
private fun BoxScope.Vectors(lines: List<Stroke>, cache: TraceCache, surface: PenSurface?, chisel: ChiselSurface?,
    transform: PageScale,
    dims: ((Stroke) -> Boolean)?, live: Session? = null) {
    // Robolectric's recording canvas cannot compile Ink's mesh shader.
    val softwarePreview = !LocalFrontBuffer.current
    val renderer = remember(softwarePreview) {
        @Suppress("RestrictedApi")
        if (softwarePreview) CanvasStrokeRenderer.create(forcePathRendering = true)
        else CanvasStrokeRenderer.create()
    }
    val matrix = remember(transform.pixelsPerPoint) {
        Matrix().apply { setScale(transform.pixelsPerPoint, transform.pixelsPerPoint) }
    }
    if (lines.isNotEmpty()) Canvas(Modifier.matchParentSize()) {
        scale(transform.pixelsPerPoint, pivot = Offset.Zero) {
            for (line in lines) {
                val canvas = drawContext.canvas.nativeCanvas
                // 재생 중에는 아직 쓰지 않은 시점의 획을 흐리게 한다.
                val faded = dims?.invoke(line) == true
                if (faded) canvas.saveLayerAlpha(null, DIM_ALPHA)
                if (surface == null) cache.get(line).draw(canvas, renderer, matrix)
                else surface.draw(line) { cache.get(line, it).draw(canvas, renderer, matrix) }
                if (Build.VERSION.SDK_INT >= 29) chisel?.drawn(line.id)
                if (faded) canvas.restore()
            }
        }
    }
    if (live != null && !live.frontBuffered && !live.editingShape) Canvas(Modifier.matchParentSize()) {
        if (live.tip != null) scale(transform.pixelsPerPoint, pivot = Offset.Zero) {
            for (trace in live.traces) trace.draw(drawContext.canvas.nativeCanvas, renderer, matrix)
            live.previewDrawn()
        }
    }
}

// A batched MOVE can overlap an already delivered event. Never replay the overlap
// or attach history to DOWN/UP, including when Android reuses a pointer ID.
private inline fun PointerInputChange.forEachMoveSample(block: (Int, HistoricalChange) -> Unit) {
    if (!previousPressed || !pressed) return
    var after = previousUptimeMillis
    historical.forEachIndexed { index, past ->
        if (past.uptimeMillis > after && past.uptimeMillis < uptimeMillis) {
            block(index, past)
            after = past.uptimeMillis
        }
    }
}

internal fun PointerInputChange.isPen() = type == PointerType.Stylus || type == PointerType.Eraser

internal fun android.graphics.Canvas.drawMarkers(sheet: Sheet) {
    val renderer = CanvasStrokeRenderer.create()
    val transform = Matrix()
    for (stroke in sheet.strokes) {
        if (stroke.tool != InkTool.HIGHLIGHTER || sheet.layers.none { it.id == stroke.layerId && it.visible }) continue
        stroke.trace().draw(this, renderer, transform)
    }
}
