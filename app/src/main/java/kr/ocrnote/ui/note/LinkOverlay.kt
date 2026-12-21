package kr.ocrnote.ui.note

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.pdf.cacheText
import kr.ocrnote.pdf.cachedRows
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

internal fun DrawScope.dashed(rect: Rect) {
    drawRect(PaperColors.selection.copy(alpha=.14f),rect.topLeft,rect.size)
    drawRect(PaperColors.selection,rect.topLeft,rect.size,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),
        pathEffect=PathEffect.dashPathEffect(floatArrayOf(12f,8f))))
}

@Composable
internal fun BoxScope.DropSurface(page: Page, session: LinkSession) {
    DisposableEffect(page.id) { onDispose { session.surfaces.remove(page.id) } }
    // 잇기 중에 공책을 한 번 누르면 그 자리가 연결 자리가 된다(빈 곳이면 작은 연결 표시가 생긴다).
    val tap = if (!session.selecting) Modifier else Modifier.pointerInput(page.id) {
        detectTapGestures { at ->
            val coords = session.surfaces[page.id] ?: return@detectTapGestures
            val box = PaperBox(0f,0f,coords.size.width.toFloat(),coords.size.height.toFloat())
            box.drop(Point(at.x,at.y))?.let { session.noteTap(DropTarget(page.id,it)) }
        }
    }
    Box(Modifier.matchParentSize().onGloballyPositioned { session.surfaces[page.id] = it }.then(tap))
}

internal val SourceLink.region get() = Region(left,top,right,bottom)
private fun Region.rect(size: Size) = Rect(left*size.width,top*size.height,right*size.width,bottom*size.height)
private fun Offset.unit(size: IntSize) = Point(x/size.width,y/size.height)

@Composable
internal fun BoxScope.RegionOverlay(sheet: Sheet, session: LinkSession) {
    val page = sheet.page
    var origin by remember { mutableStateOf(Offset.Zero) }
    val area = session.area?.takeIf { it.page.id == page.id }
    val flash = session.flash?.takeIf { it.pageId == page.id }
    val latest by rememberUpdatedState(sheet)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var loop by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val input = if (!session.selecting) Modifier else Modifier.pointerInput(page.id) {
        try {
            awaitEachGesture {
                val down = awaitFirstDown(false,PointerEventPass.Initial)
                down.consume()
                val start = down.position
                val p = start.unit(size)
                val box = session.area?.takeIf { it.page.id == page.id && it.region.contains(p) }?.region
                var moved = false
                var last = down
                var bounds = Rect(start,start)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    last = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    last.consume()
                    val pos = last.position
                    val delta = pos - start
                    if (delta.getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!moved) continue
                    if (box != null) {
                        session.finger = origin + pos
                        session.drag = box.rect(size.toSize()).translate(origin + delta)
                    }
                    else {
                        if (session.freehand) {
                            loop = loop + pos
                            bounds = Rect(minOf(bounds.left,pos.x),minOf(bounds.top,pos.y),
                                maxOf(bounds.right,pos.x),maxOf(bounds.bottom,pos.y))
                        } else bounds = Rect(start,pos)
                        session.area = Area(page,Region.between(bounds.topLeft.unit(size),bounds.bottomRight.unit(size)))
                    }
                } while (last.pressed)
                loop = emptyList()
                session.drag = null
                if (box != null) {
                    val model = session.root.partner
                    if (!model.busy) session.drop = if (moved) session.target(last.position + origin)
                        else model.document?.sheets?.getOrNull(model.current)?.let { DropTarget(it.page.id,Point(.08f,.12f)) }
                } else if (!moved) {
                    // 두 번 누르기: 글자 위는 문장 단위, 칠한 형광펜은 그 범위, 그림만 있는 곳은 끌어서 고른다.
                    val marker = latest.strokes.lastOrNull { s ->
                        s.tool == InkTool.HIGHLIGHTER && latest.layers.any { it.id == s.layerId && it.visible } &&
                            s.sourceBounds(page).contains(p)
                    }
                    if (marker != null) {
                        session.area = Area(page,marker.sourceBounds(page))
                        session.noteSpot?.let(session::complete)
                    } else scope.launch {
                        val rows = withContext(session.root.renderer.textWorker) {
                            runCatching { if (context.cacheText(page)) context.cachedRows(page) else emptyList() }
                                .getOrDefault(emptyList())
                        }
                        val region = sentenceRegion(rows,page.width,page.height,p)
                        session.area = region?.let { Area(page,it) }
                        if (region != null) session.noteSpot?.let(session::complete)
                    }
                } else if (session.area?.region?.let { it.left >= it.right || it.top >= it.bottom } == true) session.area = null
                else if (moved) session.noteSpot?.let(session::complete)
            }
        } finally {
            session.drag = null
            loop = emptyList()
        }
    }
    Canvas(Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot() }.then(input)) {
        area?.let { dashed(it.region.rect(size)) }
        loop.zipWithNext { a,b -> drawLine(PaperColors.selection,a,b,2.dp.toPx()) }
        flash?.region?.rect(size)?.let { drawRect(PaperColors.selection.copy(alpha=.38f),it.topLeft,it.size) }
    }
}

internal fun kr.ocrnote.data.Stroke.sourceBounds(page: Page): Region {
    val b = inkBounds(points.samples,width/2)
    return Region.between(Point(b.x/page.width,b.y/page.height),Point((b.x+b.w)/page.width,(b.y+b.h)/page.height))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.LinkChips(sheet: Sheet, model: NotesModel, session: LinkSession, scale: PageScale) {
    for (element in sheet.elements) {
        val link = element.link ?: continue
        if (sheet.layers.none { it.id == element.layerId && it.visible }) continue
        key(element.id) {
            val tab = session.tabs.find { it.member.noteId == sheet.page.noteId && it.member.bookId == link.bookId }
            val color = tab?.member?.color?.let { Color(it) } ?: PaperColors.selection
            val current = session.root.document
            val index = current?.sheets?.indexOfFirst { it.page.id == link.pageId } ?: -1
            val number = if (index < 0) link.number else index + 1
            val badge = session.numbers[element.id]
            var measured by remember { mutableStateOf(IntSize.Zero) }
            val partner = session.root != model
            DisposableEffect(element.id) { onDispose { if (partner) session.chips.remove(element.id) } }
            var chip by remember { mutableStateOf(Rect.Zero) }
            Text((if (badge != null) badgeLabel(badge) + " " else "") + "교재 p.$number · ${link.label}", color = PaperColors.ink, maxLines=1,
                style=MaterialTheme.typography.labelMedium,
                modifier=Modifier.onSizeChanged { measured=it }.offset {
                    val y = if (element.text.isEmpty() && element.imagePath == null) element.y else element.y+element.h
                    IntOffset(minOf(scale.screen(element.x).roundToInt(),(scale.screen(sheet.page.width).toInt()-measured.width).coerceAtLeast(0)),
                        minOf(scale.screen(y).roundToInt(),(scale.screen(sheet.page.height).toInt()-measured.height).coerceAtLeast(0)))
                }.onGloballyPositioned { chip = it.boundsInRoot()
                    if (partner) session.chips[element.id] = chip }.background(PaperColors.sheet,MaterialTheme.shapes.small)
                    .background(color.copy(alpha=.26f),MaterialTheme.shapes.small)
                    .border(1.dp,color,MaterialTheme.shapes.small)
                    .combinedClickable(onLongClick={
                        session.menu = BadgeMenuTarget(element.id, sheet.page.noteId, link, badge ?: number, color, false, chip, null)
                    }) {
                        session.chosen = element.id
                        if (session.root.paired && session.root.current == index) session.flash = link
                        else session.peek = Peek(link, number, color, chip)
                    }.padding(horizontal=8.dp,vertical=6.dp))
        }
    }
}

private suspend fun NotesModel.crop(sheet: Sheet, region: Region, markers: Boolean): Bitmap {
    val page = sheet.page
    val files = getApplication<android.app.Application>().filesDir
    return withContext(renderer.worker) {
        val source = renderer.render(pdfFile(files,page.pdfId!!),page.pdfPage!!,1920)
        val r = region.pixels(source.width,source.height)
        val result = androidx.core.graphics.createBitmap(r.right-r.left,r.bottom-r.top)
        android.graphics.Canvas(result).apply {
            translate(-r.left.toFloat(),-r.top.toFloat())
            drawBitmap(source,0f,0f,null)
            if (markers) {
                scale(source.width/page.width,source.height/page.height)
                drawMarkers(sheet)
            }
        }
        result
    }
}

@Composable
internal fun LinkDialogs(session: LinkSession) {
    val root = session.root
    val context = LocalContext.current
    LaunchedEffect(session.flash) {
        if (session.flash != null) {
            delay(950)
            session.flash = null
        }
    }
    val target = session.drop
    val area = session.area
    if (target != null && area != null) {
        val page = area.page
        val r = area.region
        var label by remember(area) { mutableStateOf<String?>(null) }
        var bitmap by remember(area) { mutableStateOf<Bitmap?>(null) }
        var failed by remember(area) { mutableStateOf(false) }
        LaunchedEffect(area) {
            val sheet = root.document!!.sheets.first { it.page.id == page.id }
            val text = withContext(root.renderer.textWorker) {
                runCatching {
                    if (context.cacheText(page)) r.text(context.cachedRows(page),page.width,page.height) else ""
                }.getOrDefault("")
            }
            val cached = root.recognized.get("pdf:${page.pdfId}:${page.pdfPage}")
            if (label == null) label = text.ifBlank { r.text(cached.orEmpty(),1f,1f) }.take(18)
            try { bitmap = root.crop(sheet,r,false) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed=true }
        }
        fun place(mode: ImportMode?) {
            val link = SourceLink(page.noteId,page.id,page.position+1,r.left,r.top,r.right,r.bottom,label.orEmpty())
            root.partner.connect(target,link,bitmap.takeIf { mode != null },mode == ImportMode.TEXT)
            session.drop=null
            session.selecting=false
            session.area=null
            session.activeNote=true
            if (session.ratio == 1f) session.ratio=.5f
        }
        StudyCard({ session.drop=null }) {
            Panel(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                SectionTitle("공책에 넣기")
                EditField(label.orEmpty(),"연결 이름",true,true) { label=it }
                if (failed) Muted("교재 그림을 열지 못했습니다.")
                SmallAction("그림으로",bitmap != null) { place(ImportMode.IMAGE) }
                SmallAction("글자로(OCR)",bitmap != null) { place(ImportMode.TEXT) }
                SmallAction("링크만",label != null) { place(null) }
            }
        }
    }
    session.peek?.let { peek ->
        val link = peek.link
        var bitmap by remember(link) { mutableStateOf<Bitmap?>(null) }
        var failed by remember(link) { mutableStateOf(false) }
        LaunchedEffect(link) {
            try { bitmap = root.crop(checkNotNull(root.source(link)),link.region,true) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed=true }
        }
        fun open() {
            session.peek=null
            val index = root.document!!.sheets.indexOfFirst { it.page.id == link.pageId }
            if (index >= 0) {
                root.scrollTo=index
                session.activeNote=false
                session.flash=link
            } else {
                if (root.paired) session.pair(root,false)
                root.switchTo(link.bookId,link.pageId)
            }
        }
        StudyCard({ session.peek=null }, peek.chip) {
            var dy by remember { mutableFloatStateOf(0f) }
            Panel(Modifier.fillMaxWidth().pointerInput(link,failed) {
                val threshold = 40.dp.toPx()
                detectVerticalDragGestures(onDragStart={ dy=0f },onDragEnd={
                    if (dy < -threshold && bitmap != null) open()
                    if (dy > threshold) session.peek=null
                }) { change, amount -> change.consume(); dy+=amount }
            }) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(44.dp, 4.dp)
                    .background(MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small))
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NotebookDot(peek.color)
                    SectionTitle("교재 p.${peek.number}")
                    Muted("엿보기")
                }
                bitmap?.let {
                    Image(it.asImageBitmap(), "교재 원문", Modifier.weight(1f, fill = false)
                        .fillMaxWidth().heightIn(max = 320.dp))
                } ?: Muted(if (failed) "원문을 찾을 수 없습니다." else "불러오는 중")
                Muted("위로 밀면 그 쪽으로, 아래로 밀면 닫혀요")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrimaryButton("교재 그 쪽으로", Modifier.weight(1f), bitmap != null) { open() }
                    SmallAction("닫기") { session.peek = null }
                }
            }
        }
    }
}

@Composable
internal fun StudyCard(close: () -> Unit, chip: Rect? = null, dim: Boolean = true, content: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = close)
    var top by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { top = it.positionInRoot().y }
        .then(if (dim) Modifier.background(MaterialTheme.colorScheme.scrim.copy(alpha = .36f)) else Modifier)
        .penOutside(close)) {
        val above = chip != null && chip.center.y - top >= constraints.maxHeight / 2f
        val alignment = when {
            chip == null -> Alignment.Center
            above -> Alignment.TopCenter
            else -> Alignment.BottomCenter
        }
        val space = when {
            chip == null -> constraints.maxHeight.toFloat()
            above -> chip.top - top
            else -> constraints.maxHeight - (chip.bottom - top)
        }
        val limit = with(androidx.compose.ui.platform.LocalDensity.current) { space.coerceAtLeast(0f).toDp() }
        Box(Modifier.align(alignment).heightIn(max = limit).padding(16.dp)
            .widthIn(max = 420.dp).fillMaxWidth()
            .then(if (dim) Modifier else Modifier.softCard())
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .pointerInput(Unit) { detectTapGestures {} }.padding(16.dp)) { content() }
    }
}
