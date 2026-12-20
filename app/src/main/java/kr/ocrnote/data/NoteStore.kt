package kr.ocrnote.data

import kr.ocrnote.core.note.*
import android.graphics.Bitmap
import java.io.File
import java.io.InputStream
import java.util.UUID

class NoteStore(private val db: NoteDatabase, private val filesDir: File,
    private val cacheDir: File? = null, private val keep: (String) -> Boolean = { false }) {
    private val undoImages = java.util.concurrent.ConcurrentHashMap<String, File>()

    // A crop and its original share a lifetime, including undo and clipboard retention.
    private val File.original get() = File(parentFile, "$name.original")

    private fun File.deletePicture() {
        original.delete()
        delete()
    }

    private fun File.movePicture(target: File): Boolean {
        if (!renameTo(target)) return false
        if (original.exists() && !original.renameTo(target.original)) {
            check(target.renameTo(this))
            return false
        }
        return true
    }

    internal fun copyCrop(source: String, input: InputStream): String {
        val path = copyImage(input)
        val crop = image(path)
        try {
            val previous = image(source)
            (previous.original.takeIf { it.exists() } ?: previous).copyTo(crop.original)
            return path
        } catch (e: Exception) {
            crop.deletePicture()
            throw e
        }
    }

    fun clearUndoImages() {
        undoImages.values.forEach { it.deletePicture() }
        undoImages.clear()
    }

    // A cut may outlive the last database reference. Retain the original bytes
    // only while a clipboard or undo entry can restore the image.
    private fun retire(path: String) {
        val file = image(path)
        if (cacheDir != null && keep(path) && file.exists()) {
            val backup = File(cacheDir, "undo-" + UUID.randomUUID())
            if (file.movePicture(backup)) undoImages[path] = backup
        } else file.deletePicture()
    }

    private fun restoreImages(sheets: List<Sheet>) {
        if (undoImages.isEmpty()) return
        for (sheet in sheets) for (element in sheet.elements) {
            val path = element.imagePath ?: continue
            val backup = undoImages[path] ?: continue
            check(backup.movePicture(File(filesDir, path)))
            undoImages.remove(path)
        }
        for ((path, file) in undoImages) {
            if (!keep(path) && undoImages.remove(path, file)) file.deletePicture()
        }
    }

    private val dao = db.notes()
    val summaries = dao.summaries()

    internal fun readSheet(page: Page): Sheet {
        val layers = dao.layers(page.id)
        return Sheet(page, layers, layers.flatMap { dao.elements(it.id) }, layers.flatMap { dao.strokes(it.id) })
    }

    fun load(id: String): Document? = db.runInTransaction<Document?> {
        dao.note(id)?.let { note ->
            // A fixed number of queries even for textbooks with thousands of empty layers.
            val layers = dao.bookLayers(id).groupBy { it.pageId }
            val elements = dao.bookElements(id).groupBy { it.layerId }
            val strokes = dao.bookStrokes(id).groupBy { it.layerId }
            Document(note, dao.pages(id).map { page ->
                val stack = layers.getValue(page.id)
                Sheet(page, stack, stack.flatMap { elements[it.id].orEmpty() },
                    stack.flatMap { strokes[it.id].orEmpty() })
            })
        }
    }

    fun firstSheet(id: String): Sheet? = db.runInTransaction<Sheet?> {
        dao.firstPage(id)?.let(::readSheet)
    }

    fun update(note: Note) = replace(note.id) { dao.update(note) }

    fun copyCover(bitmap: Bitmap): String {
        val path = "note-images/${UUID.randomUUID()}"
        val file = image(path)
        file.parentFile?.mkdirs()
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            return "photo:$path"
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun copyImage(input: InputStream): String {
        val path = "note-images/${UUID.randomUUID()}"
        val file = image(path)
        file.parentFile?.mkdirs()
        try {
            file.outputStream().use { input.copyTo(it) }
            return path
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun image(path: String): File {
        require(path.startsWith("note-images/") && path.substringAfter('/') == File(path).name)
        require(File(path).name !in listOf(".", "..", ""))
        return undoImages[path] ?: File(filesDir, path)
    }

    fun save(document: Document, discardEmpty: Boolean = false, previous: Document? = null) {
        restoreImages(document.sheets)
        val note = document.note
        val sheets = document.sheets.map { sheet ->
            val kept = sheet.elements.filter { it.link != null || it.type == BlockType.IMAGE || it.text.isNotEmpty() }
            sheet.copy(elements = kept)
        }
        val empty = sheets.all { sheet ->
            sheet.page.pdfId == null && sheet.page.bookmark == null && sheet.strokes.isEmpty() &&
                sheet.elements.all { it.link == null && it.type == BlockType.TEXT && it.text.isBlank() }
        }
        if (discardEmpty && note.title.isBlank() && empty && !dao.isMember(note.id)) return delete(note.id)
        // During handwriting only the affected rows need compression and SQLite writes.
        if (previous != null && previous.note.id == note.id && previous.sheets.size == sheets.size &&
            dao.firstPage(note.id) != null &&
            sheets.indices.all { i ->
                val old = previous.sheets[i]
                val new = document.sheets[i]
                old.page == new.page && old.layers == new.layers && old.elements == new.elements
            }) {
            db.runInTransaction {
                dao.put(note)
                for ((i, sheet) in sheets.withIndex()) {
                    val before = previous.sheets[i].strokes
                    if (before === sheet.strokes) continue
                    val old = before.associateBy { it.id }
                    val next = sheet.strokes.associateBy { it.id }
                    before.filter { next[it.id] != it }.forEach { dao.deleteStroke(it.id) }
                    dao.insertStrokes(sheet.strokes.filter { old[it.id] != it })
                }
            }
            return
        }
        replace(note.id) {
            dao.put(note)
            dao.clear(note.id)
            dao.insertPages(sheets.map { it.page })
            dao.insertLayers(sheets.flatMap { it.layers })
            dao.insertStrokes(sheets.flatMap { it.strokes })
            dao.insert(sheets.flatMap { it.elements })
        }
    }

    fun discardUnusedPdf(id: String) {
        if (!dao.referencesPdf(id)) {
            pdfFile(filesDir, id).delete()
            File(filesDir, "pdfs/$id").deleteRecursively()
        }
    }

    fun delete(id: String) = replace(id) { dao.delete(id) }

    private fun replace(id: String, write: () -> Unit) {
        val sources = mutableListOf<String>()
        val removed = db.runInTransaction<List<String>> {
            sources += dao.sources(id)
            val cover = dao.note(id)?.cover?.takeIf { it.startsWith("photo:") }?.removePrefix("photo:")
            val old = (dao.paths(id) + listOfNotNull(cover)).distinct()
            write()
            old.filterNot { dao.used(it) || dao.coverUsed(it) }
        }
        sources.forEach(::discardUnusedPdf)
        removed.forEach(::retire)
    }
}

data class Sheet(
    val page: Page,
    val layers: List<Layer> = listOf(Layer(pageId = page.id)),
    val elements: List<Element> = emptyList(),
    val strokes: List<Stroke> = emptyList(),
    val activeId: String = layers.last().id,
) {
    constructor(page: Page, layer: Layer, elements: List<Element>) : this(page, listOf(layer), elements)

    val layer get() = layers.first { it.id == activeId }

    fun nextZ(id: String = activeId) = maxOf(
        elements.filter { it.layerId == id }.maxOfOrNull { it.z } ?: -1,
        strokes.filter { it.layerId == id }.maxOfOrNull { it.z } ?: -1,
    ) + 1

    fun reindex(order: List<Layer>, active: String = activeId) =
        copy(layers = order.mapIndexed { i, l -> l.copy(position = i) }, activeId = active)

    fun removeLayer(id: String, merge: Boolean): Sheet {
        val i = layers.indexOfFirst { it.id == id }
        if (layers.size <= 1 || i < 0 || (merge && i == 0)) return this
        val target = layers[if (i == 0) 1 else i - 1]
        val offset = nextZ(target.id)
        val kept = layers.filterNot { it.id == id }
        return reindex(kept, if (activeId == id) target.id else activeId).copy(
            elements = elements.mapNotNull {
                if (it.layerId != id) it else if (merge) it.copy(layerId = target.id, z = offset + it.z) else null
            },
            strokes = strokes.mapNotNull {
                if (it.layerId != id) it else if (merge) it.copy(layerId = target.id, z = offset + it.z) else null
            },
        )
    }
}

fun Note.sheet(position: Int) = Sheet(Page(noteId = id, position = position, paper = paper))

data class Document(val note: Note, val sheets: List<Sheet> = listOf(note.sheet(0))) {
    fun newSheet(position: Int): Sheet {
        val first = sheets.first().page
        return Sheet(Page(noteId = note.id, position = position, paper = note.paper,
            width = first.width, height = first.height))
    }

    fun insert(index: Int, items: List<Content>): Pair<Document, Int> {
        val result = sheets.toMutableList()
        val current = sheets[index]
        require(current.layer.visible)
        val initial = layoutPaper(items)
        val existing = current.elements.filter { it.layerId == current.activeId }
        val top = if (existing.isEmpty()) MARGIN else {
            val last = initial.lastOrNull { it.page == 0 }
            val needed = if (last == null) LINE else last.y + last.h - MARGIN
            availableTop(existing.map { PaperBox(it.x, it.y, it.w, it.h) }, needed)
        }
        val page = current.page
        val parts = if (page.width == PAGE_WIDTH && page.height == PAGE_HEIGHT) {
            if (top == MARGIN) initial else layoutPaper(items, top)
        } else {
            // 기본 배치의 각 요소를 실제 쪽 안쪽에 맞추고 공간이 없으면 새 쪽에 넣는다.
            var offset = 0
            val boxes = existing.map { PaperBox(it.x, it.y, it.w, it.h) }.toMutableList()
            initial.map { part ->
                val text = part.content.text.takeIf { part.content.path == null }
                val box = PaperBox(MARGIN, MARGIN, part.w, part.h)
                    .resize(0f, text, page.width - MARGIN, page.height - MARGIN)
                var y = availableTop(boxes, box.h)
                if (boxes.isNotEmpty() && y + box.h > page.height - MARGIN) {
                    offset++
                    boxes.clear()
                    y = MARGIN
                }
                boxes.add(box.copy(y = y))
                part.copy(page = offset, y = y, w = box.w, h = box.h)
            }
        }
        for ((offset, group) in parts.groupBy { it.page }) {
            val target = index + offset
            if (offset > 0) result.add(target, newSheet(target))
            val sheet = result[target]
            val z = sheet.nextZ()
            val added = group.mapIndexed { i, part ->
                val path = part.content.path
                Element(layerId = sheet.layer.id, z = z + i,
                    type = if (path == null) BlockType.TEXT else BlockType.IMAGE,
                    x = MARGIN, y = part.y, w = part.w, h = part.h,
                    text = part.content.text, imagePath = path)
            }
            result[target] = sheet.copy(elements = sheet.elements + added)
        }
        return copy(sheets = result.mapIndexed { i, sheet ->
            sheet.copy(page = sheet.page.copy(position = i))
        }) to (index + (parts.firstOrNull()?.page ?: 0))
    }
}

fun imageRatio(file: File): Float {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { file.inputStream().use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) } }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return 4f / 3
    return if (imageOrientation(file) in 5..8) bounds.outHeight.toFloat() / bounds.outWidth
        else bounds.outWidth.toFloat() / bounds.outHeight
}

internal fun imageOrientation(file: File): Int = runCatching {
    file.inputStream().use {
        android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
    }
}.getOrDefault(1)

fun pdfFile(root: File, id: String): File {
    require(id.matches(Regex("[a-f0-9]{64}")))
    return File(root, "pdfs/$id.pdf")
}

fun Document.insertPdf(after: Int, pages: List<Page>): Document {
    val added = pages.map { Sheet(it.copy(noteId = note.id)) }
    val all = sheets.take(after + 1) + added + sheets.drop(after + 1)
    return copy(sheets = all.mapIndexed { i, s ->
        if (s.page.position == i) s else s.copy(page = s.page.copy(position = i))
    })
}
