package kr.ocrnote.data

import kr.ocrnote.core.note.*
import android.content.Context
import java.io.File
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
    @Test fun existingLibraryKeepsPaperAndTitle() {
        helper.createDatabase("library", 12).apply {
            execSQL("INSERT INTO Note VALUES ('n','공책',1,2,'plain','GRID',NULL)")
            execSQL("INSERT INTO Page(id,noteId,position,paper,width,height) VALUES ('p','n',0,'GRID',400,600)")
            close()
        }
        helper.runMigrationsAndValidate("library", 13, true, LibraryMigration).use { db ->
            db.query("SELECT title,Page.paper FROM Note JOIN Page ON Note.id=noteId WHERE trashed=0 AND paperColor=-1").use {
                assertTrue(it.moveToFirst())
                assertEquals("공책", it.getString(0))
                assertEquals("GRID", it.getString(1))
            }
        }
    }

    @Test fun existingTextSurvivesFormattingMigration() {
        helper.createDatabase("format", 11).apply {
            execSQL("INSERT INTO Note VALUES ('n','공책',1,2,'plain','GRID',NULL)")
            execSQL("INSERT INTO Page(id,noteId,position,paper,width,height) VALUES ('p','n',0,'GRID',400,600)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'필기',1,0)")
            execSQL("INSERT INTO Element(id,layerId,z,type,x,y,w,h,text,textScale) VALUES ('e','l',0,'TEXT',0,0,200,60,'기존 글상자',1.5)")
            close()
        }
        helper.runMigrationsAndValidate("format", 12, true, FormattingMigration).use { db ->
            db.query("SELECT text,textScale,formatting FROM Element").use {
                assertTrue(it.moveToFirst())
                assertEquals("기존 글상자", it.getString(0))
                assertEquals(1.5f, it.getFloat(1))
                assertTrue(it.isNull(2))
            }
        }
    }

    @Test fun practiceMigrationAndResume() {
        helper.createDatabase("practice", 8).apply {
            execSQL("INSERT INTO Note VALUES ('n','공책',1,2,'plain','GRID',NULL)")
            execSQL("INSERT INTO Page(id,noteId,position,paper,width,height) VALUES ('p','n',0,'GRID',400,600)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'필기',1)")
            close()
        }
        helper.runMigrationsAndValidate("practice", 9, true, PracticeMigration).close()
        helper.runMigrationsAndValidate("practice", 10, true, ReviewMigration).close()
        helper.runMigrationsAndValidate("practice", 14, true, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "practice").allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val doc = store.load("n")!!
            val old = doc.sheets.single()
            assertEquals(Page("p","n",0,Paper.GRID,400f,600f), old.page)
            val temp = Layer(pageId = "p", position = 1, name = "임시 풀이")
            val tape = Stroke(layerId = temp.id, z = 0, tool = InkTool.TAPE, color = -1, width = 20f,
                points = InkPoints(listOf(InkPoint(15f, 20f), InkPoint(80f, 20f))))
            val next = old.copy(page = old.page.copy(retryFrom = "l", width = 500f, rightMargin = 100f),
                layers = listOf(old.layer.copy(visible = false, hiddenForRetry = true), temp),
                activeId = temp.id, strokes = listOf(tape))
            store.save(doc.copy(sheets = listOf(next)))
            assertEquals(next, store.load("n")!!.sheets.single())
            db.reviews().select(tape.id, true)
            store.save(doc.copy(sheets = listOf(next)))
            assertEquals("p", runBlocking { db.reviews().cards(false).first() }.single().page)
            store.save(doc)
            assertTrue(runBlocking { db.reviews().cards(false).first() }.isEmpty())
        } finally { db.close() }
    }


    @Test fun recordingMigrationAndForgettingStamps() {
        helper.createDatabase("lecture", 10).apply {
            execSQL("INSERT INTO Note VALUES ('n','공책',1,2,'plain','GRID',NULL)")
            execSQL("INSERT INTO Page(id,noteId,position,paper,width,height) VALUES ('p','n',0,'GRID',400,600)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'필기',1,0)")
            close()
        }
        helper.runMigrationsAndValidate("lecture", 14, true, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "lecture").allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val doc = store.load("n")!!
            val id = "123e4567-e89b-12d3-a456-426614174111"
            val file = File(context.filesDir, recordingPath(id)).apply { parentFile!!.mkdirs(); writeText("audio") }
            store.addRecording(Recording(id, "n", 5, 9000))
            val line = Stroke(layerId = "l", z = 0, tool = InkTool.PEN, color = 1, width = 2f,
                points = InkPoints(listOf(InkPoint(1f, 1f), InkPoint(5f, 5f))), recordingId = id, recordingMs = 1234)
            val text = Element(layerId = "l", z = 1, type = BlockType.TEXT, x = 0f, y = 0f, w = 10f, h = 10f,
                text = "a", recordingId = id, recordingMs = 77)
            val old = doc.sheets.single()
            store.save(doc.copy(sheets = listOf(old.copy(strokes = listOf(line), elements = listOf(text)))))
            val copyId = store.copyBook("n")
            val copy = store.load(copyId)!!.sheets.single()
            val audioId = store.recordings(copyId).single().id
            assertNotEquals(id, audioId)
            assertNotEquals("p", copy.page.id)
            assertEquals(audioId, copy.strokes.single().recordingId)
            assertEquals(audioId, copy.elements.single().recordingId)
            assertEquals("audio", File(context.filesDir, recordingPath(audioId)).readText())
            store.delete(copyId)
            assertTrue(file.exists())
            val loaded = store.load("n")!!.sheets.single()
            assertEquals(id to 1234L, loaded.strokes.single().let { it.recordingId to it.recordingMs })
            assertEquals(id to 77L, loaded.elements.single().let { it.recordingId to it.recordingMs })
            assertEquals(listOf(id), store.recordings("n").map { it.id })

            store.deleteRecording(id)
            assertFalse(file.exists())
            assertTrue(store.recordings("n").isEmpty())
            val after = store.load("n")!!.sheets.single()
            assertEquals(1, after.strokes.size)
            assertEquals(null to 0L, after.strokes.single().let { it.recordingId to it.recordingMs })
            assertEquals(null, after.elements.single().recordingId)

            store.addRecording(Recording(id, "n"))
            file.writeText("audio")
            store.delete("n")
            assertFalse(file.exists())
        } finally { db.close() }
    }

    @Test fun pdfRetainedUntilLastReference() {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val id = "e".repeat(64)
            val file = pdfFile(context.filesDir, id)
            file.parentFile!!.mkdirs()
            file.writeText("test")
            val page = Page(noteId = "", position = 0, paper = Paper.BLANK, pdfId = id, pdfPage = 0, bookmark = "첫 장")
            val first = Document(Note(), emptyList()).insertPdf(-1, listOf(page))
            val second = Document(Note()).insertPdf(0, listOf(page.copy(id = "other")))
            store.save(first, discardEmpty = true)
            store.save(second)
            assertEquals(first, store.load(first.note.id))
            store.delete(first.note.id)
            assertTrue(file.exists())
            store.save(second.copy(sheets = second.sheets.take(1)))
            assertFalse(file.exists())
        } finally {
            db.close()
        }
    }
    @get:org.junit.Rule val helper = androidx.room.testing.MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), NoteDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun scaleMigrationAndVectorRoundTrip() {
        val points = InkPoints(listOf(InkPoint(3f, 4f), InkPoint(33f, 44f)))
        helper.createDatabase("scale", 4).apply {
            execSQL("INSERT INTO Note VALUES ('n','기록',1,2,'plain','GRID',NULL)")
            execSQL("INSERT INTO Page VALUES ('p','n',0,'GRID',709,499)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'필기',1)")
            execSQL("INSERT INTO Element VALUES ('e','l',0,'TEXT',10,20,100,28,'본문',NULL)")
            execSQL("INSERT INTO Element VALUES ('i','l',1,'IMAGE',50,70,100,90,'','note-images/i')")
            execSQL("INSERT INTO Stroke VALUES ('s','l',2,'PEN',-1,3,?,1)", arrayOf(encodeInk(points)))
            close()
        }
        helper.runMigrationsAndValidate("scale", 5, true, TextScaleMigration).close()
        helper.runMigrationsAndValidate("scale", 6, true, PdfMigration).apply {
            execSQL("UPDATE Page SET pdfId='book', pdfPage=3")
            close()
        }
        helper.runMigrationsAndValidate("scale", 7, true, LinkMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "scale").addMigrations(SearchMigration, PracticeMigration, ReviewMigration, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val doc = store.load("n")!!
            val sheet = doc.sheets.single()
            assertEquals("book", sheet.page.pdfId)
            assertEquals(3, sheet.page.pdfPage)
            assertEquals(Element("e","l",0,BlockType.TEXT,10f,20f,100f,28f,"본문"), sheet.elements.first())
            assertEquals("note-images/i", sheet.elements.last().imagePath)
            assertEquals(points, sheet.strokes.single().points)
            val resized = sheet.copy(elements = sheet.elements.map { it.copy(textScale = 1.5f) },
                strokes = sheet.strokes.map { it.copy(tool = InkTool.SHAPE) })
            val updated = doc.copy(sheets = listOf(resized))
            store.save(updated)
            assertEquals(updated, store.load("n"))
        } finally { db.close() }
    }

    @Test fun repeatedCropsKeepOriginalUntilPictureIsRemoved() {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val bytes = byteArrayOf(1, 2, 3)
            val path = bytes.inputStream().use(store::copyImage)
            val blank = Document(Note(title = "원본"))
            fun save(value: String) = store.save(blank.insert(0, listOf(Content(path = value))).first)
            save(path)
            val crop = store.copyCrop(path, byteArrayOf(2, 3).inputStream())
            save(crop)
            val next = store.copyCrop(crop, byteArrayOf(3).inputStream())
            save(next)
            val reopened = NoteStore(db, context.filesDir)
            val original = reopened.image("$next.original")
            assertArrayEquals(bytes, original.readBytes())
            assertFalse(reopened.image("$crop.original").exists())
            reopened.delete(blank.note.id)
            assertFalse(original.exists())
        } finally { db.close() }
    }

    @Test fun cutImageSurvivesAutosaveAndUndo() {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        try {
            var keep = true
            val store = NoteStore(db, context.filesDir, context.cacheDir) { keep }
            val bytes = byteArrayOf(1, 2, 3)
            val path = bytes.inputStream().use(store::copyImage)
            val blank = Document(Note(title = "공책"))
            val picture = blank.insert(0, listOf(Content(path = path))).first
            store.save(picture)
            store.save(blank, previous = picture)
            assertTrue(store.image(path).parentFile == context.cacheDir)
            assertArrayEquals(bytes, store.image(path).readBytes())
            store.save(picture, previous = blank)
            assertArrayEquals(bytes, NoteStore(db, context.filesDir).image(path).readBytes())
            keep = false
            store.save(blank)
            assertFalse(store.image(path).exists())
        } finally { db.close() }
    }

    @Test fun photoCoverLifetime() {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val art = android.graphics.Bitmap.createBitmap(71, 100, android.graphics.Bitmap.Config.ARGB_8888)
            val first = store.copyCover(art)
            val second = store.copyCover(art)
            fun exists(key: String) = store.image(key.removePrefix("photo:")).exists()
            val note = Note(title = "기록", cover = first)
            val doc = Document(note)
            store.save(doc)
            assertEquals(doc.sheets.first(), store.firstSheet(note.id))
            store.update(note.copy(title = "일기"))
            assertTrue(exists(first))
            store.update(note.copy(cover = second))
            assertFalse(exists(first))
            assertTrue(exists(second))
            val other = Note(cover = second)
            store.save(Document(other))
            store.delete(note.id)
            assertTrue(exists(second))
            store.delete(other.id)
            assertFalse(exists(second))
        } finally {
            db.close()
        }
    }

    @Test fun folderMigrationPreservesPagesAndElements() {
        helper.createDatabase("books", 2).apply {
            execSQL("INSERT INTO Note VALUES ('n','기록',1,2,'plain','DOT')")
            execSQL("INSERT INTO Page VALUES ('p','n',0,'DOT',595,842)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'기본',1)")
            execSQL("INSERT INTO Element VALUES ('e','l',0,'TEXT',10,20,100,28,'본문',NULL)")
            close()
        }
        helper.runMigrationsAndValidate("books", 3, true, FolderMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "books").addMigrations(StrokeMigration, TextScaleMigration, PdfMigration, LinkMigration, SearchMigration, PracticeMigration, ReviewMigration, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val expected = Document(Note("n", "기록", 1, 2, paper = Paper.DOT), listOf(
                Sheet(Page("p", "n", 0, Paper.DOT), Layer("l", "p"),
                    listOf(Element("e", "l", 0, BlockType.TEXT, 10f, 20f, 100f, 28f, "본문")))
            ))
            assertEquals(expected, store.load("n"))
            db.notes().insert(Folder("f", "일기", position = 0))
            db.notes().update(expected.note.copy(folderId = "f"))
            assertEquals("f", store.load("n")!!.note.folderId)
            db.openHelper.writableDatabase.execSQL("DELETE FROM Folder WHERE id='f'")
            assertEquals(expected, store.load("n"))
        } finally { db.close() }
    }

    @Test fun strokesMigrationPreservesFolderAndContents() {
        helper.createDatabase("ink", 3).apply {
            execSQL("INSERT INTO Folder VALUES ('f','공부',42,0,1)")
            execSQL("INSERT INTO Note VALUES ('n','기록',1,2,'moss','GRID','f')")
            execSQL("INSERT INTO Page VALUES ('p','n',0,'GRID',709,499)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'문제',1)")
            execSQL("INSERT INTO Element VALUES ('e','l',0,'TEXT',10,20,100,28,'본문',NULL)")
            close()
        }
        helper.runMigrationsAndValidate("ink", 4, true, StrokeMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "ink").addMigrations(TextScaleMigration, PdfMigration, LinkMigration, SearchMigration, PracticeMigration, ReviewMigration, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration).allowMainThreadQueries().build()
        try {
            val expected = Document(Note("n", "기록", 1, 2, "moss", Paper.GRID, "f"), listOf(
                Sheet(Page("p", "n", 0, Paper.GRID, 709f, 499f), Layer("l", "p", name = "문제"),
                    listOf(Element("e", "l", 0, BlockType.TEXT, 10f, 20f, 100f, 28f, "본문")))
            ))
            assertEquals(expected, NoteStore(db, context.filesDir).load("n"))
            assertEquals(Folder("f", "공부", 42, 0, 1), runBlocking { db.notes().folders().first().single() })
        } finally { db.close() }
    }

    @Test fun untitledInkReopensWithSameShapeAndOrder() {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note()
            val base = note.sheet(0)
            val layer = Layer(pageId = base.page.id, position = 1, visible = false)
            val points = InkPoints(listOf(InkPoint(1f, 20f), InkPoint(22.8f, 30f, .74f, 8)), 82)
            val stroke = Stroke(layerId = layer.id, z = 0, tool = InkTool.PEN, color = -123, width = 3.5f, points = points)
            val sheet = Sheet(base.page, base.layers + layer, strokes = listOf(stroke))
            val doc = Document(note, listOf(sheet))
            store.save(doc, true)
            assertEquals(doc, store.load(note.id))
            assertEquals(sheet, store.firstSheet(note.id))
            assertThrows(IllegalArgumentException::class.java) { doc.insert(0, listOf(Content("숨김"))) }
            val extra = stroke.copy(id = "extra", z = 1, tool = InkTool.HIGHLIGHTER)
            val updated = doc.copy(sheets = listOf(sheet.copy(strokes = listOf(extra))))
            store.save(updated, true, doc)
            assertEquals(updated, store.load(note.id))
            val visible = sheet.copy(layers = base.layers + layer.copy(visible = true))
            val added = doc.copy(sheets = listOf(visible)).insert(0, listOf(Content("풀이"))).first
            val item = added.sheets.single().elements.single()
            assertEquals(layer.id, item.layerId)
            assertEquals(1, item.z)
            val merged = added.sheets.single().removeLayer(layer.id, merge = true)
            assertEquals(base.activeId, merged.elements.single().layerId)
            assertEquals(base.activeId, merged.strokes.single().layerId)
            db.openHelper.writableDatabase.execSQL("DELETE FROM Layer WHERE id=?", arrayOf(layer.id))
            assertTrue(db.notes().strokes(layer.id).isEmpty())
        } finally { db.close() }
    }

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
        helper.runMigrationsAndValidate("old", 3, true, FolderMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "old").addMigrations(StrokeMigration, TextScaleMigration, PdfMigration, LinkMigration, SearchMigration, PracticeMigration, ReviewMigration, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration).allowMainThreadQueries().build()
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

    @Test fun landscapePicturesStayInsidePages() {
        val note = Note(paper = Paper.DOT)
        val first = Page(noteId = note.id, position = 0, paper = note.paper, width = 709f, height = 499f)
        val doc = Document(note, listOf(Sheet(first)))
        val result = doc.insert(0, List(2) { Content(path = "picture", ratio = .5f) }).first
        assertEquals(2, result.sheets.size)
        for (sheet in result.sheets) {
            assertEquals(first, sheet.page.copy(id = first.id, position = 0))
            val e = sheet.elements.single()
            assertTrue(e.y + e.h <= sheet.page.height)
            assertEquals(.5f, e.w / e.h, .001f)
        }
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
