package kr.ocrnote.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kr.ocrnote.core.note.*
import kr.ocrnote.ui.note.setSheets
import kr.ocrnote.ui.note.shortcutAt
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ShortcutStoreTest {
    @get:org.junit.Rule val helper = androidx.room.testing.MigrationTestHelper(
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), NoteDatabase::class.java)
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun open(name: String) = Room.databaseBuilder(context, NoteDatabase::class.java, name)
        .allowMainThreadQueries().build()

    private fun cornell(chapters: Int = 5): Document {
        val note = Note(id = "set", title = "코넬", paper = Paper.SET)
        return Document(note, setSheets(SetOptions(SetKind.CORNELL, count = chapters), note.id, 595f, 842f, -1))
    }

    private fun Document.tap(from: Int, target: String): Int? {
        val spot = PaperSets.draw(sheets[from].page.spec!!, 595f, 842f,
            PaperSets.Pen({ _, _, _, _, _, _ -> }, { _, _, _, _, _ -> }, { _, _, _, _, _, _ -> })).first { it.target == target }
        return shortcutAt(sheets[from], spot.x + spot.w / 2, spot.y + spot.h / 2)?.index
    }

    @Test fun migrationKeepsPagesAndAddsShortcutTable() {
        helper.createDatabase("up", 13).apply {
            execSQL("INSERT INTO Note(id,title,createdAt,updatedAt,cover,paper) VALUES ('n','공책',1,2,'plain','GRID')")
            execSQL("INSERT INTO Page(id,noteId,position,paper,width,height) VALUES ('p','n',0,'GRID',400,600)")
            close()
        }
        helper.runMigrationsAndValidate("up", 14, true, SetMigration).use { db ->
            db.query("SELECT paper,paperData FROM Page").use {
                assertTrue(it.moveToFirst())
                assertEquals("GRID", it.getString(0))
                assertTrue(it.isNull(1))
            }
            db.execSQL("INSERT INTO Shortcut(id,pageId,x,y,w,h,targetPageId) VALUES ('s','p',1,2,3,4,'p')")
            db.query("SELECT count(*) FROM Shortcut").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        }
    }

    @Test fun tocToChapterAndBackSurvivesSaveAndPageChanges() {
        val db = open("toc")
        try {
            val store = NoteStore(db, context.filesDir)
            store.save(cornell())
            var doc = store.load("set")!!
            assertEquals(11, doc.sheets.size)
            val chapter = doc.tap(0, "c3")!!
            assertEquals("c3", doc.sheets[chapter].page.spec!!.page)
            assertEquals(0, doc.tap(chapter, "toc"))
            // 앞에 쪽을 더하고, 3장을 맨 뒤로 옮기고, 다른 쪽을 지워도 이름으로 찾는다.
            val pages = doc.sheets.toMutableList()
            pages.add(1, doc.newSheet(1))
            pages.add(pages.removeAt(pages.indexOfFirst { it.page.spec?.page == "c3" }))
            pages.removeAt(pages.indexOfFirst { it.page.spec?.page == "c1b" })
            store.save(doc.copy(sheets = pages.mapIndexed { i, s -> s.copy(page = s.page.copy(position = i)) }))
            doc = store.load("set")!!
            val moved = doc.tap(0, "c3")!!
            assertEquals(doc.sheets.lastIndex, moved)
            assertEquals(0, doc.tap(moved, "toc"))
            assertTrue(doc.sheets[1].page.spec!!.copy)
        } finally { db.close() }
    }

    @Test fun userShortcutFollowsPageIdThroughMoveAndDeletion() {
        val db = open("user")
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note(id = "n", title = "공책")
            val doc = Document(note, List(4) { Sheet(Page(noteId = "n", position = it, paper = Paper.LINED)) })
            val target = doc.sheets[2].page.id
            val link = Shortcut(pageId = doc.sheets[0].page.id, x = 10f, y = 10f, w = 80f, h = 30f, targetPageId = target)
            store.save(doc.copy(sheets = listOf(doc.sheets[0].copy(shortcuts = listOf(link))) + doc.sheets.drop(1)))
            var loaded = store.load("n")!!
            assertEquals(2, loaded.shortcutAt(loaded.sheets[0], 20f, 20f)?.index)
            assertNull(loaded.shortcutAt(loaded.sheets[0], 300f, 300f))
            // 앞 쪽을 지우고 다른 쪽을 옮겨도 쪽 id로 따라간다.
            val moved = listOf(loaded.sheets[0], loaded.sheets[3], loaded.sheets[2])
            store.save(loaded.copy(sheets = moved.mapIndexed { i, s -> s.copy(page = s.page.copy(position = i)) }))
            loaded = store.load("n")!!
            assertEquals(2, loaded.shortcutAt(loaded.sheets[0], 20f, 20f)?.index)
            // 대상 쪽을 지우면 바로가기도 사라진다.
            store.save(loaded.copy(sheets = loaded.sheets.take(2)))
            loaded = store.load("n")!!
            assertTrue(loaded.sheets[0].shortcuts.isEmpty())
        } finally { db.close() }
    }

    @Test fun copiedBookPointsAtItsOwnPages() {
        val db = open("copy")
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note(id = "n", title = "공책")
            val doc = Document(note, List(3) { Sheet(Page(noteId = "n", position = it, paper = Paper.LINED)) })
            val link = Shortcut(pageId = doc.sheets[0].page.id, x = 0f, y = 0f, w = 50f, h = 50f, targetPageId = doc.sheets[2].page.id)
            store.save(doc.copy(sheets = listOf(doc.sheets[0].copy(shortcuts = listOf(link))) + doc.sheets.drop(1)))
            val copy = store.load(store.copyBook("n"))!!
            assertEquals(copy.sheets[2].page.id, copy.sheets[0].shortcuts.single().targetPageId)
            assertEquals(2, copy.shortcutAt(copy.sheets[0], 10f, 10f)?.index)
        } finally { db.close() }
    }

    @Test fun plannerSetKeepsPageData() {
        val db = open("planner")
        try {
            val store = NoteStore(db, context.filesDir)
            val note = Note(id = "p", title = "플래너", paper = Paper.SET)
            val options = SetOptions(SetKind.PLANNER, year = 2027, mondayStart = true)
            store.save(Document(note, setSheets(options, "p", 595f, 842f, -1)))
            val doc = store.load("p")!!
            assertEquals(440, doc.sheets.size)
            val specs = doc.sheets.map { it.page.spec }
            assertEquals(1, specs.count { it?.page == "d2027-01-01" })
            assertEquals(2, resolveTarget("m1", specs))
        } finally { db.close() }
    }
}
