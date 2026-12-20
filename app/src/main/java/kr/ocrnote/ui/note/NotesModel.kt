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
import kr.ocrnote.scan.*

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
    private var saved by mutableStateOf<Document?>(null)
    val isSaved get() = document === saved
    private var anchor: String? = null
    var scrollTo by mutableStateOf<Int?>(null)
    internal var importing by mutableStateOf<ImportStep?>(null)
    private var importJob: Job? = null
    private var pdf: AndroidPages? = null

    fun focus(id: String) { anchor = id }

    fun cancelImport() {
        importJob?.cancel()
        importJob = null
        importing = null
        releasePdf()
    }

    private fun releasePdf() {
        val pages = pdf ?: return
        pdf = null
        viewModelScope.launch(Dispatchers.IO + NonCancellable) { pages.close() }
    }

    private fun runImport(message: String, action: suspend () -> Unit) {
        importing = ImportStep.Progress(message)
        importJob = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                releasePdf()
                importing = ImportStep.Failure(when (e) {
                    is SecurityException -> "암호가 걸렸거나 접근할 수 없는 파일입니다."
                    is ModelUnavailable -> "한글 인식 모델을 준비하지 못했어요. 연결을 확인해 주세요."
                    else -> "가져오지 못했어요. 파일과 저장 공간을 확인해 주세요."
                })
            }
        }
    }

    fun readImport(uri: Uri?) {
        if (uri == null) return cancelImport()
        runImport("자료 여는 중") {
            val app = getApplication<Application>()
            var opened: AndroidPages? = null
            try {
                val step = withContext(Dispatchers.IO) {
                    app.withImportFile { file ->
                        val resolver = app.contentResolver
                        checkNotNull(resolver.openInputStream(uri)).use { input ->
                            file.outputStream().use { output ->
                                val buffer = ByteArray(65536)
                                while (true) {
                                    ensureActive()
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    output.write(buffer, 0, n)
                                }
                            }
                        }
                        val header = ByteArray(5)
                        file.inputStream().use { it.read(header) }
                        if (header.decodeToString() == "%PDF-" || resolver.getType(uri) == "application/pdf") {
                            // 열린 파일 디스크립터는 캐시 경로 삭제 후에도 유효하다.
                            val pages = AndroidPages(file)
                            opened = pages
                            check(pages.count > 0)
                            ImportStep.Pages(pages, pages.count)
                        } else ImportStep.Crop(readPhoto(file))
                    }
                }
                pdf = opened
                opened = null
                importing = step
            } finally {
                opened?.close()
            }
        }
    }

    fun page(index: Int) {
        val pages = pdf ?: return
        runImport("쪽 여는 중") {
            val bitmap = withContext(Dispatchers.IO) { pages.render(index) }
            releasePdf()
            importing = ImportStep.Crop(bitmap)
        }
    }

    internal fun insert(crop: ImportStep.Crop, mode: ImportMode) {
        runImport(if (mode == ImportMode.IMAGE) "그림 준비 중" else "한글 인식 모델 준비 중") {
            val app = getApplication<Application>()
            val selection = try {
                withContext(Dispatchers.Default) {
                    selectRegion(crop.source, crop.box, mode) { bitmap ->
                        fun status(label: String) {
                            launch(Dispatchers.Main) { importing = ImportStep.Progress(label) }
                        }
                        recognizePage(app, bitmap, { status("한글 인식 모델 받는 중") }, { status("글자 인식 중") })
                    }
                }
            } catch (_: NoImportText) {
                importing = ImportStep.Empty(crop)
                return@runImport
            }
            importing = ImportStep.Progress("노트에 저장 중", cancelable = false)
            writes.withLock {
                val doc = checkNotNull(document)
                val (next, index) = withContext(Dispatchers.IO) {
                    store.insertSelection(app, doc, anchor, mode, selection)
                }
                saved = next
                document = next
                error = null
                scrollTo = index
            }
            importing = null
        }
    }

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
        writes.withLock {
            withContext(Dispatchers.IO) { store.delete(id) }
            if (document?.note?.id == id) {
                timer?.cancel()
                leaveEditor()
            }
        }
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

    fun text(id: String, value: String) = edit {
        focus(id)
        map { if (it.id == id) it.copy(text = value) else it }
    }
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
        leaveEditor()
    }

    private fun leaveEditor() {
        state.remove<String>("noteId")
        document = null
        anchor = null
        scrollTo = null
        saved = null
    }

    override fun onCleared() {
        releasePdf()
        db.close()
    }
}
