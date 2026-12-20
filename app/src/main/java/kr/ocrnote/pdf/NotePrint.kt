package kr.ocrnote.pdf

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import kotlinx.coroutines.*
import kr.ocrnote.data.Sheet
import java.io.File
import kotlin.math.roundToInt

internal fun printNote(context: Context, sheets: List<Sheet>, options: PdfOptions, image: (String) -> File) {
    val manager = checkNotNull(context.getSystemService(PrintManager::class.java))
    val page = sheets.first().page
    val size = PrintAttributes.MediaSize("note", "공책", (page.width * 1000 / 72).roundToInt(),
        (page.height * 1000 / 72).roundToInt())
    val attributes = PrintAttributes.Builder().setMediaSize(size).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()
    val adapter = NotePrint(context.applicationContext, sheets, options, image)
    checkNotNull(manager.print("공책", adapter, attributes))
}

private class NotePrint(val context: Context, val sheets: List<Sheet>, val options: PdfOptions,
    val image: (String) -> File) : PrintDocumentAdapter() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, signal: CancellationSignal,
        callback: LayoutResultCallback, extras: Bundle?) {
        if (signal.isCanceled) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder("공책.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(sheets.size).build()
        callback.onLayoutFinished(info, old != new)
    }

    override fun onWrite(ranges: Array<out PageRange>, destination: ParcelFileDescriptor,
        signal: CancellationSignal, callback: WriteResultCallback) {
        val requested = sheets.indices.filter { index -> ranges.any { index in it.start..it.end } }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                        writeNotePdf(context, requested.map(sheets::get), options, image, output) {
                            ensureActive()
                            if (signal.isCanceled) throw CancellationException()
                        }
                    }
                }
                if (signal.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFinished(requested.map { PageRange(it, it) }.toTypedArray())
            } catch (_: CancellationException) {
                callback.onWriteCancelled()
            } catch (_: Exception) {
                callback.onWriteFailed("공책을 인쇄할 수 없습니다.")
            } finally {
                destination.close()
            }
        }
    }

    override fun onFinish() { scope.cancel() }
}
