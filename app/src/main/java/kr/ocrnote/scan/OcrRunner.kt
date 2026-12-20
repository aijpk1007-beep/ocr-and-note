package kr.ocrnote.scan

import android.content.Context
import kr.ocrnote.core.note.PdfBox
import kr.ocrnote.core.note.cells
import kr.ocrnote.core.note.place
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.vision.text.Text
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kr.ocrnote.core.scan.*
import java.io.OutputStream
import java.io.File

internal class ModelUnavailable : Exception()

private suspend fun <T> Task<T>.awaitModelTask(): T {
    val result = CompletableDeferred<T>()
    addOnCompleteListener {
        if (it.isSuccessful) result.complete(it.result)
        else result.completeExceptionally(ModelUnavailable())
    }
    return result.await()
}

private suspend fun prepareModel(context: Context, client: TextRecognizer, downloading: () -> Unit) {
    val installer = ModuleInstall.getClient(context)
    if (installer.areModulesAvailable(client).awaitModelTask().areModulesAvailable()) return

    downloading()
    // 설치 요청 성공과 실제 설치 완료는 별개다.
    val installed = CompletableDeferred<Boolean>()
    val listener = InstallStatusListener { update ->
        when (update.installState) {
            InstallState.STATE_COMPLETED -> installed.complete(true)
            InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> installed.complete(false)
        }
    }
    val request = ModuleInstallRequest.newBuilder().addApi(client).setListener(listener).build()
    try {
        val response = installer.installModules(request).awaitModelTask()
        if (!response.areModulesAlreadyInstalled() && !installed.await()) throw ModelUnavailable()
    } finally {
        installer.unregisterListener(listener)
    }
}

internal suspend fun saveScan(
    context: Context,
    files: List<File>,
    uri: Uri,
    downloading: () -> Unit,
    progress: (Int) -> Unit,
) = writeScan(context, uri, downloading, progress) { output, recognize ->
    buildScanPdf(context, files, output) { index, bitmap ->
        recognize(index, bitmap).textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                line.boundingBox?.let {
                    ScanLine(line.text, TextBox(it.left, it.top, it.right, it.bottom))
                }
            }
        }
    }
}

internal suspend fun saveScanText(
    context: Context,
    files: List<File>,
    uri: Uri,
    format: ScanFormat,
    title: String,
    downloading: () -> Unit,
    progress: (Int) -> Unit,
) = writeScan(context, uri, downloading, progress) { output, recognize ->
    val document = OcrDocument(files.mapIndexed { index, file ->
        ensureActive()
        val bitmap = decodePage(file)
        try {
            recognize(index, bitmap).page()
        } finally {
            bitmap.recycle()
        }
    })
    ensureActive()
    when (format) {
        ScanFormat.TEXT -> output.write(document.toPlainText().toByteArray(Charsets.UTF_8))
        ScanFormat.MARKDOWN -> output.write(document.toMarkdown(title).toByteArray(Charsets.UTF_8))
        ScanFormat.WORD -> document.writeDocx(output)
        ScanFormat.HWPX -> document.writeHwpx(output)
        ScanFormat.PDF -> error("Use saveScan for PDF")
    }
}

private suspend fun writeScan(
    context: Context,
    uri: Uri,
    downloading: () -> Unit,
    progress: (Int) -> Unit,
    write: kotlinx.coroutines.CoroutineScope.(OutputStream, (Int, Bitmap) -> Text) -> Unit,
) = withRecognizer(context, downloading) { recognize ->
    checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
        write(output) { index, bitmap ->
            ensureActive()
            progress(index + 1)
            recognize(bitmap)
        }
    }
}

private fun Text.page() = OcrPage(textBlocks.map { block -> OcrBlock(block.lines.map { it.text }) })

internal suspend fun recognizePage(
    context: Context,
    bitmap: Bitmap,
    downloading: () -> Unit,
    recognizing: () -> Unit,
): OcrPage = withRecognizer(context, downloading) { recognize ->
    recognizing()
    recognize(bitmap).page()
}

private suspend fun <T> withRecognizer(
    context: Context,
    downloading: () -> Unit,
    action: kotlinx.coroutines.CoroutineScope.((Bitmap) -> Text) -> T,
) = withContext(Dispatchers.IO) {
    val client = try {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    } catch (_: Exception) {
        throw ModelUnavailable()
    }
    try {
        try {
            // 연결이 끊겨 설치 종료 알림이 오지 않아도 다시 시도할 수 있도록 한다.
            withTimeoutOrNull(5 * 60_000L) { prepareModel(context, client, downloading) }
                ?: throw ModelUnavailable()
        } catch (_: Exception) {
            ensureActive()
            throw ModelUnavailable()
        }
        ensureActive()
        action { bitmap ->
            // 인식 작업이 끝난 뒤에만 비트맵을 해제한다.
            Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
        }
    } finally {
        client.close()
    }
}

internal suspend fun Context.recognizeRows(bitmap: Bitmap): List<List<PdfBox>> =
    withRecognizer(this, {}) { recognize ->
        fun cell(text: String, rect: android.graphics.Rect?) = rect?.let {
            PdfBox(text, it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())
                .place(0f, 0f, 1f / bitmap.width, 1f / bitmap.height)
        }
        recognize(bitmap).textBlocks.flatMap { it.lines }.map { line ->
            line.elements.flatMap { word ->
                word.symbols.mapNotNull { cell(it.text, it.boundingBox) }.ifEmpty {
                    cell(word.text, word.boundingBox)?.cells().orEmpty()
                }
            }.ifEmpty { cell(line.text, line.boundingBox)?.cells().orEmpty() }
        }
    }
