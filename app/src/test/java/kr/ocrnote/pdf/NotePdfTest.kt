package kr.ocrnote.pdf

import android.content.Context
import kr.ocrnote.ui.note.trace
import kr.ocrnote.ui.note.TraceCache
import kr.ocrnote.StrokeHandoff
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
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

    @Test fun filledGridAndBentArrowStayVector() {
        val a = InkPoint(20f, 20f)
        val b = InkPoint(140f, 140f)
        val grid = shapePoints(ShapeKind.GRID, a, b)
        val filled = grid.copy(figure = grid.figure!!.copy(fill = 0x690000ff))
        val curve = arrow(a, b, InkPoint(45f, 90f), ArrowHead.TRIANGLE)
        val shapes = listOf(filled, curve).mapIndexed { index, points ->
            pen.copy(id = "vector$index", tool = InkTool.SHAPE, points = points)
        }
        pdf(listOf(base.copy(strokes = shapes)), PdfOptions(paper = false)).use { doc ->
            val page = doc.getPage(0)
            assertFalse(page.resources.xObjectNames.any())
            val ops = page.contents.bufferedReader().use { it.readText() }.split(Regex("""\s+"""))
            assertEquals(2, ops.count { it == "f" })
            assertEquals(2, ops.count { it == "S" })
            assertEquals(9, ops.count { it == "m" })
            assertTrue(ops.contains("gs"))
        }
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

    @Test fun penSamples() {
        // "아" and a rising flourish. All rows replay the same position, pressure and tilt.
        val paths = listOf(
            listOf(24 to 16, 19 to 14, 13 to 16, 10 to 22, 11 to 29, 15 to 34,
                22 to 35, 28 to 31, 30 to 25, 28 to 19, 23 to 16, 19 to 16),
            listOf(40 to 7, 41 to 12, 40 to 21, 40 to 31, 39 to 40, 38 to 46),
            listOf(40 to 23, 44 to 22, 49 to 21, 54 to 21),
            listOf(65 to 31, 73 to 24, 80 to 20, 86 to 21, 91 to 24, 96 to 31,
                101 to 34, 108 to 33, 115 to 27, 123 to 17, 128 to 12)
        )
        val names = listOf("Legacy") + Nib.entries.map { it.name }
        val rows = names.flatMapIndexed { row, name ->
            paths.mapIndexed { i, path ->
                val marker = name == "HIGHLIGHT"
                val samples = path.mapIndexed { j, (x, y) ->
                    val t = j.toFloat() / path.lastIndex
                    InkPoint(x + 77f, y + row * 53f, .12f + .82f * kotlin.math.sin(t * 3.14f), 8, t)
                }
                pen.copy(id = "$row-$i", width = if (marker) 9f else 3f,
                    color = if (marker) 0xffffbe16.toInt() else 0xff173355.toInt(),
                    tool = if (marker) InkTool.HIGHLIGHTER else InkTool.PEN,
                    points = InkPoints(samples, nib = Nib.entries.getOrNull(row - 1)))
            }
        }
        fun save(bitmap: Bitmap, name: String) {
            val file = File("build/outputs/roborazzi/023-$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for (dark in listOf(false, true)) {
            val bitmap = Bitmap.createBitmap(880, 1696, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(if (dark) 0xff172134.toInt() else -1)
            canvas.scale(4f, 4f)
            val caption = android.graphics.Paint(1).apply {
                color = if (dark) -1 else 0xff173355.toInt()
                textSize = 9f
            }
            names.forEachIndexed { i, name -> canvas.drawText(name, 7f, 30f + i * 53, caption) }
            val renderer = CanvasStrokeRenderer.create()
            val matrix = android.graphics.Matrix().apply { setScale(4f, 4f) }
            for (stroke in rows) {
                val line = if (dark && stroke.tool == InkTool.PEN) stroke.copy(color = -1) else stroke
                val trace = line.trace()
                assertTrue(trace.meshes.isNotEmpty() || !trace.path.isEmpty)
                trace.draw(canvas, renderer, matrix)
            }
            save(bitmap, if (dark) "dark" else "light")
        }
        val sheet = base.copy(page = base.page.copy(width = 220f, height = 424f), strokes = rows)
        pdf(listOf(sheet), PdfOptions(paper = false)).use { doc ->
            assertFalse(doc.getPage(0).resources.xObjectNames.any())
            save(com.tom_roush.pdfbox.rendering.PDFRenderer(doc).renderImage(0, 8f), "pdf-800")
        }
        for (nib in Nib.entries) {
            val dot = pen.copy(points = InkPoints(listOf(InkPoint(3f, 4f)), nib = nib))
            // The calligraphy nib is our own outline, not an Ink mesh.
            val trace = dot.trace()
            assertFalse(nib.name, if (nib == Nib.CALLIGRAPHY) trace.path.isEmpty else trace.meshes.isEmpty())
        }
    }

    @Test fun handoffKeepsInkVisibleThroughDelayedFramesAndSubstitution() {
        for (count in 1..3) {
            val ids = List(count) { it.toString() }
            var live = true
            val drawn = mutableSetOf<String>()
            val transfer = StrokeHandoff<Any>(ids) {
                assertTrue(live)
                assertEquals(ids.toSet(), drawn)
                live = false
            }
            val stroke = Any()
            repeat(8) { frame ->
                if (frame == 2) transfer.finish(stroke)
                val id = ids.getOrNull(frame - 4) ?: ids.first()
                if (frame < 2 || frame >= 4) transfer.draw(id) {
                    assertTrue(frame >= 4)
                    assertSame(stroke, it)
                    drawn.add(id)
                }
                assertTrue(live || drawn.size == count)
            }
            assertFalse(live)
        }
    }

    @Test fun addOneToThousand() {
        val canvas = android.graphics.Canvas(Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888))
        val renderer = CanvasStrokeRenderer.create()
        val matrix = android.graphics.Matrix()
        val cache = TraceCache()
        val lines = List(1001) { i ->
            pen.copy(id = i.toString(), points = InkPoints(List(16) { j ->
                InkPoint(i % 40 * 28f + j, i / 40 * 32f + 10f + 4f * kotlin.math.sin(j * .42f), .5f, 5)
            }, nib = Nib.FOUNTAIN))
        }
        val old = lines.take(1000).map { cache.get(it).also { t -> t.draw(canvas, renderer, matrix) } }
        val start = System.nanoTime()
        val finished = lines.last().trace().meshes.single()
        val ready = System.nanoTime()
        val next = lines.map { line ->
            cache.get(line, if (line === lines.last()) finished else null).also { it.draw(canvas, renderer, matrix) }
        }
        val end = System.nanoTime()
        old.indices.forEach { assertSame(old[it], next[it]) }
        assertSame(finished, next.last().meshes.single())
        println("Ink add 1001 buildMs=${(ready-start)/1e6} drawMs=${(end-ready)/1e6}")
    }

    @Test fun denseInkSoftwareReplay() {
        val renderer = CanvasStrokeRenderer.create()
        val matrix = android.graphics.Matrix()
        val bitmap = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val start = System.nanoTime()
        val traces = List(2000) { i ->
            val samples = List(16) { j ->
                InkPoint(i % 40 * 15f + j * .8f, i / 40 * 16f + 8f + 4f * kotlin.math.sin(j * .42f),
                    .1f + .8f * j / 15, 5)
            }
            pen.copy(points = InkPoints(samples, nib = Nib.FOUNTAIN)).trace()
        }
        val buildMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(traces.none { it.meshes.isEmpty() })
        for (zoom in listOf(false, true)) {
            val times = List(25) { frame ->
                kotlin.system.measureNanoTime {
                    canvas.drawColor(-1)
                    canvas.save()
                    val scale = if (zoom) 2f + frame / 20f else 2f
                    canvas.scale(scale, scale)
                    matrix.setScale(scale, scale)
                    if (!zoom) canvas.translate(0f, -frame * 4f)
                    for (trace in traces) trace.draw(canvas, renderer, matrix)
                    canvas.restore()
                } / 1_000_000.0
            }.drop(5).sorted()
            println("Ink 2000 software replay zoom=$zoom buildMs=$buildMs medianMs=${(times[9]+times[10])/2} p95Ms=${times[18]}")
        }
    }
}
