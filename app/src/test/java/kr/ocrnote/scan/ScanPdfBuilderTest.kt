package kr.ocrnote.scan

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kr.ocrnote.core.scan.TextBox
import kr.ocrnote.ui.scan.ScanModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScanPdfBuilderTest {
    @Test fun restoresEditedScanBeforeActivityResult() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val directory = File(app.cacheDir, "scan-pages").apply { mkdirs() }
        val files = List(3) { File.createTempFile("page", ".jpg", directory) }
        val state = SavedStateHandle(mapOf("pages" to files.mapTo(arrayListOf()) { it.name }))
        val original = ScanModel(app, state)
        original.rename("문서 1")
        original.move(2, 0)
        original.remove(files[1])

        val snapshot = state.keys().associateWith { state.get<Any>(it) }
        val restoredState = SavedStateHandle(snapshot)
        val restored = ScanModel(app, restoredState)
        assertEquals("문서 1", restored.name)
        assertEquals(listOf(files[2], files[0]), restored.pages)
        assertTrue(restored.pages.all { it.isFile })
        assertTrue(!files[1].exists())

        restored.clear()
        assertTrue(!directory.exists())
        assertTrue(restoredState.keys().isEmpty())
    }

    @Test fun koreanTextSurvivesTwoPageExport() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sentences = listOf("첫 번째 문장입니다.", "두 번째 페이지입니다.")
        val files = sentences.indices.map { index ->
            File.createTempFile("page", ".jpg", context.cacheDir).also { file ->
                file.outputStream().use {
                    Bitmap.createBitmap(600, 800 + index, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.JPEG, 90, it)
                }
            }
        }
        try {
            val output = ByteArrayOutputStream()
            buildScanPdf(context, files, output) { index, bitmap ->
                assertEquals(800 + index, bitmap.height)
                listOf(ScanLine(sentences[index], TextBox(30, 60, 360, 90)))
            }
            PDDocument.load(output.toByteArray()).use { pdf ->
                assertEquals(2, pdf.numberOfPages)
                sentences.forEachIndexed { index, sentence ->
                    val stripper = PDFTextStripper().apply {
                        startPage = index + 1
                        endPage = index + 1
                    }
                    assertTrue(stripper.getText(pdf).contains(sentence))
                }
            }
        } finally {
            files.forEach { it.delete() }
        }
    }
}
