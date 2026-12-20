package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextStyle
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
fun NotesScreen(model: NotesModel = viewModel()) {
    var scanning by rememberSaveable { mutableStateOf(false) }
    if (scanning) {
        ScanScreen(onClose = { scanning = false })
        return
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.flush() }
    ExportDialog(model.export, model.store)
    val doc = model.document
    BackHandler(enabled = doc != null || model.busy) { model.close() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        model.error?.let { Muted(it) }
        if (doc == null) NoteList(model) { scanning = true }
        else Editor(doc, model)
    }
}

@Composable
internal fun Photo(file: File, limit: Int = 1600, cover: Boolean = false) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, file, limit) {
        value = withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= 28) {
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

@Composable
private fun Editor(doc: Document, model: NotesModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::photo) }
    val enabled = !model.busy
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val horizontal = rememberScrollState()
    var more by remember { mutableStateOf(false) }
    var layers by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    if (layers) LayerPanel(doc.sheets[model.current], model) { layers = false }
    BackHandler(model.ink.panel) { model.ink.panel = false }
    ImportDialog(model)
    LaunchedEffect(model.scrollTo) {
        model.scrollTo?.let { list.scrollToItem(it) }
        model.scrollTo = null
    }
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            info.visibleItemsInfo.maxByOrNull {
                minOf(it.offset + it.size, info.viewportEndOffset) - maxOf(it.offset, info.viewportStartOffset)
            }?.index
        }.collect { if (it != null) model.current = it }
    }
    var rename by rememberSaveable { mutableStateOf(false) }
    if (rename) NameDialog("이름 바꾸기", doc.note.title, { rename = false }, model::title)
    Row(verticalAlignment = Alignment.CenterVertically) {
        ToolIcon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", enabled, model::close)
        Box(Modifier.weight(1f).clickable(enabled) { model.selected = null; rename = true }
            .padding(vertical = 12.dp)) {
            SectionTitle(doc.note.displayTitle, 1)
        }
        ToolIcon(Icons.AutoMirrored.Filled.Undo, "실행 취소", enabled && model.history.canUndo) { model.replay(true) }
        ToolIcon(Icons.AutoMirrored.Filled.Redo, "다시 실행", enabled && model.history.canRedo) { model.replay(false) }
        Muted(if (model.isSaved) "저장됨" else "저장 중")
        Box {
            ToolIcon(Icons.Default.MoreVert, "더보기") { more = true }
            DropdownMenu(more, { more = false }) {
                DropdownMenuItem({ Text("쪽 너비에 맞추기") }, { model.scrollTo = model.current; model.zoom = 1f; more = false })
                for (label in listOf(EXPORT, PRINT)) DropdownMenuItem({ Text(label) }, {
                    more = false
                    model.export.open(doc.note.id, label == PRINT, doc, model.current)
                }, enabled = enabled)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            val selected = remember(doc, model.selected) {
                doc.sheets.asSequence().flatMap { it.elements }.find { it.id == model.selected }?.type
            }
            InkTools(model, enabled)
            ToolChoice(Icons.Default.TextFields, "글상자", enabled, selected == BlockType.TEXT) {
                model.ink.exitSpecial()
                model.picked = null
                model.addText()
            }
            ToolChoice(Icons.Default.Photo, "사진", enabled, selected == BlockType.IMAGE) {
                model.ink.exitSpecial()
                model.picked = null
                if (model.writable()) picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
            ToolChoice(Icons.Default.FileOpen, "가져오기", enabled) {
                model.ink.exitSpecial()
                model.picked = null
                if (model.writable()) model.importing = ImportStep.Sources
            }
            ToolChoice(Icons.Default.Layers, "층", enabled) {
                focus.clearFocus()
                model.ink.exitSpecial()
                model.picked = null
                layers = true
            }
            ToolChoice(Icons.AutoMirrored.Filled.NoteAdd, "쪽 추가", enabled) {
                model.ink.exitSpecial()
                model.picked = null
                model.addPage()
            }
        }
        Muted("${model.current + 1}/${doc.sheets.size}", Modifier.padding(horizontal = 8.dp))
    }
    if (model.ink.shapes) ShapeTools(model.ink)
    if (model.ink.lasso) SelectionTools(model)
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(false, PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.any { it.isPen() }) {
                        event.changes.filterNot { it.isPen() }.forEach { it.consume() }
                    } else if (event.changes.count { it.pressed } >= 2) {
                        val old = model.zoom
                        model.zoom = (old * event.calculateZoom()).coerceIn(1f, 5f)
                        val center = event.calculateCentroid(useCurrent = true)
                        val pan = event.calculatePan()
                        val factor = model.zoom / old - 1
                        horizontal.dispatchRawDelta((horizontal.value + center.x) * factor - pan.x)
                        list.dispatchRawDelta((list.firstVisibleItemScrollOffset + center.y) * factor - pan.y)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }) {
        val width = (maxWidth - 24.dp) * model.zoom
        Box(Modifier.horizontalScroll(horizontal)) {
            LazyColumn(Modifier.width(width + 24.dp), state = list, contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(doc.sheets, key = { it.page.id }) { sheet -> PaperSheet(sheet, model, width) }
            }
        }
        if (model.ink.panel) BrushPanel(model.ink, Modifier.align(Alignment.TopCenter).shadow(4.dp))
    }
}

@Composable
internal fun PaperSheet(sheet: Sheet, model: NotesModel, width: Dp, preview: Boolean = false) {
    val page = sheet.page
    val focus = LocalFocusManager.current
    val scale = PageScale(with(LocalDensity.current) { width.toPx() } / page.width)
    val ink = remember(page.id) { PageInk() }
    val input = if (preview) Modifier else with(ink) { Modifier.inkInput(page.id, scale, model) }
    Box(Modifier.width(width).height(width * (page.height / page.width)).shadow(2.dp)
        .background(PaperColors.sheet).clipToBounds().then(input)) {
        Canvas(Modifier.matchParentSize().then(if (preview) Modifier else Modifier.pointerInput(Unit) {
            detectTapGestures { model.selected = null; focus.clearFocus() }
        })) {
            val step = scale.screen(LINE)
            val color = PaperColors.rule
            if (page.paper != Paper.BLANK) {
                var y = step
                while (y < size.height) {
                    if (page.paper != Paper.DOT) drawLine(color, Offset(0f, y), Offset(size.width, y))
                    var x = step
                    while (x < size.width) {
                        if (page.paper == Paper.DOT) drawCircle(color, scale.screen(1.4f), Offset(x, y))
                        if (page.paper == Paper.GRID && y == step) drawLine(color, Offset(x, 0f), Offset(x, size.height))
                        x += step
                    }
                    y += step
                }
            }
        }
        val picked = if (preview) null else model.picked?.takeIf { it.pageId == page.id }?.items
        ink.Content(this, sheet, scale, picked) { e ->
            PaperElement(e, page, scale, model, preview)
        }
    }
}

@Composable
private fun PaperElement(e: Element, page: Page, scale: PageScale, model: NotesModel, preview: Boolean) {
    val readOnly = preview || model.ink.lasso || model.ink.shapes
    val active = !readOnly && model.selected == e.id
    var menu by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val color = PaperColors.selection
    fun dp(pt: Float) = with(density) { scale.screen(pt).toDp() }
    val border = if (active) Modifier.border(1.dp, color.copy(alpha = .6f)) else Modifier
    val currentScale by rememberUpdatedState(scale)
    val latest by rememberUpdatedState(e)
    val gestures = Modifier.pointerInput(active) {
        awaitEachGesture {
            val down = awaitFirstDown(false, PointerEventPass.Initial)
            if (down.isConsumed || down.isPen()) return@awaitEachGesture
            val before = latest
            val resize = active && down.position.x >= size.width - 20.dp.toPx() &&
                down.position.y >= size.height - 20.dp.toPx()
            var moving = false
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull() ?: return@withTimeoutOrNull false
                    if (change.isConsumed) return@withTimeoutOrNull false
                    if (!change.pressed) return@withTimeoutOrNull true
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        moving = active
                        if (active) change.consume()
                        return@withTimeoutOrNull false
                    }
                }
                false
            }
            if (moving) {
                do {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.isConsumed || !change.pressed) break
                    val delta = change.positionChange()
                    change.consume()
                    model.edit(e.id) {
                        val box = PaperBox(it.x, it.y, it.w, it.h)
                        val dx = currentScale.points(delta.x)
                        val next = if (resize) {
                            if (it.type == BlockType.TEXT) {
                                val resized = box.resize(dx, it.text, page.width, page.height)
                                resized.copy(h = textHeight(it.text, resized.w / it.textScale) * it.textScale)
                            } else box.resize(dx, null, page.width, page.height)
                        } else box.move(dx, currentScale.points(delta.y), page.width, page.height)
                        it.copy(x = next.x, y = next.y, w = next.w, h = next.h)
                    }
                } while (true)
                model.finishMove(page.id, before)
            } else if (up != false) {
                if (e.type == BlockType.IMAGE || up == null) focus.clearFocus()
                model.selected = e.id
                menu = up == null
            }
        }
    }
    Box(Modifier.offset { IntOffset(scale.screen(e.x).roundToInt(), scale.screen(e.y).roundToInt()) }
        .width(dp(e.w)).heightIn(min = dp(minOf(e.h, page.height - e.y)), max = dp(page.height - e.y)).then(border).then(if (readOnly) Modifier else gestures)) {
        if (e.type == BlockType.TEXT) {
            val style = TextStyle(color = PaperColors.ink,
                fontSize = with(density) { dp(20f * e.textScale).toSp() }, lineHeight = with(density) { dp(LINE * e.textScale).toSp() })
            if (readOnly) {
                Text(e.text, style = style)
                return@Box
            }
            val requester = remember { FocusRequester() }
            LaunchedEffect(active) { if (active && e.text.isEmpty()) requester.requestFocus() }
            BasicTextField(e.text, { value ->
                model.edit(e.id) { it.copy(text = value, h = textHeight(value, it.w / it.textScale) * it.textScale) }
            }, Modifier.fillMaxWidth().focusRequester(requester).onFocusChanged {
                if (it.isFocused) model.selected = e.id
            }, enabled = !model.busy, textStyle = style)
        } else e.imagePath?.let { Box(Modifier.height(dp(e.h))) { Photo(model.store.image(it), if (preview) 320 else 1600) } }
        if (active) {
            Box(Modifier.align(Alignment.BottomEnd).size(10.dp).background(color))
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("앞으로") }, { menu = false; model.edit(e.id) { it.copy(z = Int.MAX_VALUE) } })
                DropdownMenuItem({ Text("뒤로") }, { menu = false; model.edit(e.id) { it.copy(z = -1) } })
                DropdownMenuItem({ Text("복사") }, { menu = false; model.duplicate(e.id) })
                DropdownMenuItem({ Text("삭제", color = MaterialTheme.colorScheme.error) }, { menu = false; model.edit(e.id) { null }; model.selected = null })
            }
        }
    }
}
