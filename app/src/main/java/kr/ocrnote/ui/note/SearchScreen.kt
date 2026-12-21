package kr.ocrnote.ui.note

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kr.ocrnote.core.note.findMatch
import kr.ocrnote.core.note.snippetOf
import kr.ocrnote.data.SearchHit
import kr.ocrnote.data.SearchKind
import kr.ocrnote.ui.*

/** 찾은 자리를 잠깐 반짝일 쪽 안의 영역. 영역이 0이면 쪽만 이동한다. */
internal class Flash(val pageId: String, val x: Float, val y: Float, val w: Float, val h: Float)

internal fun SearchHit.flash() = entry.pageId?.let { Flash(it, entry.x, entry.y, entry.w, entry.h) }

internal class NoteFinder {
    var open by mutableStateOf(false)
    var query by mutableStateOf("")
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
    var index by mutableIntStateOf(0)
}

private fun SearchKind.label() = when (this) {
    SearchKind.TITLE -> "제목"
    SearchKind.TEXT -> "글"
    SearchKind.OCR -> "그림 글자"
    SearchKind.LINK -> "연결"
    SearchKind.PDF -> "교재"
}

@Composable
private fun Highlighted(hit: SearchHit, query: String) {
    val text = hit.entry.text
    val found = findMatch(text, query)
    val mark = MaterialTheme.colorScheme.primary.copy(alpha = .28f)
    val line = if (found == null) buildAnnotatedString { append(text.lineSequence().firstOrNull().orEmpty().take(60)) }
    else snippetOf(text, found).let { s ->
        buildAnnotatedString {
            append(s.before)
            withStyle(SpanStyle(background = mark, fontWeight = FontWeight.Bold)) { append(s.match) }
            append(s.after)
        }
    }
    Text(line, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun SearchScreen(model: NotesModel, back: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    LaunchedEffect(query) {
        if (query.isBlank()) { hits = emptyList(); return@LaunchedEffect }
        delay(150)
        hits = runCatching { model.search(query) }.getOrDefault(emptyList())
    }
    AppBar("검색", back = back)
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        EditField(query, "공책·글·그림 글자·교재 검색 (초성 가능)", true, true) { query = it }
    }
    Spacer(Modifier.height(8.dp))
    val groups = remember(hits) { hits.groupBy { it.entry.noteId }.values.toList() }
    if (query.isNotBlank() && groups.isEmpty()) Muted("찾은 내용이 없습니다.", Modifier.padding(16.dp))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp)) {
            for (group in groups) {
                item(key = "n" + group.first().entry.noteId) {
                    Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Book, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.weight(1f)) { SectionTitle(group.first().title.ifBlank { "제목 없음" }, 1) }
                        Muted("${group.size}곳")
                    }
                }
                items(group.size, key = { "h" + group[it].entry.id }) { i ->
                    val hit = group[i]
                    Column(Modifier.fillMaxWidth().clickable {
                        model.go(hit.entry.noteId, hit.entry.pageId, hit.flash())
                    }.padding(vertical = 8.dp, horizontal = 4.dp)) {
                        Muted((hit.pageNumber?.let { "${it}쪽 · " } ?: "") + hit.entry.kind.label())
                        Highlighted(hit, query)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

/** 공책 안에서 찾기. 이전/다음 결과로 넘기며 찾은 자리를 반짝인다. */
@Composable
internal fun NoteFindBar(model: NotesModel, noteId: String) {
    val finder = model.finder
    LaunchedEffect(finder.query, noteId) {
        if (finder.query.isBlank()) { finder.hits = emptyList(); return@LaunchedEffect }
        delay(150)
        finder.hits = runCatching { model.search(finder.query, noteId) }.getOrDefault(emptyList())
            .filter { it.entry.kind != SearchKind.TITLE && it.entry.pageId != null }
        finder.index = 0
        finder.hits.firstOrNull()?.let { model.go(noteId, it.entry.pageId, it.flash()) }
    }
    fun step(delta: Int) {
        if (finder.hits.isEmpty()) return
        finder.index = (finder.index + delta).mod(finder.hits.size)
        val hit = finder.hits[finder.index]
        model.go(noteId, hit.entry.pageId, hit.flash())
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { EditField(finder.query, "이 공책에서 찾기", true, true) { finder.query = it } }
            Muted(if (finder.hits.isEmpty()) (if (finder.query.isBlank()) "" else "없음") else "${finder.index + 1}/${finder.hits.size}",
                Modifier.testTag("찾은 개수"))
            IconAction(Icons.Default.KeyboardArrowUp, "이전 결과", finder.hits.isNotEmpty()) { step(-1) }
            IconAction(Icons.Default.KeyboardArrowDown, "다음 결과", finder.hits.isNotEmpty()) { step(1) }
            IconAction(Icons.Default.Close, "찾기 닫기") {
                finder.open = false
                model.flash = null
            }
        }
    }
}

/** 쪽 위에서 영역을 세 번 깜박인다. */
@Composable
internal fun BoxScope.FlashMark(model: NotesModel, pageId: String, scale: kr.ocrnote.core.note.PageScale) {
    val flash = model.flash?.takeIf { it.pageId == pageId } ?: return
    val alpha = remember(flash) { Animatable(0f) }
    LaunchedEffect(flash) {
        repeat(3) {
            alpha.animateTo(1f, androidx.compose.animation.core.tween(180))
            alpha.animateTo(.25f, androidx.compose.animation.core.tween(180))
        }
        alpha.animateTo(1f, androidx.compose.animation.core.tween(180))
        delay(900)
        if (model.flash === flash) model.flash = null
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pad = 4f
    val box = if (flash.w <= 0f && flash.h <= 0f) return else flash
    with(density) {
        Box(Modifier.offset(scale.screen(box.x - pad).toDp(), scale.screen(box.y - pad).toDp())
            .size(scale.screen(box.w + 2 * pad).toDp(), scale.screen(box.h + 2 * pad).toDp())
            .alpha(alpha.value)
            .background(kr.ocrnote.ui.theme.searchHighlight.copy(alpha = .35f), MaterialTheme.shapes.small)
            .border(BorderStroke(2.dp, kr.ocrnote.ui.theme.searchBorder), MaterialTheme.shapes.small))
    }
}

@Composable
internal fun TagDot(color: Int, size: Int = 12) {
    Box(Modifier.size(size.dp).background(Color(color), CircleShape))
}
