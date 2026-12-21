package kr.ocrnote.data

import androidx.room.*
import java.util.UUID
import kotlinx.coroutines.flow.Flow

enum class SearchKind { TITLE, TEXT, OCR, LINK, PDF }

// 저장하거나 고칠 때 함께 갱신하는 미리 만든 색인. norm은 띄어쓰기를 없앤 소문자, cho는 초성이다.
@Entity(foreignKeys = [ForeignKey(Note::class, ["id"], ["noteId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("noteId"), Index("pageId"), Index("kind")])
data class SearchEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: String, val pageId: String?, val kind: SearchKind,
    val text: String, val norm: String, val cho: String,
    val x: Float = 0f, val y: Float = 0f, val w: Float = 0f, val h: Float = 0f,
)

data class SearchHit(@Embedded val entry: SearchEntry, val title: String, val pageNumber: Int?)

@Entity
data class Tag(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String, val color: Int, val position: Int = 0,
)

// 발췌는 잘라 둔 내용(snapshotId 공책)과 원래 자리(noteId·pageId·영역)를 함께 기억한다.
// 원본 공책이 지워지면 noteId만 비고 발췌는 남는다.
@Entity(foreignKeys = [
    ForeignKey(Note::class, ["id"], ["snapshotId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(Note::class, ["id"], ["noteId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("snapshotId"), Index("noteId")])
data class Excerpt(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val snapshotId: String, val noteId: String?, val pageId: String?,
    val x: Float, val y: Float, val w: Float, val h: Float,
    val text: String = "", val noteTitle: String = "", val pageNumber: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(primaryKeys = ["excerptId", "tagId"], indices = [Index("tagId")], foreignKeys = [
    ForeignKey(Excerpt::class, ["id"], ["excerptId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(Tag::class, ["id"], ["tagId"], onDelete = ForeignKey.CASCADE)])
data class ExcerptTag(val excerptId: String, val tagId: String)

// alive: 원래 쪽이 아직 있는가. bundleId: 원본이 속한 교재 묶음.
data class ExcerptRow(@Embedded val excerpt: Excerpt, val alive: Boolean, val bundleId: String?)

@Dao
interface SearchDao {
    @Query("DELETE FROM SearchEntry WHERE noteId=:id") fun clearIndex(id: String)
    @Query("DELETE FROM SearchEntry WHERE noteId=:id AND kind!='PDF'") fun clearContent(id: String)
    @Query("""DELETE FROM SearchEntry WHERE noteId=:id AND kind='PDF'
        AND pageId NOT IN (SELECT id FROM Page WHERE noteId=:id)""") fun clearGonePdf(id: String)
    @Query("DELETE FROM SearchEntry WHERE noteId=:id AND kind='TITLE'") fun clearTitle(id: String)
    @Insert fun insertEntries(entries: List<SearchEntry>)

    @Query("""SELECT id FROM Note WHERE id NOT IN (SELECT noteId FROM SearchEntry WHERE kind='TITLE')
        AND id NOT IN (SELECT snapshotId FROM Excerpt)""")
    fun unindexed(): List<String>

    @Query("""SELECT * FROM Page WHERE pdfId IS NOT NULL AND pdfPage IS NOT NULL
        AND noteId NOT IN (SELECT snapshotId FROM Excerpt)
        AND NOT EXISTS (SELECT 1 FROM SearchEntry s WHERE s.pageId=Page.id AND s.kind='PDF')""")
    fun unindexedPdfPages(): List<Page>

    @Query("""SELECT s.*, n.title AS title, p.position + 1 AS pageNumber FROM SearchEntry s
        JOIN Note n ON n.id=s.noteId LEFT JOIN Page p ON p.id=s.pageId
        WHERE n.trashed=0 AND s.norm LIKE '%' || :key || '%' ESCAPE '\' AND (:note IS NULL OR s.noteId=:note)
        ORDER BY n.updatedAt DESC, s.noteId, p.position, s.y, s.id LIMIT 300""")
    fun byText(key: String, note: String?): List<SearchHit>

    @Query("""SELECT s.*, n.title AS title, p.position + 1 AS pageNumber FROM SearchEntry s
        JOIN Note n ON n.id=s.noteId LEFT JOIN Page p ON p.id=s.pageId
        WHERE n.trashed=0 AND s.cho LIKE '%' || :key || '%' ESCAPE '\' AND (:note IS NULL OR s.noteId=:note)
        ORDER BY n.updatedAt DESC, s.noteId, p.position, s.y, s.id LIMIT 300""")
    fun byInitials(key: String, note: String?): List<SearchHit>

    @Query("SELECT * FROM Tag ORDER BY position, name") fun tags(): Flow<List<Tag>>
    @Query("SELECT COUNT(*) FROM Tag WHERE id=:id") fun tagCount(id: String): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun insertTag(tag: Tag)
    @Query("DELETE FROM Tag WHERE id=:id") fun deleteTag(id: String)
    @Query("SELECT * FROM ExcerptTag") fun excerptTags(): Flow<List<ExcerptTag>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun insertExcerptTags(rows: List<ExcerptTag>)
    @Query("DELETE FROM ExcerptTag WHERE excerptId=:excerpt AND tagId=:tag") fun removeExcerptTag(excerpt: String, tag: String)
    @Insert fun insertExcerpt(excerpt: Excerpt)
    @Query("SELECT * FROM Excerpt WHERE id=:id") fun excerpt(id: String): Excerpt?

    @Query("""SELECT e.*, EXISTS(SELECT 1 FROM Page p WHERE p.id=e.pageId AND p.noteId=e.noteId) AS alive,
        COALESCE((SELECT m.bookId FROM Member m WHERE m.noteId=e.noteId LIMIT 1),
            (SELECT b.bookId FROM StudyBundle b WHERE b.bookId=e.noteId)) AS bundleId
        FROM Excerpt e ORDER BY e.createdAt DESC""")
    fun excerpts(): Flow<List<ExcerptRow>>
}
