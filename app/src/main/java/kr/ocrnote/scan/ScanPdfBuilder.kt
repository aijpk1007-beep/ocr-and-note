package kr.ocrnote.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kr.ocrnote.core.scan.TextBox
import kr.ocrnote.core.scan.TextLayout
import kr.ocrnote.core.scan.fitImage
import java.io.File
import java.io.OutputStream

data class ScanLine(val text: String, val box: TextBox)

internal fun decodePage(file: File, limit: Int = 2400): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > limit * 2) {
        options.inSampleSize *= 2
    }
    options.inJustDecodeBounds = false
    val original = checkNotNull(BitmapFactory.decodeFile(file.path, options))
    val (width, height) = fitImage(original.width, original.height, limit)
    val resized = Bitmap.createScaledBitmap(original, width, height, true)
    if (resized !== original) original.recycle()
    return resized
}

internal fun buildScanPdf(
    context: Context,
    files: List<File>,
    output: OutputStream,
    recognize: (Int, Bitmap) -> List<ScanLine>,
) {
    require(files.isNotEmpty())
    PDFBoxResourceLoader.init(context.applicationContext)
    val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir)
    PDDocument(memory).use { document ->
        val font by lazy {
            context.assets.open("fonts/NanumGothic-Regular.ttf").use { PDType0Font.load(document, it, true) }
        }
        files.forEachIndexed { index, file ->
            val bitmap = decodePage(file)
            try {
                val layout = TextLayout(bitmap.width, bitmap.height)
                val page = PDPage(PDRectangle(layout.pageWidth, layout.pageHeight))
                document.addPage(page)
                val lines = recognize(index, bitmap)
                PDPageContentStream(document, page).use { stream ->
                    val image = JPEGFactory.createFromImage(document, bitmap, .85f)
                    stream.drawImage(image, 0f, 0f, layout.pageWidth, layout.pageHeight)
                    for (line in lines) {
                        // 글꼴에 없는 기호 하나 때문에 문서 전체가 실패하지 않게 한다.
                        val text = line.text.map { char ->
                            try {
                                font.encode(char.toString())
                                char
                            } catch (_: IllegalArgumentException) {
                                ' '
                            }
                        }.joinToString("")
                        if (text.isBlank()) continue
                        val position = layout.place(line.box, font.getStringWidth(text)) ?: continue
                        stream.beginText()
                        stream.setRenderingMode(RenderingMode.NEITHER)
                        stream.setFont(font, position.fontSize)
                        stream.setHorizontalScaling(position.horizontalPercent)
                        stream.newLineAtOffset(position.x, position.baseline)
                        stream.showText(text)
                        stream.endText()
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }
        document.save(output)
    }
}
