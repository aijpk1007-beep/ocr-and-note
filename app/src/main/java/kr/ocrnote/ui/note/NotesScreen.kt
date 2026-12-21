package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.text.BasicTextField
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kr.ocrnote.Recorder
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.*
import kr.ocrnote.core.note.*
import kr.ocrnote.data.Element
import kotlin.math.roundToInt
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.ocrnote.data.*
import kr.ocrnote.ui.*
import kr.ocrnote.ui.scan.ScanScreen
import java.io.File

@Composable
fun NotesScreen(model: NotesModel = viewModel(), startReview: Boolean = false) {
    var scanning by rememberSaveable { mutableStateOf(false) }
    if (scanning) {
        ScanScreen(onClose = { scanning = false })
        return
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.flush() }
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    model.wideScreen = config.smallestScreenWidthDp >= 600 &&
        config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    ExportDialog(model.export, model.store)
    ImportDialog(model)
    model.excerptTarget?.let {
        TagPicker(model, "발췌 태그", emptySet(), model::cancelExcerpt) { model.makeExcerpt(it.toList()) }
    }
    val doc = model.document
    BackHandler(enabled = doc != null || model.busy) { model.close() }
    if (doc != null && model.ink.hideBars) HideSystemBars(true, model.ink.hideStatus)
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        model.error?.let { Muted(it) }
        if (doc == null) NoteList(model, startReview) { scanning = true }
        else StudyEditor(doc, model)
    }
}

@Composable
internal fun Photo(file: File, limit: Int = 1600, cover: Boolean = false, linkedPng: Boolean = false) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, file, limit) {
        value = withContext(Dispatchers.IO) {
            try {
                if (!linkedPng && Build.VERSION.SDK_INT >= 28) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / limit).coerceAtLeast(1))
                    }
                } else {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, options)
                    options.inJustDecodeBounds = false
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > (if (limit == 1600) 2048 else limit)) {
                        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                    }
                    BitmapFactory.decodeFile(file.path, options)
                }
            } catch (_: Exception) {
                null
            }
        }
    }
    val photo = bitmap
    if (photo == null) Muted("사진 미리보기 없음")
    else Image(
        photo.asImageBitmap(), if (cover) "사진 표지" else "사진",
        Modifier.fillMaxSize(),
        contentScale = if (cover) ContentScale.Crop else ContentScale.Fit,
    )
}

internal enum class PageView(val label: String) { SINGLE("한 쪽"), DOUBLE("두 쪽"), CONTINUOUS("세로 이어보기") }

// 각 줄에서 폭이 줄면 뒤쪽 항목부터 더보기로 보낸다.
internal enum class WritingTool { PEN, MARKER, ERASER, LASSO, SHAPE, TEXT, TAPE, PHOTO }
private enum class DocumentTool { PAIR, ADD, LAYERS, SCAN, RECORD, PLAY, VIEW, SETTINGS, SEARCH }

@Composable
internal fun EditorTools(doc: Document, model: NotesModel, root: NotesModel, input: PanelInput, menu: () -> Unit, pages: @Composable () -> Unit) {
    val book = bookPicker(model)
    var showPages by remember { mutableStateOf(false) }
    if (showPages) PageBrowser(doc, model) { showPages = false }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::photo) }
    val enabled = !model.busy
    val context = LocalContext.current
    val live = Recorder.live
    LaunchedEffect(doc.note.id, Recorder.version) { model.player.load(doc.note.id) }
    LaunchedEffect(Recorder.failed) {
        if (Recorder.failed) model.recordingError = "녹음을 시작하지 못했습니다."
    }
    fun record() {
        model.recordingError = null
        Recorder.start(context, doc.note.id)
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record() else model.micDenied = true
    }
    var more by remember { mutableStateOf(false) }
    var layers by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    if (layers) LayerPanel(doc.sheets[model.current], model, input) { layers = false }
    val ink = model.ink
    BackHandler(ink.panel || ink.shapePanel || ink.shapeMenu || ink.selectionOption != null) { ink.closePanel() }
    var rename by rememberSaveable { mutableStateOf(false) }
    if (rename) NameDialog("이름 바꾸기", doc.note.title, { rename = false }, model::title)
    val settings = BackupMenu(root, listOf(doc.note), editing = true)
    var pageSettings by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(false) }
    val pageNumber: @Composable () -> Unit = {
        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "쪽 미리보기" }) {
            SmallAction("${model.current + 1}/${doc.sheets.size}") { showPages = true }
        }
    }
    val sheet = doc.sheets[model.current]
    val page = sheet.page
    val taping = model.selected == null && !ink.erasing && !ink.shapes && !ink.lasso && ink.brush.tool == InkTool.TAPE
    var practice by remember(page.id) { mutableStateOf("") }
    val bar = root.ink.bar
    val vertical = bar.dock == Dock.LEFT || bar.dock == Dock.RIGHT
    val extra: @Composable ToolStrip.() -> Unit = {
        val selected = remember(doc, model.selected) {
            doc.sheets.asSequence().flatMap { it.elements }.find { it.id == model.selected }?.type
        }
        if (root.paired && (vertical || dismiss != null)) {
            @Composable
            fun linkAction(label: String, action: () -> Unit) {
                if (dismiss == null) SmallAction(label, action = action)
                else DropdownMenuItem({ Text(label) }, { dismiss?.invoke(); action() })
            }
            linkAction(if (root.links.selecting) "잇기 끝" else "잇기") {
                root.links.selecting = !root.links.selecting
                root.links.area = null
                root.links.noteSpot = null
                root.links.relink = null
            }
            linkAction("연결 목록") { root.links.listing = true }
            linkAction(if (root.links.visible) "연결 선 보기 ✓" else "연결 선 보기") {
                root.links.threads = !root.links.visible
            }
            if (root.links.selecting) linkAction(if (root.links.freehand) "올가미" else "사각형") { root.links.freehand = !root.links.freehand }
            if (root.links.phone) linkAction("교재 크게") { root.links.activeNote = false; root.links.ratio = 1f }
        }
        ShapeTool(model, enabled)
        Item(WritingTool.TEXT, Icons.Default.TextFields, "글상자", enabled, selected == BlockType.TEXT) {
            model.ink.exitSpecial()
            model.picked = null
            model.addText()
        }
        Item(WritingTool.PHOTO, Icons.Default.Photo, "사진", enabled, selected == BlockType.IMAGE) {
            model.ink.exitSpecial()
            model.picked = null
            if (model.writable()) picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
        Item(WritingTool.TAPE, Icons.Default.VisibilityOff, "가리개", enabled, taping) {
            focus.clearFocus()
            model.clearSelection()
            ink.shapePanel = false
            ink.selectionOption = null
            ink.choose(InkTool.TAPE)
        }
    }
    var overflow by remember { mutableStateOf(false) }
    val pairedAvailable = true
    val documentTools = DocumentTool.entries.filter { pairedAvailable || it != DocumentTool.PAIR }
    val actions: @Composable (Set<DocumentTool>, Boolean, Boolean) -> Unit = { visible, menuMode, left ->
        @Composable
        fun item(tool: DocumentTool, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
                 available: Boolean, active: Boolean, action: () -> Unit) {
            if (menuMode == (tool in visible)) return
            if (menuMode) DropdownMenuItem(
                text = { Text(label) }, leadingIcon = { Icon(icon, null) }, enabled = available,
                onClick = { more = false; action() }
            ) else ToolChoice(icon, label, available, active, action)
        }
        if (left) {
            item(DocumentTool.RECORD, if (live != null) Icons.Default.Stop else Icons.Default.Mic,
                if (live != null) "녹음 끝내기" else if (model.micDenied) "녹음 (마이크 권한 필요)" else "녹음",
                enabled && !model.micDenied && (live == null || live.noteId == doc.note.id), live != null) {
                model.ink.exitSpecial()
                if (live != null) Recorder.stop(context)
                else if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED) record()
                else microphone.launch(android.Manifest.permission.RECORD_AUDIO)
            }
            item(DocumentTool.PLAY, Icons.Default.PlayCircle, "녹음 재생", enabled, model.player.open) {
                model.ink.exitSpecial()
                model.player.open = !model.player.open
                if (!model.player.open) model.player.release()
            }
            item(DocumentTool.SCAN, Icons.Default.CameraAlt, "카메라·스캔", enabled, false) {
                ink.exitSpecial()
                model.picked = null
                if (model.writable()) model.importing = ImportStep.Sources
            }
        } else {
            if (pairedAvailable) item(DocumentTool.PAIR, Icons.Default.ViewWeek,
                if (root.paired) "한 쪽 보기" else "나란히 보기", enabled, root.paired) {
                if (!root.paired && root.links.members.isEmpty()) menu() else root.links.toggle(root)
            }
            item(DocumentTool.LAYERS, Icons.Default.Layers, "층", enabled && doc.sheets[model.current].page.retryFrom == null, false) {
                focus.clearFocus()
                model.ink.exitSpecial()
                model.picked = null
                layers = true
            }
            item(DocumentTool.ADD, Icons.Default.AddCircleOutline, "쪽 추가", enabled, false) {
                model.ink.exitSpecial()
                model.picked = null
                model.addPage()
            }
            item(DocumentTool.VIEW, Icons.Default.AutoStories, "쪽 보기 방식", true, false) { view = true }
            item(DocumentTool.SEARCH, Icons.Default.Search, "이 공책에서 찾기", true, false) {
                model.finder.open = true
            }
            item(DocumentTool.SETTINGS, Icons.Default.Settings, "설정", enabled, false) {
                root.prepareBackup(settings)
            }
        }
    }
    @Composable
    fun history() {
        ToolChoice(Icons.AutoMirrored.Filled.Undo, "실행 취소", enabled && model.history.canUndo) { model.replay(true) }
        ToolChoice(Icons.AutoMirrored.Filled.Redo, "다시 실행", enabled && model.history.canRedo) { model.replay(false) }
    }
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    val tools: @Composable RowScope.() -> Unit = {
        BoxWithConstraints(Modifier.weight(1f)) {
            val count = WritingTool.entries.size
            val space = ((maxWidth - 32.dp) / 40.dp).toInt() - if (narrow) 0 else 2
            val overflowNeeded = space < count + 8 || root.paired
            val available = (space - if (overflowNeeded) 1 else 0).coerceAtLeast(0)
            val slots = minOf(count, available)
            val dots = (available - count).coerceIn(0, 8)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BarHandle(root.ink, vertical = false)
                if (!narrow) history()
                with(ToolStrip(ink, slots)) {
                    InkTools(model, enabled)
                    extra()
                }
                if (available > count + 8) LaserButton(model, enabled)
                repeat(dots) { BrushShortcut(ink, it, enabled) }
                if (overflowNeeded) Box {
                    ToolChoice(Icons.Default.MoreHoriz, "도구 더보기", true) { overflow = true }
                    GuardedMenu(overflow, { overflow = false }) {
                        with(ToolStrip(ink, slots) { overflow = false }) {
                            InkTools(model, enabled)
                            extra()
                        }
                        if (available <= count + 8) LaserButton(model, enabled) { overflow = false }
                        for (group in listOf(dots until 5, maxOf(5, dots) until 8)) {
                            if (!group.isEmpty()) Row {
                                for (index in group) BrushShortcut(ink, index, enabled)
                            }
                        }
                    }
                }
            }
        }
    }
    val header: @Composable RowScope.(Set<DocumentTool>) -> Unit = { visible ->
        ToolChoice(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", enabled, action = root::close)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false).widthIn(max = 220.dp)
                .clickable(enabled) { model.selected = null; rename = true }.padding(vertical = 12.dp)) {
                SectionTitle(doc.note.displayTitle, 1)
            }
            actions(visible, false, true)
            RecordingBadge()
        }
        Muted(if (model.isSaved) "저장됨" else "저장 중")
        if (narrow) history()
        pageNumber()
        actions(visible, false, false)
        Box {
            ToolChoice(Icons.Default.MoreVert, "더보기", true) { more = true }
            GuardedMenu(view, { view = false }) {
                for (mode in PageView.entries) DropdownMenuItem({ Text(mode.label) }, {
                    model.pageView = mode
                    model.wholePage = mode == PageView.SINGLE
                    model.zoom = 1f
                    model.scrollTo = model.current
                    view = false
                })
                HorizontalDivider()
                for ((label, whole) in listOf("너비 맞춤" to false, "쪽 전체 보기" to true)) DropdownMenuItem({ Text(label) }, {
                    model.wholePage = whole
                    model.scrollTo = model.current
                    model.zoom = 1f
                    view = false
                }, trailingIcon = if (model.wholePage == whole && (whole || model.zoom == 1f)) {
                    { Icon(Icons.Default.Check, "사용 중") }
                } else null)
            }
            GuardedMenu(pageSettings, { pageSettings = false }) {
                DropdownMenuItem({ Text("PDF 쪽 넣기") }, { pageSettings = false; book() }, enabled = enabled)
                if (page.retryFrom == null) DropdownMenuItem({ Text("다시 풀기") }, {
                    pageSettings = false
                    practice = "retry"
                }, enabled = enabled)
                DropdownMenuItem({ Text("빈 쪽 끼우기") }, {
                    pageSettings = false
                    practice = "blank"
                }, enabled = enabled)
                page.spec?.takeIf { page.paper == Paper.SET }?.let { spec ->
                    DropdownMenuItem({ Text(when (spec.kind) {
                        SetKind.CORNELL -> "이 장에 쪽 더하기"
                        SetKind.LEGAL -> "이 구역에 쪽 더하기"
                        SetKind.PLANNER -> "같은 모양 쪽 더하기"
                    }) }, {
                        more = false
                        model.addSetPage(model.current)
                    }, enabled = enabled)
                }
                if (sheet.shortcuts.isNotEmpty()) DropdownMenuItem({ Text("이 쪽의 바로가기") }, {
                    more = false
                    practice = "shortcuts"
                }, enabled = enabled)
                if (page.pdfId != null) {
                    DropdownMenuItem({ Text("오른쪽 여백 늘리기") }, {
                        pageSettings = false
                        model.extend(true)
                    }, enabled = enabled && page.rightMargin * 2 < page.width)
                    DropdownMenuItem({ Text("아래 여백 늘리기") }, {
                        pageSettings = false
                        model.extend(false)
                    }, enabled = enabled && page.bottomMargin * 2 < page.height)
                }
            }
            GuardedMenu(more, { more = false }) {
                if (root.document?.sheets?.any { it.page.pdfId != null } == true) {
                    DropdownMenuItem({ Text(if (root.links.exists) "묶음 관리" else "묶음 만들기") }, {
                        more = false
                        menu()
                    })
                }
                for (label in listOf(EXPORT, PRINT)) DropdownMenuItem({ Text(label) }, {
                    more = false
                    model.export.open(doc.note.id, label == PRINT, doc, model.current)
                }, enabled = enabled)
                DropdownMenuItem({ Text("공유") }, {
                    more = false
                    root.prepareBackup { root.shareBook = doc.note.id }
                }, enabled = enabled)
                DropdownMenuItem({ Text("백업") }, {
                    more = false
                    root.prepareBackup { root.backups.page = BackupPage.MENU }
                }, enabled = enabled)
                DropdownMenuItem({ Text("쪽 설정") }, { more = false; pageSettings = true })
                actions(visible, true, false)
                actions(visible, true, true)
            }
        }
    }
    DockLayout(root.ink, model, header = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 뒤로·더보기 80dp, 쪽 번호와 저장 상태 110dp, 제목 70dp.
            val fixed = 260.dp + (if (narrow) 80.dp else 0.dp) + (if (live != null) 86.dp else 0.dp)
            val visible = documentTools.take(((maxWidth - fixed) / 40.dp).toInt().coerceAtLeast(0)).toSet()
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { header(visible) }
                if (bar.dock == Dock.TOP) Row(verticalAlignment = Alignment.CenterVertically) { tools() }
                PracticeTools(model, sheet, taping, practice) { practice = it }
            }
        }
        model.editing?.takeIf { it.id == model.selected }?.let { request ->
            doc.sheets.firstNotNullOfOrNull { page -> page.elements.find { it.id == request.id } }
                ?.let { FormatBar(model, request, it) }
        }
        model.recordingError?.let { Muted(it) }
        if (model.player.open) PlaybackBar(model)
        if (model.finder.open) NoteFindBar(model, doc.note.id)
        if (model.ink.shapePanel && androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp < 600) { if (model.ink.laser) LaserTools(model.ink) else ShapeTools(model.ink) }
    }, horizontal = { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { tools() } },
        verticalTools = {
            BarHandle(root.ink, vertical = true)
            if (!narrow) history()
            with(ToolStrip(ink)) {
                InkTools(model, enabled)
                extra()
            }
            Spacer(Modifier.height(40.dp))
            repeat(8) { BrushShortcut(ink, it, enabled) }
        }, pages = pages)
}

@Composable
internal fun Pages(doc: Document, model: NotesModel, shield: @Composable BoxScope.() -> Unit) {
    val mode = model.pageView
    key(mode) { PageRows(doc, model, mode, shield) }
}

@Composable
private fun PageRows(doc: Document, model: NotesModel, mode: PageView, shield: @Composable BoxScope.() -> Unit) {
    val columns = if (mode == PageView.DOUBLE) 2 else 1
    val id = doc.note.id
    val prefs = model.views
    // A split layout can recreate both panes before the old panes are disposed.
    // Use the live page in that case, applying saved offsets only to their own page.
    val restoreOffset = remember {
        model.scrollTo == null && doc.sheets[model.current].page.id == prefs.getString("$id.page", null)
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState(
        model.current / columns, if (restoreOffset) prefs.getInt("$id.y", 0) else 0)
    val horizontal = rememberScrollState(if (restoreOffset) prefs.getInt("$id.x", 0) else 0)
    val zoom by rememberUpdatedState(model.zoom)
    val whole by rememberUpdatedState(model.wholePage)
    val sheets by rememberUpdatedState(doc.sheets)
    fun saveView() {
        val first = list.firstVisibleItemIndex * columns
        val active = model.current.takeIf { it in first until first + columns } ?: first
        val page = sheets.getOrNull(active)?.page ?: return
        prefs.edit().putString("$id.view", mode.name).putString("$id.page", page.id).putInt("$id.y", list.firstVisibleItemScrollOffset)
            .putInt("$id.x", horizontal.value).putFloat("$id.zoom", zoom).putBoolean("$id.whole", whole).apply()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { saveView() }
    DisposableEffect(id) { onDispose { saveView() } }
    val fit = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(model.scrollTo) {
        model.scrollTo?.let {
            list.scrollToItem(it / columns)
            if (columns == 2 && it in sheets.indices) model.current = it
        }
        model.scrollTo = null
    }
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            info.visibleItemsInfo.maxByOrNull {
                minOf(it.offset + it.size, info.viewportEndOffset) - maxOf(it.offset, info.viewportStartOffset)
            }?.index
        }.collect { row ->
            if (row != null && row * columns in sheets.indices && model.current / columns != row)
                model.current = row * columns
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)
        .pointerInput(Unit) {
            val taps = TwoFingerTaps()
            awaitEachGesture {
                val first = awaitFirstDown(false, PointerEventPass.Initial)
                val starts = mutableMapOf(first.id to first.position)
                var fingers = 1
                var moved = first.isPen()
                var last = first.uptimeMillis
                var center = first.position
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // 손가락을 떼기 전에 이미 소비된 up은 Android의 취소(손바닥 무시 등)다.
                    for (change in event.changes) {
                        val start = starts.getOrPut(change.id) { change.position }
                        if (change.isPen() || (change.changedToUpIgnoreConsumed() && change.isConsumed) ||
                            (change.position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                    }
                    val down = event.changes.count { it.pressed }
                    fingers = maxOf(fingers, down)
                    if (down == 2) center = event.calculateCentroid(useCurrent = true)
                    last = event.changes.maxOf { it.uptimeMillis }
                    if (event.changes.any { it.isPen() }) {
                        event.changes.filterNot { it.isPen() }.forEach { it.consume() }
                    } else if (event.changes.count { it.pressed } >= 2) {
                        val old = if (model.wholePage) fit.floatValue else model.zoom
                        model.wholePage = false
                        model.zoom = (old * event.calculateZoom()).coerceIn(if (old < 1f) minOf(old, fit.floatValue) else 1f, 5f)
                        val center = event.calculateCentroid(useCurrent = true)
                        val pan = event.calculatePan()
                        val factor = model.zoom / old - 1
                        horizontal.dispatchRawDelta((horizontal.value + center.x) * factor - pan.x)
                        list.dispatchRawDelta((list.firstVisibleItemScrollOffset + center.y) * factor - pan.y)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                if (taps.finished(first.uptimeMillis, last, fingers, moved)) {
                    // 두 손가락 두 번 톡: 보던 자리를 가운데 두고 너비 맞춤으로 돌아간다.
                    val old = if (model.wholePage) fit.floatValue else model.zoom
                    model.wholePage = false
                    model.zoom = 1f
                    horizontal.dispatchRawDelta(-horizontal.value.toFloat())
                    list.dispatchRawDelta((list.firstVisibleItemScrollOffset + center.y) * (1f / old - 1))
                }
            }
        }) {
        val page = doc.sheets[model.current].page
        // 두 쪽 보기에서도 바깥 여백은 양끝에 한 번씩만 둔다.
        val column = (maxWidth.value - 2 * PAGE_GUTTER - 6 * (columns - 1)) / columns + 2 * PAGE_GUTTER
        val layout = pageFit(column, maxHeight.value, page.width, page.height)
        SideEffect { fit.floatValue = layout.wholeZoom }
        val width = layout.width.dp * (if (model.wholePage) layout.wholeZoom else model.zoom)
        val rowWidth = width * columns + 6.dp * (columns - 1)
        val margin = maxOf(PAGE_GUTTER.dp, (maxWidth - rowWidth) / 2)
        val density = LocalDensity.current
        val jump = model.jump
        LaunchedEffect(list, horizontal, width, margin, columns) {
            snapshotFlow {
                val info = list.layoutInfo
                val centerY = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                val item = info.visibleItemsInfo.minByOrNull {
                    if (centerY < it.offset) it.offset - centerY else maxOf(0f, centerY - (it.offset + it.size))
                } ?: return@snapshotFlow null
                val widthPx = with(density) { width.toPx() }
                val centerX = horizontal.value + constraints.maxWidth / 2f
                val cell = widthPx + with(density) { 6.dp.toPx() }
                val col = ((centerX - with(density) { margin.toPx() }) / cell).toInt().coerceIn(0, columns - 1)
                val sheet = sheets.getOrNull(item.index * columns + col) ?: return@snapshotFlow null
                val fx = (centerX - with(density) { margin.toPx() } - col * cell) / widthPx
                val fy = (centerY - item.offset) / (widthPx * sheet.page.height / sheet.page.width)
                (item.index * columns + col) to (fx.coerceIn(0f, 1f) to fy.coerceIn(0f, 1f))
            }.collect { model.viewCenter = it }
        }
        LaunchedEffect(jump, model.scrollTo, width) {
            if (jump != null && model.scrollTo == null) {
                val index = doc.sheets.indexOfFirst { it.page.id == jump.destination }
                if (index >= 0) {
                    val factor = with(density) { width.toPx() } / doc.sheets[index].page.width
                    val target = linkScroll(Point(jump.x,jump.y + jump.h),factor,
                        constraints.maxWidth,constraints.maxHeight)
                    list.scrollToItem(index / columns, target.y.toInt())
                    horizontal.scrollTo(target.x.toInt() + with(density) { (width + 6.dp).roundToPx() } * (index % columns))
                    model.jump = null
                }
            }
        }
        val flash = model.flash
        LaunchedEffect(flash, model.scrollTo, width) {
            if (flash != null && model.scrollTo == null && (flash.w > 0f || flash.h > 0f)) {
                val index = doc.sheets.indexOfFirst { it.page.id == flash.pageId }
                if (index >= 0) {
                    val factor = with(density) { width.toPx() } / doc.sheets[index].page.width
                    val target = linkScroll(Point(flash.x, flash.y + flash.h), factor, constraints.maxWidth, constraints.maxHeight)
                    list.scrollToItem(index / columns, target.y.toInt())
                    horizontal.scrollTo(target.x.toInt() + with(density) { (width + 6.dp).roundToPx() } * (index % columns))
                }
            }
        }
        Box(Modifier.horizontalScroll(horizontal)) {
            val paged = mode != PageView.CONTINUOUS && model.wholePage
            val viewport = this@BoxWithConstraints.maxHeight - (PAGE_GUTTER * 2).dp
            LazyColumn(Modifier.width(rowWidth + margin * 2), state = list,
                flingBehavior = if (paged) androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(list)
                    else ScrollableDefaults.flingBehavior(),
                horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(vertical = PAGE_GUTTER.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items((doc.sheets.size + columns - 1) / columns, key = { doc.sheets[it * columns].page.id }) { row ->
                    Row(if (paged) Modifier.heightIn(min = viewport.coerceAtLeast(0.dp)) else Modifier,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(columns) { col ->
                            val sheet = doc.sheets.getOrNull(row * columns + col)
                            if (sheet == null) Spacer(Modifier.width(width))
                            else key(sheet.page.id) {
                                if (columns == 1) PaperSheet(sheet, model, width)
                                else Box(Modifier.pointerInput(row, col) {
                                    awaitEachGesture {
                                        awaitFirstDown(false, PointerEventPass.Initial)
                                        model.current = row * columns + col
                                    }
                                }) { PaperSheet(sheet, model, width) }
                            }
                        }
                    }
                }
            }
        }
        shield()
        val lasso = model.ink.lasso
        val selection = model.picked.takeIf { lasso }
        val shapeId = model.ink.shapeId.takeIf { model.ink.shapes && model.ink.shapeMenu && !model.ink.shapePanel }
        if (lasso && selection == null) {
            SelectionTools(model, Modifier.align(Alignment.TopCenter).padding(top = 6.dp).softCard())
        } else if (shapeId != null || selection != null || (!lasso && model.selected != null && !model.ink.shapes)) {
            val info = list.layoutInfo
            for (item in info.visibleItemsInfo) for (col in 0 until columns) {
                val start = item.index * columns
                if (doc.sheets.getOrNull(start)?.page?.id != item.key) continue
                val sheet = doc.sheets.getOrNull(start + col) ?: continue
                val element = sheet.elements.find { !lasso && it.id == model.selected }
                val shape = shapeId?.let { id -> sheet.strokes.find { it.id == id && it.layerId == sheet.activeId } }
                val bounds = shape?.let { inkBounds(it.points.samples) } ?: element?.box ?: selection?.takeIf { it.pageId == item.key }?.items?.bounds ?: continue
                val factor = width / sheet.page.width
                val top = with(density) { (item.offset - info.viewportStartOffset).toDp() } + factor * bounds.y
                val bottom = top + factor * bounds.h
                val left = margin + (width + 6.dp) * col + factor * bounds.x - with(density) { horizontal.value.toDp() }
                val right = left + factor * bounds.w
                if (bottom < 0.dp || top > maxHeight || left > maxWidth || right < 0.dp) continue
                key(element?.id ?: sheet.page.id) {
                    val bubble = Modifier.layout { measurable, limits ->
                        val menu = measurable.measure(limits.copy(minWidth = 0, minHeight = 0))
                        layout(limits.maxWidth, limits.maxHeight) {
                            val gap = 18.dp.roundToPx()
                            // 도형 위쪽의 회전 손잡이(32dp)를 가리지 않는다.
                            val handle = if (shape != null) 32.dp.roundToPx() else 0
                            val above = top.roundToPx() - menu.height - gap - handle
                            val y = if (above >= 0) above else bottom.roundToPx() + gap
                            val x = (left.roundToPx() + right.roundToPx() - menu.width) / 2
                            menu.place(x.coerceIn(0, limits.maxWidth - menu.width),
                                y.coerceIn(0, limits.maxHeight - menu.height))
                        }
                    }.widthIn(max = 344.dp).softCard()
                    if (shape != null) ShapeMenu(model, sheet, bubble)
                    else if (element != null) ElementTools(model, sheet, element, bubble)
                    else SelectionTools(model, bubble)
                }
            }
        }
    }
}

@Composable
internal fun PaperSheet(sheet: Sheet, model: NotesModel, width: Dp, preview: Boolean = false, review: TapeReview? = null) {
    val page = sheet.page
    val scale = PageScale(with(LocalDensity.current) { width.toPx() } / page.width)
    val ink = remember(page.id) { PageInk() }
    val session = LocalStudy.current
    val source = !preview && session?.root == model && model.paired && page.pdfId != null
    val input = if (preview || source && session?.selecting == true) Modifier else with(ink) { Modifier.inkInput(page.id, scale, model) }
    Box(Modifier.testTag(page.id).width(width).height(width * (page.height / page.width)).shadow(2.dp)
        .background(PaperColors.sheet).clipToBounds()) {
        Box(Modifier.matchParentSize().then(input)) {
            if (page.rightMargin > 0 || page.bottomMargin > 0) Canvas(Modifier.matchParentSize()) {
                val tint = PaperColors.selection.copy(alpha = .055f)
                val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                val edge = PaperColors.selection.copy(alpha = .42f)
                val x = scale.screen(page.width - page.rightMargin)
                val y = scale.screen(page.height - page.bottomMargin)
                drawRect(tint, Offset(x, 0f), androidx.compose.ui.geometry.Size(size.width - x, size.height))
                drawRect(tint, Offset(0f, y), androidx.compose.ui.geometry.Size(x, size.height - y))
                if (page.rightMargin > 0) drawLine(edge, Offset(x, 0f), Offset(x, y), 1.dp.toPx(), pathEffect = dash)
                if (page.bottomMargin > 0) drawLine(edge, Offset(0f, y), Offset(x, y), 1.dp.toPx(), pathEffect = dash)
            }
            if (page.pdfId != null) PdfBackground(page, width, preview, model, ink) else Canvas(Modifier.matchParentSize()) {
                drawPaper(page.paper, page.paperColor, page.width, page.height, page.paperData)
            }
            val picked = if (preview) null else model.picked?.takeIf { it.pageId == page.id }?.items
            val single = if (preview || model.ink.lasso || model.ink.shapes || model.selected == null) null else
                sheet.elements.find { it.id == model.selected }?.let { Picked(elements = listOf(it)) }
            ink.Content(this, model, sheet, scale, picked ?: single, !preview, review) { e ->
                PaperElement(e, page, scale, model, preview, ink)
            }
        }
        if (!preview && session != null) {
            if (session.root == model && page.pdfId != null) {
                DisposableEffect(page.id) { onDispose { session.pages.remove(page.id) } }
                Box(Modifier.matchParentSize().onGloballyPositioned {
                    session.pages[page.id] = androidx.compose.ui.geometry.Rect(it.positionInRoot(),it.size.toSize())
                })
            }
            if (source) RegionOverlay(sheet, session)
            if (session.root != model) DropSurface(page, session)
            LinkChips(sheet, model, session, scale)
        }
        if (!preview) FlashMark(model, page.id, scale)
        if (!preview) ShortcutOutlines(sheet, scale)
        if (!preview) PressMark(model, page.id, scale)
        if (ink.reading.isNotEmpty()) Muted("글자 인식 중", Modifier.align(Alignment.BottomEnd)
            .background(MaterialTheme.colorScheme.surface))
    }
}

@Composable
private fun PaperElement(e: Element, page: Page, scale: PageScale, model: NotesModel, preview: Boolean, ink: PageInk) {
    val readOnly = preview || model.ink.lasso || model.ink.shapes
    val active = !readOnly && model.selected == e.id
    val density = LocalDensity.current
    fun dp(pt: Float) = with(density) { scale.screen(pt).toDp() }
    Box(Modifier.offset { IntOffset(scale.screen(e.x).roundToInt(), scale.screen(e.y).roundToInt()) }
        .width(dp(e.w)).heightIn(min = dp(minOf(e.h, page.height - e.y)), max = dp(page.height - e.y))) {
        if (e.type == BlockType.TEXT) {
            DisposableEffect(ink, e.id) { onDispose { ink.textRows.remove(e.id) } }
            var measured by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            fun record(layout: androidx.compose.ui.text.TextLayoutResult) {
                if (!preview) measured = layout
            }
            LaunchedEffect(measured, e.x, e.y, scale) {
                val layout = measured ?: return@LaunchedEffect
                val text = e.text
                if (text.length != layout.layoutInput.text.length) return@LaunchedEffect
                ink.textRows[e.id] = List(layout.lineCount) { line ->
                    (layout.getLineStart(line) until layout.getLineEnd(line)).mapNotNull { i ->
                        if (text[i].isWhitespace()) return@mapNotNull null
                        val r = layout.getBoundingBox(i)
                        PdfBox(text[i].toString(), r.left, r.top, r.right, r.bottom)
                            .place(e.x, e.y, scale.points(1f), scale.points(1f))
                    }
                }
            }
            val format = remember(e.formatting, e.text.length) { Formatting.read(e.formatting, e.text.length) }
            val content = formattedText(e.text, format, with(density) { dp(e.textScale).toSp().value })
            val box = Modifier.fillMaxWidth()
                .then(format.fill?.let { Modifier.background(androidx.compose.ui.graphics.Color(it)) } ?: Modifier)
                .then(format.border?.let { Modifier.border(dp(1f), androidx.compose.ui.graphics.Color(it)) } ?: Modifier)
                .heightIn(min = dp(minOf(e.h, page.height - e.y)))
            val style = TextStyle(color = PaperColors.ink,
                fontSize = with(density) { dp(20f * e.textScale).toSp() }, lineHeight = with(density) { dp(LINE * e.textScale).toSp() })
            val request = model.editing
            if (!active || request?.id != e.id) {
                Text(content, style = style, modifier = box, onTextLayout = ::record)
                return@Box
            }
            val requester = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            val field = request.value ?: TextFieldValue(e.text, TextRange(e.text.length))
            var pending by remember(request) { mutableStateOf(request.position) }
            LaunchedEffect(request) {
                requester.requestFocus()
                keyboard?.show()
            }
            BasicTextField(field, { value ->
                request.value = value
                if (value.text != field.text) {
                    model.edit(e.id) {
                        val current = Formatting.read(it.formatting, it.text.length)
                        val cursor = minOf(field.selection.min, value.selection.min)
                        it.withFormatting(value.text, current.edited(it.text, value.text, cursor, request.typing))
                    }
                } else if (value.selection != field.selection) request.typing = null
            }, box.focusRequester(requester), enabled = !model.busy, textStyle = style,
                visualTransformation = { input ->
                    androidx.compose.ui.text.input.TransformedText(
                        if (input.text == e.text) content else input,
                        androidx.compose.ui.text.input.OffsetMapping.Identity)
                },
                onTextLayout = { layout ->
                    record(layout)
                    pending?.let { position ->
                        request.value = field.copy(selection = TextRange(layout.getOffsetForPosition(position)))
                        pending = null
                    }
                })
        } else e.imagePath?.let { path ->
            val file = model.store.image(path)
            if (!preview && model.ink.needsRows) {
                ImageRows(model, ink, e.id, path, e.x, e.y, e.w, e.h) {
                    withContext(Dispatchers.IO) { readPhoto(file) }
                }
            }
            Box(Modifier.height(dp(e.h))) { Photo(file, if (preview) 320 else 1600, linkedPng = e.link != null) }
        }
    }
}
