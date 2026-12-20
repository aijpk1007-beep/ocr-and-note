package kr.ocrnote.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import kr.ocrnote.core.note.Content

class PaperMigration(private val files: File) : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Note ADD COLUMN cover TEXT NOT NULL DEFAULT 'plain'")
        db.execSQL("ALTER TABLE Note ADD COLUMN paper TEXT NOT NULL DEFAULT 'BLANK'")
        db.execSQL("""CREATE TABLE Page (id TEXT NOT NULL PRIMARY KEY, noteId TEXT NOT NULL,
            position INTEGER NOT NULL, paper TEXT NOT NULL, width REAL NOT NULL, height REAL NOT NULL,
            FOREIGN KEY(noteId) REFERENCES Note(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_Page_noteId_position ON Page(noteId,position)")
        db.execSQL("""CREATE TABLE Layer (id TEXT NOT NULL PRIMARY KEY, pageId TEXT NOT NULL,
            position INTEGER NOT NULL, name TEXT NOT NULL, visible INTEGER NOT NULL,
            FOREIGN KEY(pageId) REFERENCES Page(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_Layer_pageId_position ON Layer(pageId,position)")
        db.execSQL("""CREATE TABLE Element (id TEXT NOT NULL PRIMARY KEY, layerId TEXT NOT NULL,
            z INTEGER NOT NULL, type TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL,
            w REAL NOT NULL, h REAL NOT NULL, text TEXT NOT NULL, imagePath TEXT,
            FOREIGN KEY(layerId) REFERENCES Layer(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_Element_layerId_z ON Element(layerId,z)")
        db.query("SELECT id FROM Note").use { notes ->
            while (notes.moveToNext()) migrateNote(db, notes.getString(0))
        }
        db.execSQL("DROP TABLE NoteBlock")
    }

    private fun migrateNote(db: SupportSQLiteDatabase, id: String) {
        val items = buildList {
            db.query("SELECT text,imagePath FROM NoteBlock WHERE noteId=? ORDER BY position", arrayOf(id)).use {
                while (it.moveToNext()) {
                    val path = it.getString(1)
                    add(Content(it.getString(0), path, if (path == null) 1f else imageRatio(File(files, path))))
                }
            }
        }
        for (sheet in Document(Note(id = id)).insert(0, items).first.sheets) {
            val p = sheet.page
            db.execSQL("INSERT INTO Page VALUES(?,?,?,?,?,?)", arrayOf<Any>(p.id,id,p.position,p.paper.name,p.width,p.height))
            db.execSQL("INSERT INTO Layer VALUES(?,?,0,'기본',1)", arrayOf(sheet.layer.id,p.id))
            for (e in sheet.elements) {
                db.execSQL("INSERT INTO Element VALUES(?,?,?,?,?,?,?,?,?,?)",
                    arrayOf<Any?>(e.id,e.layerId,e.z,e.type.name,e.x,e.y,e.w,e.h,e.text,e.imagePath))
            }
        }
    }
}

object FolderMigration : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE Folder (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL,
            color INTEGER NOT NULL, position INTEGER NOT NULL, createdAt INTEGER NOT NULL)""")
        db.execSQL("ALTER TABLE Note ADD COLUMN folderId TEXT REFERENCES Folder(id) ON DELETE SET NULL")
        db.execSQL("CREATE INDEX index_Note_folderId ON Note(folderId)")
    }
}

object StrokeMigration : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE Stroke (id TEXT NOT NULL PRIMARY KEY, layerId TEXT NOT NULL,
            z INTEGER NOT NULL, tool TEXT NOT NULL, color INTEGER NOT NULL, width REAL NOT NULL,
            points BLOB NOT NULL, createdAt INTEGER NOT NULL,
            FOREIGN KEY(layerId) REFERENCES Layer(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_Stroke_layerId_z ON Stroke(layerId,z)")
    }
}

object TextScaleMigration : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Element ADD COLUMN textScale REAL NOT NULL DEFAULT 1.0")
    }
}

object PdfMigration : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Page ADD COLUMN pdfId TEXT")
        db.execSQL("ALTER TABLE Page ADD COLUMN pdfPage INTEGER")
        db.execSQL("ALTER TABLE Page ADD COLUMN outline TEXT")
        db.execSQL("ALTER TABLE Page ADD COLUMN bookmark TEXT")
    }
}

object LinkMigration : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE StudyBundle(bookId TEXT NOT NULL PRIMARY KEY, createdAt INTEGER NOT NULL,
            FOREIGN KEY(bookId) REFERENCES Note(id) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE Member(bookId TEXT NOT NULL, noteId TEXT NOT NULL, color INTEGER NOT NULL,
            position INTEGER NOT NULL, PRIMARY KEY(bookId,noteId),
            FOREIGN KEY(bookId) REFERENCES StudyBundle(bookId) ON DELETE CASCADE,
            FOREIGN KEY(noteId) REFERENCES Note(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_Member_noteId ON Member(noteId)")
        for (column in listOf("bookId TEXT", "pageId TEXT", "number INTEGER", "left REAL", "top REAL",
            "right REAL", "bottom REAL", "label TEXT", "createdAt INTEGER")) {
            db.execSQL("ALTER TABLE Element ADD COLUMN src_$column")
        }
    }
}

// 검색 색인·발췌·태그 표를 만든다. 기존 공책의 색인은 NoteStore.ensureIndex가 처음 실행될 때 채운다.
object SearchMigration : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE SearchEntry (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            noteId TEXT NOT NULL, pageId TEXT, kind TEXT NOT NULL, text TEXT NOT NULL, norm TEXT NOT NULL,
            cho TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, w REAL NOT NULL, h REAL NOT NULL,
            FOREIGN KEY(noteId) REFERENCES Note(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_SearchEntry_noteId ON SearchEntry(noteId)")
        db.execSQL("CREATE INDEX index_SearchEntry_pageId ON SearchEntry(pageId)")
        db.execSQL("CREATE INDEX index_SearchEntry_kind ON SearchEntry(kind)")
        db.execSQL("CREATE TABLE Tag (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, color INTEGER NOT NULL, position INTEGER NOT NULL)")
        db.execSQL("""CREATE TABLE Excerpt (id TEXT NOT NULL PRIMARY KEY, snapshotId TEXT NOT NULL, noteId TEXT,
            pageId TEXT, x REAL NOT NULL, y REAL NOT NULL, w REAL NOT NULL, h REAL NOT NULL, text TEXT NOT NULL,
            noteTitle TEXT NOT NULL, pageNumber INTEGER NOT NULL, createdAt INTEGER NOT NULL,
            FOREIGN KEY(snapshotId) REFERENCES Note(id) ON DELETE CASCADE,
            FOREIGN KEY(noteId) REFERENCES Note(id) ON DELETE SET NULL)""")
        db.execSQL("CREATE INDEX index_Excerpt_snapshotId ON Excerpt(snapshotId)")
        db.execSQL("CREATE INDEX index_Excerpt_noteId ON Excerpt(noteId)")
        db.execSQL("""CREATE TABLE ExcerptTag (excerptId TEXT NOT NULL, tagId TEXT NOT NULL,
            PRIMARY KEY(excerptId, tagId),
            FOREIGN KEY(excerptId) REFERENCES Excerpt(id) ON DELETE CASCADE,
            FOREIGN KEY(tagId) REFERENCES Tag(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_ExcerptTag_tagId ON ExcerptTag(tagId)")
    }
}

object PracticeMigration : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Page ADD COLUMN rightMargin REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Page ADD COLUMN bottomMargin REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Page ADD COLUMN retryFrom TEXT")
        db.execSQL("ALTER TABLE Layer ADD COLUMN hiddenForRetry INTEGER NOT NULL DEFAULT 0")
    }
}
