package kr.ocrnote.ui.scan

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import kotlinx.coroutines.*
import kr.ocrnote.core.scan.ScanFormat
import kr.ocrnote.scan.LockedPdf
import kr.ocrnote.scan.ModelUnavailable
import kr.ocrnote.scan.PdfStage
import kr.ocrnote.scan.decodePage
import kr.ocrnote.scan.ocrPdf
import kr.ocrnote.scan.pdfOutputName
import kr.ocrnote.scan.saveScan
import kr.ocrnote.scan.saveScanText
import kr.ocrnote.ui.AppBar
import kr.ocrnote.ui.ChoiceRow
import kr.ocrnote.ui.Muted
import kr.ocrnote.ui.Panel
import kr.ocrnote.ui.PrimaryButton
import kr.ocrnote.ui.SectionTitle
import kr.ocrnote.ui.SmallAction

private const val MODEL_ERROR = "글자 인식 모델을 받지 못했어요. 인터넷 연결 후 다시 시도"

class ScanModel(
    private val app: Application,
    private val state: SavedStateHandle,
) : AndroidViewModel(app) {
    private val directory = File(app.cacheDir, "scan-pages")
    // 외부 활동 결과가 전달되기 전에 기존 순서대로 복원한다.
    private val pageFiles = state.get<ArrayList<String>>("pages").orEmpty()
        .map { File(directory, it) }.toMutableStateList()
    val pages: List<File> get() = pageFiles
    var name by mutableStateOf(state.get<String>("name") ?: "스캔")
        private set
    var progress by mutableStateOf<String?>(null)
    var message by mutableStateOf("")

    fun rename(value: String) {
        name = value
        state["name"] = value
    }

    private fun rememberPages() {
        state["pages"] = pageFiles.mapTo(arrayListOf()) { it.name }
    }

    fun move(from: Int, to: Int) {
        pageFiles.add(to, pageFiles.removeAt(from))
        rememberPages()
    }

    fun remove(file: File) {
        if (pageFiles.remove(file)) {
            rememberPages()
            file.delete()
        }
    }

    fun clear() {
        pageFiles.clear()
        state.remove<ArrayList<String>>("pages")
        state.remove<String>("name")
        directory.deleteRecursively()
        name = "스캔"
        message = ""
    }

    fun append(uris: List<Uri>) {
        progress = "사진을 가져오는 중"
        message = ""
        viewModelScope.launch {
            val added = mutableListOf<File>()
            try {
                withContext(Dispatchers.IO) {
                    directory.mkdirs()
                    for (uri in uris) {
                        ensureActive()
                        val file = File.createTempFile("page", ".jpg", directory)
                        added.add(file)
                        checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                            file.outputStream().use { input.copyTo(it) }
                        }
                        // 스캐너가 앱 캐시에 만든 임시 JPEG만 정리한다.
                        if (uri.scheme == "file") {
                            val source = File(checkNotNull(uri.path)).canonicalFile
                            if (source.startsWith(app.cacheDir.canonicalFile)) source.delete()
                        }
                    }
                }
                pageFiles.addAll(added)
                rememberPages()
            } catch (error: Exception) {
                added.forEach { it.delete() }
                if (error is CancellationException) throw error
                message = "사진을 가져오지 못했어요. 저장 공간을 확인해 주세요."
            } finally {
                progress = null
            }
        }
    }

    private var conversion by mutableStateOf<Job?>(null)
    val canCancelPdf get() = conversion != null

    fun cancelPdf() {
        conversion?.cancel()
    }

    fun convert(source: Uri, destination: Uri) {
        if (source == destination) {
            message = "원본과 다른 위치에 저장해 주세요."
            return
        }
        message = ""
        progress = "PDF 준비 중"
        conversion = viewModelScope.launch {
            try {
                ocrPdf(app, source, destination, downloading = ::showModelDownload, progress = { stage, page, total ->
                    val action = when (stage) {
                        PdfStage.CHECK -> "글자 확인 중"
                        PdfStage.OCR -> "인식 중"
                        PdfStage.SAVE -> "저장 중"
                    }
                    progress = "$action · 쪽 $page/$total"
                })
                message = "PDF를 저장했어요."
            } catch (error: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, destination) }
                }
                message = when (error) {
                    is ModelUnavailable -> MODEL_ERROR
                    is LockedPdf -> "암호가 걸린 PDF는 열 수 없어요"
                    is CancellationException -> throw error
                    else -> "PDF를 변환하지 못했어요. 파일과 저장 위치를 확인해 주세요."
                }
            } finally {
                conversion = null
                progress = null
            }
        }
    }

    private fun showModelDownload() {
        progress = "글자 인식 모델 받는 중"
    }

    fun save(uri: Uri, format: ScanFormat) {
        val files = pages.toList()
        if (files.isEmpty()) return
        val label = format.label
        val particle = if (format == ScanFormat.HWPX || format == ScanFormat.MARKDOWN) "을" else "를"
        val title = name.trim()
        progress = "$label 준비 중"
        message = ""
        viewModelScope.launch {
            try {
                val onPage = { page: Int -> progress = "페이지 $page/${files.size} 인식 중" }
                if (format == ScanFormat.PDF) {
                    saveScan(app, files, uri, ::showModelDownload, onPage)
                } else {
                    saveScanText(app, files, uri, format, title, ::showModelDownload, onPage)
                }
                clear()
                message = "$label$particle 저장했어요."
            } catch (error: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) }
                }
                if (error is CancellationException) throw error
                message = if (error is ModelUnavailable) MODEL_ERROR
                else "$label$particle 저장하지 못했어요. 저장 공간과 위치를 확인해 주세요."
            } finally {
                progress = null
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ScanScreen(pickPdf: Boolean = false, onPicked: () -> Unit = {}, onClose: () -> Unit, model: ScanModel = viewModel()) {
    val activity = checkNotNull(LocalActivity.current)
    val pages = model.pages
    val idle = model.progress == null
    var moving by remember { mutableStateOf<Int?>(null) }
    val close = {
        model.clear()
        onClose()
    }
    BackHandler { if (idle) close() else model.cancelPdf() }
    var source by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Uri?>(null) }
    val createOcr = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val input = source
        source = null
        if (input != null && uri != null) model.convert(input, uri)
    }
    val scope = rememberCoroutineScope()
    val openPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            source = uri
            createOcr.launch(pdfOutputName(activity, uri))
        }
    }
    androidx.compose.runtime.LaunchedEffect(pickPdf) {
        if (pickPdf) {
            onPicked()
            openPdf.launch(arrayOf("application/pdf"))
        }
    }
    var format by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(ScanFormat.PDF) }
    val contract = remember(format) { ActivityResultContracts.CreateDocument(format.mime) }
    val create = rememberLauncherForActivityResult(contract) {
        if (it != null) model.save(it, format)
    }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            val images = GmsDocumentScanningResult.fromActivityResultIntent(it.data)?.pages.orEmpty()
            if (images.isEmpty()) model.message = "사진을 가져오지 못했어요."
            else model.append(images.map { page -> page.imageUri })
        }
    }
    fun startScan() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        model.progress = "스캐너 준비 중"
        model.message = ""
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnCompleteListener { task ->
                model.progress = null
                if (task.isSuccessful && !activity.isDestroyed) {
                    scan.launch(IntentSenderRequest.Builder(task.result).build())
                } else {
                    model.message = "스캐너를 열지 못했어요. Google Play 서비스를 확인하고 다시 시도해 주세요."
                }
            }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        AppBar("문서 스캔", if (idle) close else null)
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Muted("본인이 가진 책·문서를 개인 공부용으로 스캔하세요.")
                    OutlinedTextField(model.name, model::rename, Modifier.fillMaxWidth(),
                        enabled = idle, singleLine = true, label = { Text("문서 이름") },
                        shape = MaterialTheme.shapes.small)
                    SectionTitle("저장 형식")
                    ChoiceRow(ScanFormat.entries, format, idle, { it.label }) { format = it }
                    if (pages.size > 1) Muted("사진을 길게 누르면 순서를 바꿀 수 있어요.")
                    if (pages.isEmpty()) {
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Default.DocumentScanner, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                                Muted("촬영한 쪽이 여기에 표시돼요")
                            }
                        }
                    }
                }
            }
            itemsIndexed(pages, key = { _, file -> file.name }) { index, file ->
                val thumbnail by produceState<Bitmap?>(null, file) {
                    value = withContext(Dispatchers.IO) { runCatching { decodePage(file, 360) }.getOrNull() }
                }
                Panel {
                    Box(Modifier.fillMaxWidth().aspectRatio(.75f).combinedClickable(
                        enabled = idle, onLongClick = { moving = index }, onClick = { moving = index },
                    )) {
                        thumbnail?.let { Image(it.asImageBitmap(), "${index + 1}쪽", Modifier.fillMaxSize()) }
                    }
                    SmallAction("${index + 1}쪽 삭제", idle) { model.remove(file) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SmallAction(if (pages.isEmpty()) "닫기" else "취소", idle, close)
                        OutlinedButton(enabled = idle, onClick = ::startScan) { Text(if (pages.isEmpty()) "촬영" else "더 찍기") }
                    }
                    OutlinedButton(
                        onClick = { openPdf.launch(arrayOf("application/pdf")) },
                        enabled = idle, modifier = Modifier.fillMaxWidth(),
                    ) { Text("PDF 불러와 글자 입히기") }
                    PrimaryButton("${format.label} 저장", enabled = idle && pages.isNotEmpty() && model.name.isNotBlank()) {
                        val title = model.name.trim()
                        create.launch(format.fileName(title))
                    }
                }
            }
        }
        model.progress?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it)
            if (model.canCancelPdf) SmallAction("취소", action = model::cancelPdf)
        }
        if (model.message.isNotEmpty()) Snackbar { Text(model.message) }
    }
    moving?.let { from ->
        var number by remember { mutableStateOf("") }
        val target = number.toIntOrNull()?.takeIf { it in 1..pages.size }
        AlertDialog(onDismissRequest = { moving = null }, title = { Text("${from + 1}쪽 이동") },
            text = {
                OutlinedTextField(number, { number = it }, singleLine = true,
                    label = { Text("옮길 위치 (1~${pages.size})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                TextButton(enabled = target != null, onClick = {
                    if (target != null) model.move(from, target - 1)
                    moving = null
                }) { Text("이동") }
            },
            dismissButton = { TextButton(onClick = { moving = null }) { Text("취소") } })
    }
}
