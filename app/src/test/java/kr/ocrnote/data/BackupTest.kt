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
        // 펜 엔진(Ink) 획: 펜촉·보정·필압·기울기·시간 간격이 백업 후에도 그대로여야 한다.
        val ink = InkPoints(listOf(InkPoint(10f, 20f, .2f, 0, .4f), InkPoint(14f, 26f, .7f, 8, .5f),
            InkPoint(19f, 24f, .9f, 9, .6f)), 63, nib = Nib.FOUNTAIN, smoothing = 35)
        val lecture = "123e4567-e89b-12d3-a456-426614174000"
        File(root, recordingPath(lecture)).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(9, 8, 7)) }
        val pen = Stroke("pen", "l", 2, InkTool.PEN, 0xFF112233.toInt(), 1.6f, ink, recordingId = lecture, recordingMs = 4500)
        val copy = database()
        try {
            with(db.notes()) {
                insert(Folder("f", "folder", position = 0))
                put(Note("book", cover = "photo:$picture", folderId = "f"))
                put(Note("member", favorite = true, language = "영어", tagNames = "강의"))
                put(Note("snap"))
                put(Note("extra"))
                insert(Page("p", "book", 0, Paper.GRID, pdfId = hash, pdfPage = 0))
                insert(Page("q", "member", 0, Paper.CORNELL, retryFrom = "l", paperColor = -100))
                insert(Layer("l", "q"))
                insert(listOf(Element("e", "l", 0, BlockType.IMAGE, 1f, 2f, 3f, 4f, imagePath = picture,
                    link = SourceLink("book", "p", 1, 1f, 2f, 3f, 4f, "link"))))
                insert(listOf(Element("formatted", "l", 3, BlockType.TEXT, 1f, 2f, 100f, 40f, text = "서식",
                    formatting = Formatting().apply(0, 1) { it.copy(bold = true) }.encode())))
                insertStrokes(listOf(Stroke("s", "l", 1, InkTool.TAPE, 1, 2f, InkPoints(listOf(InkPoint(1f, 2f)))), pen))
                create(StudyBundle("book"))
                put(Member("book", "member", 0, 1))
                put(Recording(lecture, "book", 10, 60_000))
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
            check(copy.notes().note("member")?.let { it.favorite && it.language == "영어" && it.tagNames == "강의" } == true)
            check(copy.notes().firstPage("member")?.let { it.paper == Paper.CORNELL && it.paperColor == -100 } == true)
            copy.openHelper.readableDatabase.query("SELECT tool, width, points FROM Stroke WHERE id='pen'").use {
                check(it.moveToFirst())
                check(it.getString(0) == InkTool.PEN.name && it.getFloat(1) == pen.width)
                check(decodeInk(it.getBlob(2)) == ink)
            }
            check(File(target, recordingPath(lecture)).readBytes().contentEquals(byteArrayOf(9, 8, 7)))
            copy.openHelper.readableDatabase.query("SELECT recordingId, recordingMs FROM Stroke WHERE id='pen'").use {
                check(it.moveToFirst() && it.getString(0) == lecture && it.getLong(1) == 4500L)
            }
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
            // 더하기 복원은 같은 id의 녹음을 새 id로 들여오고, 새 획의 시점도 새 녹음을 가리킨다.
            check(count("SELECT count(*) FROM Recording") == 2)
            check(File(target, "recordings").list()!!.size == 2)
            check(count("SELECT count(*) FROM Stroke s JOIN Recording r ON r.id=s.recordingId") == 2)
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
