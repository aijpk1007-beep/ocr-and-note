package kr.ocrnote.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.*
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*

internal fun Context.openBookPdf(file: File): PDDocument {
    PDFBoxResourceLoader.init(applicationContext)
    return PDDocument.load(file, MemoryUsageSetting.setupMixed(8L shl 20).setTempDir(cacheDir))
}

internal suspend fun Context.stagePdf(uri: Uri, temp: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    checkNotNull(contentResolver.openInputStream(uri)).use { input ->
        temp.outputStream().use { out ->
            val bytes = ByteArray(65536)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(bytes)
                if (n < 0) break
                digest.update(bytes, 0, n)
                out.write(bytes, 0, n)
            }
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun PDDocument.bookPages(id: String, selected: Set<Int>?, progress: (Int) -> Unit): List<Page> {
    val titles = mutableMapOf<COSDictionary, MutableList<String>>()
    val seen = hashSetOf<COSDictionary>()
    fun visit(node: PDOutlineNode, depth: Int) {
        if (depth > 64) return
        var item = node.firstChild
        while (item != null && seen.add(item.cosObject)) {
            progress(0)
            val entry = item
            val dest = runCatching { entry.findDestinationPage(this) }.getOrNull()
            if (dest != null) entry.title?.let { titles.getOrPut(dest.cosObject) { mutableListOf() }.add(it) }
            visit(entry, depth + 1)
            item = entry.nextSibling
        }
    }
    documentCatalog.documentOutline?.let { visit(it, 0) }
    return pages.withIndex().mapNotNull { (index, src) ->
        progress(index + 1)
        if (selected != null && index !in selected) return@mapNotNull null
        val r = src.cropBox
        require(r.width > 0 && r.height > 0)
        val swap = src.rotation % 180 != 0
        Page(noteId = "", position = index, paper = Paper.BLANK,
            width = if (swap) r.height else r.width, height = if (swap) r.width else r.height,
            pdfId = id, pdfPage = index, outline = titles[src.cosObject]?.joinToString("\n"))
    }.also { require(it.isNotEmpty()) }
}

// Strip only the requested page. A separate dictionary keeps its parent tree intact.
internal fun PDPage.characters(): List<PdfBox> {
    val result = mutableListOf<PdfBox>()
    val crop = cropBox
    PDDocument().use { single ->
        single.addPage(PDPage(COSDictionary(cosObject)).also {
            it.resources = resources
            it.mediaBox = mediaBox
            it.cropBox = crop
            it.rotation = 0
        })
        object : PDFTextStripper() {
            override fun processTextPosition(t: TextPosition) {
                result.add(pdfCell(t.unicode ?: return, t.x, t.y, t.width, t.height, t.yScale))
            }
        }.getText(single)
    }
    return result
}

internal fun Context.cacheText(page: Page): Boolean {
    val id = checkNotNull(page.pdfId)
    val index = checkNotNull(page.pdfPage)
    val target = File(filesDir, "pdfs/$id/$index.v2.boxes")
    if (target.exists()) return target.length() > 0
    openBookPdf(pdfFile(filesDir, id)).use { pdf ->
        val source = pdf.getPage(index)
        val crop = source.cropBox
        val chars = source.characters()
        val lines = pdfLines(chars)
        // A book can be deleted while PDFBox is reading the page.
        if (!pdfFile(filesDir, id).exists()) return false
        target.parentFile!!.mkdirs()
        val temp = File.createTempFile("boxes", null, target.parentFile)
        try {
            java.io.DataOutputStream(temp.outputStream().buffered()).use { out ->
                fun box(value: PdfBox) {
                    val b = value.rotate(source.rotation, crop.width, crop.height)
                    val bytes = b.text.toByteArray()
                    out.writeInt(bytes.size)
                    out.write(bytes)
                    for (v in listOf(b.left, b.top, b.right, b.bottom)) out.writeFloat(v)
                }
                if (lines.isNotEmpty()) {
                    out.writeInt(chars.size)
                    chars.forEach(::box)
                    out.writeInt(lines.size)
                    lines.forEach { line ->
                        box(line.bounds)
                        out.writeInt(line.words.size)
                        line.words.forEach(::box)
                    }
                }
            }
            check(temp.renameTo(target))
        } finally {
            temp.delete()
        }
        return lines.isNotEmpty()
    }
}

internal fun Context.cachedRows(page: Page): List<List<PdfBox>> =
    readCachedRows(File(filesDir, "pdfs/${page.pdfId}/${page.pdfPage}.v2.boxes"))

internal fun readCachedRows(file: File): List<List<PdfBox>> =
    java.io.DataInputStream(file.inputStream().buffered()).use { input ->
        pdfRows(List(input.readInt()) {
            val text = ByteArray(input.readInt()).also { input.readFully(it) }.decodeToString()
            PdfBox(text, input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat())
        }.flatMap { it.cells() })
    }
