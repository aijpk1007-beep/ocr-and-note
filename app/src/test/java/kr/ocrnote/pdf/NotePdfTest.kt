package kr.ocrnote.pdf

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import org.junit.Assert.*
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
class NotePdfTest {
    @Test fun tapeOptionAndExtendedTextbook() {
        val id = "b".repeat(64)
        val file = pdfFile(context.filesDir, id)
        file.parentFile!!.mkdirs()
        pdf(listOf(base.copy(elements = listOf(label))), PdfOptions()).use { it.save(file) }
        val extended = base.page.copy(pdfId = id, pdfPage = 0, paper = Paper.BLANK,
            width = base.page.width + 100, height = base.page.height + 200, rightMargin = 100f, bottomMargin = 200f)
        val sheet = base.copy(page = extended, strokes = listOf(pen.copy(tool = InkTool.TAPE, width = 24f, points = InkPoints(listOf(InkPoint(12f, 23f), InkPoint(120f, 23f)), 0))))
        for (include in listOf(false, true)) {
            pdf(listOf(sheet, book.sheet(1), base), PdfOptions(tape = include)).use { doc ->
                assertEquals(3, doc.numberOfPages)
                val page = doc.getPage(0)
                assertEquals(extended.width, page.mediaBox.width)
                assertEquals(extended.height, page.mediaBox.height)
                val ops = page.contents.bufferedReader().use { it.readText() }
                assertTrue(ops.contains("1 0 0 1 0 200 cm"))
                assertEquals(include, ops.contains("12 11 m\n120 11 l\n120 35 l\n12 35 l"))
                assertTrue(PDFTextStripper().getText(doc).contains("PDF"))
            }
        }
    }

    @Test fun thousandPageImportCanStopAndResumeWithSelection() {
        val id = "b".repeat(64)
        PDDocument().use { source ->
            repeat(1000) { source.addPage(com.tom_roush.pdfbox.pdmodel.PDPage()) }
            var processed = 0
            try {
                source.bookPages(id, null) {
                    processed = it
                    if (it == 150) throw kotlinx.coroutines.CancellationException()
                }
                fail("import was not cancelled")
            } catch (_: kotlinx.coroutines.CancellationException) {
                assertEquals(150, processed)
            }
            val subset = source.bookPages(id, setOf(999, 4)) {}
            assertEquals(listOf(4, 999), subset.map { it.pdfPage })
            assertEquals(1000, source.bookPages(id, null) {}.size)
        }
    }


    @Test fun selectedPagesKeepOutlineTextAndRotation() {
        val id = "a".repeat(64)
        val file = pdfFile(context.filesDir, id)
        file.parentFile!!.mkdirs()
        pdf(listOf(base, drawing, base), PdfOptions()).use { source ->
            val outline = com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
            source.documentCatalog.documentOutline = outline
            outline.addLast(com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem().apply {
                title = "시작"
                setDestination(source.getPage(1))
            })
            source.getPage(1).rotation = 90
            source.save(file)
        }
        val pages = context.openBookPdf(file).use { source ->
            val chars = source.getPage(1).characters()
            assertTrue(chars.any { it.text == "한" && it.right > it.left && it.bottom > it.top })
            source.bookPages(id, setOf(1, 2)) {}
        }
        val doc = Document(book, listOf(base, book.sheet(1))).insertPdf(0, pages)
        assertEquals(listOf(null, 1, 2, null), doc.sheets.map { it.page.pdfPage })
        assertEquals(listOf(0, 1, 2, 3), doc.sheets.map { it.page.position })
        assertEquals("시작", pages.first().outline)
        assertEquals(base.page.height, pages.first().width)
        assertEquals(base.page.width, pages.first().height)
        assertTrue(context.cacheText(pages.first()))
        assertFalse(context.cacheText(pages.last()))
        pdf(doc.sheets, PdfOptions()).use {
            assertTrue(PDFTextStripper().getText(it).replace(Regex("\\s"), "").contains("한글과PDF검색"))
        }
    }
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val book = Note(paper = Paper.GRID)
    private val base = book.sheet(0)
    private val hidden = Layer(pageId = base.page.id, position = 1, visible = false)
    private val label = Element(layerId = base.activeId, z = 1, type = BlockType.TEXT,
        x = 48f, y = 50f, w = 360f, h = 42f, text = "한글과 PDF 검색", textScale = 1.5f)
    private val pen = Stroke(layerId = base.activeId, z = 0, tool = InkTool.PEN, width = 3f, color = -123,
        points = InkPoints(listOf(InkPoint(12f,23f,.35f), InkPoint(120f,90f,.8f))))
    private val drawing = base.copy(layers = base.layers + hidden, elements = listOf(label,
        label.copy(id = "secret", layerId = hidden.id, text = "숨긴 글", y = 170f)),
        strokes = listOf(pen, pen.copy(id = "marker", tool = InkTool.HIGHLIGHTER, width = 18f),
            pen.copy(id = "shape", tool = InkTool.SHAPE,
                points = shapePoints(ShapeKind.RECTANGLE, InkPoint(30f,30f), InkPoint(130f,90f)))))

    private fun pdf(sheets: List<Sheet>, options: PdfOptions, image: (String) -> File = { error("unexpected image") }): PDDocument {
        val output = ByteArrayOutputStream()
        writeNotePdf(context, sheets, options, image, output)
        return PDDocument.load(output.toByteArray())
    }

    @Test fun styledVectorsSurviveExport() {
        val sheets = LineStyle.entries.map { style ->
            val points = InkPoints(listOf(InkPoint(0f, 20f), InkPoint(60f, 20f)), 0, style)
            base.copy(strokes = listOf(pen.copy(points = points, width = 2f)))
        }
        pdf(sheets, PdfOptions(paper = false)).use { doc ->
            LineStyle.entries.forEachIndexed { index, style ->
                val page = doc.getPage(index)
                assertFalse(page.resources.xObjectNames.any())
                val ops = page.contents.bufferedReader().use { it.readText() }.split(Regex("\\s+"))
                val paths = sheets[index].strokes.single().points.paths(2f)
                assertEquals(style.name, paths.size, ops.count { it == "m" })
                assertEquals(style.name, paths.sumOf { it.size }, ops.count { it == "l" })
                assertEquals(1, ops.count { it == "S" })
            }
        }
    }

    @Test fun vectorsTextPageSizesAndOriginalPicture() {
        val file = File.createTempFile("test", ".jpg", context.cacheDir)
        try {
            file.outputStream().use { Bitmap.createBitmap(750, 300, Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.JPEG, 93, it) }
            val second = Sheet(Page(noteId = book.id, position = 1, paper = Paper.DOT, width = 709f, height = 499f))
            val photo = Element(layerId = second.activeId, z = 0, type = BlockType.IMAGE, x = 20f, y = 40f,
                w = 125f, h = 50f, imagePath = "sample")
            pdf(listOf(drawing, second.copy(elements = listOf(photo))), PdfOptions(paper = false)) { file }.use { doc ->
                assertEquals(2, doc.numberOfPages)
                val first = doc.getPage(0)
                assertEquals(595f, first.mediaBox.width)
                assertEquals(842f, first.mediaBox.height)
                assertEquals(709f, doc.getPage(1).mediaBox.width)
                assertEquals(499f, doc.getPage(1).mediaBox.height)
                assertEquals(label.text, PDFTextStripper().getText(doc).trim())
                assertFalse(first.resources.xObjectNames.any())
                val ops = first.contents.bufferedReader().use { it.readText() }.split(Regex("\\s+"))
                assertTrue(ops.containsAll(listOf("m","l","c","f","S","Tj")))
                assertEquals(1, ops.count { it == "S" })
                val states = first.resources
                assertEquals(105/255f, states.getExtGState(states.extGStateNames.single()).nonStrokingAlphaConstant, .001f)
                val pictures = doc.getPage(1).resources
                val image = pictures.getXObject(pictures.xObjectNames.single()) as PDImageXObject
                assertEquals(750, image.width)
                assertEquals(300, image.height)
                assertArrayEquals(file.readBytes(), image.cosObject.createRawInputStream().use { it.readBytes() })
            }
        } finally { file.delete() }
    }

    @Test fun optionalHiddenLayerAndVectorPaper() {
        pdf(listOf(drawing), PdfOptions(hidden = true)).use { doc ->
            assertTrue(PDFTextStripper().getText(doc).contains("숨긴 글"))
            val ops = doc.getPage(0).contents.bufferedReader().use { it.readText() }.split(Regex("\\s+"))
            assertTrue(ops.count { it == "l" } > 40)
        }
    }

    @Test fun cancelWhileWritingFullResolutionPng() {
        val file = File.createTempFile("test", ".png", context.cacheDir)
        val before = context.cacheDir.list()!!.toSet()
        try {
            val bitmap = Bitmap.createBitmap(1800, 960, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.BLUE)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val photo = Element(layerId = base.activeId, z = 0, type = BlockType.IMAGE, x = 30f, y = 20f,
                w = 180f, h = 96f, imagePath = "sample")
            val page = base.copy(elements = listOf(photo))
            pdf(listOf(page), PdfOptions()) { file }.use { doc ->
                val resources = doc.getPage(0).resources
                val image = resources.getXObject(resources.xObjectNames.single()) as PDImageXObject
                assertEquals(1800, image.width)
                assertEquals(960, image.height)
                assertFalse(image.cosObject.getNameAsString("Filter") == "DCTDecode")
            }
            var writes = 0
            assertThrows(java.util.concurrent.CancellationException::class.java) {
                writeNotePdf(context, listOf(page), PdfOptions(), { file }, ByteArrayOutputStream()) {
                    if (it == 1 && ++writes > 1) throw java.util.concurrent.CancellationException()
                }
            }
            assertEquals(before, context.cacheDir.list()!!.toSet())
        } finally { file.delete() }
    }
}
