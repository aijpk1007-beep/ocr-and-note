package kr.ocrnote.ui.note

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kr.ocrnote.core.note.PixelBox
import kr.ocrnote.core.scan.OcrBlock
import kr.ocrnote.core.scan.OcrPage
import kr.ocrnote.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val box = PixelBox(2, 3, 8, 7)
    private fun temporaryFiles() = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("note-import-") }

    @Test fun image() = verifyMode(ImportMode.IMAGE)
    @Test fun text() = verifyMode(ImportMode.TEXT)
    @Test fun both() = verifyMode(ImportMode.BOTH)

    private fun verifyMode(mode: ImportMode) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()
        val store = NoteStore(db, context.filesDir)
        val note = Note()
        try {
            val first = NoteBlock(noteId = note.id, text = "앞")
            val last = NoteBlock(noteId = note.id, text = "뒤")
            val doc = Document(note, listOf(first, last))
            val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
            bitmap.setPixel(2, 3, Color.RED)
            val selection = selectRegion(bitmap, box, mode) { crop ->
                assertNotEquals(ImportMode.IMAGE, mode)
                assertEquals(6, crop.width)
                assertEquals(4, crop.height)
                assertEquals(Color.RED, crop.getPixel(0, 0))
                OcrPage(listOf(OcrBlock(listOf("가", "나")), OcrBlock(listOf("다"))))
            }
            val anchor = if (mode == ImportMode.IMAGE) null else first.id
            val (_, index) = store.insertSelection(context, doc, anchor, mode, selection)
            assertEquals(if (anchor == null) 2 else 1, index)
            val blocks = checkNotNull(store.load(note.id)).blocks
            val texts = blocks.filter { it.type == BlockType.TEXT }.map { it.text }
            assertEquals(if (mode == ImportMode.IMAGE) listOf("앞", "뒤") else listOf("앞", "가\n나", "다", "뒤"), texts)
            if (mode == ImportMode.TEXT) assertEquals(4, blocks.size)
            else {
                assertEquals(BlockType.IMAGE, blocks[index].type)
                assertEquals(1, blocks.count { it.type == BlockType.IMAGE })
                val file = store.image(checkNotNull(blocks[index].imagePath))
                val saved = BitmapFactory.decodeFile(file.path)
                assertEquals(6, saved.width)
                assertEquals(4, saved.height)
                assertEquals(Color.RED, saved.getPixel(0, 0))
            }
            assertTrue(temporaryFiles().isEmpty())
        } finally {
            store.delete(note.id)
            db.close()
        }
    }

    @Test fun emptyAndCancelled() {
        val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        assertThrows(NoImportText::class.java) {
            runBlocking { selectRegion(bitmap, box, ImportMode.BOTH) { OcrPage(emptyList()) } }
        }
        for (failure in listOf(CancellationException(), IllegalStateException())) {
            assertThrows(failure.javaClass) {
                context.withImportFile { file ->
                    file.writeText("test")
                    throw failure
                }
            }
            assertTrue(temporaryFiles().isEmpty())
        }
    }
}
