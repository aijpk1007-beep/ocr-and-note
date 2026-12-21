package kr.ocrnote.ui.note

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.*
import kr.ocrnote.data.InkTool
import kr.ocrnote.data.Element
import kr.ocrnote.data.BlockType
import kr.ocrnote.data.Sheet
import kr.ocrnote.ui.*

internal fun ShapeKind.label() = when (this) {
    ShapeKind.LINE -> "직선"; ShapeKind.ARROW -> "화살표"; ShapeKind.RECTANGLE -> "사각형"
    ShapeKind.OVAL -> "타원"; ShapeKind.TRIANGLE -> "삼각형"; ShapeKind.STAR -> "별"
    ShapeKind.POLYGON -> "정다각형"; ShapeKind.ROUND -> "둥근 사각형"; ShapeKind.HEART -> "하트"
    ShapeKind.BUBBLE -> "말풍선"; ShapeKind.CLOUD -> "구름"; ShapeKind.CYLINDER -> "원기둥"
    ShapeKind.CUBE -> "정육면체"; ShapeKind.GRID -> "격자"; ShapeKind.CHECK -> "체크"; ShapeKind.CROSS -> "X 표시"
    ShapeKind.WAVE -> "물결선"; ShapeKind.ARC -> "호"; ShapeKind.DOTTED -> "점선"
    ShapeKind.ARROW_CURVE -> "굽은 화살표"; ShapeKind.ARROW_WAVE -> "물결 화살표"; ShapeKind.ARROW_ELBOW -> "꺾인 화살표"
    ShapeKind.AXES2 -> "좌표축 2축"; ShapeKind.AXES3 -> "좌표축 3축"; ShapeKind.ANGLE -> "각도 표시"
    ShapeKind.BRACE -> "중괄호"; ShapeKind.SQUARE -> "정사각형"; ShapeKind.PILL -> "알약"
    ShapeKind.TRAPEZOID -> "사다리꼴"; ShapeKind.PARALLELOGRAM -> "평행사변형"; ShapeKind.DIAMOND -> "마름모"
    ShapeKind.PENTAGON -> "정오각형"; ShapeKind.HEXAGON -> "정육각형"; ShapeKind.OCTAGON -> "정팔각형"
    ShapeKind.RIGHT_TRIANGLE -> "직각삼각형"; ShapeKind.SCALENE -> "일반 삼각형"; ShapeKind.BOX -> "직육면체"
    ShapeKind.CONE -> "원뿔"; ShapeKind.PYRAMID3 -> "삼각뿔"; ShapeKind.PYRAMID4 -> "사각뿔"
    ShapeKind.PRISM -> "각기둥"; ShapeKind.SPHERE -> "구"; ShapeKind.HEMISPHERE -> "반구"; ShapeKind.FRUSTUM -> "원뿔대"
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShapeChoice(settings: InkSettings, kind: ShapeKind, tint: androidx.compose.ui.graphics.Color) {
    val icon = remember(kind) {
        Path().apply {
            shapePoints(kind, InkPoint(2f, 2f), InkPoint(22f, 22f)).contours().forEach { path ->
                moveTo(path.first().x, path.first().y)
                for (i in 1 until path.size) lineTo(path[i].x, path[i].y)
            }
        }
    }
    val favorite = kind in settings.favoriteShapes
    SampleChoice(kind.label() + if (favorite) " (즐겨찾기)" else "", settings.shape == kind, {
        settings.shape = kind
        settings.vertices = 5
    }, edit = { settings.toggleFavorite(kind) }) {
        Canvas(Modifier.size(24.dp)) {
            scale(density, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                drawPath(icon, tint, style = Stroke(width = 1.7f))
            }
        }
    }
}

@Composable
internal fun ShapeTools(settings: InkSettings) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            val tint = MaterialTheme.colorScheme.onSurface
            val favorites = settings.favoriteShapes
            Muted("즐겨찾기 · 도형을 길게 누르면 넣고 뺍니다", lines = 1)
            if (favorites.isEmpty()) Muted("아직 없습니다")
            else FlowRow(maxItemsInEachRow = 8) { favorites.forEach { ShapeChoice(settings, it, tint) } }
            ShapeGroup.entries.forEach { group ->
                Muted(group.label)
                FlowRow(maxItemsInEachRow = 8) { group.kinds.forEach { ShapeChoice(settings, it, tint) } }
            }
            if (settings.shape == ShapeKind.STAR || settings.shape == ShapeKind.POLYGON) {
                val star = settings.shape == ShapeKind.STAR
                val range = if (star) 4..12 else 3..8
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ToolIcon(Icons.Default.Remove, "꼭짓점 줄이기", settings.vertices > range.first) { settings.vertices-- }
                    Muted(if (star) "별 ${settings.vertices}개 꼭짓점" else "정${settings.vertices}각형")
                    ToolIcon(Icons.Default.Add, "꼭짓점 늘리기", settings.vertices < range.last) { settings.vertices++ }
                }
            }
            if (settings.shape == ShapeKind.RECTANGLE || settings.shape == ShapeKind.OVAL || settings.shape == ShapeKind.SQUARE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(settings.fixed, { settings.fixed = it })
                    Muted(if (settings.shape == ShapeKind.OVAL) "비율 고정 · 정원" else "비율 고정 · 정사각형")
                }
            }
            StyleChoices(settings)
        }
    }
}

internal enum class SelectionOption { COLOR, WIDTH, LAYER }

@Composable
internal fun SelectionTools(model: NotesModel, modifier: Modifier) {
    val selection = model.picked
    val sheet = model.selectionSheet()
    val items = selection?.items
    val ink = items?.strokes.orEmpty()
    var option by model.ink::selectionOption
    LaunchedEffect(selection?.pageId) { option = null }
    var deleting by remember { mutableStateOf(false) }
    if (deleting) ConfirmDelete("선택한 항목을 삭제할까요?", { deleting = false }) {
        deleting = false
        model.replaceSelection(Picked())
    }
    fun toggle(value: SelectionOption) { option = if (option == value) null else value }
    var more by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    if (linking && sheet != null && items != null) ShortcutDialog(model, sheet, items.bounds) { linking = false }
    Panel(modifier) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (items != null && sheet != null) {
                    SelectionAction(Icons.Default.Palette, "색", ink.isNotEmpty()) { toggle(SelectionOption.COLOR) }
                    SelectionAction(Icons.Default.LineWeight, "굵기", ink.isNotEmpty()) { toggle(SelectionOption.WIDTH) }
                    SelectionAction(Icons.Default.ContentCopy, "복사") { model.copyPicked(false) }
                    SelectionAction(Icons.Default.ContentCut, "잘라내기") { model.copyPicked(true) }
                    SelectionAction(Icons.Default.Bookmark, "발췌") { model.startExcerpt(sheet.page.id, items) }
                    SelectionAction(Icons.Default.Delete, "삭제") { deleting = true }
                    SelectionAction(Icons.Default.MoreHoriz, "더보기") { more = true }
                    Box {
                        GuardedMenu(more, { more = false }) {
                            DropdownMenuItem({ Text("붙여넣기") }, {
                                more = false
                                model.paste()
                            }, enabled = model.clipboard != null)
                            DropdownMenuItem({ Text("다른 층으로 옮기기") }, {
                                more = false
                                toggle(SelectionOption.LAYER)
                            }, enabled = sheet.layers.size > 1)
                            DropdownMenuItem({ Text("바로가기 만들기") }, {
                                more = false
                                linking = true
                            }, enabled = (model.document?.sheets?.size ?: 0) > 1)
                            DropdownMenuItem({ Text("올가미 닫기") }, {
                                more = false
                                model.clearSelection()
                                model.ink.exitSpecial()
                            })
                        }
                    }
                } else {
                    Muted("현재 층에서 둘러서 선택", Modifier.weight(1f).padding(start = 8.dp))
                    SmallAction("붙여넣기", model.clipboard != null, model::paste)
                    ToolIcon(Icons.Default.Close, "올가미 닫기") {
                        model.clearSelection()
                        model.ink.exitSpecial()
                    }
                }
            }
            if (items != null && sheet != null) when (option) {
                SelectionOption.COLOR -> Colors(model.ink, PaperColors.palette, ink.map { it.color }.distinct().singleOrNull()) { color ->
                    model.replaceSelection(items.copy(strokes = ink.map { it.copy(color = color) }))
                }
                SelectionOption.WIDTH -> Row(Modifier.horizontalScroll(rememberScrollState())) {
                    repeat(5) { size ->
                        SmallAction("${size + 1}단계") {
                            model.replaceSelection(items.copy(strokes = ink.map {
                                val tool = if (it.tool == InkTool.HIGHLIGHTER) it.tool else InkTool.PEN
                                it.copy(width = Brush(tool = tool, size = size).width)
                            }))
                        }
                    }
                }
                SelectionOption.LAYER -> Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for (layer in sheet.layers.filter { it.id != sheet.activeId }) {
                        SmallAction(layer.name + if (layer.visible) "" else " (숨김)") {
                            model.replaceSelection(items.transfer(sheet, layer.id, false), layer.id)
                        }
                    }
                }
                null -> Unit
            }
        }
    }
}

@Composable
internal fun ElementTools(model: NotesModel, sheet: Sheet, e: Element, modifier: Modifier) {
    var layers by remember { mutableStateOf(false) }
    val text = e.type == BlockType.TEXT
    var more by remember { mutableStateOf(false) }
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (text) {
                SelectionAction(Icons.Default.Edit, "글 수정") { model.editing = NotesModel.TextEdit(e.id) }
                SelectionAction(Icons.Default.ContentCut, "잘라내기") { model.replaceElement(sheet.page.id, e, null, cut = true) }
            } else {
                SelectionAction(Icons.Default.Crop, "자르기") { model.pictureAction(e, false) }
                SelectionAction(Icons.Default.TextFields, "글자 인식") { model.pictureAction(e, true) }
            }
            SelectionAction(Icons.Default.ContentCopy, "복사") { model.duplicate(e.id) }
            SelectionAction(Icons.Default.Delete, "삭제") { model.replaceElement(sheet.page.id, e, null) }
            SelectionAction(Icons.Default.MoreHoriz, "더보기") { more = true }
            Box {
                GuardedMenu(more, { more = false }) {
                    DropdownMenuItem({ Text("발췌") }, {
                        more = false
                        model.startExcerpt(sheet.page.id, Picked(elements = listOf(e)))
                    })
                    DropdownMenuItem({ Text("앞으로") }, { more = false; model.edit(e.id) { it.copy(z = Int.MAX_VALUE) } })
                    DropdownMenuItem({ Text("뒤로") }, { more = false; model.edit(e.id) { it.copy(z = -1) } })
                    DropdownMenuItem({ Text("다른 층으로 옮기기") }, {
                        more = false
                        layers = !layers
                    }, enabled = sheet.layers.size > 1)
                }
            }
        }
        if (layers) Row(Modifier.horizontalScroll(rememberScrollState())) {
            for (layer in sheet.layers.filter { it.id != e.layerId }) {
                SmallAction(layer.name + if (layer.visible) "" else " (숨김)") {
                    model.replaceElement(sheet.page.id, e, e.copy(layerId = layer.id, z = sheet.nextZ(layer.id)))
                }
            }
        }
    }
}

@Composable
internal fun ShapeMenu(model: NotesModel, sheet: Sheet, modifier: Modifier) {
    val settings = model.ink
    val line = sheet.strokes.find { it.id == settings.shapeId && it.layerId == sheet.activeId } ?: return
    val points = line.points.editable()
    val figure = points.figure ?: return
    var option by remember(line.id) { mutableStateOf("") }
    fun replace(next: kr.ocrnote.data.Stroke) {
        if (next != line) model.commitInk(sheet.page.id,sheet.activeId,listOf(line),listOf(next))
    }
    fun fill(argb: Int) = replace(line.copy(points = points.copy(figure = figure.copy(fill = argb))))
    var more by remember(line.id) { mutableStateOf(false) }
    fun toggle(label: String) { option = if (option == label) "" else label }
    Panel(modifier) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SelectionAction(Icons.Default.Palette, "선 색") { toggle("선 색") }
                if (points.closedShape) SelectionAction(Icons.Default.FormatColorFill, "채우기") { toggle("채우기") }
                if (figure.kind == ShapeKind.ARROW) SelectionAction(Icons.AutoMirrored.Filled.ArrowForward, "화살촉") { toggle("화살촉") }
                SelectionAction(Icons.Default.LineWeight, "굵기") { toggle("선 굵기") }
                SelectionAction(Icons.Default.LineStyle, "선 모양") { toggle("선 모양") }
                SelectionAction(Icons.Default.ContentCopy, "복제") {
                    val shift = inkBounds(points.samples).paste(sheet.page.width,sheet.page.height)
                    val copy = line.copy(id = java.util.UUID.randomUUID().toString(),z = sheet.nextZ(),points = shift.apply(points))
                    model.commitInk(sheet.page.id,sheet.activeId,emptyList(),listOf(copy))
                    settings.shapeId = copy.id
                }
                SelectionAction(Icons.Default.Delete, "삭제") {
                    model.commitInk(sheet.page.id,sheet.activeId,listOf(line),emptyList())
                    model.clearSelection()
                }
                SelectionAction(Icons.Default.MoreHoriz, "더보기") { more = true }
                Box {
                    GuardedMenu(more, { more = false }) {
                        DropdownMenuItem({ Text("앞으로") }, {
                            more = false
                            replace(line.copy(z = sheet.nextZ()))
                        })
                        DropdownMenuItem({ Text("뒤로") }, {
                            more = false
                            val back = minOf(sheet.strokes.minOf { it.z }, sheet.elements.minOfOrNull { it.z } ?: 0)
                            replace(line.copy(z = back - 1))
                        })
                        DropdownMenuItem({ Text("도형 메뉴 닫기") }, {
                            more = false
                            settings.shapeMenu = false
                        })
                    }
                }
            }
            when (option) {
                "선 색" -> Colors(settings, PaperColors.palette, line.color) { replace(line.copy(color = it)) }
                "채우기" -> {
                    val rgb = (figure.fill.takeUnless { it == 0 } ?: line.color) and 0xffffff
                    ChoiceRow(listOf(0,255,105),figure.fill ushr 24,true,
                        { when (it) { 0 -> "없음"; 255 -> "단색"; else -> "반투명" } },compact = true) {
                        fill(if (it == 0) 0 else (it shl 24) or rgb)
                    }
                    Colors(settings,PaperColors.palette,figure.fill.takeUnless { it == 0 }?.or(0xff000000.toInt())) {
                        fill(if (figure.fill ushr 24 == 105) (it and 0xffffff) or (105 shl 24) else it)
                    }
                }
                "화살촉" -> ChoiceRow(ArrowHead.entries,figure.head,true,
                    { listOf("없음","삼각","열린 삼각","원","양쪽")[it.ordinal] }, compact = true) {
                    replace(line.copy(points = points.changeHead(it)))
                }
                "선 모양" -> ChoiceRow(LineStyle.entries,points.style,true,
                    { listOf("실선","점선","파선","물결","이중선")[it.ordinal] },compact = true) {
                    replace(line.copy(points = points.copy(style = it)))
                }
                "선 굵기" -> Row(Modifier.horizontalScroll(rememberScrollState())) {
                    repeat(7) { size ->
                        SmallAction("${size+1}단계") { replace(line.copy(width = Brush(size = size).width)) }
                    }
                }
            }
        }
    }
}
