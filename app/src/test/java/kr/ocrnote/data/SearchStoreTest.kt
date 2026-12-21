package kr.ocrnote.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.ocrnote.core.note.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class SearchStoreTest {
    @get:org.junit.Rule val helper = androidx.room.testing.MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), NoteDatabase::class.java)
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun memory() = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).allowMainThreadQueries().build()

    private fun doc(title: String, text: String, label: String? = null, image: String = ""): Document {
        val note = Note(title = title)
        val sheet = Sheet(Page(noteId = note.id, position = 0, paper = Paper.BLANK))
        val link = label?.let { SourceLink("b", "p", 1, 0f, 0f, 1f, 1f, it) }
        return Document(note, listOf(sheet.copy(elements = listOfNotNull(
            Element(layerId = sheet.activeId, z = 0, type = BlockType.TEXT, x = 10f, y = 20f, w = 100f, h = 30f, text = text, link = link),
            if (image.isEmpty()) null else Element(layerId = sheet.activeId, z = 1, type = BlockType.IMAGE,
                x = 10f, y = 90f, w = 100f, h = 60f, text = image, imagePath = null),
        ))))
    }

    @Test fun migrationKeepsOldNotesSearchable() {
        helper.createDatabase("s7", 7).apply {
            execSQL("INSERT INTO Note (id,title,createdAt,updatedAt,cover,paper) VALUES ('n','과학 노트',1,2,'plain','BLANK')")
            execSQL("INSERT INTO Page (id,noteId,position,paper,width,height) VALUES ('p','n',0,'BLANK',709,499)")
            execSQL("INSERT INTO Layer VALUES ('l','p',0,'기본',1)")
            execSQL("INSERT INTO Element (id,layerId,z,type,x,y,w,h,text,imagePath,textScale) VALUES ('e','l',0,'TEXT',10,20,100,28,'물의 순환 정리',NULL,1.0)")
            close()
        }
        helper.runMigrationsAndValidate("s7", 8, true, SearchMigration).close()
        val db = Room.databaseBuilder(context, NoteDatabase::class.java, "s7").addMigrations(SearchMigration, PracticeMigration, ReviewMigration, RecordingMigration, FormattingMigration, LibraryMigration, SetMigration)
            .allowMainThreadQueries().build()
        try {
            val store = NoteStore(db, context.filesDir)
            assertEquals("과학 노트", store.load("n")!!.note.title)
            store.ensureIndex()
            store.ensureIndex()
            val hit = store.find("ㅁㅇㅅㅎ").single()
            assertEquals("e", db.notes().elements("l").single().id)
            assertEquals("n", hit.entry.noteId)
            assertEquals(1, hit.pageNumber)
            assertEquals(SearchKind.TEXT, hit.entry.kind)
            assertEquals(20f, hit.entry.y, 0f)
            assertEquals("n", store.find("과학노트").single().entry.noteId)
            assertTrue(db.search().tagCount("x") == 0)
        } finally { db.close() }
    }

    @Test fun noteScopedInitialSearchWithSpaces() {
        val db = memory()
        try {
            val store = NoteStore(db, context.filesDir)
            val a = doc("벡터와 방향", "두 점을 연결하고 방향을 표시해 보세요.")
            store.save(a)
            store.save(doc("다른 공책", "두 점을 연결하고"))
            val hit = store.find("ㄷㅈㅇㅇㄱ", a.note.id).single()
            assertEquals(a.note.id, hit.entry.noteId)
            assertEquals(SearchKind.TEXT, hit.entry.kind)
            assertEquals(1, store.find("ㄷ ㅈ ㅇ ㅇ ㄱ", a.note.id).size)
        } finally { db.close() }
    }

    @Test fun saveKeepsIndexCurrent() {
        val db = memory()
        try {
            val store = NoteStore(db, context.filesDir)
            val first = doc("Water Cycle", "물의 순환", label = "증발 단계", image = "OCR Text 읽음")
            store.save(first)
            assertEquals(first.note.id, store.find("water cycle").single().entry.noteId)
            assertEquals(SearchKind.TEXT, store.find("물 의순 환").single { it.entry.kind == SearchKind.TEXT }.entry.kind)
            assertEquals(SearchKind.LINK, store.find("ㅈㅂ ㄷㄱ").single().entry.kind)
            assertEquals(SearchKind.OCR, store.find("ocrtext").single().entry.kind)
            assertTrue(store.find("100%").isEmpty())
            assertTrue(store.find("_").isEmpty())
            assertTrue(store.find("   ").isEmpty())
            // 글을 고치고 제목을 바꾸면 색인도 바뀐다.
            val edited = first.copy(note = first.note.copy(title = "구름"), sheets = first.sheets.map { s ->
                s.copy(elements = s.elements.map { if (it.type == BlockType.TEXT) it.copy(text = "빗방울") else it })
            })
            store.save(edited, previous = first)
            assertTrue(store.find("물의순환").isEmpty())
            assertEquals(1, store.find("빗방울").size)
            assertTrue(store.find("water").isEmpty())
            assertEquals(1, store.find("구름").size)
            store.update(edited.note.copy(title = "하늘"))
            assertTrue(store.find("구름").isEmpty())
            assertEquals(1, store.find("하늘").size)
            // 이 공책 안에서만 찾기, 공책 삭제 시 색인 삭제
            val other = doc("다른", "빗방울 모양")
            store.save(other)
            assertEquals(2, store.find("빗방울").size)
            assertEquals(1, store.find("빗방울", other.note.id).size)
            store.delete(other.note.id)
            assertEquals(1, store.find("빗방울").size)
        } finally { db.close() }
    }

    @Test fun pdfTextIsSearchableByLine() {
        val db = memory()
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note(title = "교재")
            val page = Page(noteId = note.id, position = 0, paper = Paper.BLANK, pdfId = "f".repeat(64), pdfPage = 2)
            store.save(Document(note, listOf(Sheet(page))))
            val file = java.io.File(context.filesDir, "pdfs/${page.pdfId}/2.v2.boxes")
            file.parentFile!!.mkdirs()
            java.io.DataOutputStream(file.outputStream()).use { out ->
                val chars = "광합성 반응".filter { !it.isWhitespace() }
                out.writeInt(chars.length)
                chars.forEachIndexed { i, c ->
                    val bytes = c.toString().toByteArray()
                    out.writeInt(bytes.size)
                    out.write(bytes)
                    for (v in listOf(10f + i * 12, 100f, 20f + i * 12, 112f)) out.writeFloat(v)
                }
            }
            assertTrue(store.find("광합성").isEmpty())
            store.ensureIndex()
            val hit = store.find("ㄱㅎㅅㅂㅇ").single()
            assertEquals(SearchKind.PDF, hit.entry.kind)
            assertEquals(10f, hit.entry.x, .01f)
            assertEquals(100f, hit.entry.y, .01f)
            assertTrue(hit.entry.w > 0f)
        } finally { db.close() }
    }

    @Test fun wrongAnswerReviewAndManualOverride() {
        val db = memory()
        try {
            val store = NoteStore(db, context.filesDir)
            val source = doc("공책", "복습")
            store.save(source)
            val sheet = source.sheets.single()
            val id = store.createExcerpt(source.note, sheet.page, emptyList(), sheet.elements,
                "", listOf("default-0"))!!.id
            val dao = db.reviews()
            fun cards(auto: Boolean) = runBlocking { dao.cards(auto).first() }
            assertTrue(cards(false).isEmpty())
            assertEquals(id, cards(true).single().id)
            dao.rate(id, 10, Recall.KNOWN)
            dao.rate(id, 10, Recall.KNOWN)
            dao.rate(id, 11, Recall.KNOWN)
            assertEquals(14L, cards(true).single().due)
            db.query("SELECT count(*) FROM ReviewLog", emptyArray()).use {
                assertTrue(it.moveToFirst())
                assertEquals(2, it.getInt(0))
            }
            dao.select(id, false)
            assertTrue(cards(true).isEmpty())
            dao.select(id, true)
            store.tagExcerpt(id, "default-0", false)
            assertEquals(3, cards(false).single().days)
            store.deleteExcerpt(id)
            assertTrue(cards(true).isEmpty())
        } finally { db.close() }
    }

    @Test fun excerptsKeepContentWhenSourceIsGone() {
        val db = memory()
        try {
            val store = NoteStore(db, context.filesDir)
            val source = doc("오답 공책", "틀린 문제")
            store.save(source)
            val sheet = source.sheets.single()
            val points = InkPoints(listOf(InkPoint(50f, 60f), InkPoint(80f, 90f)))
            val stroke = Stroke(layerId = sheet.activeId, z = 2, tool = InkTool.PEN, color = -1, width = 3f, points = points)
            val excerpt = store.createExcerpt(source.note, sheet.page, listOf(stroke), sheet.elements, "틀린 문제", listOf("default-0", "default-3"))!!
            assertEquals(1, runBlocking { store.summaries.first() }.size)
            assertEquals(1, runBlocking { db.notes().books().first() }.size)
            val row = runBlocking { db.search().excerpts().first() }.single()
            assertTrue(row.alive)
            assertEquals(sheet.page.id, row.excerpt.pageId)
            assertEquals(listOf("default-0", "default-3"), runBlocking { db.search().excerptTags().first() }.map { it.tagId }.sorted())
            assertEquals(listOf("오답", "중요", "암기", "질문"), runBlocking { db.search().tags().first() }.map { it.name })
            // 카드 안 좌표는 여백 기준으로 옮겨져 있다.
            val card = store.load(excerpt.snapshotId)!!.sheets.single()
            assertEquals(EXCERPT_MARGIN, card.elements.minOf { it.x }, .01f)
            assertTrue(store.find("틀린").all { it.entry.noteId == source.note.id })
            // 발췌 안쪽 글은 검색 결과에 두 번 나오지 않는다.
            assertEquals(1, store.find("틀린문제").size)
            store.tagExcerpt(excerpt.id, "default-0", false)
            assertEquals(1, runBlocking { db.search().excerptTags().first() }.size)
            val custom = store.addTag("  시험 ", 0xFF123456.toInt(), 9)!!
            assertEquals("시험", custom.name)
            assertNull(store.addTag("   ", 0, 1))
            store.deleteTag("default-1")
            assertEquals(5, runBlocking { db.search().tags().first() }.size)
            store.deleteTag(custom.id)
            store.delete(source.note.id)
            val gone = runBlocking { db.search().excerpts().first() }.single()
            assertFalse(gone.alive)
            assertNull(gone.excerpt.noteId)
            assertEquals("오답 공책", gone.excerpt.noteTitle)
            assertEquals("틀린 문제", store.load(gone.excerpt.snapshotId)!!.sheets.single().elements.single().text)
            store.deleteExcerpt(excerpt.id)
            assertTrue(runBlocking { db.search().excerpts().first() }.isEmpty())
            assertNull(store.load(excerpt.snapshotId))
        } finally { db.close() }
    }
}
