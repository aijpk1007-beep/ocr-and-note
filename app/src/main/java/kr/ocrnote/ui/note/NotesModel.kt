package kr.ocrnote.ui.note

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.ocrnote.Recorder
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.scan.*
import kr.ocrnote.pdf.*

internal fun Context.coverBitmap(key: String): Bitmap = withImportFile { file ->
    val uri = Uri.parse(key.removePrefix("pending:"))
    checkNotNull(contentResolver.openInputStream(uri)).use { input ->
        file.outputStream().use { input.copyTo(it) }
    }
    val source = readPhoto(file)
    val result = Bitmap.createBitmap(710, 1000, Bitmap.Config.ARGB_8888)
    val scale = maxOf(710f / source.width, 1000f / source.height)
    Canvas(result).apply {
        translate((710 - source.width * scale) / 2, (1000 - source.height * scale) / 2)
        scale(scale, scale)
        drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    source.recycle()
    result
}

class NotesModel private constructor(app: Application, private val state: SavedStateHandle,
    internal val db: NoteDatabase, private val parent: NotesModel?) : AndroidViewModel(app) {
    constructor(app: Application, state: SavedStateHandle) : this(
        app, state, app.notesDatabase()
    )
    internal constructor(app: Application, state: SavedStateHandle, db: NoteDatabase) : this(app, state, db, null)

    internal var shareBook by mutableStateOf<String?>(null)
    internal val backups = BackupState()
    private val modelJob = viewModelScope.coroutineContext.job
    internal lateinit var cleanup: Job
        private set

    // 화면 수집이 끝나면 emitAll이 채널을 취소한다. 먼저 모델이 끝나도 Room 조회는
    // viewModelScope의 자식이므로 DB를 닫기 전에 진행 중인 쿼리까지 기다릴 수 있다.
    private fun <T> Flow<T>.inModel() = flow {
        emitAll(this@inModel.produceIn(viewModelScope))
    }

    internal var autoReview by mutableStateOf(app.reviewPrefs.getBoolean("auto", false))
    internal fun reviews(auto: Boolean) = db.reviews().cards(auto).inModel()
    internal fun reviewAction(block: (ReviewDao) -> Unit) = perform("복습을 저장하지 못했습니다.") {
        withContext(Dispatchers.IO) { block(db.reviews()) }
    }

    internal suspend fun reviewContent(card: ReviewCard) = readFromScreen {
        db.runInTransaction<ReviewContent?> {
            if (card.snapshot != null) {
                val e = db.search().excerpt(card.id) ?: return@runInTransaction null
                val sheet = store.firstSheet(card.snapshot) ?: return@runInTransaction null
                ReviewContent(sheet, card.page?.let { Flash(it, e.x, e.y, e.w, e.h) },
                    "${e.noteTitle.ifBlank { "발췌" }} · ${e.pageNumber}쪽")
            } else {
                val page = card.page?.let(db.notes()::page) ?: return@runInTransaction null
                val sheet = store.readSheet(page)
                val tape = sheet.strokes.find { it.id == card.id } ?: return@runInTransaction null
                val box = Picked(strokes = listOf(tape)).bounds
                ReviewContent(sheet.copy(layers = sheet.layers.map {
                    if (it.id == tape.layerId) it.copy(visible = true) else it
                }), Flash(page.id, box.x, box.y, box.w, box.h), "가리개 · ${page.position + 1}쪽")
            }
        }
    }

    val textbooks = db.notes().textbooks().inModel()
    val books = db.notes().books().inModel()
    val folders = db.notes().folders().inModel()
    var folder by mutableStateOf(state.get<String>("folder"))
        private set

    internal val studyPages = db.notes().studyPages().inModel()
    internal val linkedPages = db.notes().linkedPages().inModel()
    internal fun backlinks(id: String) = db.notes().backlinks(id).inModel()
    internal var jump by mutableStateOf<Backlink?>(null)
    internal val tabs = db.notes().tabs().inModel()
    internal val bundles = db.notes().bundles().inModel()
    internal var paired by mutableStateOf(false)
    internal val links = LinkSession(this)
    private val children = androidx.lifecycle.ViewModelStore()
    private val partnerModel = lazy {
        val factory = androidx.lifecycle.viewmodel.viewModelFactory {
            initializer { NotesModel(getApplication(), SavedStateHandle(), db, this@NotesModel) }
        }
        androidx.lifecycle.ViewModelProvider(children, factory)[NotesModel::class.java]
    }
    internal val partner by partnerModel

    internal fun manage(member: Member? = null, remove: Boolean = false, new: Note? = null) =
        perform("묶음을 저장할 수 없습니다.") {
            val id = document!!.note.id
            withContext(Dispatchers.IO) {
                db.runInTransaction {
                    db.notes().create(StudyBundle(id))
                    if (new != null) store.save(Document(new))
                    if (member != null) {
                        if (remove) db.notes().remove(member) else db.notes().put(member)
                    }
                }
            }
        }

    internal fun switchTo(id: String?, page: String? = null) = perform("공책을 열 수 없습니다.") {
        timer?.cancel()
        persist()
        val next = withContext(Dispatchers.IO) { id?.let(store::load) }
        clearSelection()
        editing = null
        restoreView(next, page)
        scrollTo = current.takeIf { page != null }
        saved = next
        document = next
        if (parent == null) state["noteId"] = id
    }

    private suspend fun <T> readFromScreen(query: () -> T): T {
        val read = viewModelScope.async(Dispatchers.IO) { query() }
        return try { read.await() } finally { read.cancel() }
    }

    internal suspend fun firstSheet(id: String) = readFromScreen { store.firstSheet(id) }

    internal suspend fun source(link: SourceLink): Sheet? {
        document?.sheets?.find { it.page.id == link.pageId }?.let { return it }
        return readFromScreen {
            db.runInTransaction<Sheet?> { db.notes().page(link.pageId)?.let(store::readSheet) }
        }
    }

    internal fun connect(target: DropTarget, link: SourceLink, bitmap: Bitmap?, read: Boolean) =
        perform("연결을 만들 수 없습니다.") {
            val doc = document ?: return@perform
            val sheet = doc.sheets.first { it.page.id == target.page }
            if (!writable(sheet)) return@perform
            val app = getApplication<Application>()
            val text = if (!read || bitmap == null) "" else withContext(Dispatchers.Default) {
                try {
                    selectRegion(bitmap, PixelBox(0,0,bitmap.width,bitmap.height), ImportMode.TEXT) {
                        recognizePage(app, it, {}, {})
                    }.texts.joinToString("\n")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep the original region accessible when local recognition is unavailable.
                    ""
                }
            }
            if (read && text.isBlank()) error = "글자를 인식하지 못해 링크만 넣었습니다."
            val path = if (bitmap == null || read) null else withContext(Dispatchers.IO) {
                app.withImportFile { file ->
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    file.inputStream().use(store::copyImage)
                }
            }
            val box = linkPlacement(target.at, sheet.page.width, sheet.page.height, text,
                if (path == null) null else bitmap!!.width.toFloat() / bitmap.height)
            val element = Element(layerId = sheet.activeId, z = sheet.nextZ(),
                type = if (path == null) BlockType.TEXT else BlockType.IMAGE,
                x = box.x, y = box.y, w = box.w, h = box.h, text = text, imagePath = path,
                link = link.copy(label = link.label.ifBlank { text.take(18).ifBlank { "연결" } }))
            val edit = Edit.Group(sheet.page.id, sheet.activeId, Picked(), Picked(elements = listOf(element)), sheet.activeId)
            history.record(edit)
            replaceSheet(doc, edit.apply(sheet, false))
        }

    fun enter(id: String?) {
        folder = id
        state["folder"] = id
    }

    fun addFolder(value: Folder) = perform("폴더를 만들 수 없습니다.") {
        withContext(Dispatchers.IO) { db.notes().insert(value) }
    }

    private fun <T> withCover(note: Note, save: (Note) -> T): T {
        if (!note.cover.startsWith("pending:")) return save(note)
        val key = store.copyCover(getApplication<Application>().coverBitmap(note.cover))
        try {
            return save(note.copy(cover = key))
        } catch (e: Exception) {
            store.image(key.removePrefix("photo:")).delete()
            throw e
        }
    }

    fun update(note: Note) = perform("공책을 변경할 수 없습니다.") {
        withContext(Dispatchers.IO) { withCover(note) { store.update(it.copy(updatedAt = System.currentTimeMillis())) } }
    }

    val store: NoteStore = parent?.store ?: NoteStore(db, app.filesDir, app.cacheDir) { path ->
        clipboard?.elements?.any { it.imagePath == path } == true || histories.values.any { it.keeps(path) }
    }
    // 마이크 권한을 거부하면 녹음 단추를 끈다. 설정에서 허용한 뒤 앱을 다시 열면 풀린다.
    internal var micDenied by mutableStateOf(false)
    internal var recordingError by mutableStateOf<String?>(null)
    internal val player = LecturePlayer(app.filesDir, store)
    internal fun deleteRecording(recording: Recording) = perform("녹음을 지울 수 없습니다.") {
        withContext(Dispatchers.IO) { store.deleteRecording(recording.id) }
        player.forget(recording.id)
        // 메모리의 필기에서도 시점을 지워야 다음 저장 때 되살아나지 않는다.
        fun forget(doc: Document?) = doc?.copy(sheets = doc.sheets.map { sheet ->
            sheet.copy(
                strokes = sheet.strokes.map { if (it.recordingId == recording.id) it.copy(recordingId = null, recordingMs = 0) else it },
                elements = sheet.elements.map { if (it.recordingId == recording.id) it.copy(recordingId = null, recordingMs = 0) else it })
        })
        document = forget(document)
        saved = forget(saved)
    }

    /** 녹음 중이면 지금 쓰는 필기에 붙일 시점. 다른 공책을 쓰고 있으면 붙이지 않는다. */
    internal fun stamp(deltas: List<Int> = emptyList()): Stamp? {
        val live = Recorder.live?.takeIf { it.noteId == document?.note?.id } ?: return null
        return Stamp(live.id, strokeStartMs(android.os.SystemClock.elapsedRealtime() - live.startedAt, deltas))
    }
    internal val export = NoteExport(app, viewModelScope, store, state)
    var document by mutableStateOf<Document?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    internal val ink: InkSettings = parent?.ink ?: InkSettings(app)
    internal val recognized = android.util.LruCache<String, List<List<PdfBox>>>(16)
    private val histories: java.util.concurrent.ConcurrentHashMap<String, EditHistory> = parent?.histories ?: java.util.concurrent.ConcurrentHashMap<String, EditHistory>()
    internal val history get() = histories.getOrPut(checkNotNull(document).note.id) { EditHistory() }
    private var timer: Job? = null
    private val writes = Mutex()
    private var saved by mutableStateOf<Document?>(null)
    val isSaved get() = saved === document
    var current by mutableIntStateOf(0)
    internal class TextEdit(val id: String, val position: androidx.compose.ui.geometry.Offset? = null) {
        var value by mutableStateOf<androidx.compose.ui.text.input.TextFieldValue?>(null)
        var typing by mutableStateOf<kr.ocrnote.core.note.Letter?>(null)
    }
    internal var editing by mutableStateOf<TextEdit?>(null)
    var selected by mutableStateOf<String?>(null)
    internal val views = app.getSharedPreferences("pageViews", 0)
    // Practice state belongs to the page, even after switching notebooks.
    internal val openedTapes = mutableStateMapOf<String, Boolean>()
    internal var tapeMenu by mutableStateOf<Pair<String, Stroke>?>(null)
    internal val comparing = mutableStateMapOf<String, Boolean>()

    internal var wideScreen = false
    internal var pageView by mutableStateOf(PageView.CONTINUOUS)
    var wholePage by mutableStateOf(false)
    private fun restoreView(doc: Document?, target: String? = null) {
        openedTapes.clear()
        comparing.clear()
        tapeMenu = null
        val id = doc?.note?.id
        val page = target ?: views.getString("$id.page", null)
        current = doc?.sheets?.indexOfFirst { it.page.id == page }?.coerceAtLeast(0) ?: 0
        zoom = views.getFloat("$id.zoom", 1f)
        // 공책만 열었을 때 태블릿 가로라면 두 쪽 펼쳐 보기가 기본이다(PDF 교재와 나란히 보기 쪽은 제외).
        // 한 쪽뿐인 공책은 반쪽이 비므로 한 쪽을 화면 너비에 맞춘다. 어느 쪽이든 기본은 너비 맞춤이다.
        val spread = wideScreen && parent == null && (doc?.sheets?.size ?: 0) > 1 && doc?.sheets?.firstOrNull()?.page?.pdfId == null &&
            views.getString("$id.view", null) == null
        pageView = PageView.entries.find { it.name == views.getString("$id.view", null) }
            ?: if (spread) PageView.DOUBLE else PageView.CONTINUOUS
        wholePage = views.getBoolean("$id.whole", false)
    }

    var zoom by mutableFloatStateOf(1f)
    var scrollTo by mutableStateOf<Int?>(null)
    // 지금 화면 가운데가 닿은 쪽 번호와 쪽 안 비율(가로, 세로). 그림을 화면 가운데에 놓는 데 쓴다.
    internal var viewCenter: Pair<Int, Pair<Float, Float>>? = null
    internal var importing by mutableStateOf<ImportStep?>(null)
    private var importJob: Job? = null
    private var pdf: AndroidPages? = null
    internal val renderer = BookRenderer()
    internal fun bookmark(index: Int, title: String?) {
        val doc = document ?: return
        val sheet = doc.sheets[index]
        replaceSheet(doc, sheet.copy(page = sheet.page.copy(bookmark = title)))
    }

    internal fun bookPdf(uri: Uri?, draft: Note? = null) {
        if (uri == null || busy) return
        val app = getApplication<Application>()
        val after = current
        val original = document
        runImport("PDF 복사 중") {
            val temp = java.io.File.createTempFile("book", ".pdf", app.cacheDir)
            try {
                val id = withContext(Dispatchers.IO) { app.stagePdf(uri, temp) }
                val selected = if (original == null) null else {
                    val choice = CompletableDeferred<Set<Int>>()
                    withContext(Dispatchers.IO) {
                        renderer.open(temp).use { renderer ->
                            withContext(Dispatchers.Main) {
                                importing = ImportStep.PickPdf(renderer, renderer.count, choice)
                            }
                            choice.await()
                        }
                    }
                }
                importing = ImportStep.Progress("PDF 쪽 읽는 중")
                val next = withContext(Dispatchers.IO) {
                    app.openBookPdf(temp).use { source ->
                        if (source.isEncrypted) throw SecurityException()
                        val count = source.numberOfPages
                        val pages = source.bookPages(id, selected) { i ->
                            ensureActive()
                            if (i > 0 && i % 50 == 0) importing = ImportStep.Progress("PDF 쪽 읽는 중 $i/$count")
                        }
                        val doc = original ?: Document(draft ?: Note(title = "PDF 교재", folderId = folder), emptyList())
                        doc.insertPdf(if (original == null) -1 else after, pages)
                            .copy(note = doc.note.copy(updatedAt = System.currentTimeMillis()))
                    }
                }
                importing = ImportStep.Progress("저장 중", false)
                writes.withLock {
                    val imported = withContext(Dispatchers.IO + NonCancellable) {
                        val file = pdfFile(app.filesDir, id)
                        file.parentFile!!.mkdirs()
                        if (!file.exists()) check(temp.renameTo(file))
                        try {
                            withCover(next.note) { note -> next.copy(note = note).also(store::save) }
                        } catch (e: Exception) {
                            store.discardUnusedPdf(id)
                            throw e
                        }
                    }
                    state["noteId"] = next.note.id
                    saved = imported
                    document = imported
                    clearSelection()
                    scrollTo = if (original == null) 0 else after + 1
                    importing = null
                }
            } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
                throw SecurityException()
            } catch (e: java.io.IOException) {
                currentCoroutineContext().ensureActive()
                importing = ImportStep.Failure("PDF가 손상됐거나 읽을 수 없어요. 파일과 저장 공간을 확인해 주세요.")
            } finally {
                temp.delete()
            }
        }
    }


    fun cancelImport() {
        importJob?.cancel()
        importJob = null
        importing = null
        releasePdf()
    }

    private fun releasePdf() {
        val pages = pdf ?: return
        pdf = null
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(Dispatchers.IO + NonCancellable) { pages.close() }
        }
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

    internal fun replaceElement(pageId: String, before: Element, after: Element?, cut: Boolean = false) {
        val doc = document ?: return
        val sheet = doc.sheets.find { it.page.id == pageId } ?: return
        if (sheet.page.retryFrom != null && (before.layerId != sheet.activeId || (after != null && after.layerId != sheet.activeId))) return
        if (before !in sheet.elements || before == after) return
        val source = Picked(elements = listOf(before))
        if (cut) clipboard = source
        val edit = Edit.Group(pageId, before.layerId, source, Picked(elements = listOfNotNull(after)),
            after?.layerId ?: before.layerId)
        history.record(edit)
        replaceSheet(doc, edit.apply(sheet, false))
        if (after == null || after.layerId != before.layerId) clearSelection()
    }

    internal fun pictureAction(image: Element, read: Boolean,
        recognize: suspend (Bitmap) -> kr.ocrnote.core.scan.OcrPage = { bitmap ->
            recognizePage(getApplication<Application>(), bitmap, {}, {})
        },
    ) = runImport(if (read) "글자 인식 중" else "그림 준비 중") {
        val bitmap = withContext(Dispatchers.IO) { readPhoto(store.image(checkNotNull(image.imagePath))) }
        if (!read) {
            importing = ImportStep.Crop(bitmap, image)
            return@runImport
        }
        val result = try {
            withContext(Dispatchers.Default) {
                selectRegion(bitmap, ImportStep.Crop(bitmap).box, ImportMode.TEXT, recognize)
            }
        } catch (_: NoImportText) {
            importing = ImportStep.Failure("읽을 글자가 없습니다.")
            return@runImport
        }
        val doc = checkNotNull(document)
        val index = doc.sheets.indexOfFirst { image in it.elements }
        val sheet = doc.sheets[index]
        if (sheet.page.retryFrom != null && image.layerId != sheet.activeId) return@runImport
        val text = result.texts.joinToString("\n")
        val box = image.box.textBelow(text)
        if (box.y + box.h <= sheet.page.height) {
            val label = Element(layerId = image.layerId, z = sheet.nextZ(image.layerId), type = BlockType.TEXT,
                x = box.x, y = box.y, w = box.w, h = box.h, text = text)
            val edit = Edit.Group(sheet.page.id, image.layerId, Picked(), Picked(elements = listOf(label)), image.layerId)
            history.record(edit)
            replaceSheet(doc, edit.apply(sheet, false))
            selected = label.id
        } else {
            val pages = doc.sheets.toMutableList()
            pages.add(index + 1, doc.newSheet(index + 1))
            val (next, page) = doc.copy(sheets = pages).insert(index + 1, listOf(Content(text)))
            change(next)
            scrollTo = page
            clearSelection()
        }
        importing = null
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
            val target = crop.target
            if (target != null) {
                val sheet = checkNotNull(document).sheets.first { target in it.elements }
                val path = withContext(Dispatchers.IO) {
                    app.withImportFile { file ->
                        file.outputStream().use { check(selection.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                        file.inputStream().use { store.copyCrop(checkNotNull(target.imagePath), it) }
                    }
                }
                val box = target.box.crop(crop.box, crop.source.width, crop.source.height)
                replaceElement(sheet.page.id, target, target.copy(imagePath = path, x = box.x, y = box.y, w = box.w, h = box.h))
                importing = null
                return@runImport
            }
            writes.withLock {
                val doc = checkNotNull(document)
                val (next, index) = withContext(Dispatchers.IO) {
                    store.insertSelection(app, doc, current, mode, selection, viewCenter?.takeIf { it.first == current }?.second)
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
        if (parent == null) viewModelScope.launch(Dispatchers.IO) {
            try {
                store.ensureTags()
                store.ensureIndex()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 색인은 다음에 다시 채운다. 내용은 로그에 남기지 않는다.
            }
        }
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

    fun copyBook(id: String) = perform("공책을 복제할 수 없습니다.") {
        withContext(Dispatchers.IO) { store.copyBook(id) }
    }

    fun setFavorite(notes: List<Note>, on: Boolean) = perform("즐겨찾기를 변경할 수 없습니다.") {
        withContext(Dispatchers.IO) { notes.forEach { store.update(it.copy(favorite = on)) } }
    }

    internal fun open(id: String? = null, newBook: Document? = null, page: String? = null, spot: Flash? = null, image: Uri? = null) = perform("노트를 열 수 없습니다.") {
        val loaded = withContext(Dispatchers.IO) {
            if (id == null) {
                val draft = newBook ?: Document(Note())
                withCover(draft.note) { note ->
                    val clean = draft.copy(note = note)
                    if (image == null) clean.also(store::save) else {
                        val path = checkNotNull(getApplication<Application>().contentResolver.openInputStream(image))
                            .use(store::copyImage)
                        try {
                            val page = clean.sheets.first().page
                            val base = Layer(pageId = page.id, name = "속지")
                            val ink = Layer(pageId = page.id, position = 1)
                            val ratio = imageRatio(store.image(path))
                            val w = minOf(page.width, page.height * ratio)
                            val h = w / ratio
                            val picture = Element(layerId = base.id, z = 0, type = BlockType.IMAGE,
                                x = (page.width - w) / 2, y = (page.height - h) / 2, w = w, h = h, imagePath = path)
                            Document(note, listOf(Sheet(page, listOf(base, ink), listOf(picture)))).also(store::save)
                        } catch (e: Exception) {
                            store.image(path).delete()
                            throw e
                        }
                    }
                }
            }
            else store.load(id)
        } ?: return@perform
        state["noteId"] = loaded.note.id
        restoreView(loaded, page)
        saved = loaded
        document = saved
        if (page != null) scrollTo = current
        flash = spot
    }

    /** 찾은 자리·발췌의 원래 자리로 가서 그 영역을 잠깐 반짝인다. */
    internal fun go(noteId: String, pageId: String?, spot: Flash?) {
        val doc = document
        when {
            doc == null -> open(noteId, page = pageId, spot = spot)
            doc.note.id != noteId -> {
                switchTo(noteId, pageId)
                flash = spot
            }
            else -> {
                val index = doc.sheets.indexOfFirst { it.page.id == pageId }
                if (index >= 0) {
                    current = index
                    scrollTo = index
                }
                flash = spot
            }
        }
    }

    internal var flash by mutableStateOf<Flash?>(null)

    // 바로가기를 누른 순간 반짝이는 칸
    internal var pressed by mutableStateOf<Flash?>(null)

    /** 바로가기를 눌러 같은 공책의 다른 쪽으로 이동한다. */
    internal fun followShortcut(from: Sheet, hit: ShortcutHit) {
        pressed = Flash(from.page.id, hit.box.x, hit.box.y, hit.box.w, hit.box.h)
        current = hit.index
        scrollTo = hit.index
        clearSelection()
    }

    internal fun addShortcut(pageId: String, area: PaperBox, target: String) {
        val doc = document ?: return
        val sheet = doc.sheets.find { it.page.id == pageId } ?: return
        if (busy) return
        val pad = 4f
        val x = (area.x - pad).coerceAtLeast(0f)
        val y = (area.y - pad).coerceAtLeast(0f)
        replaceSheet(doc, sheet.copy(shortcuts = sheet.shortcuts + Shortcut(pageId = pageId, x = x, y = y,
            w = minOf(area.w + 2 * pad, sheet.page.width - x), h = minOf(area.h + 2 * pad, sheet.page.height - y),
            targetPageId = target)))
        clearSelection()
    }

    internal fun removeShortcut(pageId: String, id: String) {
        val doc = document ?: return
        val sheet = doc.sheets.find { it.page.id == pageId } ?: return
        if (!busy) replaceSheet(doc, sheet.copy(shortcuts = sheet.shortcuts.filter { it.id != id }))
    }

    /** 세트의 현재 쪽과 같은 모양 쪽을 바로 뒤에 더한다(예: 이 장에 쪽 더하기). */
    internal fun addSetPage(index: Int) {
        val doc = document ?: return
        val source = doc.sheets.getOrNull(index)?.page?.takeIf { it.paper == Paper.SET && it.spec != null } ?: return
        if (busy) return
        val spec = source.spec!!
        val copy = Sheet(Page(noteId = doc.note.id, position = index + 1, paper = Paper.SET, width = source.width,
            height = source.height, paperColor = source.paperColor,
            paperData = spec.copy(args = spec.args + ("x" to "1")).encode()))
        updatePages(doc, doc.sheets.toMutableList().apply { add(index + 1, copy) })
        scrollTo = index + 1
    }

    internal suspend fun search(query: String, note: String? = null): List<SearchHit> =
        withContext(Dispatchers.IO) { store.find(query, note) }

    // 공책 안 찾기 상태. 공책을 닫아도 검색어는 남겨 둔다.
    internal val finder = NoteFinder()

    // 발췌 만들기: 대상이 정해지면 태그 고르기 창이 뜬다.
    internal var excerptTarget by mutableStateOf<Pair<String, Picked>?>(null)
        private set

    // 선택 말풍선이 떠 있으면 키보드가 올라올 때 화면이 계속 다시 배치되므로 선택을 닫고 창을 연다.
    internal fun startExcerpt(pageId: String, items: Picked) {
        if (items.empty) return
        clearSelection()
        excerptTarget = pageId to items
    }

    internal fun cancelExcerpt() { excerptTarget = null }
    internal val tags = db.search().tags().inModel()
    internal val excerptTags = db.search().excerptTags().inModel()
    internal val excerpts = db.search().excerpts().inModel()

    internal fun makeExcerpt(tagIds: List<String>) {
        val (pageId, items) = excerptTarget ?: return
        excerptTarget = null
        val doc = document ?: return
        val sheet = doc.sheets.find { it.page.id == pageId } ?: return
        perform("발췌를 저장할 수 없습니다.") {
            val app = getApplication<Application>()
            withContext(Dispatchers.IO) {
                val box = items.bounds
                val own = items.elements.filter { it.text.isNotBlank() }.joinToString("\n") { it.text }
                val pdf = if (sheet.page.pdfId == null) "" else runCatching {
                    app.cachedRows(sheet.page).joinToString("\n") { row ->
                        row.filter { it.right >= box.x && it.left <= box.x + box.w && it.bottom >= box.y && it.top <= box.y + box.h }
                            .sortedBy { it.left }.joinToString("") { it.text }
                    }.lines().filter { it.isNotBlank() }.joinToString("\n")
                }.getOrDefault("")
                // 원본 문서는 아직 저장 전일 수 있으므로 먼저 저장한다.
                persist()
                store.createExcerpt(doc.note, sheet.page, items.strokes, items.elements,
                    listOf(own, pdf).filter { it.isNotBlank() }.joinToString("\n"), tagIds)
            }
        }
    }

    internal fun excerptAction(block: (NoteStore) -> Unit) = perform("발췌를 바꿀 수 없습니다.") {
        withContext(Dispatchers.IO) { block(store) }
    }

    internal fun addTag(name: String, color: Int, position: Int) = excerptAction { it.addTag(name, color, position) }

    // 발췌 모음을 한 PDF로 내보낸다. 카드마다 한 쪽이며 필기는 벡터로 남는다.
    internal fun exportExcerpts(rows: List<ExcerptRow>, tagNames: Map<String, List<String>>) =
        perform("발췌를 내보낼 수 없습니다.") {
            val sheets = withContext(Dispatchers.IO) {
                rows.mapNotNull { row ->
                    val sheet = store.firstSheet(row.excerpt.snapshotId) ?: return@mapNotNull null
                    excerptCard(sheet, row, tagNames[row.excerpt.id].orEmpty())
                }
            }
            if (sheets.isNotEmpty()) export.open("excerpts", false, Document(Note(id = "excerpts", title = "발췌 모음"), sheets))
        }

    fun delete(id: String) = perform("노트를 삭제할 수 없습니다.") {
        withContext(Dispatchers.IO) { store.delete(id) }
        withContext(renderer.worker) { renderer.release() }
        histories.remove(id)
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

    internal fun writable(sheet: Sheet = checkNotNull(document).sheets[current]): Boolean {
        if (!sheet.layer.visible) {
            android.widget.Toast.makeText(getApplication(), "숨긴 층입니다. 층을 보이게 하거나 다른 층을 선택하세요.",
                android.widget.Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun replaceSheet(doc: Document, sheet: Sheet) {
        change(doc.copy(sheets = doc.sheets.map { if (it.page.id == sheet.page.id) sheet else it }))
    }

    internal var picked by mutableStateOf<LassoSelection?>(null)
    internal var clipboard by mutableStateOf<Picked?>(null)
        private set

    internal fun clearSelection() {
        ink.shapeId = null
        ink.shapeMenu = false
        editing = null
        selected = null
        picked = null
    }

    internal fun selectionSheet() = document?.sheets?.find { it.page.id == picked?.pageId }

    internal fun replaceSelection(items: Picked, destination: String? = null, paste: Boolean = false) {
        val doc = document ?: return
        if (busy || importing != null) return
        val sheet = if (paste) doc.sheets[current] else selectionSheet() ?: return
        if (!writable(sheet)) return
        val layer = destination ?: sheet.activeId
        if (sheet.page.retryFrom != null && layer != sheet.activeId) return
        val before = if (paste) Picked() else picked?.items ?: return
        if (before == items || sheet.layers.none { it.id == layer }) return
        val edit = Edit.Group(sheet.page.id, sheet.activeId, before, items, layer)
        history.record(edit)
        replaceSheet(doc, edit.apply(sheet, false))
        picked = if (items.empty || layer != sheet.activeId) null else LassoSelection(sheet.page.id, layer, items)
    }

    internal fun copyPicked(cut: Boolean) {
        clipboard = picked?.items ?: return
        if (cut) replaceSelection(Picked())
    }

    internal fun paste() {
        val sheet = document?.sheets?.get(current) ?: return
        val source = clipboard ?: return
        val copy = source.transform(source.bounds.paste(sheet.page.width, sheet.page.height))
        replaceSelection(copy.transfer(sheet, sheet.activeId, true), paste = true)
    }

    internal fun changeTape(pageId: String, tape: Stroke, color: Int?) {
        val doc = document ?: return
        val sheet = doc.sheets.find { it.page.id == pageId } ?: return
        if (busy || tape !in sheet.strokes || (sheet.page.retryFrom != null && tape.layerId != sheet.activeId)) return
        val edit = Edit.Ink(pageId, tape.layerId, listOf(tape), listOfNotNull(color?.let { tape.copy(color = it) }))
        history.record(edit)
        openedTapes.remove(tape.id)
        replaceSheet(doc, edit.apply(sheet, false))
    }

    internal fun retry(hide: Set<String>) {
        val doc = document ?: return
        val sheet = doc.sheets[current]
        if (busy || sheet.page.retryFrom != null) return
        val temporary = Layer(pageId = sheet.page.id, position = sheet.layers.size, name = "임시 풀이")
        clearSelection()
        replaceSheet(doc, sheet.copy(page = sheet.page.copy(retryFrom = sheet.activeId),
            layers = sheet.layers.map {
                if (it.visible && it.id in hide) it.copy(visible = false, hiddenForRetry = true) else it
            } + temporary, activeId = temporary.id))
    }

    internal fun finishRetry(keep: Boolean) {
        val doc = document ?: return
        val sheet = doc.sheets[current]
        val original = sheet.page.retryFrom ?: return
        if (busy) return
        comparing.remove(sheet.page.id)
        val next = if (keep) sheet else sheet.removeLayer(sheet.activeId, false)
        val restored = next.layers.map {
            when {
                it.hiddenForRetry -> it.copy(visible = true, hiddenForRetry = false)
                it.id == sheet.activeId -> it.copy(name = "새 풀이")
                else -> it
            }
        }
        clearSelection()
        if (!keep) history.forget { it.layerId == sheet.activeId }
        replaceSheet(doc, next.copy(page = sheet.page.copy(retryFrom = null), layers = restored,
            activeId = if (keep) sheet.activeId else original))
    }

    internal fun insertBlank(after: Int, paper: Paper) {
        val doc = document ?: return
        val p = doc.sheets[after].page
        val blank = Sheet(Page(noteId = doc.note.id, position = after + 1, paper = paper,
            width = p.width - p.rightMargin, height = p.height - p.bottomMargin, paperColor = p.paperColor))
        updatePages(doc, doc.sheets.toMutableList().apply { add(after + 1, blank) })
        scrollTo = after + 1
    }

    internal fun extend(right: Boolean) {
        val doc = document ?: return
        val sheet = doc.sheets[current]
        val p = sheet.page
        if (p.pdfId == null || busy) return
        val dx = if (right) marginStep(p.width, p.rightMargin) else 0f
        val dy = if (right) 0f else marginStep(p.height, p.bottomMargin)
        replaceSheet(doc, sheet.copy(page = p.copy(width = p.width + dx, height = p.height + dy,
            rightMargin = p.rightMargin + dx, bottomMargin = p.bottomMargin + dy)))
    }

    internal fun layers(next: Sheet) {
        if (next.page.retryFrom != null) return
        val doc = document ?: return
        val old = doc.sheets.first { it.page.id == next.page.id }
        val removed = old.layers.map { it.id } - next.layers.map { it.id }.toSet()
        if (removed.isNotEmpty()) history.forget { it.layerId in removed || it is Edit.Group && it.destination in removed }
        clearSelection()
        replaceSheet(doc, next)
    }

    internal fun commitInk(pageId: String, layerId: String, removed: List<Stroke>, added: List<Stroke>) {
        val doc = document ?: return
        if (busy || importing != null || (removed.isEmpty() && added.isEmpty())) return
        val sheet = doc.sheets.find { it.page.id == pageId } ?: return
        if (sheet.activeId != layerId || !writable(sheet)) return
        if (removed.isEmpty()) added.lastOrNull()?.let { stroke ->
            val region = stroke.sourceBounds(sheet.page)
            if (parent == null && paired && stroke.tool == InkTool.HIGHLIGHTER)
                links.marker = Area(sheet.page, region)
            if (stroke.tool == InkTool.PEN) parent?.links?.offer(sheet.page, null, stroke.id,
                Point(region.left,region.bottom))
        }
        val edit = Edit.Ink(pageId, layerId, removed, added)
        history.record(edit)
        replaceSheet(doc, edit.apply(sheet, false))
    }

    internal fun replay(undo: Boolean) {
        val doc = document ?: return
        val step = history.peek(undo) ?: return
        val index = doc.sheets.indexOfFirst { it.page.id == step.pageId }
        val target = doc.sheets.getOrNull(index) ?: return
        val active = doc.sheets[current]
        if (active.page.retryFrom != null && step.layerId != active.activeId) return
        if (target.page.retryFrom != null && step.layerId != target.activeId) return
        history.take(undo)
        clearSelection()
        if (current != index) scrollTo = index
        replaceSheet(doc, step.apply(doc.sheets[index], undo))
    }

    internal fun finishMove(pageId: String, before: Element) {
        val sheet = document?.sheets?.find { it.page.id == pageId } ?: return
        val after = sheet.elements.find { it.id == before.id } ?: return
        if (before != after) history.record(Edit.Move(pageId, before, after))
    }

    fun edit(id: String, transform: (Element) -> Element?) {
        val doc = document ?: return
        if (busy || importing != null) return
        val sheet = doc.sheets.find { page -> page.elements.any { it.id == id } } ?: return
        val old = sheet.elements.first { it.id == id }
        if (sheet.page.retryFrom != null && old.layerId != sheet.activeId) return
        if (sheet.layers.none { it.id == old.layerId && it.visible }) return
        val next = transform(old)
        if (next == null && old.link != null) return replaceElement(sheet.page.id, old, null)
        if (next == null) history.forget {
            it is Edit.Move && it.before.id == id || it is Edit.Group && (id in it.before.ids || id in it.after.ids)
        }
        if (next != null && next.text != old.text && next.link == null)
            parent?.links?.offer(sheet.page, next.text, id, Point(next.x/sheet.page.width,next.y/sheet.page.height))
        val front = next?.z == Int.MAX_VALUE
        val back = next?.z == -1
        val elements = sheet.elements.mapNotNull {
            when {
                it.id == id && front -> old.copy(z = sheet.nextZ(old.layerId))
                it.id == id && back -> old.copy(z = 0)
                it.id == id -> next
                back && it.layerId == old.layerId -> it.copy(z = it.z + 1)
                else -> it
            }
        }.sortedBy { it.z }
        val strokes = if (!back) sheet.strokes else sheet.strokes.map {
            if (it.layerId == old.layerId) it.copy(z = it.z + 1) else it
        }
        replaceSheet(doc, sheet.copy(elements = elements, strokes = strokes))
    }

    fun duplicate(id: String) {
        val doc = document ?: return
        val index = doc.sheets.indexOfFirst { sheet -> sheet.elements.any { it.id == id } }
        if (index < 0) return
        val sheet = doc.sheets[index]
        val e = sheet.elements.first { it.id == id }
        if (!writable(sheet)) return
        val copy = e.copy(id = java.util.UUID.randomUUID().toString(), layerId = sheet.activeId, z = sheet.nextZ(),
            x = minOf(e.x + 16, sheet.page.width - e.w),
            y = minOf(e.y + 16, sheet.page.height - e.h).coerceAtLeast(0f))
        selected = copy.id
        change(doc.copy(sheets = doc.sheets.toMutableList().apply {
            set(index, sheet.copy(elements = sheet.elements + copy))
        }))
    }

    internal fun movePage(from: Int, to: Int) {
        val doc = document ?: return
        if (busy || from == to || from !in doc.sheets.indices || to !in doc.sheets.indices) return
        val pages = doc.sheets.toMutableList()
        pages.add(to, pages.removeAt(from))
        updatePages(doc, pages)
    }

    internal fun deletePage(id: String) {
        val doc = document ?: return
        if (busy || doc.sheets.size <= 1 || doc.sheets.none { it.page.id == id }) return
        history.forget { it.pageId == id }
        updatePages(doc, doc.sheets.filterNot { it.page.id == id })
    }

    private fun updatePages(doc: Document, pages: List<Sheet>) {
        val active = doc.sheets[current].page.id
        clearSelection()
        current = pages.indexOfFirst { it.page.id == active }.takeIf { it >= 0 } ?: current.coerceAtMost(pages.lastIndex)
        scrollTo = current
        change(doc.copy(sheets = pages.mapIndexed { index, sheet ->
            if (sheet.page.position == index) sheet else sheet.copy(page = sheet.page.copy(position = index))
        }))
    }

    fun addPage() {
        val doc = document ?: return
        selected = null
        scrollTo = doc.sheets.size
        change(doc.copy(sheets = doc.sheets + doc.newSheet(doc.sheets.size)))
    }

    private fun add(content: Content) {
        val doc = document ?: return
        if (!writable()) return
        val (inserted, index) = doc.insert(current, listOf(content), viewCenter?.takeIf { it.first == current }?.second)
        val stamp = stamp()
        val next = if (stamp == null) inserted else inserted.copy(sheets = inserted.sheets.mapIndexed { i, sheet ->
            if (i != index) sheet else sheet.copy(elements = sheet.elements.dropLast(1) +
                sheet.elements.last().copy(recordingId = stamp.recordingId, recordingMs = stamp.ms))
        })
        selected = next.sheets[index].elements.last().id
        if (index != current) scrollTo = index
        change(next)
    }

    fun addText() {
        add(Content())
        editing = selected?.let { TextEdit(it) }
    }

    fun photo(uri: Uri) = perform("사진을 넣을 수 없습니다.") {
        if (!writable()) return@perform
        val content = withContext(Dispatchers.IO) {
            val path = checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use(store::copyImage)
            Content(path = path, ratio = imageRatio(store.image(path)), pixels = imagePixels(store.image(path)))
        }
        add(content)
        persist()
    }

    private suspend fun persist(discardEmpty: Boolean = false) = writes.withLock {
        val current = document ?: return@withLock
        if (discardEmpty || current !== saved) {
            withContext(Dispatchers.IO) { store.save(current, discardEmpty, saved) }
            saved = current
            error = null
        }
    }

    internal fun prepareBackup(ready: () -> Unit) = perform("백업 전 저장하지 못했습니다.") {
        if (paired) partner.persist()
        persist()
        ready()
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
        if (paired) {
            if (partner.busy) return@perform
            partner.persist()
            partner.document = null
            partner.saved = null
            paired = false
        }
        links.reset()
        timer?.cancel()
        persist(discardEmpty = true)
        state.remove<String>("noteId")
        ink.exitSpecial()
        picked = null
        document = null
        recognized.evictAll()
        viewModelScope.launch(renderer.worker) { renderer.release() }
        current = 0
        selected = null
        wholePage = false
        zoom = 1f
        scrollTo = null
        saved = null
    }

    override fun onCleared() {
        player.release()
        children.clear()
        val partnerCleanup = if (partnerModel.isInitialized()) partner.cleanup else null
        // ViewModelStore.clear()가 이미 각 viewModelScope를 취소했다.
        // 메인 스레드는 취소된 작업의 복귀에 필요하므로 여기서 차단하지 않는다.
        cleanup = CoroutineScope(Dispatchers.IO).launch {
            modelJob.join()
            backups.close()
            partnerCleanup?.join()
            try {
                withContext(renderer.worker) { renderer.release() }
                pdf?.close()
            } finally {
                if (parent == null) {
                    store.clearUndoImages()
                    db.close()
                }
            }
        }
    }
}
