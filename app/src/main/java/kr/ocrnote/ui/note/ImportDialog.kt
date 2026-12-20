package kr.ocrnote.ui.note

import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.mlkit.vision.documentscanner.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.ocrnote.core.note.*
import kr.ocrnote.ui.*

@Composable
internal fun ImportDialog(model: NotesModel) {
    val activity = checkNotNull(LocalActivity.current)
    val book = bookPicker(model)
    val files = rememberLauncherForActivityResult(OpenDocument(), model::readImport)
    val photos = rememberLauncherForActivityResult(PickVisualMedia(), model::readImport)
    val scanner = rememberLauncherForActivityResult(StartIntentSenderForResult()) {
        model.readImport(GmsDocumentScanningResult.fromActivityResultIntent(it.data)?.pages?.firstOrNull()?.imageUri)
    }
    val step = model.importing ?: return
    val cancelable = step !is ImportStep.Progress || step.cancelable
    fun launchPicker(start: () -> Unit) {
        try {
            start()
        } catch (_: Exception) {
            model.importing = ImportStep.Failure("선택기를 열 수 없어요. 다시 시도해 주세요.")
        }
    }
    Dialog(
        onDismissRequest = { if (cancelable) model.cancelImport() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer).safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row {
                if (cancelable) SmallAction("취소") { model.cancelImport() }
                if (step is ImportStep.Crop) {
                    SmallAction("전체") { step.box = PixelBox(0, 0, step.source.width, step.source.height) }
                    if (step.target != null) SmallAction("자르기") { model.insert(step, ImportMode.IMAGE) }
                    else SmallAction("다음") { model.importing = ImportStep.Options(step) }
                }
            }
            when (step) {
                is ImportStep.PickPdf -> PdfPicker(step)
                is ImportStep.Pages -> PageGrid(step, model::page)
                is ImportStep.Crop -> CropCanvas(step)
                else -> Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (step) {
                        ImportStep.Sources -> {
                            SectionTitle("가져오기")
                            PrimaryButton("PDF 쪽 넣기") { book() }
                            PrimaryButton("파일에서") {
                                launchPicker { files.launch(arrayOf("application/pdf", "image/*")) }
                            }
                            PrimaryButton("찍어서") {
                                launchPicker {
                                    val options = GmsDocumentScannerOptions.Builder()
                                        .setPageLimit(1)
                                        .setGalleryImportAllowed(false)
                                        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                                        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                                        .build()
                                    val pending = ImportStep.Progress("스캐너 준비 중")
                                    model.importing = pending
                                    GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                                        .addOnCompleteListener { task ->
                                            if (model.importing !== pending) return@addOnCompleteListener
                                            if (task.isSuccessful && !activity.isDestroyed) {
                                                model.importing = ImportStep.Sources
                                                launchPicker { scanner.launch(IntentSenderRequest.Builder(task.result).build()) }
                                            } else {
                                                model.importing = ImportStep.Failure("스캐너를 열지 못했어요. Google Play 서비스를 확인해 주세요.")
                                            }
                                        }
                                }
                            }
                            PrimaryButton("사진에서") {
                                launchPicker { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                            }
                        }
                        is ImportStep.Options -> {
                            SectionTitle("넣는 방식 고르기")
                            ImportMode.entries.forEach { mode ->
                                PrimaryButton(mode.label) { model.insert(step.crop, mode) }
                            }
                            SmallAction("영역 다시 고르기") { model.importing = step.crop }
                        }
                        is ImportStep.Empty -> {
                            SectionTitle("글자를 찾지 못했어요. 그림으로 넣을까요?")
                            PrimaryButton("그림으로") { model.insert(step.crop, ImportMode.IMAGE) }
                            SmallAction("영역 다시 고르기") { model.importing = step.crop }
                        }
                        is ImportStep.Failure -> Muted(step.message)
                        is ImportStep.Progress -> SectionTitle(step.label)
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun PageGrid(pages: ImportStep.Pages, select: (Int) -> Unit) {
    SectionTitle("쪽 고르기")
    LazyVerticalGrid(columns = GridCells.Adaptive(128.dp)) {
        items(pages.count) { index ->
            val preview by produceState<Bitmap?>(null, pages, index) {
                value = withContext(Dispatchers.IO) {
                    try {
                        pages.renderer.render(index, 320)
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            Column(Modifier.clickable { select(index) }.padding(6.dp)) {
                Box(Modifier.fillMaxWidth().height(160.dp)) {
                    preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                }
                Muted("${index + 1}쪽")
            }
        }
    }
}

@Composable
private fun CropCanvas(crop: ImportStep.Crop) {
    val accent = androidx.compose.material3.MaterialTheme.colorScheme.primary
    Muted("모서리를 끌어 크기를 조절하고 안쪽을 끌어 이동하세요.")
    val bitmap = crop.source
    var size by remember { mutableStateOf(IntSize.Zero) }
    val view = remember(bitmap, size) {
        CropView(bitmap.width, bitmap.height, size.width.coerceAtLeast(1), size.height.coerceAtLeast(1))
    }
    Box(Modifier.fillMaxSize().padding(8.dp).onSizeChanged { size = it }) {
        Image(bitmap.asImageBitmap(), "영역 고르기", Modifier.fillMaxSize())
        Canvas(Modifier.matchParentSize().pointerInput(view) {
            var start = Point(0f, 0f)
            var initial = crop.box
            var grip: Grip? = null
            detectDragGestures(onDragStart = {
                start = view.original(it.x, it.y)
                initial = crop.box
                grip = view.grip(initial, start, 22.dp.toPx())
            }) { change, _ ->
                grip?.let {
                    val end = view.original(change.position.x, change.position.y)
                    crop.box = view.drag(initial, it, start, end, 48.dp.toPx())
                    change.consume()
                }
            }
        }) {
            val box = crop.box
            val a = view.screen(box.left, box.top)
            val b = view.screen(box.right, box.bottom)
            drawRect(accent, Offset(a.x, a.y), Size(b.x - a.x, b.y - a.y), style = Stroke(2.dp.toPx()))
            for (x in listOf(a.x, b.x)) for (y in listOf(a.y, b.y)) {
                drawCircle(accent, 7.dp.toPx(), Offset(x, y))
            }
        }
    }
}
