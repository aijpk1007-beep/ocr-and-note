package kr.ocrnote.ui.note

import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.*
import kr.ocrnote.core.note.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kr.ocrnote.data.InkTool
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

internal val LocalHover = staticCompositionLocalOf<HoverButton?> { null }

// BUTTON_PRESS can arrive without a HOVER_MOVE on a stationary pen.
internal class HoverButton {
    private val handler = Handler(Looper.getMainLooper())
    private var button = PenButton()
    private var point = Offset.Zero
    private var touching = false
    var shortcut: ((PenPress, Offset) -> Unit)? = null
        set(value) {
            reset()
            field = value
        }
    private val timer = Runnable {
        button.tick(SystemClock.uptimeMillis())?.let { shortcut?.invoke(it, point) }
    }

    private fun reset() {
        handler.removeCallbacks(timer)
        button = PenButton()
        touching = false
    }

    fun observe(event: MotionEvent) {
        if (shortcut == null) return
        val i = event.actionIndex
        if (event.getToolType(i) != MotionEvent.TOOL_TYPE_STYLUS) return
        val down = event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> touching = true
            MotionEvent.ACTION_HOVER_EXIT -> {
                // Leaving range after a click must not discard its pending single action.
                if (down || touching) reset()
                return
            }
            MotionEvent.ACTION_CANCEL -> return reset()
        }
        val up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
        point = Offset(event.getX(i), event.getY(i))
        handler.removeCallbacks(timer)
        button.update(event.eventTime, down, touching || up)?.let { shortcut?.invoke(it, point) }
        if (up) touching = false
        button.deadline?.let { handler.postAtTime(timer, it) }
    }
}

@Composable
internal fun QuickMenu(model: NotesModel) {
    val button = LocalHover.current ?: return
    val settings = model.ink
    val focus = LocalFocusManager.current
    var anchor by remember(model) { mutableStateOf<Offset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(model, button) {
        button.shortcut = { press, point ->
            val action = when (press) {
                PenPress.SINGLE -> settings.singlePress
                PenPress.LONG -> settings.longPress
                PenPress.DOUBLE -> PenAction.MENU
            }
            if (!model.busy && action != PenAction.NONE) {
                settings.exitSpecial()
                focus.clearFocus()
                model.clearSelection()
                anchor = null
                when (action) {
                    PenAction.MENU -> anchor = point - origin
                    PenAction.ERASE -> settings.erasing = !settings.erasing
                    PenAction.LASSO -> { settings.erasing = false; settings.lasso = true }
                    PenAction.MARK -> { settings.choose(InkTool.HIGHLIGHTER); settings.panel = false }
                    PenAction.NONE -> Unit
                }
            }
        }
        onDispose { button.shortcut = null }
    }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        val point = anchor ?: return@BoxWithConstraints
        fun dismiss() { anchor = null }
        fun select(action: () -> Unit) {
            focus.clearFocus()
            model.clearSelection()
            settings.exitSpecial()
            settings.erasing = false
            action()
            settings.panel = false
            dismiss()
        }
        BackHandler { dismiss() }
        Box(Modifier.matchParentSize().penOutside { dismiss() })
        val width = minOf(maxWidth, 328.dp)
        Surface(Modifier.layout { measurable, bounds ->
            val menu = measurable.measure(bounds)
            val gap = 12.dp.roundToPx()
            val x = point.x.roundToInt()
            val y = point.y.roundToInt()
            val right = bounds.maxWidth - menu.width
            val bottom = bounds.maxHeight - menu.height
            val left = when {
                x + gap <= right -> x + gap
                x >= menu.width + gap -> x - menu.width - gap
                else -> x - menu.width / 2
            }
            val top = when {
                y + gap <= bottom -> y + gap
                y >= menu.height + gap -> y - menu.height - gap
                else -> y - menu.height / 2
            }
            layout(bounds.maxWidth, bounds.maxHeight) {
                menu.place(left.coerceIn(0, right), top.coerceIn(0, bottom))
            }
        }.width(width), shape = RoundedCornerShape(36.dp), shadowElevation = 8.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                val brush = settings.brush
                for (row in Nib.entries.chunked(4)) {
                    Box(Modifier.width(if (row.size == 4) 220.dp else 180.dp)) {
                        ChoiceRow(row, brush.activeNib, true, { it.label }, compact = true) { nib ->
                            select {
                                if (nib == Nib.HIGHLIGHT) settings.choose(InkTool.HIGHLIGHTER)
                                else {
                                    settings.choose(InkTool.PEN)
                                    settings.applyBrush(settings.brush.copy(nib = nib))
                                }
                            }
                        }
                    }
                }
                Colors(settings, (settings.recent + PaperColors.palette).distinct().take(6)) {
                    select { settings.applyBrush(brush.copy(color = it)) }
                }
                WidthChoices(brush) { select { settings.applyBrush(it) } }
                Row {
                    ToolChoice(EraserIcon, "빠른 지우개", true, settings.erasing) { select { settings.erasing = true } }
                    ToolChoice(Icons.Default.Gesture, "빠른 올가미", true, settings.lasso) { select { settings.lasso = true } }
                }
            }
        }
    }
}
