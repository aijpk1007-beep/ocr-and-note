package kr.ocrnote.data

import kr.ocrnote.core.note.*
import android.graphics.Bitmap
import java.io.File
import java.io.InputStream
import java.util.UUID

class NoteStore(private val db: NoteDatabase, private val filesDir: File) {
    private val dao = db.notes()
    val summaries = dao.summaries()

    fun load(id: String): Document? = db.runInTransaction<Document?> {
        dao.note(id)?.let { note ->
            Document(note, dao.pages(id).map { page ->
                val layer = dao.layers(page.id).single()
                Sheet(page, layer, dao.elements(layer.id))
            })
        }
    }

    fun firstSheet(id: String): Sheet? = db.runInTransaction<Sheet?> {
        dao.firstPage(id)?.let { page ->
            val layer = dao.layers(page.id).single()
            Sheet(page, layer, dao.elements(layer.id))
        }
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
        return File(filesDir, path)
    }

    fun save(document: Document, discardEmpty: Boolean = false) {
        val note = document.note
        val sheets = document.sheets.map { sheet ->
            val kept = sheet.elements.filter { it.type == BlockType.IMAGE || it.text.isNotEmpty() }
            sheet.copy(elements = kept.mapIndexed { z, element -> element.copy(z = z) })
        }
        val empty = sheets.all { sheet -> sheet.elements.all { it.type == BlockType.TEXT && it.text.isBlank() } }
        if (discardEmpty && note.title.isBlank() && empty) return delete(note.id)
        replace(note.id) {
            dao.put(note)
            dao.clear(note.id)
            sheets.forEach { sheet ->
                dao.insert(sheet.page)
                dao.insert(sheet.layer)
                dao.insert(sheet.elements)
            }
        }
    }

    fun delete(id: String) = replace(id) { dao.delete(id) }

    private fun replace(id: String, write: () -> Unit) {
        val removed = db.runInTransaction<List<String>> {
            val cover = dao.note(id)?.cover?.takeIf { it.startsWith("photo:") }?.removePrefix("photo:")
            val old = (dao.paths(id) + listOfNotNull(cover)).distinct()
            write()
            old.filterNot { dao.used(it) || dao.coverUsed(it) }
        }
        removed.forEach { image(it).delete() }
    }
}

data class Sheet(
    val page: Page,
    val layer: Layer = Layer(pageId = page.id),
    val elements: List<Element> = emptyList(),
)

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
        val initial = layoutPaper(items)
        val top = if (current.elements.isEmpty()) MARGIN else {
            val last = initial.lastOrNull { it.page == 0 }
            val needed = if (last == null) LINE else last.y + last.h - MARGIN
            availableTop(current.elements.map { PaperBox(it.x, it.y, it.w, it.h) }, needed)
        }
        val page = current.page
        val parts = if (page.width == PAGE_WIDTH && page.height == PAGE_HEIGHT) {
            if (top == MARGIN) initial else layoutPaper(items, top)
        } else {
            // 기본 배치의 각 요소를 실제 쪽 안쪽에 맞추고 공간이 없으면 새 쪽에 넣는다.
            var offset = 0
            val boxes = current.elements.map { PaperBox(it.x, it.y, it.w, it.h) }.toMutableList()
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
            val added = group.mapIndexed { i, part ->
                val path = part.content.path
                Element(layerId = sheet.layer.id, z = sheet.elements.size + i,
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
    val orientation = runCatching {
        file.inputStream().use {
            android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
        }
    }.getOrDefault(1)
    return if (orientation in 5..8) bounds.outHeight.toFloat() / bounds.outWidth
        else bounds.outWidth.toFloat() / bounds.outHeight
}
