package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.sp
import kr.ocrnote.core.note.*
import kr.ocrnote.data.Element
import kr.ocrnote.ui.*

internal fun Element.withFormatting(value: String, format: Formatting) =
    copy(text = value, formatting = format.encode(), h = format.height(value, w / textScale) * textScale)

@Composable
internal fun formattedText(text: String, format: Formatting, scale: Float): AnnotatedString {
    val assets = LocalContext.current.assets
    val fonts = remember(assets) { mutableMapOf<Face, FontFamily>() }
    fun family(face: Face) = fonts.getOrPut(face) { FontFamily(Font(face.asset, assets)) }
    return remember(text, format, scale, assets) {
        if (format.runs.isEmpty()) return@remember AnnotatedString(text)
        buildAnnotatedString {
            // ParagraphStyle already starts a new line. Retain UTF-16 offsets for the IME.
            text.forEachIndexed { i, c -> append(if (c == '\n' && i < text.lastIndex) '\u200b' else c) }
            addStyle(SpanStyle(fontFamily = family(Face.GOTHIC)), 0, text.length)
            for ((a, b, s) in format.runs) {
                val decorations = listOfNotNull(TextDecoration.Underline.takeIf { s.underline },
                    TextDecoration.LineThrough.takeIf { s.strike })
                addStyle(SpanStyle(
                    fontSize = (s.size * scale).sp,
                    fontFamily = family(s.face),
                    color = s.ink?.let { Color(it) } ?: Color.Unspecified,
                    background = s.highlight?.let { Color(it) } ?: Color.Unspecified,
                    fontWeight = if (s.bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (s.italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = TextDecoration.combine(decorations)
                ), a, b)
            }
            format.paragraphs(text) { a, b, style, height ->
                addStyle(ParagraphStyle(textAlign = listOf(TextAlign.Left, TextAlign.Center, TextAlign.Right)[style.align],
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    lineHeight = (height * scale).sp), a, b)
            }
        }
    }
}

@Composable
internal fun FormatBar(model: NotesModel, request: NotesModel.TextEdit, e: Element) {
    val value = request.value ?: TextFieldValue(e.text, TextRange(e.text.length))
    val a = value.selection.min
    val b = value.selection.max
    if (value.text != e.text) return
    val format = remember(e.formatting, e.text.length) { Formatting.read(e.formatting, e.text.length) }
    val style = request.typing ?: format.at(if (a == b && a > 0 && e.text[a-1] != '\n') a-1 else a)
    var menu by remember(request) { mutableStateOf("") }
    fun save(next: Formatting) = model.edit(e.id) { it.withFormatting(e.text, next) }
    fun apply(paragraph: Boolean = false, change: (Letter) -> Letter) {
        val (start, end) = if (paragraph) paragraphBounds(e.text, a, b) else a to b
        if (start == end || paragraph && request.typing != null) request.typing = change(style)
        if (start < end) save(format.apply(start, end, change))
        menu = ""
    }
    // 손글씨로 쓴 글자를 고치기 쉽게 지우기와 줄바꿈 단추를 둔다.
    fun change(result: TextChange?) {
        if (result == null) return
        val cursor = minOf(a, result.cursor)
        request.value = TextFieldValue(result.text, TextRange(result.cursor))
        model.edit(e.id) {
            it.withFormatting(result.text, Formatting.read(it.formatting, it.text.length)
                .edited(it.text, result.text, cursor, request.typing))
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        SmallAction("⌫ 지우기", e.text.isNotEmpty()) { change(deleteBackward(e.text, a, b)) }
        SmallAction("↵ 줄바꿈") { change(insertLineBreak(e.text, a, b)) }
        SmallAction("−") { apply { it.copy(size = (it.size - 1).coerceAtLeast(6)) } }
        SmallAction("${style.size} pt") { menu = "크기" }
        SmallAction("+") { apply { it.copy(size = (it.size + 1).coerceAtMost(144)) } }
        SmallAction(style.face.label) { menu = "글꼴" }
        for (label in listOf("글자색", "형광색")) SmallAction(label) { menu = label }
        SmallAction("굵게") { apply { it.copy(bold = !style.bold) } }
        SmallAction("기울임") { apply { it.copy(italic = !style.italic) } }
        SmallAction("밑줄") { apply { it.copy(underline = !style.underline) } }
        SmallAction("취소선") { apply { it.copy(strike = !style.strike) } }
        SmallAction("정렬") { menu = "정렬" }
        SmallAction("줄 간격") { menu = "줄 간격" }
        for (label in listOf("글머리 기호", "번호")) SmallAction(label, e.link == null) {
            val (text, updated) = listParagraphs(e.text, format, a, b, label == "번호")
            val (start, end) = paragraphBounds(e.text, a, b)
            request.value = TextFieldValue(text, TextRange(start, end + text.length - e.text.length))
            request.typing = null
            model.edit(e.id) { it.withFormatting(text, updated) }
        }
        for (label in listOf("상자 배경", "테두리")) SmallAction(label) { menu = label }
    }
    if (menu == "크기") {
        var size by remember { mutableStateOf(style.size.toString()) }
        val number = size.toIntOrNull()?.takeIf { it in 6..144 }
        GuardedAlert(onDismissRequest = { menu = "" }, title = { SectionTitle("글자 크기 (6~144 pt)") },
            text = { EditField(size, "크기", true, singleLine = true) { size = it } },
            confirmButton = { SmallAction("적용", number != null) { apply { it.copy(size = number!!) } } },
            dismissButton = { SmallAction("취소") { menu = "" } })
    } else if (menu.isNotEmpty()) {
        Panel {
            when (menu) {
                "글꼴" -> ChoiceRow(Face.entries, style.face, true, { it.label }, true) { face -> apply { it.copy(face = face) } }
                "정렬" -> ChoiceRow(listOf(0,1,2), style.align, true, { listOf("왼쪽","가운데","오른쪽")[it] }, true) {
                    align -> apply(true) { it.copy(align = align) }
                }
                "줄 간격" -> ChoiceRow(listOf(100,120,140,160,180,200), style.spacing, true, { "$it%" }, true) {
                    spacing -> apply(true) { it.copy(spacing = spacing) }
                }
                else -> {
                    var group by remember { mutableStateOf("기본") }
                    fun pick(color: Int?) {
                        when (menu) {
                            "글자색" -> apply { it.copy(ink = color) }
                            "형광색" -> apply { it.copy(highlight = color) }
                            "상자 배경" -> save(format.copy(fill = color))
                            "테두리" -> save(format.copy(border = color))
                        }
                        menu = ""
                    }
                    ChoiceRow(palettes.keys.toList() + "내 색", group, true, { it }, true) { group = it }
                    Colors(model.ink, palettes[group] ?: model.ink.custom, null, ::pick)
                    SmallAction("기본값") { pick(null) }
                }
            }
            SmallAction("닫기") { menu = "" }
        }
    }
}
