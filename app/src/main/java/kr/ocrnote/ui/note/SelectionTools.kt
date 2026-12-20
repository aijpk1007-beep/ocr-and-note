package kr.ocrnote.ui.note

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.ShapeKind
import kr.ocrnote.data.InkTool
import kr.ocrnote.data.Element
import kr.ocrnote.data.BlockType
import kr.ocrnote.data.Sheet
import kr.ocrnote.ui.*

@Composable
internal fun ShapeTools(settings: InkSettings) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            StyleChoices(settings)
            ChoiceRow(ShapeKind.entries, settings.shape, true, {
                when (it) {
                    ShapeKind.LINE -> "직선"
                    ShapeKind.ARROW -> "화살표"
                    ShapeKind.RECTANGLE -> "사각형"
                    ShapeKind.OVAL -> "타원"
                    ShapeKind.TRIANGLE -> "삼각형"
                }
            }, compact = true) { settings.shape = it }
            if (settings.shape == ShapeKind.RECTANGLE || settings.shape == ShapeKind.OVAL) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(settings.fixed, { settings.fixed = it })
                    Muted(if (settings.shape == ShapeKind.OVAL) "비율 고정 · 정원" else "비율 고정 · 정사각형")
                }
            }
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
                        DropdownMenu(more, { more = false }) {
                            DropdownMenuItem({ Text("붙여넣기") }, {
                                more = false
                                model.paste()
                            }, enabled = model.clipboard != null)
                            DropdownMenuItem({ Text("다른 층으로 옮기기") }, {
                                more = false
                                toggle(SelectionOption.LAYER)
                            }, enabled = sheet.layers.size > 1)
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
                DropdownMenu(more, { more = false }) {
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
