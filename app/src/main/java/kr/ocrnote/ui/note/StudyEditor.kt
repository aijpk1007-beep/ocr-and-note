package kr.ocrnote.ui.note

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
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
    "파랑" to 0xff28559b.toInt(), "주황" to 0xffb5541c.toInt(), "초록" to 0xff2a7050.toInt(),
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
    var origin = Offset.Zero

    fun reset() {
        area = null
        drag = null
        drop = null
        peek = null
        flash = null
        selecting = false
        activeNote = false
        ratio = .5f
        surfaces.clear()
    }

    fun pair(model: NotesModel, show: Boolean) {
        if (model.partner.busy || show && model.paired) return
        reset()
        model.paired = show
        model.partner.switchTo(if (show) members.first().member.noteId else null)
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
    Box(Modifier.fillMaxSize()) {
        Column {
            key(active) {
                EditorTools(active.document!!,active,root) {
                    if (!session.exists) root.manage()
                    manage = true
                }
            }
            CompositionLocalProvider(LocalStudy provides session) {
                BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { session.origin = it.positionInRoot() }) {
                    val book = @Composable { Pane(root, false, session) }
                    val notes = @Composable {
                        Column {
                            Row(Modifier.horizontalScroll(rememberScrollState()).height(48.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                for (tab in session.members) {
                                    val member = tab.member
                                    val selected = member.noteId == other?.note?.id
                                    val color = Color(member.color)
                                    Row(Modifier.fillMaxHeight().selectable(selected, enabled = !partner.busy, role = Role.Tab) {
                                            if (!selected) partner.switchTo(member.noteId)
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
                            if (other != null) key(other.note.id) { Pane(partner,true,session) }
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
                    session.drag?.let { rect ->
                        Canvas(Modifier.matchParentSize()) { dashed(rect.translate(-session.origin)) }
                    }
                }
            }
        }
        LinkDialogs(session)
        if (manage) ManageBundle(root) { manage = false }
    }
}

@Composable
private fun Pane(model: NotesModel, note: Boolean, session: LinkSession) {
    val doc = model.document ?: return
    Box(Modifier.fillMaxSize().pointerInput(model) {
        awaitEachGesture {
            awaitFirstDown(false,PointerEventPass.Initial)
            if (!model.ink.panel && !model.ink.shapePanel && model.ink.selectionOption == null) session.activeNote = note
        }
    }) {
        key(doc.note.id) { Pages(doc, model) }
        val ink = model.ink
        // A sibling intercepts the entire hit path, including pen handlers on the Initial pass.
        if (ink.panel || ink.shapePanel || ink.selectionOption != null) {
            Box(Modifier.matchParentSize().pointerInput(ink) {
                awaitEachGesture {
                    awaitFirstDown(false, PointerEventPass.Initial).consume()
                    ink.panel = false
                    ink.shapePanel = false
                    ink.selectionOption = null
                }
            })
        }
        if (ink.panel && session.activeNote == note) {
            BrushPanel(ink, Modifier.align(Alignment.TopCenter).shadow(4.dp)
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
        root.manage(Member(id,note.id,colors[members.size % colors.size],
            (members.maxOfOrNull { it.member.position } ?: -1) + 1), new = note.takeIf { new })
    }
    if (create) NameDialog("새 공책 추가","",{ create = false }) { add(Note(title=it.ifBlank { "새 공책" }),true) }
    var palette by remember { mutableStateOf<String?>(null) }
    StudyCard(dismiss) {
        Panel(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle("묶음 관리")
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
