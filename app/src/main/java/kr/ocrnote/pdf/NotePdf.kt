package kr.ocrnote.pdf

import android.content.Context
import kr.ocrnote.outlines
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.ui.PaperColors
import java.io.File
import java.io.OutputStream
import kotlin.math.hypot

internal data class PdfOptions(val hidden: Boolean = false, val paper: Boolean = true, val tape: Boolean = true)

internal fun writeNotePdf(context: Context, sheets: List<Sheet>, options: PdfOptions,
    image: (String) -> File, output: OutputStream, checkpoint: (Int) -> Unit = {}) {
    require(sheets.isNotEmpty())
    PDFBoxResourceLoader.init(context.applicationContext)
    PDDocument(MemoryUsageSetting.setupMixed(12L * 1024 * 1024).setTempDir(context.cacheDir)).use { pdf ->
        val fonts = mutableMapOf<Face, PDType0Font>()
        fun font(face: Face) = fonts.getOrPut(face) {
            context.assets.open(face.asset).use { PDType0Font.load(pdf, it) }
        }
        val alpha = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = 105 / 255f
            strokingAlphaConstant = 105 / 255f
        }
        val pencil = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = 155 / 255f
            strokingAlphaConstant = 155 / 255f
        }
        val importer = com.tom_roush.pdfbox.multipdf.LayerUtility(pdf)
        var source: PDDocument? = null
        var last: String? = null
        try {
            for ((index, sheet) in sheets.withIndex()) {
                checkpoint(index)
                val page = sheet.page
                val target = PDPage(PDRectangle(page.width, page.height))
                pdf.addPage(target)
                PDPageContentStream(pdf, target).use { stream ->
                    with(stream) {
                        page.pdfId?.let { id ->
                            if (id != last) {
                                source?.close()
                                source = context.openBookPdf(pdfFile(context.filesDir, id))
                                last = id
                            }
                            saveGraphicsState()
                            transform(Matrix(1f, 0f, 0f, 1f, 0f, page.bottomMargin))
                            background(checkNotNull(source), checkNotNull(page.pdfPage), importer)
                            restoreGraphicsState()
                        }
                        // Match the editor's top-left origin. Flip text and pictures back locally.
                        transform(Matrix(1f, 0f, 0f, -1f, 0f, page.height))
                        setLineCapStyle(1)
                        setLineJoinStyle(1)
                        if (options.paper) ruling(page) { font(Face.GOTHIC) }
                        fun draw(stroke: Stroke) {
                            checkpoint(index)
                            ink(stroke, alpha, pencil) { checkpoint(index) }
                        }
                        for (layer in sheet.layers) {
                            if (!layer.visible && !options.hidden) continue
                            for (group in sheet.drawGroups(layer.id)) {
                                group.markers.forEach(::draw)
                                var cursor = 0
                                for (item in group.texts) {
                                    while (cursor < group.pens.size && group.pens[cursor].z < item.z) draw(group.pens[cursor++])
                                    if (item.text.isNotEmpty() || item.formatting != null) textBox(item, ::font)
                                }
                                while (cursor < group.pens.size) draw(group.pens[cursor++])
                                group.picture?.let {
                                    checkpoint(index)
                                    picture(pdf, it, image(checkNotNull(it.imagePath)))
                                }
                            }
                        }
                        if (options.tape) sheet.tapes(options.hidden).forEach(::draw)
                    }
                }
            }
        } finally { source?.close() }
        checkpoint(sheets.size)
        // PDFBox serializes embedded images after the last page is drawn.
        // Keep cancellation responsive while copying those bytes to SAF or print.
        val checked = object : OutputStream() {
            override fun write(b: Int) = output.write(b)
            override fun write(bytes: ByteArray, off: Int, len: Int) {
                checkpoint(sheets.size)
                output.write(bytes, off, len)
            }
            override fun flush() = output.flush()
        }
        pdf.save(checked.buffered(64 * 1024))
    }
}

private fun PDPageContentStream.color(argb: Int) {
    val r = Color.red(argb) / 255f
    val g = Color.green(argb) / 255f
    val b = Color.blue(argb) / 255f
    setStrokingColor(r, g, b)
    setNonStrokingColor(r, g, b)
}

private fun PDPageContentStream.setRuling(page: Page, spec: PageSpec, font: () -> PDType0Font) {
    val face = font()
    PaperSets.draw(spec, page.width, page.height, PaperSets.Pen(
        line = { x, y, r, b, width, argb ->
            color(argb)
            setLineWidth(width)
            moveTo(x, y)
            lineTo(r, b)
            stroke()
        },
        fill = { x, y, w, h, argb ->
            color(argb)
            addRect(x, y, w, h)
            fill()
        },
        text = { text, x, y, size, argb, align ->
            val width = runCatching { face.getStringWidth(text) / 1000f * size }.getOrDefault(0f)
            color(argb)
            beginText()
            setFont(face, size)
            setTextMatrix(Matrix(1f, 0f, 0f, -1f, x - width * (align and 3) / 2, y))
            runCatching { showText(text) }
            endText()
        }))
}

private fun PDPageContentStream.ruling(page: Page, font: () -> PDType0Font) {
    if (page.pdfId == null && page.paperColor != -1) {
        color(page.paperColor)
        addRect(0f, 0f, page.width, page.height)
        fill()
    }
    if (page.paper == Paper.BLANK) return
    page.spec?.takeIf { page.paper == Paper.SET }?.let { return setRuling(page, it, font) }
    color(if (page.paperColor == Color.BLACK) Color.GRAY else PaperColors.rule.toArgb())
    setLineWidth(when (page.paper) { Paper.DOT -> 2.8f; Paper.BOLD -> 1.8f; else -> .6f })
    page.paper.draw(page.width, page.height) { x, y, right, bottom ->
        moveTo(x, y)
        lineTo(right, bottom)
    }
    stroke()
}

private fun PDPageContentStream.ink(line: Stroke, alpha: PDExtendedGraphicsState,
    pencil: PDExtendedGraphicsState, check: () -> Unit) {
    if (line.points.samples.isEmpty()) return
    saveGraphicsState()
    line.points.interior(line.color)?.let { (polygon, argb) ->
        saveGraphicsState()
        color(argb)
        if (Color.alpha(argb) != 255) setGraphicsStateParameters(PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = Color.alpha(argb) / 255f
        })
        polygon.forEachIndexed { i, p -> if (i == 0) moveTo(p.x,p.y) else lineTo(p.x,p.y) }
        closePath()
        fill()
        restoreGraphicsState()
    }
    color(line.color)
    val marker = line.tool == InkTool.HIGHLIGHTER
    if (marker) setGraphicsStateParameters(alpha)
    val sensitivity = line.points.sensitivity
    val paths by lazy { line.points.paths(line.width) }
    val samples = line.points.samples
    if (line.tool != InkTool.TAPE && line.points.nib != null) {
        if (line.points.nib == Nib.PENCIL) setGraphicsStateParameters(pencil)
        var vertex = 0
        line.outlines(::moveTo, { x, y ->
            if (vertex++ % 256 == 0) check()
            lineTo(x, y)
        }, ::closePath)
        fill()
    } else if (line.tool == InkTool.TAPE || (line.points.band && line.points.style == LineStyle.SOLID)) {
        val outline = if (line.tool == InkTool.TAPE) line.points.tapeOutline(line.width) else line.points.bandOutline(line.width)
        outline.forEachIndexed { i, p ->
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        closePath()
        fill()
    } else if (sensitivity == 0 || samples.all { it.pressure == samples.first().pressure }) {
        setLineWidth(pressureWidth(line.width, samples.first().pressure, sensitivity))
        for (pts in paths) {
            moveTo(pts.first().x, pts.first().y)
            for ((i, p) in pts.withIndex()) {
                if (i % 256 == 0) check()
                lineTo(p.x, p.y)
            }
        }
        stroke()
    } else {
        // Use one nonzero fill so overlapping round caps don't darken a marker.
        for (pts in paths) for (i in pts.indices) {
            if (i % 256 == 0) check()
            val a = pts[maxOf(0, i - 1)]
            val b = pts[i]
            val r = segmentWidth(line.width, sensitivity, a, b) / 2
            val len = hypot(b.x - a.x, b.y - a.y)
            val x = if (len == 0f) r else (b.x - a.x) * r / len
            val y = if (len == 0f) 0f else (b.y - a.y) * r / len
            moveTo(a.x + y, a.y - x)
            lineTo(b.x + y, b.y - x)
            cap(b, x, y)
            lineTo(a.x - y, a.y + x)
            cap(a, -x, -y)
            closePath()
        }
        fill()
    }
    restoreGraphicsState()
}

private fun PDPageContentStream.cap(p: InkPoint, x: Float, y: Float) {
    val k = .55228475f
    curveTo(p.x + y + k*x, p.y - x + k*y, p.x + x + k*y, p.y + y - k*x, p.x + x, p.y + y)
    curveTo(p.x + x - k*y, p.y + y + k*x, p.x - y + k*x, p.y + x + k*y, p.x - y, p.y + x)
}

private class TextPart(val style: Letter, val font: PDType0Font) {
    val text = StringBuilder()
    var width = 0f
}

private fun PDPageContentStream.textBox(e: Element, font: (Face) -> PDType0Font) {
    val format = Formatting.read(e.formatting, e.text.length)
    saveGraphicsState()
    format.fill?.let {
        color(it)
        addRect(e.x, e.y, e.w, e.h)
        fill()
    }
    format.border?.let {
        color(it)
        setLineWidth(1f)
        addRect(e.x, e.y, e.w, e.h)
        stroke()
    }
    var top = e.y
    format.paragraphs(e.text) { start, end, paragraph, height ->
        val line = mutableListOf<TextPart>()
        var width = 0f
        val step = height * e.textScale
        fun flush() {
            var x = e.x + (e.w - width) * paragraph.align / 2
            val baseline = top + step / 2 + (line.maxOfOrNull { it.style.size } ?: 20) * .35f * e.textScale
            for (part in line) {
                part.style.highlight?.let {
                    color(it)
                    addRect(x, top, part.width, step)
                    fill()
                }
                x += part.width
            }
            x -= width
            for (part in line) {
                val style = part.style
                val size = style.size * e.textScale
                color(style.ink ?: PaperColors.ink.toArgb())
                setLineWidth(size * .035f)
                beginText()
                setFont(part.font, size)
                setRenderingMode(if (style.bold) RenderingMode.FILL_STROKE else RenderingMode.FILL)
                setTextMatrix(Matrix(1f, 0f, if (style.italic) .2f else 0f, -1f, x, baseline))
                showText(part.text.toString())
                endText()
                fun rule(y: Float) {
                    moveTo(x, y)
                    lineTo(x + part.width, y)
                    stroke()
                }
                if (style.underline) rule(baseline + size * .12f)
                if (style.strike) rule(baseline - size * .32f)
                x += part.width
            }
            line.clear()
            width = 0f
            top += step
        }
        var i = start
        while (i < end) {
            val style = format.at(i)
            val cp = e.text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 10 || cp == 13) continue
            var face = font(style.face)
            var glyph = if (cp == 9) "    " else String(Character.toChars(cp))
            val units = try {
                face.getStringWidth(glyph)
            } catch (_: IllegalArgumentException) {
                face = font(Face.GOTHIC)
                try { face.getStringWidth(glyph) } catch (_: IllegalArgumentException) {
                    glyph = "□"
                    face.getStringWidth(glyph)
                }
            }
            val advance = units * style.size * e.textScale / 1000
            if (width + advance > e.w + .001f && line.isNotEmpty()) flush()
            val part = line.lastOrNull()?.takeIf { it.style == style && it.font == face }
                ?: TextPart(style, face).also { line.add(it) }
            part.text.append(glyph)
            part.width += advance
            width += advance
        }
        flush()
    }
    restoreGraphicsState()
}

private fun PDPageContentStream.picture(pdf: PDDocument, e: Element, file: File) {
    val jpeg = file.inputStream().use { it.read() == 255 && it.read() == 216 }
    val obj = if (jpeg) file.inputStream().use { JPEGFactory.createFromStream(pdf, it) }
    else {
        val bitmap = checkNotNull(file.inputStream().use { BitmapFactory.decodeStream(it) })
        try { LosslessFactory.createFromImage(pdf, bitmap) } finally { bitmap.recycle() }
    }
    check(obj.width > 0 && obj.height > 0)
    val orientation = imageOrientation(file)
    val w = e.w
    val h = e.h
    val x = e.x
    val y = e.y
    val matrix = when (orientation) {
        2 -> Matrix(-w, 0f, 0f, -h, x + w, y + h)
        3 -> Matrix(-w, 0f, 0f, h, x + w, y)
        4 -> Matrix(w, 0f, 0f, h, x, y)
        5 -> Matrix(0f, h, -w, 0f, x + w, y)
        6 -> Matrix(0f, h, w, 0f, x, y)
        7 -> Matrix(0f, -h, w, 0f, x, y + h)
        8 -> Matrix(0f, -h, -w, 0f, x + w, y + h)
        else -> Matrix(w, 0f, 0f, -h, x, y + h)
    }
    drawImage(obj, matrix)
}

// LayerUtility copies fonts and streams. Set the crop and rotation explicitly
// so a landscape page uses the same point coordinates as the editor.
private fun PDPageContentStream.background(source: PDDocument, index: Int,
    importer: com.tom_roush.pdfbox.multipdf.LayerUtility) {
    val page = source.getPage(index)
    val form = importer.importPageAsForm(source, page)
    form.cosObject.removeItem(com.tom_roush.pdfbox.cos.COSName.MATRIX)
    val r = page.cropBox
    saveGraphicsState()
    transform(when (page.rotation) {
        90 -> Matrix(0f,-1f,1f,0f,-r.lowerLeftY,r.upperRightX)
        180 -> Matrix(-1f,0f,0f,-1f,r.upperRightX,r.upperRightY)
        270 -> Matrix(0f,1f,-1f,0f,r.upperRightY,-r.lowerLeftX)
        else -> Matrix(1f,0f,0f,1f,-r.lowerLeftX,-r.lowerLeftY)
    })
    drawForm(form)
    restoreGraphicsState()
}
