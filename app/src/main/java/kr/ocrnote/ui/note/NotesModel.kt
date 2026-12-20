package kr.ocrnote.ui.note

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*

class NotesModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, NoteDatabase::class.java, "notes.db").build()
    val store = NoteStore(db, app.filesDir)
    var document by mutableStateOf<Document?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var timer: Job? = null
    private val writes = Mutex()
    private var saved: Document? = null

    init {
        state.get<String>("noteId")?.let { open(it) }
    }

    private fun perform(message: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = message
            } finally {
                busy = false
            }
        }
    }

    fun open(id: String? = null) = perform("노트를 열 수 없습니다.") {
        val loaded = withContext(Dispatchers.IO) {
            if (id == null) Document(Note(), emptyList()).also(store::save)
            else store.load(id)
        } ?: return@perform
        state["noteId"] = loaded.note.id
        saved = loaded.copy(blocks = loaded.blocks.ifEmpty { listOf(NoteBlock(noteId = loaded.note.id)) })
        document = saved
    }

    fun delete(id: String) = perform("노트를 삭제할 수 없습니다.") {
        withContext(Dispatchers.IO) { store.delete(id) }
    }

    private fun change(next: Document) {
        document = next.copy(note = next.note.copy(updatedAt = System.currentTimeMillis()))
        timer?.cancel()
        timer = viewModelScope.launch {
            delay(450)
            flush(discardEmpty = false)
        }
    }

    fun title(value: String) {
        val doc = document ?: return
        change(doc.copy(note = doc.note.copy(title = value)))
    }

    private fun edit(transform: List<NoteBlock>.() -> List<NoteBlock>) {
        val doc = document ?: return
        change(doc.copy(blocks = doc.blocks.transform()))
    }

    fun text(id: String, value: String) = edit { map { if (it.id == id) it.copy(text = value) else it } }
    fun move(id: String, offset: Int) = edit { moveBlock(indexOfFirst { it.id == id }, offset) }
    fun remove(id: String) = edit { deleteBlock(indexOfFirst { it.id == id }) }
    fun addText() = edit { insertBlock(NoteBlock(noteId = checkNotNull(document).note.id)) }

    fun photo(uri: Uri) = perform("사진을 넣을 수 없습니다.") {
        val doc = document ?: return@perform
        val path = withContext(Dispatchers.IO) {
            checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use(store::copyImage)
        }
        val block = NoteBlock(noteId = doc.note.id, type = BlockType.IMAGE, imagePath = path)
        edit { insertBlock(block) }
        persist()
    }

    private suspend fun persist(discardEmpty: Boolean = false) = writes.withLock {
        val current = document ?: return@withLock
        if (discardEmpty || current !== saved) {
            withContext(Dispatchers.IO) { store.save(current, discardEmpty) }
            saved = current
            error = null
        }
    }

    fun flush() = flush(discardEmpty = true)

    private fun flush(discardEmpty: Boolean) {
        viewModelScope.launch {
            try {
                persist(discardEmpty)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "저장하지 못했습니다. 뒤로 가면 다시 시도합니다."
            }
        }
    }

    fun close() = perform("저장하지 못했습니다. 다시 시도해 주세요.") {
        timer?.cancel()
        persist(discardEmpty = true)
        state.remove<String>("noteId")
        document = null
        saved = null
    }

    override fun onCleared() {
        db.close()
    }
}
