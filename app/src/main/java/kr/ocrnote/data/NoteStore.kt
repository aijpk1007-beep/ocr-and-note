package kr.ocrnote.data

import kr.ocrnote.core.note.withoutEmptyText
import java.io.File
import java.io.InputStream
import java.util.UUID

data class Document(val note: Note, val blocks: List<NoteBlock>)

class NoteStore(private val db: NoteDatabase, private val filesDir: File) {
    private val dao = db.notes()
    val summaries = dao.summaries()

    fun load(id: String): Document? = dao.note(id)?.let { Document(it, dao.blocks(id)) }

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
        val blocks = document.blocks.withoutEmptyText {
            if (it.type == BlockType.TEXT) it.text else null
        }.mapIndexed { index, block -> block.copy(noteId = note.id, position = index) }
        if (discardEmpty && note.title.isBlank() && blocks.isEmpty()) {
            return delete(note.id)
        }
        replace(note.id, blocks) {
            dao.put(note)
            dao.clearBlocks(note.id)
            dao.insert(blocks)
        }
    }

    fun delete(id: String) = replace(id, emptyList()) { dao.delete(id) }

    private fun replace(id: String, blocks: List<NoteBlock>, write: () -> Unit) {
        val retained = blocks.mapNotNull { it.imagePath }.toSet()
        val removed = db.runInTransaction<List<String>> {
            val old = dao.blocks(id).mapNotNull { it.imagePath }
            write()
            old.filterNot { it in retained }
        }
        removed.forEach { image(it).delete() }
    }
}
