package kr.ocrnote.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity
data class Note(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
)

enum class BlockType { TEXT, IMAGE }

@Entity(
    foreignKeys = [ForeignKey(
        entity = Note::class, parentColumns = ["id"], childColumns = ["noteId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("noteId", "position")],
)
data class NoteBlock(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val position: Int = 0,
    val type: BlockType = BlockType.TEXT,
    val text: String = "",
    val imagePath: String? = null,
)

data class Summary(@Embedded val note: Note, val preview: String?)

@Dao
interface NoteDao {
    @Query("""
        SELECT *, (SELECT substr(text, 1, 60) FROM NoteBlock
          WHERE noteId = Note.id AND type = 'TEXT' ORDER BY position LIMIT 1) AS preview
        FROM Note ORDER BY updatedAt DESC
    """)
    fun summaries(): Flow<List<Summary>>

    @Query("SELECT * FROM NoteBlock WHERE noteId = :id ORDER BY position")
    fun blocks(id: String): List<NoteBlock>

    @Query("SELECT * FROM Note WHERE id = :id")
    fun note(id: String): Note?

    @Upsert fun put(note: Note)
    @Insert fun insert(blocks: List<NoteBlock>)
    @Query("DELETE FROM NoteBlock WHERE noteId = :id")
    fun clearBlocks(id: String)

    @Query("DELETE FROM Note WHERE id = :id")
    fun delete(id: String)
}

@Database(entities = [Note::class, NoteBlock::class], version = 1, exportSchema = true)
abstract class NoteDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
}
