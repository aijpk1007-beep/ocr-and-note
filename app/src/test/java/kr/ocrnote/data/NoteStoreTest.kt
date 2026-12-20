package kr.ocrnote.data

import kr.ocrnote.core.note.Content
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
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class NoteStoreTest {
    @get:org.junit.Rule val helper = androidx.room.testing.MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), NoteDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun migrate() {
        val long = "문단\n".repeat(150) + "가".repeat(3600) + "\n".repeat(70)
        val path = "note-images/original"
        val file = java.io.File(context.filesDir, path)
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(1,2))
        val valid = java.io.File(context.filesDir, "note-images/valid")
        val art = android.graphics.Bitmap.createBitmap(12, 6, android.graphics.Bitmap.Config.ARGB_8888)
        valid.outputStream().use { art.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val original = valid.readBytes()
        helper.createDatabase("old", 1).apply {
            execSQL("INSERT INTO Note VALUES ('a','제목',1,2),('b','',3,4)")
            execSQL("INSERT INTO NoteBlock VALUES ('c','a',2,'TEXT',?,NULL)", arrayOf(long))
            execSQL("INSERT INTO NoteBlock VALUES ('d','a',1,'IMAGE','',?)", arrayOf(path))
            execSQL("INSERT INTO NoteBlock VALUES ('e','a',0,'TEXT','처음',NULL)")
            execSQL("INSERT INTO NoteBlock VALUES ('f','a',3,'IMAGE','','note-images/valid')")
            close()
        }
        helper.runMigrationsAndValidate("old", 2, true, PaperMigration(context.filesDir)).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "old").allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val doc = store.load("a")!!
            assertEquals(Note("a", "제목", 1, 2), doc.note)
            val elements = doc.sheets.flatMap { it.elements }
            assertEquals("처음" + long, elements.joinToString("") { it.text })
            assertEquals(path, elements[1].imagePath)
            assertEquals(4f / 3, elements[1].w / elements[1].h, .001f)
            assertArrayEquals(byteArrayOf(1,2), file.readBytes())
            assertEquals("note-images/valid", elements.last().imagePath)
            assertEquals(2f, elements.last().w / elements.last().h, .001f)
            store.save(doc, true)
            assertEquals(doc, store.load("a"))
            assertArrayEquals(original, valid.readBytes())
            assertTrue(doc.sheets.size > 2)
            assertTrue(store.load("b")!!.sheets.single().elements.isEmpty())
        } finally { db.close() }
    }

    @Test fun roundTripAndCascade() {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note()
            val blank = Document(note)
            store.save(blank)
            assertEquals(blank, store.load(note.id))
            store.save(blank.insert(0, listOf(Content("  "))).first, true)
            assertNull(store.load(note.id))
            val titled = Document(note.copy(title = "제목"))
            store.save(titled, true)
            assertEquals(titled, store.load(note.id))
            val path = byteArrayOf(1).inputStream().use(store::copyImage)
            val picture = Content(path = path, ratio = 4f)
            val doc = blank.insert(0, listOf(Content("본문"), picture)).first
            store.save(doc.insert(0, listOf(picture)).first)
            store.save(doc, true)
            assertEquals(doc, store.load(note.id))
            assertEquals(Summary(note, "본문", path), runBlocking { store.summaries.first().single() })
            assertTrue(store.image(path).exists())
            store.delete(note.id)
            assertTrue(db.notes().pages(note.id).isEmpty())
            assertTrue(db.notes().elements(doc.sheets.first().layer.id).isEmpty())
            assertFalse(store.image(path).exists())
        } finally { db.close() }
    }
}
