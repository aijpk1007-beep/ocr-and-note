package kr.ocrnote.ui.note

import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush as Gradient
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.*
import kr.ocrnote.core.note.*
import android.os.SystemClock
import androidx.compose.ui.input.pointer.PointerEventType
import kotlinx.coroutines.*
import kr.ocrnote.data.InkTool
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

internal val LocalHover = staticCompositionLocalOf<HoverButton?> { null }

// The menu opens when a short press is released: BUTTON_RELEASE can arrive without a HOVER_MOVE on a stationary pen.
internal class HoverButton {
    private var button = PenButton()
    private var point = Offset.Zero
    private var touching = false
    private var lastPen = Long.MIN_VALUE
    var shortcut: ((Offset) -> Unit)? = null
        set(value) {
            reset()
            field = value
        }
    // A hover press puts an open menu away at once, so the stroke that may follow reaches the page.
    var dismiss: (() -> Boolean)? = null
    // Called for every pen contact start, before the canvas sees it.
    var penDown: ((Offset) -> Unit)? = null
    // Pen hovering over the screen: a position, or null when the pen left the hover range.
    var hover: ((Offset?) -> Unit)? = null

    /** A finger next to a pen is a palm: menu items ignore it. */
    fun penNear(now: Long = SystemClock.uptimeMillis()) = now - lastPen in 0..1000L

    private fun reset() {
        button = PenButton()
        touching = false
    }

    fun observe(event: MotionEvent) {
        val i = event.actionIndex
        if (event.getToolType(i) != MotionEvent.TOOL_TYPE_STYLUS) return
        val action = event.actionMasked
        lastPen = SystemClock.uptimeMillis()
        point = Offset(event.getX(i), event.getY(i))
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) penDown?.invoke(point)
        if (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER) hover?.invoke(point)
        if (action == MotionEvent.ACTION_HOVER_EXIT) hover?.invoke(null)
        if (shortcut == null) return
        val down = event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> touching = true
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> touching = false
            // Also sent just before the pen touches, so it is never taken as a release.
            MotionEvent.ACTION_HOVER_EXIT -> {
                lastPen = Long.MIN_VALUE
                return
            }
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                button.use()
                return
            }
        }
        val up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
        val contact = touching || up
        val began = down && !button.held
        val released = button.update(down, contact, event.eventTime)
        if (began && !contact && dismiss?.invoke() == true) button.use()
        if (released) shortcut?.invoke(point)
        if (up) touching = false
    }
}

private enum class Page { MAIN, PENS, COLORS, WHEEL, WIDTH, FAVORITES }

private val MenuSize = 140.dp
private val DotSize = 32.dp
private val RingSize = 192.dp
private val RingRadius = 74.dp
private val DotRadius = 50.dp

// Taps from the pen (or a finger far from the pen) only; a palm resting next to the pen is ignored.
@Composable
private fun Modifier.menuTap(onTap: () -> Unit): Modifier {
    val hover = LocalHover.current
    val tap by rememberUpdatedState(onTap)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val ignore = down.type == PointerType.Touch && hover?.penNear() == true
            down.consume()
            val up = waitForUpOrCancellation()
            if (up != null) {
                up.consume()
                if (!ignore) tap()
            }
        }
    }
}

// A pen (or mouse) resting on the item for a moment opens it; no press needed.
@Composable
private fun Modifier.menuHover(onHover: () -> Unit): Modifier {
    val hover by rememberUpdatedState(onHover)
    return pointerInput(Unit) {
        coroutineScope {
            var wait: Job? = null
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val pen = event.changes.any { it.type != PointerType.Touch }
                    when (event.type) {
                        PointerEventType.Enter -> if (pen) {
                            wait?.cancel()
                            wait = launch { delay(220); hover() }
                        }
                        PointerEventType.Exit -> { wait?.cancel(); wait = null }
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun Dot(label: String, modifier: Modifier = Modifier, size: Dp = DotSize, selected: Boolean = false,
                hover: (() -> Unit)? = null, tap: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(size).clip(CircleShape)
        .background(if (selected) colors.primaryContainer else colors.surface.copy(alpha = .55f), CircleShape)
        .border(1.dp, colors.outline.copy(alpha = .3f), CircleShape)
        .semantics { contentDescription = label; role = Role.Button; onClick(label) { tap(); true } }
        .then(if (hover != null) Modifier.menuHover(hover) else Modifier)
        .menuTap(tap), contentAlignment = Alignment.Center, content = content)
}

private fun Modifier.at(angle: Double, radius: Dp) = offset(
    (kotlin.math.cos(Math.toRadians(angle)) * radius.value).dp,
    (kotlin.math.sin(Math.toRadians(angle)) * radius.value).dp)

@Composable
internal fun QuickMenu(model: NotesModel) {
    val button = LocalHover.current ?: return
    val settings = model.ink
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    var anchor by remember(model) { mutableStateOf<Offset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var disc by remember { mutableStateOf(Rect.Zero) }
    var stripBox by remember { mutableStateOf(Rect.Zero) }
    // The round menu plus any row opened next to it.
    fun bounds() = if (stripBox == Rect.Zero) disc else Rect(minOf(disc.left, stripBox.left), minOf(disc.top, stripBox.top),
        maxOf(disc.right, stripBox.right), maxOf(disc.bottom, stripBox.bottom))
    var page by remember { mutableStateOf(Page.MAIN) }
    val state = remember { RadialMenuState() }
    var leaving by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    fun close() { state.close(); anchor = null; leaving = false; hint = false }
    // The pen leaving the screen also ends a tap on the menu with a hover exit, so wait a moment for a contact.
    LaunchedEffect(leaving) {
        if (leaving) { delay(450); close() }
    }
    DisposableEffect(model, button) {
        button.shortcut = { point ->
            if (!model.busy && settings.penButton.opens) {
                settings.exitSpecial()
                focus.clearFocus()
                model.clearSelection()
                page = Page.MAIN
                anchor = point - origin
                leaving = false
                state.open(point.x, point.y, with(density) { MenuSize.toPx() } / 2f)
                hint = !settings.menuHintSeen
                if (hint) settings.seeMenuHint()
            }
        }
        button.dismiss = {
            val open = anchor != null
            if (open) close()
            open
        }
        // Starting to write outside closes the menu; the stroke itself still reaches the page.
        button.penDown = { point ->
            leaving = false
            if (anchor != null && state.penDown(point in bounds())) close()
        }
        // The menu is centred on the pen tip, so far from its centre means the pen has moved away.
        button.hover = { point ->
            if (anchor != null) {
                if (point == null) leaving = true
                else {
                    leaving = false
                    state.resize(maxOf(bounds().width, bounds().height) / 2f)
                    if (state.hover(point.x, point.y)) close()
                }
            }
        }
        onDispose { button.shortcut = null; button.dismiss = null; button.penDown = null; button.hover = null }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        val point = anchor ?: return@Box
        BackHandler { close() }
        // The layout slot is always the round menu's square, so every page opens around the same centre.
        val slot = with(LocalDensity.current) { MenuSize.roundToPx() }
                val brush = settings.brush
        fun back() { page = Page.MAIN }
        fun apply(change: () -> Unit) {
            focus.clearFocus()
            model.clearSelection()
            settings.exitSpecial()
            settings.erasing = false
            change()
            settings.panel = false
        }
        val strip = page == Page.PENS || page == Page.FAVORITES || page == Page.WHEEL
        // A row opens beside the round menu, which stays where it is; the ring and arc replace the disc.
        val discPage = if (strip) Page.MAIN else page
        val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
        Layout(content = {
            MenuSurface(discPage, CircleShape, Modifier.semantics { contentDescription = "빠른 메뉴" }, { disc = it }) {
                when (discPage) {
                Page.MAIN -> Disc(MenuSize) {
                    PenArt(brush.activeNib, Color(brush.color), Modifier.size(60.dp).align(Alignment.Center)
                        .semantics { contentDescription = "펜 종류 펼치기"; role = Role.Button
                            onClick { page = Page.PENS; true } }
                        .menuHover { page = Page.PENS }.menuTap { page = Page.PENS })
                    Dot("실행 취소", Modifier.align(Alignment.Center).at(-135.0, DotRadius), tap = { model.replay(true) }) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null)
                    }
                    Dot("다시 실행", Modifier.align(Alignment.Center).at(-45.0, DotRadius), tap = { model.replay(false) }) {
                        Icon(Icons.AutoMirrored.Filled.Redo, null)
                    }
                    Dot("색 고르기", Modifier.align(Alignment.Center).at(0.0, DotRadius), hover = { page = Page.COLORS }, tap = { page = Page.COLORS }) {
                        Box(Modifier.size(20.dp).background(Color(brush.color), CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                    }
                    Dot("굵기 고르기", Modifier.align(Alignment.Center).at(180.0, DotRadius), hover = { page = Page.WIDTH }, tap = { page = Page.WIDTH }) {
                        Box(Modifier.size(mmDp(brush.mm, 3f, 22f)).background(
                            MaterialTheme.colorScheme.onSurface, CircleShape))
                    }
                    Dot("즐겨찾기 펜", Modifier.align(Alignment.Center).at(130.0, DotRadius), hover = { page = Page.FAVORITES }, tap = { page = Page.FAVORITES }) {
                        Icon(Icons.Default.Star, null)
                    }
                    Dot("펜 종류", Modifier.align(Alignment.Center).at(90.0, DotRadius), hover = { page = Page.PENS }, tap = { page = Page.PENS }) {
                        Icon(Icons.Default.Edit, null)
                    }
                    Dot("빠른 지우개", Modifier.align(Alignment.Center).at(50.0, DotRadius), selected = settings.erasing,
                        tap = { apply { settings.erasing = true }; close() }) { Icon(EraserIcon, null) }
                }
                Page.COLORS -> {
                    val colors = (settings.recent + settings.custom + PaperColors.palette).distinct().take(10)
                    Disc(RingSize) {
                        Dot("펜 모양으로 돌아가기", Modifier.align(Alignment.Center), 58.dp, tap = ::back) {
                            PenArt(brush.activeNib, Color(brush.color), Modifier.size(46.dp))
                        }
                        colors.forEachIndexed { i, color ->
                            Dot("고리 색 ${i + 1}", Modifier.align(Alignment.Center).at(-90.0 + i * 30.0, RingRadius), 26.dp,
                                color == brush.color, tap = { apply { settings.applyBrush(settings.brush.copy(color = color)) }; close() }) {
                                Box(Modifier.size(18.dp).background(Color(color), CircleShape))
                            }
                        }
                        Dot("무지개 색 고르기", Modifier.align(Alignment.Center).at(-90.0 + colors.size * 30.0, RingRadius), 26.dp,
                            tap = { page = Page.WHEEL }) {
                            Box(Modifier.size(18.dp).background(Gradient.sweepGradient(
                                (0..6).map { Color.hsv(it * 60f, 1f, 1f) }), CircleShape))
                        }
                    }
                }
                Page.WIDTH -> WidthArc(settings, ::back)
                    else -> Unit
                }
            }
            if (strip) MenuSurface(page, RoundedCornerShape(28.dp), Modifier, { stripBox = it }) {
                DisposableEffect(Unit) { onDispose { stripBox = Rect.Zero } }
                when (page) {
                Page.PENS -> Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    var preview by remember { mutableStateOf<Nib?>(null) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (nib in Nib.entries) {
                            Dot("펜 ${nib.label}", Modifier.padding(horizontal = 1.dp), if (nib == preview) 44.dp else 36.dp,
                                nib == brush.activeNib, hover = { preview = nib }, tap = {
                                apply {
                                    if (nib == Nib.HIGHLIGHT) settings.choose(InkTool.HIGHLIGHTER)
                                    else {
                                        settings.choose(InkTool.PEN)
                                        settings.applyBrush(settings.withNib(nib))
                                    }
                                }
                                close()
                            }) { PenArt(nib, Color(brush.color), Modifier.size(if (nib == preview) 40.dp else 32.dp)) }
                        }
                    }
                    Text((Nib.entries.firstOrNull { it == preview } ?: brush.activeNib).label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium)
                }
                Page.FAVORITES -> Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val saved = brush in settings.favorites
                    Dot(if (saved) "즐겨찾기 해제" else "즐겨찾기 추가", Modifier.padding(horizontal = 2.dp), 36.dp, saved,
                        tap = settings::favorite) {
                        Icon(if (saved) Icons.Default.Star else Icons.Default.StarBorder, null)
                    }
                    settings.favorites.forEachIndexed { i, item ->
                        Dot("즐겨찾기 펜 ${i + 1}", Modifier.padding(horizontal = 2.dp), 36.dp, item == brush, tap = {
                            apply { settings.applyBrush(item) }
                            close()
                        }) { PenArt(item.activeNib, Color(item.color), Modifier.size(30.dp)) }
                    }
                }
                Page.WHEEL -> Column(Modifier.padding(16.dp).width(184.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    var hs by remember { mutableStateOf(0f to 1f) }
                    var value by remember { mutableFloatStateOf(1f) }
                    val color = Color.hsv(hs.first, hs.second, value)
                    Canvas(Modifier.size(144.dp).pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val radius = size.width / 2f
                            fun pick(p: Offset) { hs = wheelHS(p.x / radius - 1, p.y / radius - 1) }
                            down.consume()
                            pick(down.position)
                            drag(down.id) { it.consume(); pick(it.position) }
                        }
                    }) {
                        drawCircle(Gradient.sweepGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }))
                        drawCircle(Gradient.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), radius = size.width / 2))
                        drawCircle(Color.Black.copy(alpha = 1 - value))
                        val angle = Math.toRadians(hs.first.toDouble())
                        val at = center + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * (hs.second * size.width / 2)
                        drawCircle(Color.Black, 6.dp.toPx(), at)
                        drawCircle(Color.White, 4.dp.toPx(), at)
                    }
                    Slider(value, { value = it })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot("무지개 색 적용", size = 36.dp, tap = {
                            apply { settings.addColor(color.toArgb()) }
                            close()
                        }) { Box(Modifier.size(24.dp).background(color, CircleShape)) }
                        Dot("색 고르기로 돌아가기", Modifier.padding(start = 12.dp), 36.dp, tap = { page = Page.COLORS }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                        }
                    }
                }
                    else -> Unit
                }
            }
        }, Modifier.fillMaxSize()) { items, c ->
            val loose = c.copy(minWidth = 0, minHeight = 0)
            val round = items[0].measure(loose)
            val w = c.maxWidth
            val h = c.maxHeight
            val (x, y) = roundMenuCenter(point.x.roundToInt(), point.y.roundToInt(), maxOf(slot, round.width, round.height), w, h)
            layout(w, h) {
                val rx = (x - round.width / 2).coerceIn(0, (w - round.width).coerceAtLeast(0))
                val ry = (y - round.height / 2).coerceIn(0, (h - round.height).coerceAtLeast(0))
                round.place(rx, ry)
                if (items.size > 1) {
                    val row = items[1].measure(loose)
                    val rowX = (rx + round.width / 2 - row.width / 2).coerceIn(0, (w - row.width).coerceAtLeast(0))
                    val above = ry - gap - row.height
                    val rowY = if (above >= 0) above else (ry + round.height + gap).coerceAtMost((h - row.height).coerceAtLeast(0))
                    row.place(rowX, rowY)
                }
            }
        }
        if (hint) Text("펜을 올려두면 펼쳐지고, 멀어지면 닫혀요",
            Modifier.offset { IntOffset((disc.center.x - origin.x).roundToInt() - 110.dp.roundToPx(),
                (disc.bottom - origin.y).roundToInt() + 8.dp.roundToPx()) }
                .width(220.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = .75f), RoundedCornerShape(12.dp))
                .padding(8.dp),
            style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun MenuSurface(key: Any, shape: Shape, modifier: Modifier, onBounds: (Rect) -> Unit, content: @Composable BoxScope.() -> Unit) {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(120)) }
    Box(modifier.graphicsLayer {
        alpha = .3f + .7f * progress.value
        scaleX = .85f + .15f * progress.value
        scaleY = scaleX
    }.onGloballyPositioned { onBounds(it.boundsInWindow()) }
        .clip(shape).background(MaterialTheme.colorScheme.surface.copy(alpha = .5f), shape)
        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .25f), shape)
        .pointerInput(Unit) { detectTapGestures {} }, content = content)
}

@Composable
private fun Disc(size: Dp, content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.size(size), content = content)

private const val ArcFrom = -1.15
private const val ArcTo = 1.15

// The arc is thin at one end and thick at the other, so its own thickness is the preview.
@Composable
private fun WidthArc(settings: InkSettings, back: () -> Unit) {
    val brush = settings.brush
    val kind = brush.kind
    val max = ((kind.maxMm - kind.minMm) / MM_STEP).roundToInt() + 1
    val current by rememberUpdatedState(brush)
    val color = Color(brush.color)
    val ink = MaterialTheme.colorScheme.onSurface
    val rest = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surface, ink, .22f)
    val hover = LocalHover.current
    fun set(angle: Double) {
        val units = arcValue(angle, ArcFrom, ArcTo, max)
        settings.applyBrush(current.withMm(kind.minMm + (units - 1) * MM_STEP))
    }
    Box(Modifier.size(MenuSize)) {
        Dot("펜 모양으로 돌아가기", Modifier.align(Alignment.Center), 58.dp, tap = back) {
            PenArt(brush.activeNib, color, Modifier.size(46.dp))
        }
        Text("%.2f".format(brush.mm) + "mm", Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelMedium)
        // Only the arc is drawn, on the right rim of the round disc; there is no card of its own.
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "굵기 호" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val c = Offset(size.width / 2f, size.height / 2f)
                if (down.type == PointerType.Touch && hover?.penNear() == true) return@awaitEachGesture
                fun pick(p: Offset) = set(kotlin.math.atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble()))
                down.consume()
                pick(down.position)
                drag(down.id) { it.consume(); pick(it.position) }
            }
        }) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val radius = 60.dp.toPx()
            val steps = 48
            val fraction = kind.fraction(brush.mm)
            for (i in 0 until steps) {
                val t = i / (steps - 1f)
                val angle = ArcFrom + (ArcTo - ArcFrom) * t
                val next = ArcFrom + (ArcTo - ArcFrom) * (i + 1) / (steps - 1f)
                val from = c + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * radius
                val to = c + Offset(kotlin.math.cos(next).toFloat(), kotlin.math.sin(next).toFloat()) * radius
                drawLine(if (t <= fraction) ink else rest, from, to,
                    strokeWidth = (2f + 9f * t).dp.toPx(), cap = StrokeCap.Round)
            }
            val angle = ArcFrom + (ArcTo - ArcFrom) * fraction
            val knob = c + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * radius
            drawCircle(Color.White, 8.dp.toPx(), knob)
            drawCircle(color, 5.5.dp.toPx(), knob)
        }
    }
}

// A small vector pen: each nib has its own tip and body shape; the body is painted in the current colour.
@Composable
internal fun PenArt(nib: Nib, color: Color, modifier: Modifier = Modifier) {
    val steel = Color(0xff9aa1ad)
    val gold = Color(0xffd4a93a)
    val dark = Color(0xff2b2b30)
    val outline = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f)
    Canvas(modifier) {
        val u = size.minDimension / 40f
        rotate(45f, center) {
            fun p(vararg xy: Float) = Path().apply {
                moveTo(xy[0] * u, xy[1] * u)
                for (k in 2 until xy.size step 2) lineTo(xy[k] * u, xy[k + 1] * u)
                close()
            }
            fun fill(path: Path, c: Color) { drawPath(path, c); drawPath(path, outline, style = Stroke(1f * u)) }
            fun body(half: Float, top: Float, bottom: Float, c: Color = color) {
                val at = Offset((20 - half) * u, top * u)
                val box = androidx.compose.ui.geometry.Size(2 * half * u, (bottom - top) * u)
                val r = androidx.compose.ui.geometry.CornerRadius(2.5f * u)
                drawRoundRect(c, at, box, r)
                drawRoundRect(outline, at, box, r, style = Stroke(1.1f * u))
            }
            when (nib) {
                Nib.FOUNTAIN -> {
                    body(4f, 1f, 22f)
                    drawRect(gold, Offset(15.5f * u, 20f * u), androidx.compose.ui.geometry.Size(9f * u, 2.5f * u))
                    // A split metal nib with a breather hole.
                    val tip = Path().apply {
                        moveTo(15.5f * u, 22.5f * u); lineTo(24.5f * u, 22.5f * u)
                        quadraticBezierTo(24f * u, 31f * u, 20f * u, 39f * u)
                        quadraticBezierTo(16f * u, 31f * u, 15.5f * u, 22.5f * u); close()
                    }
                    fill(tip, gold)
                    drawCircle(outline, 1.3f * u, Offset(20 * u, 28f * u))
                    drawLine(outline, Offset(20 * u, 29.5f * u), Offset(20 * u, 38.5f * u), 1f * u)
                }
                Nib.CALLIGRAPHY -> {
                    body(4f, 1f, 22f)
                    drawRect(gold, Offset(15.5f * u, 20f * u), androidx.compose.ui.geometry.Size(9f * u, 2.5f * u))
                    // A flat, slanted chisel nib.
                    fill(p(15.5f, 22.5f, 24.5f, 22.5f, 24.5f, 31f, 15.5f, 39f), gold)
                }
                Nib.PAINT -> {
                    body(4.5f, 1f, 21f)
                    fill(p(15f, 21f, 25f, 21f, 24f, 25f, 16f, 25f), steel)
                    val tip = Path().apply {
                        moveTo(15.5f * u, 25f * u); lineTo(24.5f * u, 25f * u)
                        quadraticBezierTo(28f * u, 33f * u, 20f * u, 40f * u)
                        quadraticBezierTo(12f * u, 33f * u, 15.5f * u, 25f * u); close()
                    }
                    fill(tip, dark)
                }
                Nib.BALL -> {
                    body(3f, 1f, 24f)
                    drawRect(steel, Offset(18.2f * u, 3f * u), androidx.compose.ui.geometry.Size(1.4f * u, 8f * u))
                    fill(p(17f, 24f, 23f, 24f, 20.9f, 35f, 19.1f, 35f), steel)
                    drawCircle(dark, 1.5f * u, Offset(20 * u, 36.2f * u))
                }
                Nib.SIGN -> {
                    body(4.5f, 1f, 25f)
                    drawRect(Color.White.copy(alpha = .5f), Offset(15.5f * u, 22f * u),
                        androidx.compose.ui.geometry.Size(9f * u, 3f * u))
                    fill(p(16.5f, 25f, 23.5f, 25f, 22f, 31f, 18f, 31f), dark)
                    // Round felt tip.
                    drawCircle(color, 3.4f * u, Offset(20 * u, 34.5f * u))
                    drawCircle(outline, 3.4f * u, Offset(20 * u, 34.5f * u), style = Stroke(1f * u))
                }
                Nib.BRUSH -> {
                    body(3f, 1f, 22f)
                    fill(p(16.5f, 22f, 23.5f, 22f, 22.5f, 26f, 17.5f, 26f), steel)
                    val tip = Path().apply {
                        moveTo(17f * u, 26f * u); lineTo(23f * u, 26f * u)
                        quadraticBezierTo(25.5f * u, 33f * u, 20.5f * u, 40f * u)
                        quadraticBezierTo(15f * u, 33f * u, 17f * u, 26f * u); close()
                    }
                    fill(tip, dark)
                }
                Nib.PENCIL -> {
                    body(4.2f, 1f, 24f)
                    // Metal band and an eraser end.
                    drawRect(steel, Offset(15.8f * u, 4f * u), androidx.compose.ui.geometry.Size(8.4f * u, 3f * u))
                    fill(p(15.8f, 24f, 24.2f, 24f, 20f, 36f), Color(0xffe6c48f))
                    drawPath(p(18.2f, 31f, 21.8f, 31f, 20f, 36f), dark)
                }
                Nib.MARKER -> {
                    body(6f, 1f, 22f)
                    fill(p(14f, 22f, 26f, 22f, 26f, 28f, 14f, 28f), dark)
                    // Wide square tip.
                    val tip = p(14.5f, 28f, 25.5f, 28f, 25.5f, 38f, 14.5f, 38f)
                    fill(tip, color)
                }
                Nib.HIGHLIGHT -> {
                    body(6f, 1f, 22f)
                    fill(p(14f, 22f, 26f, 22f, 26f, 27f, 14f, 27f), dark)
                    // Slanted chisel tip in a see-through colour.
                    fill(p(14f, 27f, 26f, 27f, 26f, 32f, 18f, 39f, 14f, 39f), color.copy(alpha = .6f))
                }
            }
        }
    }
}
