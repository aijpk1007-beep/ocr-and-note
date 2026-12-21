package kr.ocrnote.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kr.ocrnote.core.note.Recall
import kr.ocrnote.core.note.nextInterval

// 쪽 저장 때 획이 삭제 후 재삽입되므로 획에 CASCADE를 걸지 않는다.
// enabled가 null이면 오답 설정을 따른다. 날짜는 현지 달력의 epochDay.
@Entity
data class Review(@PrimaryKey val id: String, val enabled: Boolean?, val due: Long, val days: Int)

@Entity
data class ReviewLog(@PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val target: String, val day: Long, val recall: Recall, val days: Int)

object ReviewMigration : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE Review (id TEXT NOT NULL PRIMARY KEY, enabled INTEGER,
            due INTEGER NOT NULL, days INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE ReviewLog (sequence INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            target TEXT NOT NULL, day INTEGER NOT NULL, recall TEXT NOT NULL, days INTEGER NOT NULL)""")
    }
}

data class ReviewCard(val id: String, val snapshot: String?, val note: String?, val page: String?,
    val due: Long, val days: Int)

@Dao
abstract class ReviewDao {
    // 테이프는 직접 선택한 획만 조회한다. 삭제된 원본은 복습 수에서 제외한다.
    @Query("""SELECT e.id, e.snapshotId AS snapshot, p.noteId AS note, p.id AS page,
            IFNULL(r.due,0) AS due, IFNULL(r.days,0) AS days
        FROM Excerpt e LEFT JOIN Review r ON r.id=e.id
        LEFT JOIN Page p ON p.id=e.pageId AND p.noteId=e.noteId
        WHERE NOT EXISTS (SELECT 1 FROM Note WHERE id=e.noteId AND trashed=1) AND (r.enabled=1 OR (r.enabled IS NULL AND :auto AND EXISTS (
            SELECT 1 FROM ExcerptTag et JOIN Tag t ON t.id=et.tagId
            WHERE et.excerptId=e.id AND t.name='오답')))
        UNION ALL
        SELECT r.id, NULL, p.noteId, p.id, r.due, r.days FROM Review r
        JOIN Stroke s ON s.id=r.id JOIN Layer l ON l.id=s.layerId JOIN Page p ON p.id=l.pageId
        WHERE NOT EXISTS (SELECT 1 FROM Note WHERE id=p.noteId AND trashed=1) AND r.enabled=1 AND s.tool='TAPE' ORDER BY due, 1""")
    abstract fun cards(auto: Boolean): Flow<List<ReviewCard>>

    @Query("SELECT * FROM Review WHERE id=:id")
    abstract fun get(id: String): Review?
    @Upsert abstract fun save(review: Review)
    @Insert abstract fun record(log: ReviewLog)

    @Transaction
    open fun select(id: String, enabled: Boolean) {
        save((get(id) ?: Review(id, null, 0, 0)).copy(enabled = enabled))
    }

    @Transaction
    open fun rate(id: String, today: Long, recall: Recall) {
        val previous = get(id) ?: Review(id, null, 0, 0)
        if (previous.due > today || previous.enabled == false) return
        val days = nextInterval(previous.days, recall)
        save(previous.copy(due = today + days, days = days))
        record(ReviewLog(target = id, day = today, recall = recall, days = days))
    }
}
