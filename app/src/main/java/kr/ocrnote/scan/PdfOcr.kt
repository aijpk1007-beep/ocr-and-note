package kr.ocrnote.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.StringWriter
import java.nio.file.Files
import kotlin.math.roundToInt

internal class LockedPdf : Exception()

internal enum class PdfStage { CHECK, OCR, SAVE }

internal suspend fun pdfOutputName(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "스캔"
    name.substringBeforeLast('.').ifBlank { "스캔" } + "_ocr.pdf"
}

internal fun interface PageRenderer : AutoCloseable {
    fun render(index: Int): Bitmap
    override fun close() {}
}

internal class AndroidPages(input: File) : PageRenderer {
    private val renderer = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).let { fd ->
        try {
            PdfRenderer(fd) // 성공하면 PdfRenderer가 fd 소유권을 갖는다.
        } catch (e: Exception) {
            fd.close()
            throw e
        }
    }

    @Synchronized override fun close() = renderer.close()
    val count get() = renderer.pageCount

    override fun render(index: Int): Bitmap = render(index, 2400)

    @Synchronized fun render(index: Int, longEdge: Int): Bitmap = renderer.openPage(index).use { page ->
        val scale = longEdge.toDouble() / maxOf(page.width, page.height)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).roundToInt().coerceAtLeast(1),
            (page.height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        try {
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            bitmap
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }
}

internal suspend fun ocrPdf(
    context: Context,
    source: Uri,
    destination: Uri,
    progress: (PdfStage, Int, Int) -> Unit,
    openPages: (File, PDDocument) -> PageRenderer = { file, _ -> AndroidPages(file) },
    downloading: () -> Unit = {},
    export: suspend (List<File>, Uri) -> Unit = { files, uri -> saveScan(context, files, uri, downloading) {} },
) = withContext(Dispatchers.IO) {
    require(source != destination)
    PDFBoxResourceLoader.init(context.applicationContext)
    val dir = Files.createTempDirectory(context.cacheDir.toPath(), "pdf-ocr").toFile()
    try {
        val input = File(dir, "source.pdf")
        checkNotNull(context.contentResolver.openInputStream(source)).use { stream ->
            input.outputStream().use { out ->
                val buffer = ByteArray(65536)
                while (true) {
                    ensureActive()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                }
            }
        }
        val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(dir)
        PDDocument.load(input, memory).use { original ->
            if (original.isEncrypted) throw LockedPdf()
            val total = original.numberOfPages
            require(total > 0)
            val keep = BooleanArray(total)
            val text = StringWriter()
            // 한 번만 순회하고 쪽마다 추출한 문자열을 비운다.
            object : PDFTextStripper() {
                override fun processPage(page: PDPage) {
                    ensureActive()
                    progress(PdfStage.CHECK, currentPageNo, total)
                    super.processPage(page)
                    keep[currentPageNo - 1] = text.buffer.count { !it.isWhitespace() } >= 20
                    text.buffer.setLength(0)
                }
            }.writeText(original, text)

            val indices = keep.indices.filterNot { keep[it] }
            val scanned = File(dir, "scanned.pdf")
            if (indices.isNotEmpty()) {
                openPages(input, original).use { renderer ->
                    // saveScan은 각 파일을 순서대로 디코딩하므로 같은 캐시 경로를 재사용한다.
                    val images = object : AbstractList<File>() {
                        override val size = indices.size
                        override fun get(index: Int): File {
                            ensureActive()
                            val page = indices[index]
                            progress(PdfStage.OCR, page + 1, total)
                            val bitmap = renderer.render(page)
                            try {
                                val file = File(dir, "page.png")
                                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                                return file
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                    export(images, Uri.fromFile(scanned))
                }
            }
            ensureActive()
            val converted = if (indices.isEmpty()) null else PDDocument.load(scanned, memory)
            converted.use {
                PDDocument(memory).use { result ->
                    var next = 0
                    for (index in keep.indices) {
                        ensureActive()
                        progress(PdfStage.SAVE, index + 1, total)
                        val page = if (keep[index]) original.getPage(index) else checkNotNull(it).getPage(next++)
                        // importPage는 상위 노드에서 상속한 리소스를 자동 복사하지 않는다.
                        result.importPage(page).resources = page.resources
                    }
                    checkNotNull(context.contentResolver.openOutputStream(destination)).use { out ->
                        result.save(out)
                    }
                }
            }
        }
    } catch (_: InvalidPasswordException) {
        throw LockedPdf()
    } finally {
        dir.deleteRecursively()
    }
}
