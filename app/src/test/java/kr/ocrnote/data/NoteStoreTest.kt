package kr.ocrnote.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoteStoreTest {
    @Test fun discardOnlyEmptyNotesOnExit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note()
            val blank = NoteBlock(noteId = note.id, text = "  ")
            store.save(Document(note, emptyList()))
            assertNotNull(store.load(note.id))
            store.save(Document(note, listOf(blank)), discardEmpty = true)
            assertNull(store.load(note.id))

            val titled = Document(note.copy(title = "제목"), emptyList())
            store.save(titled, discardEmpty = true)
            assertEquals(titled, store.load(note.id))

            val text = Document(note, listOf(blank.copy(text = "본문")))
            store.save(text, discardEmpty = true)
            assertEquals(text, store.load(note.id))

            val path = byteArrayOf(1).inputStream().use(store::copyImage)
            val image = NoteBlock(noteId = note.id, type = BlockType.IMAGE, imagePath = path)
            store.save(Document(note, listOf(blank, image)), discardEmpty = true)
            assertEquals(Document(note, listOf(image)), store.load(note.id))
            assertTrue(store.image(path).exists())

            store.save(Document(note.copy(title = " "), emptyList()), discardEmpty = true)
            assertNull(store.load(note.id))
            assertFalse(store.image(path).exists())
        } finally {
            db.close()
        }
    }

    @Test fun roundTripAndCascade() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note(updatedAt = 2)
            store.save(Document(note, emptyList()))
            store.save(Document(Note(updatedAt = 1), emptyList()))
            val path = byteArrayOf(1, 2, 3).inputStream().use(store::copyImage)
            val file = store.image(path)
            assertTrue(file.isFile)
            assertTrue(path.startsWith("note-images/"))
            val text = NoteBlock(noteId = note.id, text = "본문")
            val image = NoteBlock(noteId = note.id, type = BlockType.IMAGE, imagePath = path)
            store.save(Document(note, listOf(text, image)))
            store.save(Document(note, listOf(image, NoteBlock(noteId = note.id), text)))
            assertEquals(listOf(image, text.copy(position = 1)), store.load(note.id)?.blocks)
            val first = runBlocking { store.summaries.first().first() }
            assertEquals(Summary(note, "본문"), first)
            assertTrue(file.exists())
            store.delete(note.id)
            assertNull(store.load(note.id))
            assertTrue(db.notes().blocks(note.id).isEmpty())
            assertFalse(file.exists())
        } finally {
            db.close()
        }
    }
}
