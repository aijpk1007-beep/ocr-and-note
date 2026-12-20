package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

@Composable
private fun PracticeDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(close) {
        Panel {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                SectionTitle(title)
                content()
                SmallAction("닫기", action = close)
            }
        }
    }
}

@Composable
internal fun BlankDialog(model: NotesModel, after: Int, close: () -> Unit, inserted: () -> Unit = {}) {
    PracticeDialog("${after + 1}쪽 뒤에 빈 쪽 끼우기", close) {
        Paper.entries.forEach { paper ->
            SmallAction(when (paper) {
                Paper.BLANK -> "빈 종이"
                Paper.LINED -> "줄"
                Paper.GRID -> "모눈"
                Paper.DOT -> "점"
            }, !model.busy) {
                model.insertBlank(after, paper)
                close()
                inserted()
            }
        }
    }
}

@Composable
internal fun PracticeTools(model: NotesModel, sheet: Sheet) {
    val page = sheet.page
    val retry = page.retryFrom != null
    val compare = model.comparing[page.id] == true
    var dialog by remember(page.id) { mutableStateOf("") }
    val close = { dialog = "" }
    model.tapeMenu?.let { (id, tape) ->
        val dismiss = { model.tapeMenu = null }
        PracticeDialog("가리개", dismiss) {
            Colors(model.ink, PaperColors.palette, tape.color) {
                model.changeTape(id, tape, it)
                dismiss()
            }
            SmallAction("삭제") {
                model.changeTape(id, tape, null)
                dismiss()
            }
        }
    }
    if (dialog == "blank") BlankDialog(model, model.current, close)
    if (dialog == "retry") PracticeDialog("다시 풀기", close) {
        if (!retry) {
            val visible = sheet.layers.filter { it.visible }
            var hidden by remember { mutableStateOf(visible.map { it.id }.toSet()) }
            Muted("숨길 층을 고르세요")
            visible.forEach { layer ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(layer.id in hidden, {
                        hidden = if (it) hidden + layer.id else hidden - layer.id
                    })
                    Text(layer.name)
                }
            }
            SmallAction("시작") { model.retry(hidden); close() }
        } else {
            SmallAction(if (compare) "비교 끝내기" else "원래 답과 비교") {
                model.comparing[page.id] = !compare
                close()
            }
            SmallAction("풀이를 새 층으로 남기기") { model.finishRetry(true); close() }
            SmallAction("풀이 지우기") { model.finishRetry(false); close() }
        }
    }
    SmallAction(when {
        compare -> "비교 중"
        retry -> "풀이 끝내기"
        else -> "다시 풀기"
    }, !model.busy) { dialog = "retry" }
    val tapes = remember(sheet) { sheet.tapes() }
    if (tapes.isNotEmpty()) {
        SmallAction("모두 열기") { tapes.forEach { model.openedTapes[it.id] = true } }
        SmallAction("모두 닫기") { tapes.forEach { model.openedTapes.remove(it.id) } }
    }
    SmallAction("빈 쪽 끼우기", !model.busy) { dialog = "blank" }
    if (page.pdfId != null) {
        SmallAction("오른쪽 여백 늘리기", page.rightMargin * 2 < page.width) { model.extend(true) }
        SmallAction("아래 여백 늘리기", page.bottomMargin * 2 < page.height) { model.extend(false) }
    }
}
