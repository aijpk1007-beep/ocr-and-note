package kr.ocrnote.ui.note

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kr.ocrnote.data.*
import kr.ocrnote.pdf.cacheText
import kr.ocrnote.pdf.cachedRows
import kr.ocrnote.core.note.*
import kr.ocrnote.scan.recognizeRows
import kr.ocrnote.scan.AndroidPages
import kr.ocrnote.ui.*
import java.io.File

@Composable
internal fun bookPicker(model: NotesModel): () -> Unit {
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri: Uri? ->
        if (uri != null) model.bookPdf(uri)
    }
    return { picker.launch(arrayOf("application/pdf")) }
}

internal interface PdfImages : AutoCloseable {
    val count: Int
    fun render(index: Int, edge: Int): Bitmap
}

private class SystemImages(file: File) : PdfImages {
    private val pages = AndroidPages(file)
    override val count = pages.count
    override fun render(index: Int, edge: Int) = pages.render(index, edge)
    override fun close() = pages.close()
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class BookRenderer {
    private data class ImageKey(val source: File, val index: Int, val edge: Int)

    private val images = object : LruCache<ImageKey, Bitmap>(32 shl 20) {
        override fun sizeOf(key: ImageKey, value: Bitmap) = value.byteCount
    }
    private var file: File? = null
    internal var open: (File) -> PdfImages = ::SystemImages
    private var renderer: PdfImages? = null
    val worker = Dispatchers.IO.limitedParallelism(1)
    val textWorker = Dispatchers.IO.limitedParallelism(1)

    fun render(source: File, index: Int, edge: Int): Bitmap {
        val key = ImageKey(source, index, edge)
        images.get(key)?.let { return it }
        if (file != source) {
            close()
            renderer = open(source)
            file = source
        }
        return checkNotNull(renderer).render(index, edge).also { images.put(key, it) }
    }

    /** 작은 미리보기용. 본문 캐시를 밀어내지 않도록 저장하지 않는다. */
    fun renderSmall(source: File, index: Int, edge: Int): Bitmap {
        if (file != source) {
            close()
            renderer = open(source)
            file = source
        }
        return checkNotNull(renderer).render(index, edge)
    }

    // 본문이나 이전 열 배치에서 이미 그린 쪽은 단일 PDF 작업 큐를 기다리지 않는다.
    fun cachedPreview(source: File, index: Int, edge: Int): Bitmap? {
        val key = images.snapshot().keys
            .filter { it.source == source && it.index == index && it.edge >= edge }
            .minByOrNull { it.edge } ?: return null
        return images.get(key)
    }

    fun release() {
        close()
        images.evictAll()
    }

    private fun close() {
        renderer?.close()
        renderer = null
        file = null
    }
}

@Composable
internal fun BoxScope.PdfBackground(page: Page, width: Dp, preview: Boolean, model: NotesModel, ink: PageInk) {
    val context = LocalContext.current.applicationContext
    val renderer = model.renderer
    val edge = with(LocalDensity.current) { (width * maxOf(1f, page.height / page.width)).roundToPx() }
    val initial = if (preview) edge.coerceIn(128, 768) else (edge / model.zoom).toInt().coerceIn(256, 1920)
    var bitmap by remember(page.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(page.id) { mutableStateOf(false) }
    LaunchedEffect(page.id, edge, preview) {
        try {
            val source = pdfFile(context.filesDir, page.pdfId!!)
            val index = page.pdfPage!!
            suspend fun render(size: Int) = withContext(renderer.worker) {
                renderer.render(source, index, size)
            }
            if (preview) bitmap = renderer.cachedPreview(source, index, initial) ?: render(initial)
            else if (bitmap == null) bitmap = render(initial)
            if (!preview) {
                delay(220)
                val target = edge.coerceIn(128, 3072)
                if (bitmap?.let { maxOf(it.width, it.height) } != target)
                    bitmap = render(target)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val originalWidth = page.width - page.rightMargin
    val originalHeight = page.height - page.bottomMargin
    bitmap?.let {
        Image(it.asImageBitmap(), null, Modifier.size(
            width * (originalWidth / page.width), width * (originalHeight / page.width)),
            contentScale = ContentScale.FillBounds)
    }
        ?: Muted(if (failed) "PDF를 열 수 없어요" else "불러오는 중")
    if (!preview) {
        val fitting = model.ink.needsRows
        val text by produceState<Boolean?>(null, page.id, fitting) {
            if (value != null) return@produceState
            if (!fitting) delay(300)
            val rows = withContext(renderer.textWorker) {
                runCatching {
                    if (context.cacheText(page)) context.cachedRows(page) else emptyList()
                }.getOrDefault(emptyList())
            }
            ink.textRows[page.id] = rows
            value = rows.isNotEmpty()
        }
        if (text == false && fitting) {
            ImageRows(model, ink, page.id, "pdf:${page.pdfId}:${page.pdfPage}", 0f, 0f, originalWidth, originalHeight) {
                withContext(renderer.worker) {
                    renderer.render(pdfFile(context.filesDir, page.pdfId!!), page.pdfPage!!, 1920)
                }
            }
        }
        val status = when {
            text == null && fitting -> "글자 위치 확인 중"
            text == false && !fitting -> "글자 없음"
            else -> null
        }
        if (status != null) Muted(status, Modifier.align(androidx.compose.ui.Alignment.BottomEnd)
            .background(MaterialTheme.colorScheme.surface))
    }
}

@Composable
internal fun PdfPicker(step: ImportStep.PickPdf) {
    var selected by remember(step) { mutableStateOf(emptySet<Int>()) }
    SectionTitle("PDF 쪽 고르기")
    PrimaryButton("${selected.size}쪽 넣기", enabled = selected.isNotEmpty()) { step.choice.complete(selected) }
    LazyVerticalGrid(GridCells.Adaptive(128.dp)) {
        items(step.count) { i ->
            val bitmap by produceState<Bitmap?>(null, step, i) {
                value = withContext(Dispatchers.IO) { runCatching { step.renderer.render(i, 320) }.getOrNull() }
            }
            val active = i in selected
            PreviewChoice(active, { selected = if (active) selected - i else selected + i }) {
                Box(Modifier.fillMaxWidth().height(160.dp)) {
                    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                }
                Muted((if (active) "✓ " else "") + "${i+1}쪽")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageBrowser(doc: Document, model: NotesModel, dismiss: () -> Unit) {
    var tab by remember { mutableStateOf("쪽 미리보기") }
    var columns by remember { mutableIntStateOf(2) }
    var editing by remember { mutableStateOf<Int?>(null) }
    fun jump(i: Int) {
        model.scrollTo = i
        dismiss()
    }
    editing?.let { i ->
        NameDialog("내 목차", doc.sheets[i].page.bookmark.orEmpty(), { editing = null }) {
            if (it.isNotBlank()) model.bookmark(i, it)
            editing = null
        }
    }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(popupGuard(dismiss, sheet = true).fillMaxHeight(.82f).padding(horizontal = 12.dp)) {
            ChoiceRow(listOf("쪽 미리보기", "목차"), tab, true, { it }) { tab = it }
            if (tab == "쪽 미리보기") {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ChoiceRow((1..4).toList(), columns, true, { "${it}열" }, true) { columns = it }
                    }
                    SmallAction(if (model.ink.pageSidebar) "왼쪽 패널 끄기" else "왼쪽에 고정") {
                        model.ink.showPageSidebar(!model.ink.pageSidebar)
                        dismiss()
                    }
                    SmallAction("쪽 추가", !model.busy) { model.addPage(); dismiss() }
                }
                BoxWithConstraints(Modifier.weight(1f)) {
                    PageGrid(doc, model, columns, (maxHeight - 80.dp).coerceAtLeast(72.dp), ::jump)
                }
            } else {
                SmallAction("지금 쪽에 이름 붙이기") { editing = model.current }
                LazyColumn {
                    doc.sheets.forEachIndexed { i, sheet ->
                        sheet.page.outline?.lines()?.forEach { title ->
                            item { SmallAction("$title · ${i+1}쪽") { jump(i) } }
                        }
                        sheet.page.bookmark?.let { title ->
                            item {
                                Row {
                                    Box(Modifier.weight(1f)) { SmallAction("$title · ${i+1}쪽") { jump(i) } }
                                    SmallAction("이름 변경") { editing = i }
                                    SmallAction("삭제") { model.bookmark(i, null) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageGrid(doc: Document, model: NotesModel, columns: Int, previewHeight: Dp, jump: (Int) -> Unit) {
    val grid = rememberLazyGridState(model.current)
    var after by remember { mutableStateOf<Int?>(null) }
    after?.let { index -> BlankDialog(model, index, { after = null }) { jump(index + 1) } }
    var deleting by remember { mutableStateOf<Page?>(null) }
    deleting?.let { page ->
        ConfirmDelete("${page.position + 1}쪽과 이 쪽의 필기를 삭제할까요?", { deleting = null }) {
            model.deletePage(page.id)
            deleting = null
        }
    }
    var source by remember { mutableStateOf<Int?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    fun hit(point: Offset) = grid.layoutInfo.visibleItemsInfo.find {
        IntRect(it.offset, it.size).contains(point.round())
    }?.index
    val target = if (source == null) null else hit(finger)
    val edge = with(LocalDensity.current) { 40.dp.toPx() }
    LaunchedEffect(source) {
        while (source != null) {
            withFrameNanos { }
            val height = grid.layoutInfo.viewportSize.height
            if (finger.y < edge) grid.scrollBy(-edge / 5)
            else if (finger.y > height - edge) grid.scrollBy(edge / 5)
        }
    }
    Column {
        Muted(source?.let { "${it + 1}쪽 이동 중" } ?: "쪽을 길게 눌러 순서 바꾸기")
        LazyVerticalGrid(GridCells.Fixed(columns), state = grid,
            modifier = Modifier.pointerInput(columns, doc.sheets.size) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { finger = it; source = hit(it) },
                    onDragCancel = { source = null },
                    onDragEnd = {
                        source?.let { from -> hit(finger)?.let { to -> model.movePage(from, to) } }
                        source = null
                    }
                ) { change, _ -> change.consume(); finger = change.position }
            }) {
            items(doc.sheets.size, key = { doc.sheets[it].page.id }) { i ->
                val outline = if (i == target || i == source) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier
                Column(Modifier.then(outline).clickable { jump(i) }.padding(5.dp)) {
                    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        val page = doc.sheets[i].page
                        val width = minOf(maxWidth, previewHeight * (page.width / page.height))
                        PaperSheet(doc.sheets[i], model, width, preview = true)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact = maxWidth < 132.dp
                        val stack = maxWidth < 96.dp
                        val actions: @Composable () -> Unit = {
                            ToolIcon(androidx.compose.material.icons.Icons.Default.Add,
                                "${i+1}쪽 뒤에 빈 쪽 끼우기", !model.busy) { after = i }
                            ToolIcon(androidx.compose.material.icons.Icons.Default.Delete, "${i+1}쪽 삭제",
                                doc.sheets.size > 1 && !model.busy) { deleting = doc.sheets[i].page }
                        }
                        if (compact) Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Muted("${i+1}쪽")
                            if (stack) actions() else Row { actions() }
                        } else Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Muted("${i+1}쪽", Modifier.weight(1f))
                            actions()
                        }
                    }
                }
            }
        }
    }
}

internal val InkSettings.needsRows get() = brush.tool != InkTool.PEN &&
    (brush.mode == MarkerMode.FIT || brush.mode == MarkerMode.UNDERLINE)

@Composable
internal fun ImageRows(model: NotesModel, ink: PageInk, id: String, key: String,
    x: Float, y: Float, width: Float, height: Float, load: suspend () -> Bitmap) {
    val context = LocalContext.current.applicationContext
    DisposableEffect(ink, id, key) {
        onDispose {
            ink.textRows.remove(id)
            ink.reading.remove(id)
        }
    }
    LaunchedEffect(ink, id, key, x, y, width, height) {
        ink.reading[id] = true
        try {
            val rows = model.recognized.get(key) ?: context.recognizeRows(load()).also {
                model.recognized.put(key, it)
            }
            ink.textRows[id] = rows.map { row -> row.map { it.place(x, y, width, height) } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // With no local model or unreadable input the horizontal fallback still works.
            ink.textRows.remove(id)
        } finally {
            ink.reading.remove(id)
        }
    }
}
