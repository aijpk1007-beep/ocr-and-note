package kr.ocrnote.ui.note

import android.graphics.Bitmap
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
    private val images = object : LruCache<String, Bitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private var file: File? = null
    internal var open: (File) -> PdfImages = ::SystemImages
    private var renderer: PdfImages? = null
    val worker = Dispatchers.IO.limitedParallelism(1)
    val textWorker = Dispatchers.IO.limitedParallelism(1)

    fun render(source: File, index: Int, edge: Int): Bitmap {
        val key = "$source/$index/$edge"
        images.get(key)?.let { return it }
        if (file != source) {
            close()
            renderer = open(source)
            file = source
        }
        return checkNotNull(renderer).render(index, edge).also { images.put(key, it) }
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
    LaunchedEffect(page.id, edge) {
        suspend fun render(size: Int) = withContext(renderer.worker) {
            renderer.render(pdfFile(context.filesDir, page.pdfId!!), page.pdfPage!!, size)
        }
        try {
            if (preview || bitmap == null) bitmap = render(initial)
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
    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) }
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
            ImageRows(model, ink, page.id, "pdf:${page.pdfId}:${page.pdfPage}", 0f, 0f, page.width, page.height) {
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
        Column(Modifier.fillMaxHeight(.82f).padding(horizontal = 12.dp)) {
            ChoiceRow(listOf("쪽 미리보기", "목차"), tab, true, { it }) { tab = it }
            if (tab == "쪽 미리보기") {
                ChoiceRow((1..4).toList(), columns, true, { "${it}열" }, true) { columns = it }
                LazyVerticalGrid(GridCells.Fixed(columns), state = rememberLazyGridState(model.current)) {
                    items(doc.sheets.size) { i ->
                        Column(Modifier.clickable { jump(i) }.padding(5.dp)) {
                            BoxWithConstraints {
                                PaperSheet(doc.sheets[i], model, maxWidth, preview = true)
                            }
                            Muted("${i+1}쪽")
                        }
                    }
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

internal val InkSettings.needsRows get() = brush.tool == InkTool.HIGHLIGHTER &&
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
