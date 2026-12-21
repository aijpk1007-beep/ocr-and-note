package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.pdf.cacheText
import kr.ocrnote.pdf.cachedRows
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

internal data class Proposal(val source: Page, val page: Page, val item: String, val text: String?,
                             val at: Point, val marker: Region?)

@Composable
internal fun BoxScope.StudyMap(session: LinkSession, doc: Document, other: Document?, horizontal: Boolean) {
    val root = session.root
    val book = doc.note.id
    val saved by remember(book) { root.backlinks(book) }.collectAsState(emptyList())
    val live = remember(other,book) {
        other?.sheets.orEmpty().flatMap { sheet ->
            sheet.elements.mapNotNull { e ->
                val link = e.link?.takeIf { it.bookId == book } ?: return@mapNotNull null
                Backlink(e.id,sheet.page.noteId,sheet.page.id,e.x,e.y,e.h,e.text.take(80),link)
            }
        }
    }
    val rows = saved.filter { it.noteId != other?.note?.id } + live
    val tabs = session.members.associateBy { it.member.noteId }
    val pageIndex = remember(doc.sheets) { doc.sheets.mapIndexed { i,s -> s.page.id to i }.toMap() }
    val numbers = remember(rows,pageIndex) {
        badgeNumbers(rows.map { Triple(it.id,pageIndex[it.link.pageId] ?: Int.MAX_VALUE,it.link.top) })
    }
    SideEffect {
        session.rows = rows
        // 지금 보이는 연결만 새 번호로 바꾸고 나머지는 남긴다. 교재를 닫는 중에는 DB 결과(saved)가
        // 늦게 올 수 있어, 통째로 덮어쓰면 뒤이어 연 공책의 번호 배지가 가끔 사라진다.
        session.numbers = session.numbers + numbers
    }
    fun color(row: Backlink) = tabs[row.noteId]?.member?.color?.let { Color(it) } ?: PaperColors.selection
    val bounds = session.bookBounds
    val touch = with(LocalDensity.current) { 44.dp.toPx() }
    val rail = bounds.right - touch/2
    val indices = remember(doc.sheets) { doc.sheets.mapIndexed { i,s -> s.page.id to i }.toMap() }
    fun y(index: Int) = bounds.top + railPosition(index,indices.size,bounds.height,touch)
    fun location(x: Float, y: Float) = IntOffset((x-session.origin.x-touch/2).roundToInt(),
        (y-session.origin.y-touch/2).roundToInt())
    val ticks = rows.groupBy { it.link.pageId }.mapNotNull { (id,items) ->
        indices[id]?.let { it to items }
    }.sortedBy { it.first }
    val outline = MaterialTheme.colorScheme.outline
    Canvas(Modifier.matchParentSize()) {
        val origin = session.origin
        fun drawThread(region: Region, page: String, end: Offset, tint: Color, selected: Boolean, drag: Boolean) {
            val index = indices[page] ?: return
            val rect = session.pages[page]
            val source = if ((!drag && index != root.current) || rect == null) null else
                region.inPage(PaperBox(rect.left,rect.top,rect.width,rect.height))
                    .clipTo(PaperBox(bounds.left,bounds.top,bounds.width,bounds.height))
            val curves = threadPath(source,Point(rail,y(index)),Point(end.x,end.y),horizontal || drag,
                origin.x + 6.dp.toPx(),bounds.bottom + 10.dp.toPx())
            val path = Path()
            val start = curves.first().start
            path.moveTo(start.x-origin.x,start.y-origin.y)
            for (c in curves) path.cubicTo(c.first.x-origin.x,c.first.y-origin.y,
                c.second.x-origin.x,c.second.y-origin.y,c.end.x-origin.x,c.end.y-origin.y)
            val ink = tint.copy(alpha = if (selected || drag) 1f else .46f)
            drawPath(path,ink,style=Stroke((if (selected) 3.dp else 2.dp).toPx(),
                pathEffect=if (drag) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(),5.dp.toPx())) else null))
            drawCircle(ink,3.dp.toPx(),Offset(start.x,start.y)-origin)
        }
        if (session.visible) for (row in live.sortedBy { it.id == session.chosen }) {
            val chip = session.chips[row.id] ?: continue
            if (!chip.isEmpty) drawThread(row.link.region,row.link.pageId,chip.centerLeft,color(row),
                session.chosen == row.id,false)
        }
        if (session.drag != null) session.area?.let {
            drawThread(it.region,it.page.id,session.finger,
                tabs[other?.note?.id]?.let { tab -> Color(tab.member.color) } ?: PaperColors.selection,false,true)
        }
        if (ticks.isNotEmpty() || other != null) {
            val startRail = Offset(rail,bounds.top)-origin
            val endRail = Offset(rail,bounds.bottom)-origin
            drawLine(outline.copy(alpha=.18f), startRail, endRail, 32.dp.toPx())
            drawLine(outline, startRail, endRail, 3.dp.toPx())
            drawCircle(outline,4.dp.toPx(),Offset(rail+15.dp.toPx(),y(root.current))-origin)
            for ((index,items) in ticks) {
                val marks = items.distinctBy { it.noteId }
                val width = 30.dp.toPx()/marks.size
                marks.forEachIndexed { i,row ->
                    val start = Offset(rail-15.dp.toPx()+i*width,y(index))-origin
                    drawLine(color(row),start,start+Offset(width,0f),5.dp.toPx())
                }
            }
        }
    }
    for ((index,items) in ticks) {
        val page = session.pages[items.first().link.pageId]
        if (page != null) for ((region,group) in items.groupBy { it.link.region }) {
            val cy = page.top + page.height*(region.top+region.bottom)/2
            if (cy !in bounds.top..bounds.bottom) continue
            Box(Modifier.offset { location(rail-touch*.5f,cy) }.width(22.dp).height(44.dp)
                .semantics { contentDescription = "교재 여백 ${index+1}" }
                .clickable { session.reverse = group },contentAlignment=Alignment.Center) {
                Column {
                    for (pair in group.distinctBy { it.noteId }.chunked(2)) {
                        Row { pair.forEach { NotebookDot(color(it)) } }
                    }
                }
            }
        }
    }
    // Closely spaced ticks share a target so no page becomes unreachable.
    val byIndex = ticks.toMap()
    for (cluster in railGroups(byIndex.keys,indices.size,bounds.height,touch)) {
        val index = cluster.first()
        Box(Modifier.offset { location(rail,y(index)) }.size(44.dp)
            .semantics { contentDescription = "공부 지도 ${index+1}" }
            .clickable { session.reverse = cluster.flatMap { byIndex.getValue(it) } }, contentAlignment=Alignment.Center) {
            Text(if (cluster.size == 1) "${index+1}" else "${index+1}+",
                modifier=Modifier.offset(y=(-10).dp).background(MaterialTheme.colorScheme.surface),
                style=MaterialTheme.typography.labelSmall,
                color=if (root.current in cluster) MaterialTheme.colorScheme.primary else Color.Unspecified)
        }
    }
    if (session.reverse.isNotEmpty()) StudyCard({ session.reverse = emptyList() }, dim = false) {
        Panel(Modifier.verticalScroll(rememberScrollState())) {
            for ((id,group) in session.reverse.groupBy { it.link.pageId }) {
                SectionTitle("교재 p.${(indices[id] ?: continue)+1}을 쓴 공책 ${group.size}곳")
                for (row in group) Row(verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.size(4.dp,40.dp).background(color(row)))
                    Column(Modifier.weight(1f)) {
                        Text(tabs[row.noteId]?.title.orEmpty().ifBlank { "제목 없음" },maxLines=1)
                        Muted(row.preview.ifBlank { row.link.label },lines=1)
                    }
                    SmallAction("열기", !root.partner.busy && !root.busy) {
                        session.reverse = emptyList()
                        session.chosen = row.id
                        session.pending = null
                        val model = if (root.paired) root.partner else root
                        session.activeNote = root.paired
                        if (session.ratio == 1f) session.ratio = .5f
                        model.jump = row
                        if (other?.note?.id != row.noteId) model.switchTo(row.noteId,row.destination)
                    }
                }
            }
            SmallAction("닫기") { session.reverse = emptyList() }
        }
    }
    LaunchedEffect(session.marker, root.current) {
        if (session.marker?.page?.id != doc.sheets.getOrNull(root.current)?.page?.id) session.marker = null
        else {
            delay(30000)
            session.marker = null
        }
    }
    if (other != null) session.pending?.let { Suggestion(session,it,other) }
}

@Composable
private fun BoxScope.Suggestion(session: LinkSession, proposal: Proposal, other: Document) {
    val root = session.root
    val context = LocalContext.current
    val (source,page,item,text,at,marker) = proposal
    val sheet = other.sheets.find { it.page.id == page.id } ?: return
    val element = sheet.elements.find { it.id == item }
    if (text == null && sheet.strokes.none { it.id == item } ||
        text != null && (element?.text != text || element.link != null)) return
    val key = "skip/" + suggestionKey(source.id,page.id,element?.id,at)
    val full = Region(0f,0f,1f,1f)
    var match by remember(proposal) { mutableStateOf<Region?>(null) }
    LaunchedEffect(proposal) {
        delay(1100)
        if (root.views.getBoolean(key,false)) return@LaunchedEffect
        if (text == null) match = full
        else {
            val cached = root.recognized.get("pdf:${source.pdfId}:${source.pdfPage}").orEmpty()
            match = withContext(root.renderer.textWorker) {
                val rows = runCatching {
                    if (context.cacheText(source)) context.cachedRows(source) else emptyList()
                }.getOrDefault(emptyList())
                listOfNotNull(marker,full).firstOrNull { region ->
                    suggestLink(text,region.text(rows,source.width,source.height)+"\n"+region.text(cached,1f,1f),false)
                }
            }
        }
    }
    val region = match ?: return
    val number = source.position+1
    Surface(Modifier.align(Alignment.BottomCenter).padding(8.dp).widthIn(max=440.dp).softCard(),
        shape=MaterialTheme.shapes.medium) {
        Panel(Modifier.padding(8.dp)) {
            Text("이 내용은 교재 p.${number}에 있어요. 실로 이을까요?")
            Row {
                SmallAction("잇기",!root.partner.busy) {
                    val link = SourceLink(source.noteId,source.id,number,region.left,region.top,
                        region.right,region.bottom,text?.take(18) ?: "필기")
                    if (element != null) root.partner.replaceElement(page.id,element,element.copy(link=link))
                    else {
                        root.partner.connect(DropTarget(page.id,at),link,null,false)
                    }
                    session.pending = null
                }
                SmallAction("괜찮아요") {
                    root.views.edit().putBoolean(key,true).apply()
                    session.pending = null
                }
            }
        }
    }
}
