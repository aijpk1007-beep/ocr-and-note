package kr.ocrnote.ui.note

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.ocrnote.data.*
import kr.ocrnote.ui.*
import kr.ocrnote.ui.scan.ScanScreen

private enum class Screen { LIST, EDIT, SCAN }

@Composable
fun NotesScreen(model: NotesModel = viewModel()) {
    var scanning by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.flush() }
    val doc = model.document
    val screen = when {
        scanning -> Screen.SCAN
        doc != null -> Screen.EDIT
        else -> Screen.LIST
    }
    BackHandler(enabled = !scanning && (doc != null || model.busy)) { model.close() }
    val messages = remember { SnackbarHostState() }
    LaunchedEffect(model.error) { model.error?.let { messages.showSnackbar(it) } }
    Box(Modifier.fillMaxSize()) {
        Crossfade(screen, animationSpec = tween(180), label = "화면 전환") { target ->
            if (target == Screen.SCAN) ScanScreen(onClose = { scanning = false })
            else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (target == Screen.LIST) NoteList(model, messages) { scanning = true }
                else {
                    var last by remember { mutableStateOf(doc) }
                    if (doc != null) SideEffect { last = doc }
                    (doc ?: last)?.let { Editor(it, model) }
                }
            }
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().imePadding().padding(bottom = 80.dp))
    }
}

@Composable
private fun NoteList(model: NotesModel, messages: SnackbarHostState, scan: () -> Unit) {
    val rows by model.store.summaries.collectAsStateWithLifecycle(initialValue = emptyList())
    var deleting by remember { mutableStateOf<String?>(null) }
    val date = remember { DateFormat.getDateInstance() }
    val scope = rememberCoroutineScope()
    AppBar("OCR and Note") {
        IconAction(Icons.Default.Search, "검색") { scope.launch { messages.showSnackbar("검색은 곧 생겨요") } }
        IconAction(Icons.Default.DocumentScanner, "스캔", !model.busy, scan)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (rows.isEmpty()) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Default.AutoStories, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                SectionTitle("첫 노트를 만들어 보세요")
                PrimaryButton("새 노트", Modifier.width(168.dp), !model.busy) { model.open() }
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(maxOf(2, (maxWidth / 180.dp).toInt())),
                contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 100.dp),
                verticalItemSpacing = 12.dp,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(rows, key = { it.note.id }) { row ->
                    val id = row.note.id
                    Panel(Modifier.clip(MaterialTheme.shapes.medium).combinedClickable(
                        enabled = !model.busy, onClick = { model.open(id) }, onLongClick = { deleting = id },
                    )) {
                        val content by produceState<Pair<File?, String>?>(null, row.note) {
                            value = withContext(Dispatchers.IO) {
                                runCatching {
                                    val blocks = model.store.load(id)?.blocks.orEmpty()
                                    val cover = blocks.firstNotNullOfOrNull { it.imagePath }?.let(model.store::image)
                                    val text = blocks.firstOrNull { it.type == BlockType.TEXT }?.text.orEmpty()
                                    cover to text.trim().take(512)
                                }.getOrNull()
                            }
                        }
                        val cover = content?.first
                        val text = content?.second ?: row.preview.orEmpty().trim()
                        if (cover != null || text.isNotEmpty()) {
                            val size = if (cover == null) Modifier else Modifier.height(132.dp)
                            Box(size.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                                val preview = @Composable { Muted(text, Modifier.padding(12.dp), lines = 6) }
                                if (cover != null) Photo(cover, thumbnail = true, fallback = preview) else preview()
                            }
                        }
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SectionTitle(row.note.title.trim().ifEmpty { "제목 없음" }, lines = 1)
                            Muted(date.format(Date(row.note.updatedAt)))
                        }
                    }
                }
            }
            FloatingActionButton(
                onClick = { if (!model.busy) model.open() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
            ) { Icon(Icons.Default.Add, "새 노트") }
        }
    }
    deleting?.let { id ->
        ConfirmDelete("노트와 사진을 삭제할까요?", { deleting = null }) {
            deleting = null
            model.delete(id)
        }
    }
}

@Composable
private fun Editor(doc: Document, model: NotesModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::photo) }
    val enabled = !model.busy && model.document != null
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    var more by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    ImportDialog(model)
    LaunchedEffect(model.scrollTo) {
        model.scrollTo?.let { list.scrollToItem(it + 1) }
        model.scrollTo = null
    }
    AppBar("", model::close) {
        Muted(when {
            model.error != null -> "오류"
            model.isSaved -> "저장됨"
            else -> "저장 중"
        })
        Box {
            IconAction(Icons.Default.MoreVert, "더보기", enabled) { more = true }
            DropdownMenu(more, { more = false }) {
                DropdownMenuItem({ Text("노트 삭제") }, { more = false; deleting = true })
            }
        }
    }
    if (deleting) ConfirmDelete("노트와 사진을 삭제할까요?", { deleting = false }) {
        deleting = false
        model.delete(doc.note.id)
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(24.dp, 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { EditField(doc.note.title, "제목", enabled, singleLine = true, change = model::title) }
            itemsIndexed(doc.blocks, key = { _, block -> block.id }) { index, block ->
                var menu by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
                    if (enabled) onLongClick("블록 메뉴") { menu = true; true }
                }.pointerInput(enabled) {
                    if (enabled) awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (awaitLongPressOrCancellation(down.id) != null) menu = true
                    }
                }) {
                    when (block.type) {
                        BlockType.TEXT -> EditField(block.text, "글을 입력하세요", enabled,
                            focused = { model.focus(block.id) }) { model.text(block.id, it) }
                        BlockType.IMAGE -> block.imagePath?.let { Photo(model.store.image(it)) }
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("위로") }, { menu = false; model.move(block.id, -1) }, enabled = index > 0)
                        DropdownMenuItem({ Text("아래로") }, { menu = false; model.move(block.id, 1) }, enabled = index < doc.blocks.lastIndex)
                        DropdownMenuItem({ Text("삭제") }, { menu = false; model.remove(block.id) })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp)) {
            Tool(Icons.Default.TextFields, "글 추가", enabled, model::addText)
            Tool(Icons.Default.Photo, "사진", enabled) { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            Tool(Icons.Default.FileOpen, "가져오기", enabled) { model.importing = ImportStep.Sources }
            Tool(Icons.Default.Edit, "펜", false) {}
        }
    }
}

@Composable
private fun Photo(file: File, thumbnail: Boolean = false, fallback: @Composable () -> Unit = { Muted("사진 미리보기 없음") }) {
    val limit = if (thumbnail) 480 else 1600
    val sampleLimit = if (thumbnail) 640 else 2048
    val bitmap by produceState<android.graphics.Bitmap?>(null, file) {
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
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > sampleLimit) {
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
    if (photo == null) fallback()
    else if (thumbnail) Image(photo.asImageBitmap(), "노트 그림 미리보기", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Image(
        photo.asImageBitmap(), "사진",
        Modifier.fillMaxWidth().aspectRatio(photo.width.toFloat() / photo.height).clip(MaterialTheme.shapes.small),
        contentScale = ContentScale.FillWidth,
    )
}
