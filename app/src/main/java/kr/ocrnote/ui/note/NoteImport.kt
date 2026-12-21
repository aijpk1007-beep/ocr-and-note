package kr.ocrnote.ui.note

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.ExifInterface.*
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kr.ocrnote.core.note.PixelBox
import kr.ocrnote.core.scan.OcrPage
import kr.ocrnote.data.*
import kr.ocrnote.scan.decodePage
import java.io.File

internal enum class ImportMode(val label: String) {
    IMAGE("그림으로"), TEXT("글자로"), BOTH("둘 다")
}

internal inline fun <T> Context.withImportFile(action: (File) -> T): T {
    val file = File.createTempFile("note-import-", null, cacheDir)
    return try {
        action(file)
    } finally {
        file.delete()
    }
}

internal fun readPhoto(file: File): Bitmap {
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val scale = 4096.0 / maxOf(size.width, size.height)
            if (scale < 1) decoder.setTargetSize(
                (size.width * scale).toInt().coerceAtLeast(1),
                (size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
    val bitmap = decodePage(file)
    val exif = runCatching { ExifInterface(file.path) }.getOrNull() ?: return bitmap
    val matrix = Matrix().apply {
        when (val orientation = exif.getAttributeInt(TAG_ORIENTATION, ORIENTATION_NORMAL)) {
            ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ORIENTATION_ROTATE_90 -> setRotate(90f)
            ORIENTATION_ROTATE_180 -> setRotate(180f)
            ORIENTATION_ROTATE_270 -> setRotate(270f)
            ORIENTATION_TRANSPOSE, ORIENTATION_TRANSVERSE -> {
                setRotate(90f)
                if (orientation == ORIENTATION_TRANSPOSE)
                    postScale(-1f, 1f)
                else postScale(1f, -1f)
            }
        }
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

internal class NoImportText : Exception()

internal data class Selection(val bitmap: Bitmap, val texts: List<String>)

internal suspend fun selectRegion(
    source: Bitmap,
    box: PixelBox,
    mode: ImportMode,
    recognize: suspend (Bitmap) -> OcrPage,
): Selection {
    val crop = Bitmap.createBitmap(source, box.left, box.top, box.right - box.left, box.bottom - box.top)
    val texts = if (mode == ImportMode.IMAGE) emptyList() else {
        recognize(crop).blocks.map { it.lines.joinToString("\n") }.filter { it.isNotBlank() }
            .ifEmpty { throw NoImportText() }
    }
    currentCoroutineContext().ensureActive()
    return Selection(crop, texts)
}

internal fun NoteStore.insertSelection(
    context: Context,
    doc: Document,
    index: Int,
    mode: ImportMode,
    selection: Selection,
    view: Pair<Float, Float>? = null,
): Pair<Document, Int> {
    val path = if (mode == ImportMode.TEXT) null else context.withImportFile { file ->
        file.outputStream().use { check(selection.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        file.inputStream().use(::copyImage)
    }
    try {
        val items = buildList {
            if (path != null) add(kr.ocrnote.core.note.Content(path = path, ratio = selection.bitmap.width.toFloat() / selection.bitmap.height,
                pixels = selection.bitmap.width))
            selection.texts.forEach { add(kr.ocrnote.core.note.Content(it)) }
        }
        val updated = doc.copy(note = doc.note.copy(updatedAt = System.currentTimeMillis()))
        return updated.insert(index, items, view).also { save(it.first) }
    } catch (e: Exception) {
        path?.let { image(it).delete() }
        throw e
    }
}

internal sealed interface ImportStep {
    data object Sources : ImportStep
    data class Progress(val label: String, val cancelable: Boolean = true) : ImportStep
    data class Failure(val message: String) : ImportStep
    data class PickPdf(val renderer: PdfImages, val count: Int,
        val choice: kotlinx.coroutines.CompletableDeferred<Set<Int>>) : ImportStep
    data class Pages(val renderer: kr.ocrnote.scan.AndroidPages, val count: Int) : ImportStep
    class Crop(val source: Bitmap, val target: Element? = null) : ImportStep {
        var box by androidx.compose.runtime.mutableStateOf(PixelBox(0, 0, source.width, source.height))
    }
    data class Options(val crop: Crop) : ImportStep
    data class Empty(val crop: Crop) : ImportStep
}
