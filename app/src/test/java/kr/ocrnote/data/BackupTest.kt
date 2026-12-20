package kr.ocrnote.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kr.ocrnote.core.note.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupTest {
    @Test fun roundTripAndRollback() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val root = File(app.cacheDir, "source")
        val target = File(app.cacheDir, "target")
        val picture = "note-images/test"
        File(root, picture).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2)) }
        File(root, "$picture.original").writeBytes(byteArrayOf(3, 4))
        val pdf = File(root, "sample").apply { writeText("pdf") }
        val hash = pdf.backupHash {}
        pdf.copyTo(pdfFile(root, hash))
        fun database() = Room.inMemoryDatabaseBuilder(app, NoteDatabase::class.java).allowMainThreadQueries().build()
        val db = database()
        val copy = database()
        try {
            with(db.notes()) {
                insert(Folder("f", "folder", position = 0))
                put(Note("book", cover = "photo:$picture", folderId = "f"))
                put(Note("member"))
                put(Note("snap"))
                put(Note("extra"))
                insert(Page("p", "book", 0, Paper.GRID, pdfId = hash, pdfPage = 0))
                insert(Page("q", "member", 0, Paper.BLANK, retryFrom = "l"))
                insert(Layer("l", "q"))
                insert(listOf(Element("e", "l", 0, BlockType.IMAGE, 1f, 2f, 3f, 4f, imagePath = picture,
                    link = SourceLink("book", "p", 1, 1f, 2f, 3f, 4f, "link"))))
                insertStrokes(listOf(Stroke("s", "l", 1, InkTool.TAPE, 1, 2f, InkPoints(listOf(InkPoint(1f, 2f))))))
                create(StudyBundle("book"))
                put(Member("book", "member", 0, 1))
            }
            with(db.search()) {
                insertTag(Tag("tag", "tag", 1))
                insertExcerpt(Excerpt("clip", "snap", "member", "q", 1f, 2f, 3f, 4f))
                insertExcerptTags(listOf(ExcerptTag("clip", "tag")))
                insertEntries(listOf(titleEntry(Note("book"))))
            }
            val file = File(root, "backup")
            db.backup(root, BackupScope(), file.outputStream())
            copy.restore(target, file, true)
            val again = File(root, "again")
            copy.backup(target, BackupScope(), again.outputStream())
            ZipFile(file).use { a ->
                ZipFile(again).use { b ->
                    check(a.size() == b.size())
                    a.entries().asSequence().filter { it.name != "format" }.forEach { part ->
                        check(a.getInputStream(part).readBytes().contentEquals(b.getInputStream(b.getEntry(part.name)).readBytes()))
                    }
                }
            }
            db.backup(root, BackupScope("book", true), file.outputStream())
            check(ZipFile(file).use { it.preview().count } == 2)
            copy.restore(target, file, false)
            fun count(query: String) = copy.openHelper.readableDatabase.query(query).use { it.moveToFirst(); it.getInt(0) }
            check(count("SELECT count(*) FROM Note") == 7)
            check(count("""SELECT count(*) FROM Member m JOIN Page p ON p.noteId=m.bookId
                JOIN Page q ON q.noteId=m.noteId JOIN Layer l ON l.id=q.retryFrom AND l.pageId=q.id
                JOIN Element e ON e.layerId=l.id AND e.src_pageId=p.id AND e.src_bookId=m.bookId
                JOIN Excerpt x ON x.noteId=m.noteId AND x.pageId=q.id JOIN ExcerptTag t ON t.excerptId=x.id""") == 2)
            val broken = File(root, "broken")
            ZipFile(file).use { a ->
                ZipOutputStream(broken.outputStream()).use { b ->
                    a.entries().asSequence().forEach { part ->
                        b.part(part.name) { if (part.name.startsWith("pdfs")) it.write(0) else a.getInputStream(part).copyTo(it) }
                    }
                }
            }
            check(runCatching { copy.restore(target, broken, true) }.isFailure)
            check(pdfFile(target, hash).backupHash {} == hash)
            pdfFile(target, hash).delete()
            val before = target.walk().filter { it.isFile }.toSet()
            check(runCatching { copy.restore(target, broken, true) }.isFailure)
            check(target.walk().filter { it.isFile }.toSet() == before)
            check(count("SELECT count(*) FROM Note") == 7)
            var ticks = 0
            check(runCatching { copy.restore(target, file, true) { check(++ticks < 5) } }.isFailure)
            check(count("SELECT count(*) FROM Note") == 7)
            db.backup(root, BackupScope("member"), file.outputStream())
            check(ZipFile(file).use { it.preview().count } == 1)
        } finally {
            db.close()
            copy.close()
            root.deleteRecursively()
            target.deleteRecursively()
        }
    }
}
