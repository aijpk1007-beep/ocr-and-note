package kr.ocrnote.ui.note

import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

private const val CARD_HEADER = 30f

// 내보내기용: 잘라 둔 쪽 위에 "태그 · 공책 · 쪽" 머리글을 얹은 한 쪽짜리 카드.
internal fun excerptCard(sheet: Sheet, row: ExcerptRow, tags: List<String>): Sheet {
    val page = sheet.page
    val width = maxOf(page.width, 220f)
    val source = if (row.alive) "${row.excerpt.noteTitle.ifBlank { "제목 없음" }} ${row.excerpt.pageNumber}쪽" else "원본 없음"
    val header = Element(layerId = sheet.activeId, z = 0, type = BlockType.TEXT, x = EXCERPT_MARGIN, y = 4f,
        w = width - 2 * EXCERPT_MARGIN, h = CARD_HEADER - 6f,
        text = (tags + source).joinToString(" · "), textScale = .8f)
    val shift = SelectionTransform(0f, CARD_HEADER)
    return sheet.copy(
        page = page.copy(width = width, height = page.height + CARD_HEADER),
        elements = listOf(header) + sheet.elements.map { it.copy(y = it.y + CARD_HEADER, z = it.z + 1) },
        strokes = sheet.strokes.map { it.copy(points = shift.apply(it.points)) },
    )
}

@Composable
internal fun TagPicker(model: NotesModel, title: String, initial: Set<String>, cancel: () -> Unit, done: (Set<String>) -> Unit) {
    val tags by model.tags.collectAsStateWithLifecycle(emptyList())
    var chosen by rememberSaveable { mutableStateOf(initial.toList()) }
    // 새 태그: 1) 이름 2) 색. 이름 입력은 다른 이름 창과 같은 NameDialog를 쓴다.
    var step by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    when (step) {
        1 -> {
            NameDialog("새 태그", name, { if (step == 1) step = 0 }) { value ->
                name = value.take(20)
                step = if (name.isBlank()) 0 else 2
            }
            return
        }
        2 -> {
            GuardedAlert(onDismissRequest = { step = 0 }, title = { SectionTitle("태그 색") }, text = {
                Column {
                    for (line in PaperColors.palette.chunked(4)) Row(Modifier.fillMaxWidth()) {
                        for (c in line) Box(Modifier.weight(1f).heightIn(min = 48.dp).clickable {
                            model.addTag(name, c, tags.size + 1)
                            name = ""
                            step = 0
                        }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(28.dp).background(Color(c), CircleShape))
                        }
                    }
                }
            }, confirmButton = { SmallAction("취소") { step = 0 } })
            return
        }
    }
    GuardedAlert(onDismissRequest = cancel, title = { SectionTitle(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Muted("태그를 여러 개 고를 수 있습니다.")
            for (tag in tags) {
                val on = tag.id in chosen
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable { chosen = if (on) chosen - tag.id else chosen + tag.id },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null)
                    Spacer(Modifier.width(8.dp))
                    TagDot(tag.color)
                    Spacer(Modifier.width(8.dp))
                    Text(tag.name)
                }
            }
            SmallAction("새 태그 만들기") { step = 1 }
        }
    }, confirmButton = { SmallAction("저장") { done(chosen.toSet()) } }, dismissButton = { SmallAction("취소", action = cancel) })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExcerptShelf(model: NotesModel, back: () -> Unit) {
    val rows by model.excerpts.collectAsStateWithLifecycle(emptyList())
    val tags by model.tags.collectAsStateWithLifecycle(emptyList())
    val links by model.excerptTags.collectAsStateWithLifecycle(emptyList())
    val books by model.books.collectAsStateWithLifecycle(emptyList())
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var bundleFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var retag by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val byTag = remember(links) { links.groupBy { it.excerptId } }
    val bundles = remember(rows, books) {
        rows.mapNotNull { it.bundleId }.distinct().map { id -> id to (books.find { it.id == id }?.displayTitle ?: "묶음") }
    }
    val shown = remember(rows, tagFilter, bundleFilter, byTag) {
        rows.filter { row ->
            (tagFilter == null || byTag[row.excerpt.id].orEmpty().any { it.tagId == tagFilter }) &&
                (bundleFilter == null || row.bundleId == bundleFilter)
        }
    }
    AppBar("발췌 모음", back = back) {
        IconAction(Icons.Default.PictureAsPdf, "PDF로 내보내기", shown.isNotEmpty() && !model.busy) {
            val names = tags.associate { it.id to it.name }
            model.exportExcerpts(shown, shown.associate { row ->
                row.excerpt.id to byTag[row.excerpt.id].orEmpty().mapNotNull { names[it.tagId] }
            })
        }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        ChoiceRow(listOf<Tag?>(null) + tags, tags.find { it.id == tagFilter }, true, { it?.name ?: "모든 태그" }, true) {
            tagFilter = it?.id
        }
        if (bundles.isNotEmpty()) ChoiceRow(listOf<Pair<String, String>?>(null) + bundles, bundles.find { it.first == bundleFilter },
            true, { it?.second ?: "모든 교재 묶음" }, true) { bundleFilter = it?.first }
    }
    if (shown.isEmpty()) Muted(if (rows.isEmpty()) "아직 발췌가 없습니다. 공책에서 올가미로 고른 뒤 '발췌'를 누르세요." else "이 조건에 맞는 발췌가 없습니다.",
        Modifier.padding(16.dp))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cells = if (maxWidth >= 840.dp) GridCells.Fixed((maxWidth / 220.dp).toInt().coerceIn(3, 5)) else GridCells.Adaptive(150.dp)
        LazyVerticalGrid(cells, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(shown, key = { it.excerpt.id }) { row ->
                val e = row.excerpt
                val mine = byTag[e.id].orEmpty().mapNotNull { link -> tags.find { it.id == link.tagId } }
                Panel(Modifier.fillMaxWidth().combinedClickable(onLongClick = { target = e.id }) {
                    val spot = if (row.alive) e.pageId?.let { Flash(it, e.x, e.y, e.w, e.h) } else null
                    if (row.alive && e.noteId != null) model.go(e.noteId, e.pageId, spot) else target = e.id
                }) {
                    val sheet by produceState<Sheet?>(null, e.snapshotId) { value = model.firstSheet(e.snapshotId) }
                    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 160.dp).padding(8.dp), contentAlignment = Alignment.Center) {
                        sheet?.let {
                            val width = minOf(maxWidth, 160.dp * (it.page.width / it.page.height))
                            PaperSheet(it, model, width, preview = true)
                        }
                    }
                    if (e.text.isNotBlank()) Text(e.text, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        mine.forEach { TagDot(it.color) }
                        Muted(mine.joinToString(" ") { it.name }, Modifier.weight(1f), 1)
                    }
                    Muted(if (row.alive) "${e.noteTitle.ifBlank { "제목 없음" }} · ${e.pageNumber}쪽" else "원본 없음",
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp), 1)
                }
            }
        }
    }
    rows.find { it.excerpt.id == target }?.let { row ->
        GuardedAlert(onDismissRequest = { target = null }, title = { SectionTitle("발췌", 1) }, text = {
            Column {
                if (!row.alive) Muted("원본 없음 — 원래 공책이나 쪽이 지워졌습니다.")
                ReviewChoice(model, row.excerpt.id) { target = null }
                SmallAction("태그 고르기") { retag = row.excerpt.id; target = null }
                SmallAction("삭제") { deleting = row.excerpt.id; target = null }
            }
        }, confirmButton = { SmallAction("닫기") { target = null } })
    }
    retag?.let { id ->
        TagPicker(model, "태그 고르기", byTag[id].orEmpty().map { it.tagId }.toSet(), { retag = null }) { chosen ->
            val before = byTag[id].orEmpty().map { it.tagId }.toSet()
            retag = null
            model.excerptAction { store ->
                (chosen - before).forEach { store.tagExcerpt(id, it, true) }
                (before - chosen).forEach { store.tagExcerpt(id, it, false) }
            }
        }
    }
    deleting?.let { id ->
        ConfirmDelete("발췌를 삭제할까요? 원래 공책은 그대로 둡니다.", { deleting = null }) {
            deleting = null
            model.excerptAction { it.deleteExcerpt(id) }
        }
    }
}
