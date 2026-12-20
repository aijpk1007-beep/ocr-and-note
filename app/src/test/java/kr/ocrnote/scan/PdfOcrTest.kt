package kr.ocrnote.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kr.ocrnote.core.scan.TextBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfOcrTest {
    // Robolectric은 Android PdfRenderer의 네이티브 PDF 처리를 지원하지 않는다.
    private fun pages(@Suppress("UNUSED_PARAMETER") file: File, document: PDDocument): PageRenderer {
        val renderer = PDFRenderer(document)
        return PageRenderer { index ->
            renderer.renderImage(index, 2400f / document.getPage(index).cropBox.height)
        }
    }

    @Test fun recognizesTwoImages() = verify(listOf("", ""), listOf("첫째 그림", "둘째 그림"))

    @Test fun keepsPageWithTwentyCharacters() {
        val existing = "가나다라마바사아자차카타파하가나다라마바"
        verify(listOf("", existing, ""), listOf("처음", existing, "마지막"))
    }

    @Test fun stopsBeforeExportAndCleansCache() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "fixture").toFile()
        val before = context.cacheDir.list().orEmpty().filter { it.startsWith("pdf-ocr") }.toSet()
        try {
            val source = File(dir, "input.pdf")
            val output = File(dir, "output.pdf")
            for (locked in listOf(true, false)) {
                PDDocument().use { document ->
                    document.addPage(PDPage())
                    if (locked) {
                        val key = java.util.UUID.randomUUID().toString()
                        document.protect(StandardProtectionPolicy(key, key, AccessPermission()))
                    }
                    document.save(source)
                }
                val failure = runCatching {
                    ocrPdf(context, Uri.fromFile(source), Uri.fromFile(output), { _, _, _ ->
                        throw CancellationException()
                    }, ::pages) { _, _ -> throw CancellationException() }
                }.exceptionOrNull()
                assertTrue(failure?.javaClass?.name, if (locked) failure is LockedPdf else failure is CancellationException)
                assertTrue(!output.exists())
                assertEquals(before, context.cacheDir.list().orEmpty().filter { it.startsWith("pdf-ocr") }.toSet())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun verify(original: List<String>, expected: List<String>) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "fixture").toFile()
        try {
            val image = File(dir, "image.png")
            image.outputStream().use {
                val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.RED)
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                bitmap.recycle()
            }
            val source = File(dir, "input.pdf")
            val output = File(dir, "output.pdf")
            source.outputStream().use {
                buildScanPdf(context, List(original.size) { image }, it) { index, _ ->
                    listOf(ScanLine(original[index], TextBox(10, 20, 290, 35)))
                }
            }
            val requested = mutableListOf<Int>()
            var current = 0
            ocrPdf(context, Uri.fromFile(source), Uri.fromFile(output), { stage, page, total ->
                assertEquals(original.size, total)
                if (stage == PdfStage.OCR) current = page - 1
            }, ::pages) { images, uri ->
                File(checkNotNull(uri.path)).outputStream().use {
                    buildScanPdf(context, images, it) { _, bitmap ->
                        assertEquals(2400, bitmap.height)
                        assertTrue(Color.red(bitmap.getPixel(100, 100)) > 200)
                        assertTrue(Color.green(bitmap.getPixel(100, 100)) < 50)
                        requested.add(current)
                        listOf(ScanLine(expected[current], TextBox(30, 60, 360, 100)))
                    }
                }
            }
            assertEquals(original.indices.filter { original[it].isEmpty() }, requested)
            PDDocument.load(output).use { pdf ->
                assertEquals(expected.size, pdf.numberOfPages)
                expected.forEachIndexed { index, sentence ->
                    val stripper = PDFTextStripper().apply {
                        startPage = index + 1
                        endPage = index + 1
                    }
                    assertTrue(stripper.getText(pdf).contains(sentence))
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
