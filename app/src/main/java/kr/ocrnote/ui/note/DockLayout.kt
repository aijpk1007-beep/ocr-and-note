package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kr.ocrnote.core.note.*
import kr.ocrnote.ui.softCard
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

private class BarDrag {
    var origin by mutableStateOf(Offset.Zero)
    var size = IntSize.Zero
    var pointer by mutableStateOf<Offset?>(null)
}

private val LocalDrag = staticCompositionLocalOf<BarDrag> { error("No editor") }

@Composable
internal fun BarHandle(settings: InkSettings, vertical: Boolean) {
    val drag = LocalDrag.current
    var start by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.size(if (vertical) 44.dp else 32.dp, if (vertical) 32.dp else 44.dp)
        .semantics { contentDescription = "도구 막대 이동" }
        .onGloballyPositioned { start = it.positionInRoot() }
        .pointerInput(settings) {
            detectDragGestures(
                onDragStart = { drag.pointer = start + it - drag.origin },
                onDragCancel = { drag.pointer = null },
                onDragEnd = {
                    drag.pointer?.let {
                        settings.moveBar(barPosition(it.x, it.y, drag.size.width.toFloat(),
                            drag.size.height.toFloat(), 52.dp.toPx()))
                    }
                    drag.pointer = null
                }
            ) { change, _ ->
                change.consume()
                drag.pointer = start + change.position - drag.origin
            }
        }, contentAlignment = Alignment.Center) {
        Box((if (vertical) Modifier.size(24.dp, 5.dp) else Modifier.size(5.dp, 24.dp))
            .background(MaterialTheme.colorScheme.outline, CircleShape))
    }
}

@Composable
internal fun DockLayout(settings: InkSettings, model: NotesModel, header: @Composable () -> Unit,
    horizontal: @Composable () -> Unit, verticalTools: @Composable () -> Unit, pages: @Composable () -> Unit) {
    val drag = remember { BarDrag() }
    val bar = settings.bar
    CompositionLocalProvider(LocalDrag provides drag) {
        Box(Modifier.fillMaxSize().onGloballyPositioned {
            drag.origin = it.positionInRoot()
            drag.size = it.size
        }) {
            Column {
                Column(Modifier.fillMaxWidth().zIndex(1f).softCard(0.dp).background(MaterialTheme.colorScheme.surface)) { header() }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val side = 64.dp
                    Row(Modifier.padding(start = if (bar.dock == Dock.LEFT) side else 0.dp,
                        end = if (bar.dock == Dock.RIGHT) side else 0.dp)) {
                        if (settings.pageSidebar && model.document != null) PageSidebar(model, { settings.showPageSidebar(false) })
                        Box(Modifier.weight(1f)) { pages() }
                    }
                    if (bar.dock == Dock.LEFT || bar.dock == Dock.RIGHT) {
                        Column(Modifier.align(if (bar.dock == Dock.LEFT) Alignment.TopStart else Alignment.TopEnd)
                            .width(side).softCard(0.dp).background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                            verticalTools()
                        }
                    }
                }
                if (bar.dock == Dock.BOTTOM) Box(Modifier.softCard(0.dp).background(MaterialTheme.colorScheme.surface)) { horizontal() }
            }
            if (bar.dock == Dock.FLOAT) {
                BoxWithConstraints(Modifier.matchParentSize()) {
                    val width = minOf(maxWidth, 336.dp)
                    Surface(Modifier.width(width).layout { measurable, bounds ->
                        val tools = measurable.measure(bounds)
                        layout(tools.width, tools.height) {
                            tools.place(
                                (bar.x * constraints.maxWidth - 16.dp.toPx()).roundToInt()
                                    .coerceIn(0, constraints.maxWidth - tools.width),
                                (bar.y * constraints.maxHeight - 24.dp.toPx()).roundToInt()
                                    .coerceIn(0, constraints.maxHeight - tools.height)
                            )
                        }
                    }.softCard(), shape = MaterialTheme.shapes.medium) { horizontal() }
                }
            }
            drag.pointer?.let { p ->
                Box(Modifier.offset { IntOffset(p.x.roundToInt() - 12.dp.roundToPx(), p.y.roundToInt() - 12.dp.roundToPx()) }
                    .size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
            val ink = model.ink
            if (androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600 &&
                (ink.panel || ink.shapePanel)) {
                val anchor = ink.anchor.translate(-drag.origin)
                Box(Modifier.layout { measurable, limits ->
                    val panel = measurable.measure(limits.copy(minWidth = 0, minHeight = 0))
                    val (x, y) = panelPosition(anchor.center.x.roundToInt(), anchor.top.roundToInt(),
                        anchor.bottom.roundToInt(), limits.maxWidth, limits.maxHeight, panel.width, panel.height)
                    layout(limits.maxWidth, limits.maxHeight) { panel.place(x, y) }
                }.widthIn(max = 432.dp)
                    .pointerInput(Unit) { detectTapGestures {} }) {
                    if (ink.shapePanel) Box(Modifier.verticalScroll(rememberScrollState())) { if (ink.laser) LaserTools(ink) else ShapeTools(ink) }
                    else BrushPanel(ink, Modifier)
                }
            }
            QuickMenu(model)
        }
    }
}
