package kr.ocrnote.ui.note

import androidx.activity.compose.LocalActivity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.ui.*
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.zip.ZipFile

internal enum class BackupPage(val label: String) {
    SETTINGS("설정"), MENU("백업"), NOTE("공책 하나"), GROUP("교재 묶음 하나"), AUTO("자동 백업"),
    BUSY("진행 중"), PREVIEW("복원 미리보기"), FIRST("전부 바꾸기"), LAST("마지막 확인"),
    DONE("완료"), ERROR("작업 실패")
}

internal class BackupState {
    var page by mutableStateOf<BackupPage?>(null)
    var message by mutableStateOf("")
    var scope = BackupScope()
    var job: Job? = null
    var staged: File? = null
    var incoming = false

    fun close() {
        staged?.delete()
        staged = null
        incoming = false
        page = null
    }
}

@Composable
internal fun BackupMenu(model: NotesModel, books: List<Note>, editing: Boolean = false): () -> Unit {
    val activity = LocalActivity.current
    val app = LocalContext.current.applicationContext
    val resolver = app.contentResolver
    val state = model.backups
    val prefs = app.getSharedPreferences("automatic", 0)
    var days by rememberSaveable { mutableIntStateOf(prefs.getInt("days", 1)) }
    var keep by rememberSaveable { mutableIntStateOf(prefs.getInt("keep", 3)) }
    fun error() {
        state.message = "파일 형식과 손상 여부, 저장 공간과 접근 권한을 확인해 주세요."
        state.page = BackupPage.ERROR
    }
    fun runTask(label: String, work: (() -> Unit) -> (() -> Unit)) {
        state.message = label
        state.page = BackupPage.BUSY
        state.job = model.viewModelScope.launch {
            try {
                val finish = withContext(Dispatchers.IO) { work { ensureActive() } }
                finish()
            } catch (_: CancellationException) {
                state.close()
            } catch (_: Exception) {
                error()
            }
        }
    }
    fun done(text: String) {
        state.close()
        state.message = text
        state.page = BackupPage.DONE
    }
    fun preview(uri: Uri) = runTask("백업 파일 읽는 중") { tick ->
        val file = File.createTempFile("restore", ".zip", app.cacheDir)
        state.staged = file
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            file.outputStream().use { input.transferBackup(it, tick) }
        }
        val info = ZipFile(file).use { it.preview() }
        val date = DateFormat.getDateTimeInstance().format(Date(info.date))
        return@runTask {
            state.message = "공책 ${info.count}권\n$date"
            state.page = BackupPage.PREVIEW
        }
    }
    fun restore(replace: Boolean) = runTask("복원 중") { tick ->
        model.db.restore(app.filesDir, checkNotNull(state.staged), replace, tick)
        return@runTask {
            if (replace) model.enter(null)
            done("공책을 복원했습니다.")
        }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { it?.let(::preview) }
    val create = rememberLauncherForActivityResult(CreateDocument(BACKUP_MIME)) { uri ->
        if (uri != null) runTask("백업 중") { tick ->
            try {
                checkNotNull(resolver.openOutputStream(uri, "wt")).use {
                    model.db.backup(app.filesDir, state.scope, it, tick)
                }
            } catch (e: Exception) {
                runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
                throw e
            }
            return@runTask { done("백업을 저장했습니다.") }
        }
    }
    fun save(scope: BackupScope) {
        state.scope = scope
        create.launch("OCR-${System.currentTimeMillis()}.ocrnote")
    }
    val tree = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) try {
            app.scheduleBackup(uri, days, keep)
            done("자동 백업을 설정했습니다.")
        } catch (_: Exception) { error() }
    }
    if (!editing) LaunchedEffect(Unit) {
        val intent = activity?.intent
        if (intent?.action == Intent.ACTION_VIEW && intent.data?.scheme == "content") {
            val uri = intent.data!!
            intent.data = null
            state.incoming = true
            preview(uri)
        }
    }
    LaunchedEffect(model.shareBook) {
        val id = model.shareBook ?: return@LaunchedEffect
        model.shareBook = null
        runTask("공유 파일 만드는 중") { tick ->
            val folder = File(app.cacheDir, "backup-share").apply { mkdirs() }
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.delete() }
            val file = File.createTempFile("Book", ".ocrnote", folder)
            try {
                model.db.backup(app.filesDir, BackupScope(id), file.outputStream(), tick)
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            val uri = FileProvider.getUriForFile(app, app.packageName + ".backup", file)
            return@runTask {
                val send = Intent(Intent.ACTION_SEND).setType(BACKUP_MIME).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                app.startActivity(Intent.createChooser(send, "공책 공유").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                state.close()
            }
        }
    }
    val page = state.page
    if (page != null) {
        fun cancel() {
            if (page == BackupPage.BUSY) state.job?.cancel() else state.close()
        }
        GuardedAlert(onDismissRequest = ::cancel, title = { SectionTitle(page.label) },
            dismissButton = { SmallAction(if (page in listOf(BackupPage.DONE, BackupPage.ERROR)) "닫기" else "취소", action = ::cancel) },
            confirmButton = {}, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (page) {
                        BackupPage.SETTINGS -> {
                            SmallAction("백업") { state.page = BackupPage.MENU }
                            ReviewSettings(model)
                        }
                        BackupPage.MENU -> {
                            if (editing) SmallAction("이 공책 백업") { save(BackupScope(books.single().id)) }
                            else {
                                SmallAction("전체 백업") { save(BackupScope()) }
                                for (next in listOf(BackupPage.NOTE, BackupPage.GROUP, BackupPage.AUTO))
                                    SmallAction(next.label) { state.page = next }
                                SmallAction("파일에서 복원") { open.launch(arrayOf("*/*")) }
                            }
                        }
                        BackupPage.NOTE, BackupPage.GROUP -> {
                            val groups by model.bundles.collectAsStateWithLifecycle(emptyList())
                            val group = page == BackupPage.GROUP
                            val choices = books.filter { book -> !group || groups.any { it.bookId == book.id } }
                            if (choices.isEmpty()) Muted("선택할 항목이 없습니다.")
                            choices.forEach { book -> SmallAction(book.displayTitle) { save(BackupScope(book.id, group)) } }
                        }
                        BackupPage.AUTO -> {
                            Muted("기기 저장소 또는 SD카드의 폴더를 선택하세요.")
                            ChoiceRow(listOf(1, 7), days, true, { if (it == 1) "매일" else "매주" }) { days = it }
                            ChoiceRow(listOf(1, 3, 5, 10), keep, true, { "최근 ${it}개" }) { keep = it }
                            SmallAction("폴더 선택 후 시작") { tree.launch(null) }
                            if (prefs.contains("days")) SmallAction("자동 백업 끄기") {
                                app.scheduleBackup(null, days, keep)
                                done("자동 백업을 껐습니다.")
                            }
                        }
                        BackupPage.BUSY -> {
                            Muted(state.message)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        BackupPage.PREVIEW -> {
                            Muted(state.message)
                            Spacer(Modifier.height(16.dp))
                            PrimaryButton("새 공책으로 더하기", Modifier.widthIn(max = 240.dp)) { restore(false) }
                            if (!state.incoming) SmallAction("전부 바꾸기") { state.page = BackupPage.FIRST }
                        }
                        BackupPage.FIRST -> {
                            Muted("기존 공책과 발췌를 모두 지우고 이 백업만 남길까요?")
                            SmallAction("계속") { state.page = BackupPage.LAST }
                        }
                        BackupPage.LAST -> {
                            Muted("이 작업은 되돌릴 수 없습니다.")
                            SmallAction("모두 삭제하고 복원") { restore(true) }
                        }
                        else -> Muted(state.message)
                    }
                }
            })
    }
    return { state.page = BackupPage.SETTINGS }
}
