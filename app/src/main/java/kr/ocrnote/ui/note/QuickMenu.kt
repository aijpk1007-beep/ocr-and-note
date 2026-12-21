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
import kr.ocrnote.data.InkTool
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

internal val LocalHover = staticCompositionLocalOf<HoverButton?> { null }

// The menu opens on the press itself: BUTTON_PRESS can arrive without a HOVER_MOVE on a stationary pen.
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
    // Called for every pen contact start, before the canvas sees it.
    var penDown: ((Offset) -> Unit)? = null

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
        if (shortcut == null) return
        val down = event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> touching = true
            MotionEvent.ACTION_HOVER_EXIT -> {
                lastPen = Long.MIN_VALUE
                if (down || touching) reset()
                return
            }
            MotionEvent.ACTION_CANCEL -> return reset()
        }
        val up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
        if (button.update(down, touching || up)) shortcut?.invoke(point)
        if (up) touching = false
    }
}

private enum class Page { MAIN, PENS, COLORS, WHEEL, WIDTH, FAVORITES }

private val MenuSize = 176.dp
private val DotSize = 40.dp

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

@Composable
private fun Dot(label: String, modifier: Modifier = Modifier, size: Dp = DotSize, selected: Boolean = false,
                tap: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(size).clip(CircleShape)
        .background(if (selected) colors.primaryContainer else colors.surface.copy(alpha = .9f), CircleShape)
        .border(1.dp, colors.outline.copy(alpha = .4f), CircleShape)
        .semantics { contentDescription = label; role = Role.Button; onClick(label) { tap(); true } }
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
    var anchor by remember(model) { mutableStateOf<Offset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var page by remember { mutableStateOf(Page.MAIN) }
    DisposableEffect(model, button) {
        button.shortcut = { point ->
            if (!model.busy) when (settings.singlePress) {
                PenAction.MENU -> if (anchor != null) anchor = null else {
                    settings.exitSpecial()
                    focus.clearFocus()
                    model.clearSelection()
                    page = Page.MAIN
                    anchor = point - origin
                }
                PenAction.ERASE -> settings.erasing = !settings.erasing
                PenAction.NONE -> Unit
            }
        }
        // Starting to write outside closes the menu; the stroke itself still reaches the page.
        button.penDown = { point -> if (anchor != null && point !in bounds) anchor = null }
        onDispose { button.shortcut = null; button.penDown = null }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        val point = anchor ?: return@Box
        BackHandler { anchor = null }
        // The layout slot is always the round menu's square, so every page opens around the same centre.
        val slot = with(LocalDensity.current) { MenuSize.roundToPx() }
        val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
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
        val round = page == Page.MAIN || page == Page.COLORS
        val shape = if (round) CircleShape else RoundedCornerShape(28.dp)
        val progress = remember(page) { Animatable(0f) }
        LaunchedEffect(page) { progress.animateTo(1f, tween(120)) }
        Box(Modifier.layout { measurable, bounds ->
            val content = measurable.measure(bounds.copy(minWidth = 0, minHeight = 0))
            val (x, y) = roundMenuPosition(point.x.roundToInt(), point.y.roundToInt(), slot, gap,
                bounds.maxWidth, bounds.maxHeight)
            layout(bounds.maxWidth, bounds.maxHeight) {
                val cx = (x + slot / 2 - content.width / 2).coerceIn(0, (bounds.maxWidth - content.width).coerceAtLeast(0))
                val cy = (y + slot / 2 - content.height / 2).coerceIn(0, (bounds.maxHeight - content.height).coerceAtLeast(0))
                content.place(cx, cy)
            }
        }.graphicsLayer {
            alpha = .3f + .7f * progress.value
            scaleX = .85f + .15f * progress.value
            scaleY = scaleX
        }.onGloballyPositioned { bounds = it.boundsInWindow() }
            .semantics { contentDescription = "빠른 메뉴" }
            .softCard(if (round) 240.dp else 28.dp)
            .clip(shape).background(MaterialTheme.colorScheme.surface.copy(alpha = .88f), shape)
            .pointerInput(Unit) { detectTapGestures {} }) {
            when (page) {
                Page.MAIN -> Disc(MenuSize) {
                    PenArt(brush.activeNib, Color(brush.color), Modifier.size(64.dp).align(Alignment.Center))
                    Dot("실행 취소", Modifier.align(Alignment.Center).at(-135.0, 62.dp), tap = { model.replay(true) }) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null)
                    }
                    Dot("다시 실행", Modifier.align(Alignment.Center).at(-45.0, 62.dp), tap = { model.replay(false) }) {
                        Icon(Icons.AutoMirrored.Filled.Redo, null)
                    }
                    Dot("색 고르기", Modifier.align(Alignment.Center).at(0.0, 62.dp), tap = { page = Page.COLORS }) {
                        Box(Modifier.size(24.dp).background(Color(brush.color), CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                    }
                    Dot("굵기 고르기", Modifier.align(Alignment.Center).at(180.0, 62.dp), tap = { page = Page.WIDTH }) {
                        Box(Modifier.size((brush.width * 1.4f).coerceIn(4f, 24f).dp).background(
                            MaterialTheme.colorScheme.onSurface, CircleShape))
                    }
                    Dot("즐겨찾기 펜", Modifier.align(Alignment.Center).at(130.0, 62.dp), tap = { page = Page.FAVORITES }) {
                        Icon(Icons.Default.Star, null)
                    }
                    Dot("펜 종류", Modifier.align(Alignment.Center).at(90.0, 62.dp), tap = { page = Page.PENS }) {
                        Icon(Icons.Default.Edit, null)
                    }
                    Dot("빠른 지우개", Modifier.align(Alignment.Center).at(50.0, 62.dp), selected = settings.erasing,
                        tap = { apply { settings.erasing = true }; anchor = null }) { Icon(EraserIcon, null) }
                }
                Page.PENS -> Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    for (nib in Nib.entries) {
                        Dot("펜 ${nib.label}", Modifier.padding(horizontal = 2.dp), 44.dp, nib == brush.activeNib, tap = {
                            apply {
                                if (nib == Nib.HIGHLIGHT) settings.choose(InkTool.HIGHLIGHTER)
                                else {
                                    settings.choose(InkTool.PEN)
                                    settings.applyBrush(settings.brush.copy(nib = nib))
                                }
                            }
                            back()
                        }) { PenArt(nib, Color(brush.color), Modifier.size(36.dp)) }
                    }
                }
                Page.FAVORITES -> Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val saved = brush in settings.favorites
                    Dot(if (saved) "즐겨찾기 해제" else "즐겨찾기 추가", Modifier.padding(horizontal = 2.dp), 44.dp, saved,
                        tap = settings::favorite) {
                        Icon(if (saved) Icons.Default.Star else Icons.Default.StarBorder, null)
                    }
                    settings.favorites.forEachIndexed { i, item ->
                        Dot("즐겨찾기 펜 ${i + 1}", Modifier.padding(horizontal = 2.dp), 44.dp, item == brush, tap = {
                            apply { settings.applyBrush(item) }
                            back()
                        }) { PenArt(item.activeNib, Color(item.color), Modifier.size(36.dp)) }
                    }
                }
                Page.COLORS -> {
                    val colors = (settings.recent + settings.custom + PaperColors.palette).distinct().take(10)
                    Disc(240.dp) {
                        Dot("펜 모양으로 돌아가기", Modifier.align(Alignment.Center), 72.dp, tap = ::back) {
                            PenArt(brush.activeNib, Color(brush.color), Modifier.size(56.dp))
                        }
                        colors.forEachIndexed { i, color ->
                            Dot("고리 색 ${i + 1}", Modifier.align(Alignment.Center).at(-90.0 + i * 30.0, 92.dp), 32.dp,
                                color == brush.color, tap = { apply { settings.applyBrush(settings.brush.copy(color = color)) }; back() }) {
                                Box(Modifier.size(22.dp).background(Color(color), CircleShape))
                            }
                        }
                        Dot("무지개 색 고르기", Modifier.align(Alignment.Center).at(-90.0 + colors.size * 30.0, 92.dp), 32.dp,
                            tap = { page = Page.WHEEL }) {
                            Box(Modifier.size(22.dp).background(Gradient.sweepGradient(
                                (0..6).map { Color.hsv(it * 60f, 1f, 1f) }), CircleShape))
                        }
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
                            back()
                        }) { Box(Modifier.size(24.dp).background(color, CircleShape)) }
                        Dot("색 고르기로 돌아가기", Modifier.padding(start = 12.dp), 36.dp, tap = { page = Page.COLORS }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                        }
                    }
                }
                Page.WIDTH -> WidthArc(settings, ::back)
            }
        }
    }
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
    val top = brush.widths.last()
    val max = (top * 10).toInt()
    val current by rememberUpdatedState(brush)
    val color = Color(brush.color)
    val ink = MaterialTheme.colorScheme.onSurface
    val hover = LocalHover.current
    fun set(angle: Double) {
        val units = arcValue(angle, ArcFrom, ArcTo, max)
        val preset = current.widths.indexOf(units / 10f)
        settings.applyBrush(if (preset >= 0) current.preset(preset) else current.copy(tenths = units))
    }
    Box(Modifier.size(MenuSize + 96.dp)) {
        PenArt(brush.activeNib, color, Modifier.size(64.dp).align(Alignment.Center).offset(x = (-48).dp))
        Dot("펜 모양으로 돌아가기", Modifier.align(Alignment.Center).offset(x = (-48).dp), 72.dp, tap = back) {}
        Text(if (brush.width % 1f == 0f) "${brush.width.toInt()}" else "${brush.width}",
            Modifier.align(Alignment.CenterStart).padding(start = 14.dp),
            style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "굵기 호" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val c = Offset(size.width / 2f - 48.dp.toPx(), size.height / 2f)
                if (down.type == PointerType.Touch && hover?.penNear() == true) return@awaitEachGesture
                fun pick(p: Offset) = set(kotlin.math.atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble()))
                down.consume()
                pick(down.position)
                drag(down.id) { it.consume(); pick(it.position) }
            }
        }) {
            val c = Offset(size.width / 2f - 48.dp.toPx(), size.height / 2f)
            val radius = 84.dp.toPx()
            val steps = 48
            val fraction = (brush.width * 10 - 1) / (max - 1f)
            for (i in 0 until steps) {
                val t = i / (steps - 1f)
                val angle = ArcFrom + (ArcTo - ArcFrom) * t
                val next = ArcFrom + (ArcTo - ArcFrom) * (i + 1) / (steps - 1f)
                val from = c + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * radius
                val to = c + Offset(kotlin.math.cos(next).toFloat(), kotlin.math.sin(next).toFloat()) * radius
                drawLine(if (t <= fraction) ink else ink.copy(alpha = .25f), from, to,
                    strokeWidth = (2f + 14f * t).dp.toPx(), cap = StrokeCap.Round)
            }
            val angle = ArcFrom + (ArcTo - ArcFrom) * fraction
            val knob = c + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * radius
            drawCircle(Color.White, 11.dp.toPx(), knob)
            drawCircle(color, 8.dp.toPx(), knob)
        }
    }
}

// A small vector pen: the nib's tip shape and a body painted in the current colour.
@Composable
internal fun PenArt(nib: Nib, color: Color, modifier: Modifier = Modifier) {
    val steel = Color(0xff8a909c)
    val outline = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f)
    Canvas(modifier) {
        val u = size.minDimension / 40f
        rotate(45f, center) {
            fun p(vararg xy: Float) = Path().apply {
                moveTo(xy[0] * u, xy[1] * u)
                for (k in 2 until xy.size step 2) lineTo(xy[k] * u, xy[k + 1] * u)
                close()
            }
            val wide = nib == Nib.MARKER || nib == Nib.HIGHLIGHT
            val half = if (wide) 6f else 4.5f
            // Body (the part held), top to the grip.
            drawRoundRect(color, Offset((20 - half) * u, 2 * u), androidx.compose.ui.geometry.Size(2 * half * u, 22 * u),
                androidx.compose.ui.geometry.CornerRadius(3 * u))
            drawRoundRect(outline, Offset((20 - half) * u, 2 * u), androidx.compose.ui.geometry.Size(2 * half * u, 22 * u),
                androidx.compose.ui.geometry.CornerRadius(3 * u), style = Stroke(1.2f * u))
            drawRect(Color.White.copy(alpha = .55f), Offset((20 - half) * u, 21 * u),
                androidx.compose.ui.geometry.Size(2 * half * u, 3 * u))
            when (nib) {
                Nib.FOUNTAIN -> {
                    val tip = p(15.5f, 24f, 24.5f, 24f, 20f, 38f)
                    drawPath(tip, Color(0xffd4a93a)); drawPath(tip, outline, style = Stroke(1f * u))
                    drawLine(outline, Offset(20 * u, 29 * u), Offset(20 * u, 37 * u), 1f * u)
                }
                Nib.BALL -> {
                    val tip = p(17f, 24f, 23f, 24f, 20.7f, 34f, 19.3f, 34f)
                    drawPath(tip, steel); drawPath(tip, outline, style = Stroke(1f * u))
                    drawCircle(color, 1.4f * u, Offset(20 * u, 35 * u))
                }
                Nib.SIGN -> {
                    val tip = p(16f, 24f, 24f, 24f, 22f, 36f, 18f, 36f)
                    drawPath(tip, Color(0xff3a3f4a))
                    drawCircle(color, 2.2f * u, Offset(20 * u, 36f * u))
                }
                Nib.BRUSH -> {
                    val tip = Path().apply {
                        moveTo(15.5f * u, 24f * u); lineTo(24.5f * u, 24f * u)
                        quadraticBezierTo(25f * u, 33f * u, 21f * u, 39f * u)
                        quadraticBezierTo(19f * u, 33f * u, 15.5f * u, 24f * u); close()
                    }
                    drawPath(tip, Color(0xff2b2b30))
                    drawPath(tip, color, style = Stroke(1.2f * u))
                }
                Nib.PENCIL -> {
                    val wood = p(15.5f, 24f, 24.5f, 24f, 20f, 37f)
                    drawPath(wood, Color(0xffe6c48f)); drawPath(wood, outline, style = Stroke(1f * u))
                    drawPath(p(18f, 32f, 22f, 32f, 20f, 37f), color)
                }
                Nib.MARKER, Nib.HIGHLIGHT -> {
                    val tip = p(14f, 24f, 26f, 24f, 24f, 36f, 18f, 38f)
                    drawPath(tip, if (nib == Nib.HIGHLIGHT) color.copy(alpha = .65f) else color)
                    drawPath(tip, outline, style = Stroke(1f * u))
                }
            }
        }
    }
}
