package kr.ocrnote.ui.note

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

internal val Note.displayTitle get() = title.ifBlank { "제목 없음" }

private enum class Cover(val key: String, val label: String, val color: Color) {
    NAVY("plain", "남색", Color(0xFF365379)),
    MOSS("moss", "이끼", Color(0xFF477365)),
    ROSE("rose", "장미", Color(0xFFAA606C)),
    SAND("sand", "모래", Color(0xFFCD9964)),
    STRIPE("stripe", "줄무늬", Color(0xFF7573A2)),
    DOT("dot", "물방울", Color(0xFF41858D)),
    GRID("grid", "격자", Color(0xFF5279A2)),
    BAND("band", "띠", Color(0xFF9C503C));

    companion object {
        fun find(key: String?) = entries.firstOrNull { it.key == key } ?: NAVY
    }
}

@Composable
internal fun BookCover(key: String, title: String, modifier: Modifier = Modifier) {
    val style = Cover.find(key)
    Box(modifier.aspectRatio(.71f).clip(MaterialTheme.shapes.small)) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val mark = Color.White.copy(alpha = .28f)
            drawRect(style.color)
            val step = w / 9
            when (style) {
                Cover.STRIPE -> for (i in -13..9)
                    drawLine(mark, Offset(i * step, h), Offset(i * step + h, 0f), step / 3)
                Cover.DOT -> for (i in 1..8) for (j in 1..12)
                    drawCircle(mark, step / 7, Offset(i * step, j * step))
                Cover.GRID -> {
                    for (i in 1..8) drawLine(mark, Offset(i * step, 0f), Offset(i * step, h))
                    for (j in 1..12) drawLine(mark, Offset(0f, j * step), Offset(w, j * step))
                }
                Cover.BAND -> drawRect(mark, Offset(0f, h * .7f), Size(w, h * .15f))
                else -> Unit
            }
            drawRect(Color.Black.copy(alpha = .16f), size = Size(w * .08f, h))
            drawLine(mark, Offset(w * .08f, 0f), Offset(w * .08f, h))
        }
        Box(Modifier.fillMaxWidth(.76f).align(Alignment.TopCenter).padding(top = 18.dp)
            .background(PaperColors.sheet, MaterialTheme.shapes.extraSmall).padding(4.dp),
            contentAlignment = Alignment.Center) {
            Text(title.ifBlank { "제목 없음" }, color = PaperColors.ink,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun Covers(title: String, key: String, choose: (String) -> Unit) {
    val options = Cover.entries
    androidx.compose.foundation.lazy.LazyRow(
        state = androidx.compose.foundation.lazy.rememberLazyListState(Cover.find(key).ordinal)
    ) {
        items(options.size) { index ->
            val cover = options[index]
            PreviewChoice(cover.key == key, { choose(cover.key) }) {
                BookCover(cover.key, title, Modifier.fillMaxWidth())
                Muted(cover.label)
            }
        }
    }
}

private enum class Format(val label: String, val w: Float, val h: Float) {
    A4("A4", 595f, 842f), B5("B5", 499f, 709f), LETTER("편지 (Letter)", 612f, 792f)
}

@Composable
private fun PaperPreview(paper: Paper) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(.8f).background(PaperColors.sheet)
        .border(1.dp, PaperColors.rule)) {
        val step = size.width / 8
        for (i in 1..9) {
            val y = step * i
            if (paper == Paper.LINED || paper == Paper.GRID)
                drawLine(PaperColors.rule, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            if (paper == Paper.GRID && i < 8)
                drawLine(PaperColors.rule, Offset(y, 0f), Offset(y, size.height), 1.dp.toPx())
            if (paper == Paper.DOT) for (j in 1..7)
                drawCircle(PaperColors.rule, 1.dp.toPx(), Offset(j * step, y))
        }
    }
}

@Composable
internal fun NewBook(model: NotesModel, cancel: () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("book_defaults", 0)
    var title by rememberSaveable { mutableStateOf("") }
    var cover by rememberSaveable { mutableStateOf(Cover.find(prefs.getString("cover", null)).key) }
    var paper by rememberSaveable { mutableStateOf(Paper.entries.find { it.name == prefs.getString("paper", null) } ?: Paper.BLANK) }
    var format by rememberSaveable { mutableStateOf(Format.entries.find { it.name == prefs.getString("format", null) } ?: Format.A4) }
    var landscape by rememberSaveable { mutableStateOf(prefs.getBoolean("landscape", false)) }
    BackHandler(onBack = cancel)
    Column {
        AppBar("새 공책", close = cancel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EditField(title, "제목 없음", true, true) { title = it }
            SectionTitle("표지")
            Covers(title, cover) { cover = it }
            SectionTitle("속지")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Paper.entries.forEach { option ->
                    PreviewChoice(option == paper, { paper = option }) {
                        PaperPreview(option)
                        Muted(when (option) {
                            Paper.BLANK -> "빈 종이"
                            Paper.LINED -> "줄"
                            Paper.GRID -> "모눈"
                            Paper.DOT -> "점"
                        })
                    }
                }
            }
            SectionTitle("크기")
            ChoiceRow(Format.entries, format, true, { it.label }) { format = it }
            SectionTitle("방향")
            ChoiceRow(listOf(false, true), landscape, true, { if (it) "가로" else "세로" }) { landscape = it }
        }
        PrimaryButton("만들기", Modifier.padding(16.dp), !model.busy) {
            prefs.edit().putString("cover", cover).putString("paper", paper.name)
                .putString("format", format.name).putBoolean("landscape", landscape).apply()
            val note = Note(title = title.ifBlank { "" }, cover = cover, paper = paper, folderId = model.folder)
            val page = Page(noteId = note.id, position = 0, paper = paper,
                width = if (landscape) format.h else format.w,
                height = if (landscape) format.w else format.h)
            model.open(newBook = Document(note, listOf(Sheet(page))))
        }
    }
}
