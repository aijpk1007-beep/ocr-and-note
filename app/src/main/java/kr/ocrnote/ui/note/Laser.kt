package kr.ocrnote.ui.note

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material3.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.*
import kr.ocrnote.ui.*

/** 화면에만 남는 레이저 선들. 저장하지 않고 시간이 지나면 저절로 지워진다. */
internal class LaserBoard {
    private class Entry(val pageId: String, val trail: LaserTrail)
    private val entries = mutableStateListOf<Entry>()
    var tick by mutableLongStateOf(0L)
        private set
    private val live = HashMap<LaserTrail, Entry>()

    fun begin(pageId: String, settings: InkSettings): LaserTrail =
        LaserTrail(settings.laserColor, settings.laserShape, settings.laserFade).also {
            val entry = Entry(pageId, it)
            live[it] = entry
            entries.add(entry)
        }

    fun add(trail: LaserTrail, x: Float, y: Float, now: Long) {
        trail.add(x, y, now)
        tick = now
    }

    fun lift(trail: LaserTrail, now: Long) {
        trail.lift(now)
        tick = now
    }

    fun active(pageId: String) = entries.any { it.pageId == pageId }

    fun prune(now: Long) {
        entries.removeAll { it.trail.finished(now) }
        live.keys.retainAll(entries.map { it.trail }.toSet())
    }

    fun trails(pageId: String) = entries.filter { it.pageId == pageId }.map { it.trail }
}

@Composable
internal fun BoxScope.LaserOverlay(board: LaserBoard, pageId: String, scale: PageScale) {
    var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val running = board.active(pageId)
    LaunchedEffect(running) {
        while (running) {
            withFrameMillis { }
            now = SystemClock.uptimeMillis()
            board.prune(now)
        }
    }
    if (!running) return
    board.tick
    Canvas(Modifier.matchParentSize()) {
        for (trail in board.trails(pageId)) {
            val points = trail.visible(now)
            if (points.isEmpty()) continue
            val all = trail.points
            fun at(p: LaserPoint) = Offset(scale.screen(p.x), scale.screen(p.y))
            fun color(p: LaserPoint) = Color(trail.colorAt(all.indexOf(p).coerceAtLeast(0)))
            if (trail.shape == LaserShape.DOT || points.size == 1) {
                val p = points.last()
                val c = color(p)
                val a = trail.alphaAt(p, now)
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = .85f * a), c.copy(alpha = 0f)),
                    at(p), 22.dp.toPx()), 22.dp.toPx(), at(p))
                drawCircle(Color.White.copy(alpha = a), 4.dp.toPx(), at(p))
            } else for (i in 1 until points.size) {
                val a = trail.alphaAt(points[i], now)
                val c = color(points[i])
                drawLine(c.copy(alpha = .35f * a), at(points[i - 1]), at(points[i]), 14.dp.toPx(), StrokeCap.Round)
                drawLine(c.copy(alpha = a), at(points[i - 1]), at(points[i]), 5.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White.copy(alpha = .8f * a), at(points[i - 1]), at(points[i]), 1.8.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

private val LaserColor.label get() = when (this) {
    LaserColor.RED -> "빨강"; LaserColor.GREEN -> "초록"; LaserColor.BLUE -> "파랑"
    LaserColor.YELLOW -> "노랑"; LaserColor.WHITE -> "흰색"; LaserColor.RAINBOW -> "무지개"
}

private val LaserFade.label get() = when (this) {
    LaserFade.HALF -> "0.5초"; LaserFade.ONE -> "1초"; LaserFade.TWO -> "2초"; LaserFade.UNTIL_LIFT -> "뗄 때까지"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LaserTools(settings: InkSettings) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Muted("레이저 포인터 · 저장되지 않고 저절로 사라집니다")
            FlowRow(verticalArrangement = Arrangement.Center) {
                LaserColor.entries.forEach { color ->
                    SampleChoice("레이저 ${color.label}", settings.laserColor == color, { settings.laserColor = color }) {
                        val fill = if (color == LaserColor.RAINBOW) Brush.sweepGradient(
                            List(7) { Color(hueColor(it * 60f)) }) else Brush.linearGradient(listOf(Color(color.argb), Color(color.argb)))
                        Box(Modifier.size(24.dp).background(fill, CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                    }
                }
            }
            ChoiceRow(LaserShape.entries, settings.laserShape, true, { if (it == LaserShape.DOT) "점 하나" else "사라지는 선" },
                compact = true) { settings.laserShape = it }
            ChoiceRow(LaserFade.entries, settings.laserFade, true, { it.label }, compact = true) { settings.laserFade = it }
        }
    }
}

@Composable
internal fun LaserButton(model: NotesModel, enabled: Boolean, dismiss: (() -> Unit)? = null) {
    val settings = model.ink
    fun toggle() {
        val on = !settings.laser
        model.clearSelection()
        settings.exitSpecial()
        settings.erasing = false
        settings.laser = on
        settings.shapePanel = on
    }
    if (dismiss == null) {
        var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
        Box(Modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) {
            ToolChoice(Icons.Default.Adjust, "레이저 포인터", enabled, settings.laser) {
                settings.anchor = bounds
                toggle()
            }
        }
    } else DropdownMenuItem({ Text("레이저 포인터") }, { dismiss(); toggle() },
        leadingIcon = { Icon(Icons.Default.Adjust, null) }, enabled = enabled)
}
