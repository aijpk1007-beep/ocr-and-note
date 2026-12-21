package kr.ocrnote.ui.note

import android.view.MotionEvent
import android.view.Window
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kr.ocrnote.core.note.InkPoint
import kr.ocrnote.core.note.InkPoints
import kr.ocrnote.data.Stroke
import kr.ocrnote.outlines
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.scale
import kr.ocrnote.core.note.LineStyle
import kr.ocrnote.core.note.Nib
import kr.ocrnote.core.note.MarkerMode

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.moveBlock
import kr.ocrnote.data.InkTool
import kr.ocrnote.data.Layer
import kr.ocrnote.data.Sheet
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

// 가로 막대와 더보기가 같은 도구의 상태와 동작을 공유한다.
internal class ToolStrip(val slots: Int = Int.MAX_VALUE, val dismiss: (() -> Unit)? = null) {
    @Composable
    fun Item(index: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
             enabled: Boolean, selected: Boolean = false, action: () -> Unit) {
        if (dismiss == null) {
            if (index < slots) ToolChoice(icon, label, enabled, selected, action)
        } else if (index >= slots) {
            DropdownMenuItem({ Text(label) }, { dismiss(); action() },
                leadingIcon = { Icon(icon, null) }, enabled = enabled)
        }
    }
}

@Composable
internal fun ToolStrip.InkTools(model: NotesModel, enabled: Boolean) {
    val settings = model.ink
    val focus = LocalFocusManager.current
    fun select(tool: InkTool?) {
        settings.shapePanel = false
        settings.selectionOption = null
        focus.clearFocus()
        model.clearSelection()
        if (tool == null) {
            settings.lasso = false
            settings.shapes = false
            settings.panel = !settings.erasing || !settings.panel
            settings.erasing = true
        } else settings.choose(tool)
    }
    val drawing = model.selected == null && !settings.erasing && !settings.shapes && !settings.lasso
    Item(0, Icons.Default.Edit, "펜", enabled, drawing && settings.brush.tool == InkTool.PEN) {
        select(InkTool.PEN)
    }
    Item(1, Icons.Default.BorderColor, "형광펜", enabled, drawing && settings.brush.tool == InkTool.HIGHLIGHTER) {
        select(InkTool.HIGHLIGHTER)
    }
    Item(2, EraserIcon, "지우개", enabled, settings.erasing && model.selected == null) {
        select(null)
    }
    Item(3, Icons.Default.Gesture, "올가미", enabled, settings.lasso) {
        focus.clearFocus()
        model.clearSelection()
        settings.exitSpecial()
        settings.erasing = false
        settings.lasso = true
    }
}

@Composable
internal fun ToolStrip.ShapeTool(model: NotesModel, enabled: Boolean) {
    val settings = model.ink
    val focus = LocalFocusManager.current
    Item(4, Icons.Default.Category, "도형", enabled, settings.shapes) {
        focus.clearFocus()
        model.clearSelection()
        settings.selectionOption = null
        settings.choose(InkTool.PEN)
        settings.panel = false
        settings.shapes = true
        settings.shapePanel = true
    }
}

@Composable
internal fun Sample(brush: Brush) {
    val ink = Color(brush.color)
    val paper = if (ink.luminance() > .4f) PaperColors.ink else PaperColors.sheet
    Box(Modifier.size(34.dp)
        .background(paper, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Box(Modifier.width(27.dp).height(brush.width.dp).background(ink, CircleShape))
    }
}

@Composable
internal fun Colors(settings: InkSettings, colors: List<Int>, selected: Int? = settings.brush.color,
    choose: (Int) -> Unit = { settings.applyBrush(settings.brush.copy(color = it)) }) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        colors.forEach { color ->
            val name = listOf("먹색", "파랑", "빨강", "초록", "보라", "분홍", "주황", "노랑").getOrNull(PaperColors.palette.indexOf(color))
                ?: listOf("민트", "연노랑", "연분홍", "연보라").getOrNull(PaperColors.tape.indexOf(color)) ?: "사용자 색"
            SampleChoice(name, color == selected, { choose(color) }) {
                Box(Modifier.size(24.dp).background(Color(color), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
            }
        }
    }
}

@Composable
private fun Adjustment(label: String, value: Int, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Muted("$label $value%", Modifier.width(126.dp))
        Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..100f)
    }
}

@Composable
private fun NibPreview(nib: Nib) {
    val color = MaterialTheme.colorScheme.onSurface
    val path = remember(nib, color) {
        val samples = List(49) { i ->
            val t = i / 48f
            InkPoint(5f + i, 11f - 5f * kotlin.math.sin(t * 6.28f),
                .15f + .8f * kotlin.math.sin(t * 3.14f), 4, .4f)
        }
        val stroke = Stroke(layerId = "", z = 0, tool = InkTool.PEN, color = color.toArgb(),
            width = 4f, points = InkPoints(samples, nib = nib))
        androidx.compose.ui.graphics.Path().apply { stroke.outlines(::moveTo, ::lineTo, ::close) }
    }
    Canvas(Modifier.size(58.dp, 22.dp)) {
        scale(density, density, Offset.Zero) { drawPath(path, color) }
    }
}

@Composable
internal fun BrushPanel(settings: InkSettings, modifier: Modifier) {
    val brush = settings.brush
    Panel(modifier.widthIn(max = 432.dp).fillMaxWidth()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SectionTitle(if (settings.erasing) "지우개" else if (brush.tool == InkTool.PEN) "펜" else if (brush.tool == InkTool.TAPE) "가리개" else "형광펜")
                }
                Muted("손가락으로도 쓰기")
                Switch(settings.finger, settings::useFinger, Modifier.padding(horizontal = 6.dp))
                IconAction(Icons.Default.Close, "도구 설정 닫기") { settings.panel = false }
            }
            if (settings.erasing) {
                ChoiceRow(listOf(true, false), settings.whole, true, { if (it) "획 전체 지우기" else "부분 지우기" }) {
                    settings.eraser(all = it)
                }
                ChoiceRow(listOf(0, 1, 2), settings.eraserSize, true, { listOf("작게", "보통", "크게")[it] }) {
                    settings.eraser(size = it)
                }
            } else {
                if (brush.tool == InkTool.PEN) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        for (nib in Nib.pens) {
                            PreviewChoice(nib == brush.nib, { settings.applyBrush(brush.copy(nib = nib)) }) {
                                NibPreview(nib)
                                Muted(nib.label)
                            }
                        }
                    }
                }
                if (brush.tool != InkTool.PEN) {
                    ChoiceRow(if (brush.tool == InkTool.TAPE) listOf(MarkerMode.FIT, MarkerMode.STRAIGHT) else MarkerMode.entries, brush.mode, true, {
                        when (it) {
                            MarkerMode.FIT -> "글자 맞춤"
                            MarkerMode.FREE -> "자유"
                            MarkerMode.STRAIGHT -> "직선"
                            MarkerMode.UNDERLINE -> "밑줄"
                        }
                    }, compact = true) { settings.applyBrush(brush.copy(mode = it)) }
                }
                if (brush.tool == InkTool.TAPE) Colors(settings, PaperColors.tape) else Palette(settings)
                if (settings.recent.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted("최근 색", Modifier.width(86.dp))
                    Colors(settings, settings.recent)
                }
                WidthChoices(brush, settings::applyBrush)
                if (brush.tool != InkTool.TAPE) StyleChoices(settings)
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    Muted("즐겨찾기 펜", Modifier.width(86.dp))
                    val saved = brush in settings.favorites
                    IconAction(if (saved) Icons.Default.Star else Icons.Default.StarBorder,
                        if (saved) "즐겨찾기 해제" else "즐겨찾기 추가", action = settings::favorite)
                    settings.favorites.forEachIndexed { i, item ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            SampleChoice("즐겨찾기 펜 ${i + 1}", item == brush, { settings.applyBrush(item) }) { Sample(item) }
                            Muted(if (item.tool == InkTool.TAPE) "가리개" else item.activeNib.label)
                        }
                    }
                }
                var details by remember(brush.tool) { mutableStateOf(false) }
                SmallAction(if (details) "세부 설정 ▴" else "세부 설정 ▾") { details = !details }
                if (details) {
                    FineWidth(settings)
                    if (brush.tool != InkTool.TAPE) Adjustment("필압 감도", brush.sensitivity) { settings.applyBrush(brush.copy(sensitivity = it)) }
                    Adjustment("손떨림 보정", brush.smoothing) { settings.applyBrush(brush.copy(smoothing = it)) }
                    if (brush.tool == InkTool.PEN) Row(verticalAlignment = Alignment.CenterVertically) {
                        Muted("멈추면 도형 고치기", Modifier.weight(1f))
                        Switch(settings.straighten, settings::autoShape)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LayerPanel(sheet: Sheet, model: NotesModel, input: PanelInput, close: () -> Unit) {
    val layers = sheet.layers
    val current = sheet.layer
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    if (rename) NameDialog("층 이름 바꾸기", current.name, { rename = false }) { name ->
        if (name.isNotBlank()) model.layers(sheet.copy(layers = layers.map {
            if (it == current) it.copy(name = name) else it
        }))
    }
    if (delete) ConfirmDelete("이 층과 내용을 삭제할까요?", { delete = false }) {
        delete = false
        model.layers(sheet.removeLayer(current.id, merge = false))
    }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    ModalBottomSheet(onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // The sheet's scrim receives input in a separate dialog window.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window, input) {
            val original = window?.callback
            if (window == null || original == null) return@DisposableEffect onDispose {}
            val filter = object : Window.Callback by original {
                private var outside = false

                override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                    input.observe(event)
                    return original.dispatchGenericMotionEvent(event)
                }

                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    input.observe(event)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        outside = Offset(event.x, event.y) !in bounds
                    }
                    if (outside) {
                        val action = event.actionMasked
                        val tool = event.getToolType(event.actionIndex)
                        val penDown = (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) &&
                            (tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER)
                        if (penDown || (action == MotionEvent.ACTION_UP &&
                                tool == MotionEvent.TOOL_TYPE_FINGER && !input.rejectFinger)) close()
                        return true
                    }
                    return original.dispatchTouchEvent(event)
                }
            }
            window.callback = filter
            onDispose {
                if (window.callback === filter) window.callback = original
                input.resetProximity()
            }
        }
        Column(Modifier.fillMaxWidth().onGloballyPositioned {
            bounds = (it.parentLayoutCoordinates ?: it).boundsInWindow()
        }.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionTitle("${sheet.page.position + 1}쪽의 층") }
                IconAction(Icons.Default.Add, "층 추가") {
                    val next = Layer(pageId = sheet.page.id, position = layers.size, name = "층 ${layers.size + 1}")
                    model.layers(sheet.copy(layers = layers + next, activeId = next.id))
                }
                IconAction(Icons.Default.Close, "층 닫기", action = close)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                for (layer in layers.asReversed()) {
                    val selected = layer.id == current.id
                    val i = layer.position
                    Row(Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer
                        else Color.Transparent, MaterialTheme.shapes.small), verticalAlignment = Alignment.CenterVertically) {
                        IconAction(if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            layer.name + if (layer.visible) " 숨기기" else " 보이기") {
                            model.layers(sheet.copy(layers = layers.map { if (it == layer) it.copy(visible = !it.visible) else it }))
                        }
                        Column(Modifier.weight(1f).clickable { model.layers(sheet.copy(activeId = layer.id)) }
                            .padding(vertical = 12.dp)) {
                            SectionTitle(layer.name, 1)
                            if (selected) Muted(if (layer.visible) "현재 층" else "현재 층 · 숨김")
                            else if (!layer.visible) Muted("숨김")
                        }
                        IconAction(Icons.Default.ArrowUpward, "${layer.name} 위로", i < layers.lastIndex) {
                            model.layers(sheet.reindex(layers.moveBlock(i, 1)))
                        }
                        IconAction(Icons.Default.ArrowDownward, "${layer.name} 아래로", i > 0) {
                            model.layers(sheet.reindex(layers.moveBlock(i, -1)))
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                SmallAction("이름 바꾸기") { rename = true }
                SmallAction("아래 층과 합치기", current.position > 0) {
                    model.layers(sheet.removeLayer(current.id, merge = true))
                }
                SmallAction("삭제", layers.size > 1) { delete = true }
            }
        }
    }
}

@Composable
internal fun StyleChoices(settings: InkSettings) {
    ChoiceRow(LineStyle.entries, settings.brush.style, true, {
        when (it) {
            LineStyle.SOLID -> "실선"
            LineStyle.DOT -> "점선"
            LineStyle.DASH -> "파선"
            LineStyle.WAVE -> "물결"
            LineStyle.DOUBLE -> "이중선"
        }
    }, compact = true) { settings.applyBrush(settings.brush.copy(style = it)) }
}
