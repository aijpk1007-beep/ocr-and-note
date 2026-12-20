package kr.ocrnote.ui.note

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.ocrnote.data.*
import kr.ocrnote.ui.*
import kr.ocrnote.ui.scan.ScanScreen
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun NotesScreen(model: NotesModel = viewModel()) {
    var scanning by rememberSaveable { mutableStateOf(false) }
    if (scanning) {
        ScanScreen(onClose = { scanning = false })
        return
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.flush() }
    val doc = model.document
    BackHandler(enabled = doc != null || model.busy) { model.close() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
        model.error?.let { Muted(it) }
        if (doc == null) NoteList(model) { scanning = true }
        else Editor(doc, model)
    }
}

@Composable
private fun NoteList(model: NotesModel, scan: () -> Unit) {
    val rows by model.store.summaries.collectAsStateWithLifecycle(initialValue = emptyList())
    var deleting by remember { mutableStateOf<String?>(null) }
    val date = remember { DateFormat.getDateInstance() }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PrimaryButton("스캔해서 PDF 만들기", enabled = !model.busy, onClick = scan) }
        item { SectionTitle("노트") }
        item { PrimaryButton("새 노트", enabled = !model.busy) { model.open() } }
        if (rows.isEmpty()) item { Muted("아직 노트가 없습니다. 새 노트를 만들어 보세요.") }
        items(rows, key = { it.note.id }) { row ->
            EntryRow(
                row.note.title.trim().ifEmpty { row.preview.orEmpty().trim().ifEmpty { "제목 없음" } },
                date.format(Date(row.note.updatedAt)),
                { model.open(row.note.id) },
                { if (!model.busy) deleting = row.note.id },
            )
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
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        uri?.let(model::photo)
    }
    val enabled = !model.busy
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    ImportDialog(model)
    LaunchedEffect(model.scrollTo) {
        model.scrollTo?.let { list.scrollToItem(it + 1) }
        model.scrollTo = null
    }
    PrimaryButton("가져오기", enabled = enabled) { model.importing = ImportStep.Sources }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { EditField(doc.note.title, "제목", enabled, singleLine = true, change = model::title) }
        itemsIndexed(doc.blocks, key = { _, block -> block.id }) { index, block ->
            Column {
                when (block.type) {
                    BlockType.TEXT -> EditField(block.text, "글을 입력하세요", enabled, focused = { model.focus(block.id) }) { model.text(block.id, it) }
                    BlockType.IMAGE -> block.imagePath?.let { Photo(model.store.image(it)) }
                }
                Row {
                    SmallAction("위로", enabled && index > 0) { model.move(block.id, -1) }
                    SmallAction("아래로", enabled && index < doc.blocks.lastIndex) { model.move(block.id, 1) }
                    SmallAction("삭제", enabled) { model.remove(block.id) }
                }
            }
        }
        item { PrimaryButton("글 추가", enabled = enabled, onClick = model::addText) }
        item {
            PrimaryButton("사진 넣기", enabled = enabled) {
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
        }
    }
}

@Composable
private fun Photo(file: File) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= 28) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 1600).coerceAtLeast(1))
                    }
                } else {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, options)
                    options.inJustDecodeBounds = false
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2048) {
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
        photo.asImageBitmap(), "사진",
        Modifier.fillMaxWidth().aspectRatio(photo.width.toFloat() / photo.height),
        contentScale = ContentScale.FillWidth,
    )
}
