package kr.ocrnote.ui.note

import android.view.MotionEvent
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

internal val LocalStudy = compositionLocalOf<LinkSession?> { null }
internal data class Area(val page: Page, val region: Region)
internal data class DropTarget(val page: String, val at: Point)

internal val notebookColors = linkedMapOf(
    "파랑" to PaperColors.selection.toArgb(), "주황" to 0xffb5541c.toInt(), "초록" to 0xff2a7050.toInt(),
    "보라" to 0xff72548c.toInt(), "분홍" to 0xffa75172.toInt(), "빨강" to 0xffa34141.toInt(),
    "노랑" to 0xff987418.toInt()
)

@Composable
internal fun NotebookDot(color: Color) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
}

internal data class Peek(val link: SourceLink, val number: Int, val color: Color, val chip: Rect)

internal class LinkSession(val root: NotesModel) {
    var exists by mutableStateOf(false)
    var tabs by mutableStateOf(emptyList<TabInfo>())
    val members get() = tabs.filter { it.member.bookId == root.document?.note?.id }
    var selecting by mutableStateOf(false)
    var freehand by mutableStateOf(false)
    var activeNote by mutableStateOf(false)
    var ratio by mutableFloatStateOf(.5f)
    var phone by mutableStateOf(false)
    var area by mutableStateOf<Area?>(null)
    var drag by mutableStateOf<Rect?>(null)
    var drop by mutableStateOf<DropTarget?>(null)
    var peek by mutableStateOf<Peek?>(null)
    var flash by mutableStateOf<SourceLink?>(null)
    val surfaces = mutableMapOf<String,LayoutCoordinates>()
    var origin by mutableStateOf(Offset.Zero)
    var threads by mutableStateOf<Boolean?>(null)
    // 곡선 실은 "연결 선 보기"를 켰을 때만 그린다. 기본은 같은 번호 배지.
    val visible get() = threads ?: false
    var numbers by mutableStateOf<Map<String,Int>>(emptyMap())
    var rows by mutableStateOf<List<Backlink>>(emptyList())
    var menu by mutableStateOf<BadgeMenuTarget?>(null)
    var relink by mutableStateOf<String?>(null)
    var noteSpot by mutableStateOf<DropTarget?>(null)
    var listing by mutableStateOf(false)
    var undoable by mutableStateOf<NotesModel?>(null)
    var chosen by mutableStateOf<String?>(null)
    var finger by mutableStateOf(Offset.Zero)
    var marker by mutableStateOf<Area?>(null)
    var pending by mutableStateOf<Proposal?>(null)
    var reverse by mutableStateOf<List<Backlink>>(emptyList())
    val chips = mutableStateMapOf<String,Rect>()
    val pages = mutableStateMapOf<String,Rect>()
    var bookBounds by mutableStateOf(Rect.Zero)

    fun offer(page: Page, text: String?, item: String, at: Point) {
        val source = root.document?.sheets?.getOrNull(root.current)?.page ?: return
        if (!root.paired || source.pdfId == null) return
        val mark = marker?.takeIf { it.page.id == source.id }
        pending = Proposal(source,page,item,text,at,mark?.region)
    }

    fun reset() {
        chosen = null
        marker = null
        pending = null
        reverse = emptyList()
        area = null
        drag = null
        drop = null
        peek = null
        flash = null
        selecting = false
        activeNote = false
        ratio = .5f
        relink = null
        noteSpot = null
        menu = null
        listing = false
        undoable = null
        surfaces.clear()
    }

    fun pair(model: NotesModel, show: Boolean, noteId: String? = null) {
        if (model.partner.busy || show && model.paired) return
        val bookId = model.document?.note?.id
        val first = noteId?.takeIf { id -> members.any { it.member.noteId == id } }
            ?: bookId?.let { model.views.getString("$it.member", null) }?.takeIf { id -> members.any { it.member.noteId == id } }
            ?: members.firstOrNull()?.member?.noteId
        if (show && first == null) return
        reset()
        model.paired = show
        model.partner.switchTo(if (show) first else null)
    }

    /** 도구 막대 버튼: 한 쪽 ↔ 나란히. 마지막으로 쓴 배치를 기억한다. */
    fun toggle(model: NotesModel) {
        val bookId = model.document?.note?.id ?: return
        val show = !model.paired
        model.views.edit().putBoolean("$bookId.paired", show).apply()
        pair(model, show)
    }

    fun target(at: Offset): DropTarget? {
        for ((id, coords) in surfaces) {
            if (!coords.isAttached || !coords.boundsInRoot().contains(at)) continue
            val pos = coords.positionInRoot()
            val box = PaperBox(pos.x,pos.y,coords.size.width.toFloat(),coords.size.height.toFloat())
            box.drop(Point(at.x,at.y))?.let { return DropTarget(id,it) }
        }
        return null
    }
}

internal fun InkSettings.closePanel() {
    panel = false
    shapePanel = false
    shapeMenu = false
    selectionOption = null
}

// Track the pen over the toolbar and brush controls as well as both pages.
internal class PanelInput(private val palmSize: Float, private val slop: Float, private val maxDuration: Long = 250L) {
    private var origin = Offset.Zero
    private var penNear = false
    private var lastPen = -1000L
    var rejectFinger = false
        private set

    // A dialog can disappear before the pen-up or hover-exit event.
    fun resetProximity() { penNear = false }

    fun observe(event: MotionEvent) {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            rejectFinger = false
            origin = Offset(event.x, event.y)
        }
        for (i in 0 until event.pointerCount) {
            when (event.getToolType(i)) {
                MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> {
                    lastPen = event.eventTime
                    penNear = action != MotionEvent.ACTION_HOVER_EXIT && action != MotionEvent.ACTION_CANCEL &&
                        action != MotionEvent.ACTION_UP &&
                        !(action == MotionEvent.ACTION_POINTER_UP && i == event.actionIndex)
                    rejectFinger = true
                }
                MotionEvent.TOOL_TYPE_FINGER -> {
                    // Android may send a hover exit just before switching input devices.
                    if (penNear || event.eventTime - lastPen in 0..150L ||
                        event.eventTime - event.downTime > maxDuration ||
                        (Offset(event.getX(i), event.getY(i)) - origin).getDistance() > slop ||
                        event.getTouchMajor(i) >= palmSize ||
                        (0 until event.historySize).any { event.getHistoricalTouchMajor(i, it) >= palmSize }
                    ) rejectFinger = true
                }
            }
        }
        if (action == MotionEvent.ACTION_CANCEL || event.pointerCount > 1) rejectFinger = true
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun StudyEditor(doc: Document, root: NotesModel) {
    val session = root.links
    val tabs = root.tabs.collectAsState(emptyList()).value
    val bundles = root.bundles.collectAsState(emptyList()).value
    val config = LocalConfiguration.current
    val context = LocalContext.current
    val folding = remember(context) {
        context.packageManager.hasSystemFeature("android.hardware.sensor.hinge_angle")
    }
    val phone = config.smallestScreenWidthDp < 600
    val landscape = !phone && (folding || config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
    SideEffect {
        session.tabs = tabs
        session.exists = bundles.any { it.bookId == doc.note.id }
        session.phone = phone
    }
    var manage by remember { mutableStateOf(false) }
    val partner = root.partner
    // 묶음이 있는 교재는 열자마자 나란히 연다(마지막으로 쓴 배치를 따른다).
    var auto by remember(doc.note.id) { mutableStateOf(false) }
    LaunchedEffect(doc.note.id, tabs, bundles) {
        if (auto || !bundles.any { it.bookId == doc.note.id }) return@LaunchedEffect
        if (session.members.isEmpty()) return@LaunchedEffect
        auto = true
        if (!root.paired && root.views.getBoolean("${doc.note.id}.paired", true)) session.pair(root, true)
    }
    val other = partner.document.takeIf { root.paired }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (other != null) partner.flush() }
    if (root.paired) {
        partner.error?.let { Muted(it) }
        if (partner.busy) Muted("공책 작업 중")
        ImportDialog(partner)
        ExportDialog(partner.export,partner.store)
        BackHandler { if (!root.busy && !partner.busy) root.close() }
    }
    val active = if (session.activeNote && other != null) partner else root
    val palmSize = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    val slop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    val input = remember(palmSize, slop) { PanelInput(palmSize, slop) }
    Box(Modifier.fillMaxSize().motionEventSpy(input::observe)) {
        EditorTools(active.document!!, active, root, input, menu = {
            if (!session.exists) root.manage()
            manage = true
        }) {
            CompositionLocalProvider(LocalStudy provides session) {
                BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { session.origin = it.positionInRoot() }) {
                    val book = @Composable { Pane(root, false, session, input) }
                    val notes = @Composable {
                        Column {
                            Row(Modifier.horizontalScroll(rememberScrollState()).height(48.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                for (tab in session.members) {
                                    val member = tab.member
                                    val selected = member.noteId == other?.note?.id
                                    val color = Color(member.color)
                                    Row(Modifier.fillMaxHeight().selectable(selected, enabled = !partner.busy, role = Role.Tab) {
                                            if (!selected) {
                                                session.pending = null
                                                session.chosen = null
                                                partner.switchTo(member.noteId)
                                            }
                                            session.activeNote = true
                                            if (session.ratio == 1f) session.ratio = .5f
                                        }.drawBehind {
                                            if (selected) {
                                                val h = 3.dp.toPx()
                                                drawRect(color, Offset(0f, size.height - h), Size(size.width, h))
                                            }
                                        }.padding(horizontal = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        NotebookDot(color)
                                        Text("${tab.title.ifBlank { "제목 없음" }}  연결 ${tab.total}곳",
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                                    }
                                }
                            }
                            if (other != null) key(other.note.id) { Pane(partner, true, session, input) }
                        }
                    }
                    if (!root.paired) book()
                    else if (landscape) Row {
                        Box(Modifier.weight(1f)) { book() }
                        Box(Modifier.weight(1f)) { notes() }
                    } else {
                        val space = (maxHeight - 76.dp).coerceAtLeast(1.dp)
                        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        Column {
                            Box(Modifier.height(space * session.ratio)) { book() }
                            Box(Modifier.fillMaxWidth().height(28.dp).clickable {
                                session.ratio = if (phone) when (session.ratio) {
                                    1f -> .5f
                                    .5f -> .2f
                                    else -> 1f
                                } else if (session.ratio == .5f) .72f else .5f
                            }.pointerInput(height,phone) {
                                detectVerticalDragGestures(onDragEnd = {
                                    if (phone) session.ratio = listOf(.2f,.5f,1f).minBy { kotlin.math.abs(it-session.ratio) }
                                }) { change, dy ->
                                    change.consume()
                                    session.ratio = (session.ratio + dy / height).coerceIn(.15f,if (phone) 1f else .85f)
                                }
                            },contentAlignment = Alignment.Center) {
                                Box(Modifier.size(56.dp,5.dp).background(MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small))
                            }
                            notes()
                        }
                    }
                    if (session.exists) {
                        StudyMap(session,doc,other,landscape)
                        BookBadges(session)
                    }
                    session.drag?.let { rect ->
                        Canvas(Modifier.matchParentSize()) { dashed(rect.translate(-session.origin)) }
                    }
                }
            }
        }
        LinkDialogs(session)
        BadgeMenu(session)
        UndoBar(session)
        if (session.listing) LinkList(session)
        if (manage) ManageBundle(root) { manage = false }
    }
}

@Composable
private fun Pane(model: NotesModel, note: Boolean, session: LinkSession, input: PanelInput) {
    val doc = model.document ?: return
    Box(Modifier.fillMaxSize().pointerInput(model) {
        awaitEachGesture {
            awaitFirstDown(false,PointerEventPass.Initial)
            if (!model.ink.panel && !model.ink.shapePanel && model.ink.selectionOption == null) session.activeNote = note
        }
    }) {
        val inset = if (note && session.visible) Modifier.padding(start = 12.dp) else Modifier
        Box(inset.fillMaxSize().onGloballyPositioned {
            if (!note) session.bookBounds = it.boundsInRoot()
        }) {
            val margin = if (!note && session.exists && (model.paired || session.members.any { it.total > 0 }))
                66.dp else 0.dp
            Box(Modifier.padding(end=margin)) { key(doc.note.id) { Pages(doc, model) { PanelShield(model.ink, input) } } }
        }
        val ink = model.ink
        if (ink.panel && session.phone && session.activeNote == note) {
            BrushPanel(ink, Modifier.align(Alignment.TopCenter)
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false) } })
        }
    }
}

@Composable
private fun ManageBundle(root: NotesModel, dismiss: () -> Unit) {
    val books by root.books.collectAsState(emptyList())
    val members = root.links.members
    val id = root.document!!.note.id
    val colors = notebookColors.values.toList()
    var create by remember { mutableStateOf(false) }
    fun add(note: Note, new: Boolean) {
        // 새로 묶은 공책은 바로 나란히 연다.
        if (members.isEmpty()) root.views.edit().putString("$id.member", note.id).putBoolean("$id.paired", true).apply()
        root.manage(Member(id,note.id,colors[members.size % colors.size],
            (members.maxOfOrNull { it.member.position } ?: -1) + 1), new = note.takeIf { new })
    }
    if (create) NameDialog("새 공책 추가","",{ create = false }) { add(Note(title=it.ifBlank { "새 공책" }),true) }
    var palette by remember { mutableStateOf<String?>(null) }
    StudyCard(dismiss, dim = false) {
        Panel(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle(if (members.isEmpty()) "같이 볼 공책 고르기" else "묶음 관리")
            for (tab in members) {
                val m = tab.member
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("● ",color=Color(m.color))
                    Muted(tab.title.ifBlank { "제목 없음" },Modifier.weight(1f))
                    SmallAction("색 바꾸기",!root.busy) {
                        palette = if (palette == m.noteId) null else m.noteId
                    }
                    SmallAction("빼기",!root.busy && !root.partner.busy) {
                        if (root.paired && root.partner.document?.note?.id == m.noteId) root.links.pair(root,false)
                        root.manage(m,remove=true)
                    }
                }
                if (palette == m.noteId) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for ((name, color) in notebookColors) {
                        SampleChoice(name, color == m.color, {
                            root.manage(m.copy(color = color))
                            palette = null
                        }) {
                            Box(Modifier.size(24.dp).background(Color(color), CircleShape))
                        }
                    }
                }
            }
            SmallAction("새 공책 추가",!root.busy) { create = true }
            if (members.isNotEmpty()) PrimaryButton("나란히 보기",enabled = !root.partner.busy) {
                root.views.edit().putBoolean("$id.paired", true).apply()
                root.links.pair(root,true)
                dismiss()
            }
            SectionTitle("기존 공책 추가")
            for (book in books.filter { it.id != id && members.none { tab -> tab.member.noteId == it.id } }) {
                SmallAction(book.displayTitle,!root.busy) { add(book,false) }
            }
            SmallAction("닫기",action=dismiss)
        }
    }
}

@Composable
private fun BoxScope.PanelShield(ink: InkSettings, input: PanelInput) {
    // A sibling intercepts the entire hit path, including pen handlers on the Initial pass.
    if (ink.panel || ink.shapePanel || ink.selectionOption != null) {
        Box(Modifier.matchParentSize().pointerInput(ink, input) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val penDown = event.changes.any { it.isPen() && it.changedToDownIgnoreConsumed() }
                    val fingerTap = event.changes.singleOrNull()?.let {
                        it.type == PointerType.Touch && it.changedToUp()
                    } == true
                    event.changes.forEach { it.consume() }
                    if (outsideDismiss(penDown, fingerTap && !ink.finger, input)) ink.closePanel()
                }
            }
        })
    }
}
