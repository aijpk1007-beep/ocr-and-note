package kr.ocrnote.ui.note

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.*
import kr.ocrnote.core.note.pageIndices
import kr.ocrnote.data.*
import kr.ocrnote.pdf.*
import kr.ocrnote.ui.*

internal const val EXPORT = "PDF로 내보내기"
internal const val PRINT = "인쇄"

internal class NoteExport(private val app: Context, private val scope: CoroutineScope,
    private val store: NoteStore, private val state: SavedStateHandle) {
    var book by mutableStateOf<Document?>(null)
    var printing by mutableStateOf(false)
    var progress by mutableStateOf<String?>(null)
    var failure by mutableStateOf<String?>(null)
    var shared by mutableStateOf<Uri?>(null)
    var current = 0
    private var job: Job? = null

    fun open(id: String, print: Boolean, doc: Document? = null, page: Int = 0) {
        printing = print
        current = page
        run("공책 여는 중") { book = doc ?: withContext(Dispatchers.IO) { checkNotNull(store.load(id)) } }
    }

    private fun run(label: String, block: suspend () -> Unit) {
        progress = label
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure = "공책과 저장 공간을 확인한 뒤 다시 시도해 주세요."
            } finally {
                progress = null
            }
        }
    }

    fun cancel() { job?.cancel() }

    fun prepare(doc: Document, pages: List<Int>, options: PdfOptions) {
        state["pdfBook"] = doc.note.id
        state["pdfPages"] = pages.toIntArray()
        state["pdfHidden"] = options.hidden
        state["pdfPaper"] = options.paper
        state["pdfTape"] = options.tape
    }

    fun save(uri: Uri?) {
        val id = state.remove<String>("pdfBook") ?: return
        val pages = state.remove<IntArray>("pdfPages") ?: return
        val options = PdfOptions(state.remove<Boolean>("pdfHidden") == true, state.remove<Boolean>("pdfPaper") != false, state.remove<Boolean>("pdfTape") != false)
        if (uri == null) return
        val source = book
        book = null
        run("PDF 만드는 중") {
            withContext(Dispatchers.IO) {
                val resolver = app.contentResolver
                var success = false
                try {
                    val doc = source ?: checkNotNull(store.load(id))
                    check(doc.note.id == id)
                    var previous = -1
                    checkNotNull(resolver.openOutputStream(uri, "w")).use { output ->
                        writeNotePdf(app, pages.map { doc.sheets[it] }, options, store::image, output) { index ->
                            ensureActive()
                            if (index != previous) {
                                previous = index
                                progress = if (index == pages.size) "PDF 저장 중" else "PDF 만드는 중  ${index+1}/${pages.size}"
                            }
                        }
                    }
                    success = true
                } finally {
                    if (!success) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                }
            }
            shared = uri
        }
    }
}

@Composable
internal fun ExportDialog(export: NoteExport, store: NoteStore) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(CreateDocument("application/pdf"), export::save)
    export.progress?.let { label ->
        GuardedAlert(onDismissRequest = export::cancel, title = { SectionTitle(label) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { SmallAction("취소", action = export::cancel) })
    }
    export.failure?.let {
        GuardedAlert(onDismissRequest = { export.failure = null }, title = { SectionTitle(it) },
            confirmButton = { SmallAction("확인") { export.failure = null } })
    }
    export.shared?.let { uri ->
        GuardedAlert(onDismissRequest = { export.shared = null }, title = { SectionTitle("PDF를 저장했습니다.") },
            dismissButton = { SmallAction("닫기") { export.shared = null } },
            confirmButton = {
                SmallAction("공유") {
                    export.shared = null
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri("PDF", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try { context.startActivity(Intent.createChooser(send, "공유")) }
                    catch (_: Exception) { export.failure = "공유할 앱을 열 수 없습니다." }
                }
            })
    }
    val doc = export.book ?: return
    val printing = export.printing
    val count = doc.sheets.size
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var range by rememberSaveable { mutableStateOf("") }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var paper by rememberSaveable { mutableStateOf(true) }
    var tape by rememberSaveable { mutableStateOf(true) }
    val pages = when (mode) {
        0 -> doc.sheets.indices.toList()
        1 -> listOf(export.current)
        else -> pageIndices(range, count)
    }
    Dialog(onDismissRequest = { export.book = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        popupGuard({ export.book = null })
        Panel(Modifier.padding(20.dp).widthIn(max = 400.dp).fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
                SectionTitle(if (printing) PRINT else EXPORT)
                Spacer(Modifier.height(12.dp))
                Muted("전체 ${count}쪽 · 지금 ${export.current + 1}쪽")
                ChoiceRow(listOf(0, 1, 2), mode, true, { listOf("전체 쪽", "지금 쪽", "쪽 범위")[it] }) { mode = it }
                if (mode == 2) {
                    EditField(range, "예) 1-3, 5", true, true) { range = it }
                    if (pages == null) Muted("1~${count} 사이의 쪽 번호를 입력하세요.")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(hidden, { hidden = it })
                    Text("숨긴 층 포함")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(tape, { tape = it })
                    Text("가리개 포함")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(paper, { paper = it })
                    Text("속지 포함")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    SmallAction("취소") { export.book = null }
                    SmallAction(if (printing) PRINT else "저장", !pages.isNullOrEmpty()) {
                        val options = PdfOptions(hidden, paper, tape)
                        try {
                            if (printing) {
                                printNote(context, pages!!.map(doc.sheets::get), options, store::image)
                                export.book = null
                            } else {
                                export.prepare(doc, pages!!, options)
                                launcher.launch("공책.pdf")
                            }
                        } catch (_: Exception) {
                            export.book = null
                            export.failure = if (printing) "인쇄 화면을 열 수 없습니다." else "저장 창을 열 수 없습니다."
                        }
                    }
                }
            }
        }
    }
}
