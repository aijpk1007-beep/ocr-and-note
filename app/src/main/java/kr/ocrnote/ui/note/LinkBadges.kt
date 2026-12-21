package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.pdf.cacheText
import kr.ocrnote.pdf.cachedRows
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

/** 배지를 길게 눌렀을 때 메뉴가 다룰 연결 하나. */
internal data class BadgeMenuTarget(val elementId: String, val noteId: String, val link: SourceLink,
    val number: Int, val color: Color, val fromBook: Boolean, val chip: Rect?, val row: Backlink?)

/** 연결이 들어 있는 공책 쪽 요소를 가진 모델(열려 있는 것 중에서). */
internal fun LinkSession.modelFor(elementId: String): NotesModel? =
    listOfNotNull(root, root.partner.takeIf { root.paired }).firstOrNull { m ->
        m.document?.sheets?.any { s -> s.elements.any { it.id == elementId } } == true
    }

/** 교재에서 고른 범위(area)를 공책의 [target] 자리에 바로 잇는다. 다시 잇기 중이면 옛 연결을 바꾼다. */
internal fun LinkSession.complete(target: DropTarget) {
    val a = area ?: return
    val model = root.partner
    if (!root.paired || model.busy) return
    val context = root.getApplication<android.app.Application>()
    root.viewModelScope.launch {
        val page = a.page
        val r = a.region
        val text = withContext(root.renderer.textWorker) {
            runCatching {
                if (context.cacheText(page)) r.text(context.cachedRows(page), page.width, page.height) else ""
            }.getOrDefault("")
        }
        val cached = root.recognized.get("pdf:${page.pdfId}:${page.pdfPage}")
        val label = text.ifBlank { r.text(cached.orEmpty(), 1f, 1f) }.take(18).ifBlank { "교재 p.${page.position + 1}" }
        val link = SourceLink(page.noteId, page.id, page.position + 1, r.left, r.top, r.right, r.bottom, label)
        val old = relink
        if (old != null) {
            relink = null
            modelFor(old)?.edit(old) { it.copy(link = link.copy(label = it.link?.label ?: label)) }
        } else model.connect(target, link, null, false)
        area = null
        noteSpot = null
        activeNote = true
        if (ratio == 1f) ratio = .5f
    }
}

/** 교재 자리를 먼저 고르지 않고 공책 자리를 먼저 눌렀다면 기억해 두었다가 교재를 누를 때 잇는다. */
internal fun LinkSession.noteTap(target: DropTarget) {
    if (area != null) complete(target) else noteSpot = target
}

/** 연결 끊기. 글자나 그림이 없는 연결 표시는 통째로 지운다. 실행 취소(replay)로 되돌릴 수 있다. */
internal fun LinkSession.disconnect(elementId: String): NotesModel? {
    val model = modelFor(elementId) ?: return null
    val sheet = model.document?.sheets?.find { s -> s.elements.any { it.id == elementId } } ?: return null
    val element = sheet.elements.first { it.id == elementId }
    val bare = element.text.isEmpty() && element.imagePath == null
    model.replaceElement(sheet.page.id, element, if (bare) null else element.copy(link = null))
    undoable = model
    return model
}

/** 상대편을 연다. 교재 쪽 배지는 공책의 그 자리로, 공책 쪽 배지는 교재의 그 자리로 간다. */
internal fun LinkSession.openCounterpart(t: BadgeMenuTarget) {
    if (t.fromBook) {
        val row = t.row ?: return
        if (root.partner.busy || root.busy) return
        chosen = row.id
        pending = null
        val model = if (root.paired) root.partner else root
        activeNote = root.paired
        if (ratio == 1f) ratio = .5f
        model.jump = row
        if (root.partner.document?.note?.id != row.noteId) model.switchTo(row.noteId, row.destination)
    } else {
        val current = root.document
        val index = current?.sheets?.indexOfFirst { it.page.id == t.link.pageId } ?: -1
        chosen = t.elementId
        if (root.paired && root.current == index) flash = t.link
        else t.chip?.let { peek = Peek(t.link, if (index < 0) t.link.number else index + 1, t.color, it) }
    }
}

@Composable
internal fun BadgeMenu(session: LinkSession) {
    val target = session.menu ?: return
    var rename by remember(target) { mutableStateOf(false) }
    if (rename) {
        NameDialog("연결 이름", target.link.label, { rename = false; session.menu = null }) { name ->
            session.modelFor(target.elementId)?.edit(target.elementId) {
                it.copy(link = it.link?.copy(label = name.ifBlank { it.link.label }))
            }
            rename = false
            session.menu = null
        }
        return
    }
    val live = session.modelFor(target.elementId)
    StudyCard({ session.menu = null }, target.chip, dim = false) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(target.number, target.color)
                SectionTitle(target.link.label.ifBlank { "연결" }, 1)
            }
            SmallAction(if (target.fromBook) "공책에서 열기" else "교재에서 열기") {
                session.menu = null
                session.openCounterpart(target)
            }
            SmallAction("다시 잇기", live != null && session.root.paired) {
                session.menu = null
                session.relink = target.elementId
                session.area = null
                session.selecting = true
                session.activeNote = false
            }
            SmallAction("이름 바꾸기", live != null) { rename = true }
            SmallAction("연결 끊기", live != null) {
                session.menu = null
                session.disconnect(target.elementId)
            }
            SmallAction("닫기") { session.menu = null }
        }
    }
}

@Composable
internal fun Badge(number: Int, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.defaultMinSize(22.dp, 22.dp).background(color, CircleShape).padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center) {
        Text(badgeLabel(number), color = PaperColors.sheet, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** 교재 쪽: 고른 문장 밑에 옅은 밑줄, 끝에 배지. 누르면 공책 쪽이 반짝이고 길게 누르면 메뉴. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.BookBadges(session: LinkSession) {
    val root = session.root
    val doc = root.document ?: return
    val bounds = session.bookBounds
    val tabs = session.members.associateBy { it.member.noteId }
    val indices = remember(doc.sheets) { doc.sheets.mapIndexed { i, s -> s.page.id to i }.toMap() }
    val spots = session.rows.mapNotNull { row ->
        val rect = session.pages[row.link.pageId] ?: return@mapNotNull null
        if (indices[row.link.pageId] == null) return@mapNotNull null
        val number = session.numbers[row.id] ?: return@mapNotNull null
        val region = row.link.region.inPage(PaperBox(rect.left, rect.top, rect.width, rect.height))
        val x = region.x + region.w
        val y = region.y + region.h
        if (x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom) null
        else Triple(row, number, region)
    }
    for ((row, number, region) in spots) key(row.id) {
        val tint = tabs[row.noteId]?.member?.color?.let { Color(it) } ?: PaperColors.selection
        val x = region.x + region.w
        val y = region.y + region.h
        val target = BadgeMenuTarget(row.id, row.noteId, row.link, number, tint, true, null, row)
        Box(Modifier.offset {
                IntOffset((region.x - session.origin.x).roundToInt(), (y - session.origin.y - 1.dp.toPx()).roundToInt())
            }.size(with(androidx.compose.ui.platform.LocalDensity.current) { region.w.toDp() }, 2.dp)
            .background(tint.copy(alpha = .45f)))
        Badge(number, tint, Modifier.offset {
            IntOffset((minOf(x, bounds.right - 22.dp.toPx()) - session.origin.x).roundToInt(),
                (y - session.origin.y - 11.dp.toPx()).roundToInt())
        }.combinedClickable(onLongClick = { session.menu = target }) {
            session.chosen = row.id
            session.openCounterpart(target)
        })
    }
}

/** 이 묶음의 연결을 쪽 순서로 보여 주고 줄마다 열기·끊기. */
@Composable
internal fun LinkList(session: LinkSession) {
    val tabs = session.members.associateBy { it.member.noteId }
    val doc = session.root.document ?: return
    val order = doc.sheets.mapIndexed { i, s -> s.page.id to i }.toMap()
    val rows = session.rows.sortedWith(compareBy({ order[it.link.pageId] ?: Int.MAX_VALUE }, { it.link.top }))
    StudyCard({ session.listing = false }, dim = false) {
        Panel(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle("연결 목록")
            if (rows.isEmpty()) Muted("아직 이은 곳이 없어요. 잇기를 눌러 교재와 공책을 차례로 누르세요.")
            for (row in rows) {
                val tint = tabs[row.noteId]?.member?.color?.let { Color(it) } ?: PaperColors.selection
                val number = session.numbers[row.id] ?: 0
                val target = BadgeMenuTarget(row.id, row.noteId, row.link, number, tint, true, null, row)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Badge(number, tint)
                    Column(Modifier.weight(1f)) {
                        Text("교재 p.${(order[row.link.pageId] ?: row.link.number - 1) + 1} · ${row.link.label}", maxLines = 1)
                        Muted(tabs[row.noteId]?.title.orEmpty().ifBlank { "제목 없음" }, lines = 1)
                    }
                    SmallAction("열기", !session.root.partner.busy && !session.root.busy) {
                        session.listing = false
                        session.openCounterpart(target)
                    }
                    SmallAction("끊기", session.modelFor(row.id) != null) { session.disconnect(row.id) }
                }
            }
            SmallAction("닫기") { session.listing = false }
        }
    }
}

/** 연결을 끊은 직후 잠깐 보이는 되돌리기 띠. */
@Composable
internal fun BoxScope.UndoBar(session: LinkSession) {
    val model = session.undoable ?: return
    LaunchedEffect(model, model.document) {
        delay(6000)
        session.undoable = null
    }
    Surface(Modifier.align(Alignment.BottomCenter).padding(8.dp).softCard(), shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("연결을 끊었어요")
            SmallAction("되돌리기") {
                model.replay(true)
                session.undoable = null
            }
        }
    }
}
