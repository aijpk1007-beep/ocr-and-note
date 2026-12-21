package kr.ocrnote.ui.note

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import kr.ocrnote.core.note.InkPoint
import kr.ocrnote.core.note.InkPoints
import kr.ocrnote.data.Stroke
import kr.ocrnote.outlines
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.scale
import kr.ocrnote.core.note.LineStyle
import kr.ocrnote.core.note.Nib
import kr.ocrnote.core.note.PenAction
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
internal class ToolStrip(val ink: InkSettings, val slots: Int = Int.MAX_VALUE, val dismiss: (() -> Unit)? = null) {
    @Composable
    fun Item(tool: WritingTool, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
             enabled: Boolean, selected: Boolean = false, action: () -> Unit) {
        if (dismiss == null) {
            if (tool.ordinal < slots) {
                var bounds by remember { mutableStateOf(Rect.Zero) }
                Box(Modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) {
                    ToolChoice(icon, label, enabled, selected) {
                        ink.anchor = bounds
                        action()
                    }
                }
            }
        } else if (tool.ordinal >= slots) {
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
    Item(WritingTool.PEN, Icons.Default.Edit, "펜", enabled, drawing && settings.brush.tool == InkTool.PEN) {
        select(InkTool.PEN)
    }
    Item(WritingTool.MARKER, Icons.Default.BorderColor, "형광펜", enabled, drawing && settings.brush.tool == InkTool.HIGHLIGHTER) {
        select(InkTool.HIGHLIGHTER)
    }
    Item(WritingTool.ERASER, EraserIcon, "지우개", enabled, settings.erasing && model.selected == null) {
        select(null)
    }
    Item(WritingTool.LASSO, Icons.Default.Gesture, "올가미", enabled, settings.lasso) {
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
    Item(WritingTool.SHAPE, Icons.Default.Category, "도형", enabled, settings.shapes) {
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
        val samples = if (nib == Nib.CALLIGRAPHY) {
            // A "ㄱ" shape: the thin horizontal stroke and the thick vertical stroke.
            List(30) { InkPoint(10f + it, 4f, .5f, 4) } + List(15) { InkPoint(39f, 5f + it, .5f, 4) }
        } else List(49) { i ->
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
                if (brush.tool == InkTool.HIGHLIGHTER) {
                    Muted("칠하는 높이")
                    ChoiceRow(kr.ocrnote.core.note.MarkerReach.entries, brush.reach, true, { it.label }, compact = true) {
                        settings.applyBrush(brush.copy(reach = it))
                    }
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
            var buttons by remember { mutableStateOf(false) }
            SmallAction("S펜 버튼") { buttons = !buttons }
            if (buttons) {
                Muted("한 번 누르기")
                ChoiceRow(PenAction.entries, settings.singlePress, true, { it.label }, true) { settings.buttonAction(it) }
                Muted("설정 → 유용한 기능 → S펜 → 에어 커맨드에서 펜 버튼으로 열기를 끄세요")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Muted("필기할 때 시스템 막대 숨기기", Modifier.weight(1f))
                Switch(settings.hideBars, { settings.hideSystemBars(navigation = it) })
            }
            if (settings.hideBars) Row(verticalAlignment = Alignment.CenterVertically) {
                Muted("위 상태 바도 숨기기", Modifier.weight(1f))
                Switch(settings.hideStatus, { settings.hideSystemBars(status = it) })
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
    ModalBottomSheet(onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val guard = popupGuard(close, input.takeUnless { model.ink.finger }, sheet = true)
        Column(Modifier.fillMaxWidth().then(guard).padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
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

@Composable
internal fun BrushShortcut(ink: InkSettings, index: Int, enabled: Boolean) {
    val brush = ink.brush
    val value = ink.shortcut(index)
    val color = index < 5
    val next = if (color) brush.copy(color = value) else brush.preset(value)
    val label = if (color) "빠른 색 ${index + 1}" else "빠른 굵기 ${index - 4}"
    var editing by remember(brush.tool) { mutableStateOf(false) }
    SampleChoice(label, if (color) brush.color == value else brush.width == next.width,
        { ink.applyBrush(next) }, edit = { editing = true }, enabled = enabled) {
        val size = if (color) 22.dp else (4 + value * 3).dp
        Box(Modifier.size(size).background(if (color) Color(value) else MaterialTheme.colorScheme.onSurface, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
    }
    if (editing) GuardedAlert({ editing = false }, { SectionTitle("$label 편집") },
        confirmButton = { SmallAction("닫기") { editing = false } },
        text = {
            fun save(choice: Int) {
                ink.editShortcut(index, choice)
                ink.applyBrush(if (color) brush.copy(color = choice) else brush.preset(choice))
                editing = false
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (color) {
                    for (group in palettes.values + listOf(ink.custom, ink.recent))
                        Colors(ink, group, value, ::save)
                } else WidthChoices(next) { save(it.size) }
            }
        })
}
