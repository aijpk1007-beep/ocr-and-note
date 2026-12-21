package kr.ocrnote.ui.note

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.ocrnote.data.*
import kr.ocrnote.ui.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun NameDialog(label: String, initial: String, cancel: () -> Unit, save: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    GuardedAlert(onDismissRequest = cancel, platformWidth = false, title = { SectionTitle(label) },
        text = { EditField(value, when (label) { "폴더 추가" -> "폴더 이름"; "새 태그" -> "태그 이름"; else -> "제목 없음" }, true, true) { value = it } },
        confirmButton = {
            SmallAction("확인", (label != "폴더 추가" && label != "새 태그") || value.isNotBlank()) {
                save(value.trim())
                cancel()
            }
        }, dismissButton = { SmallAction("취소", action = cancel) })
}

private enum class Action(val label: String) {
    MENU("공책"), NAME("이름 바꾸기"), COVER("표지 바꾸기"), MOVE("폴더로 옮기기"), DELETE("삭제"), PDF(EXPORT), PRINTER(PRINT), SHARE(".ocrnote로 공유")
}

@Composable
private fun BookActions(note: Note, folders: List<Folder>, model: NotesModel, cancel: () -> Unit) {
    var action by rememberSaveable { mutableStateOf(Action.MENU) }
    fun update(next: Note) {
        model.update(next)
        cancel()
    }
    when (action) {
        Action.NAME -> NameDialog(action.label, note.title, cancel) { update(note.copy(title = it)) }
        Action.DELETE -> ConfirmDelete("공책과 사진을 삭제할까요?", cancel) { model.delete(note.id); cancel() }
        else -> GuardedAlert(onDismissRequest = cancel,
            title = { SectionTitle(if (action == Action.MENU) note.displayTitle else action.label, 1) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (action) {
                        Action.MENU -> Action.entries.drop(1).forEach { option ->
                            SmallAction(option.label) {
                                if (option == Action.SHARE) {
                                    cancel()
                                    model.shareBook = note.id
                                } else if (option == Action.PDF || option == Action.PRINTER) {
                                    cancel()
                                    model.export.open(note.id, option == Action.PRINTER)
                                } else action = option
                            }
                        }
                        Action.COVER -> Covers(note.title, note.cover) { update(note.copy(cover = it)) }
                        Action.MOVE -> {
                            SmallAction("폴더 없음") { update(note.copy(folderId = null)) }
                            folders.forEach { folder ->
                                SmallAction(folder.name) { update(note.copy(folderId = folder.id)) }
                            }
                        }
                        else -> Unit
                    }
                }
            }, confirmButton = { SmallAction("취소", action = cancel) })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(note: Note, model: NotesModel, shelf: StudyShelf, preview: Boolean, modifier: Modifier, open: () -> Unit, menu: () -> Unit) {
    val date = remember(note.updatedAt) { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(note.updatedAt)) }
    Column(modifier.combinedClickable(onLongClick = menu, onClick = open)) {
        if (preview) {
            val first by produceState<Sheet?>(null, note.id, note.updatedAt) {
                value = model.firstSheet(note.id)
            }
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(.71f), contentAlignment = Alignment.Center) {
                first?.let { sheet ->
                    val width = minOf(maxWidth, maxHeight * (sheet.page.width / sheet.page.height))
                    PaperSheet(sheet, model, width, preview = true)
                }
            }
            SectionTitle(note.displayTitle, 1)
        } else if (note.id in shelf.pages) BundleCover(note,model,shelf)
        else BookCover(note.cover, note.title, Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Muted(date, lines = 1)
    }
}

private enum class ViewMode(val label: String) {
    COVER("표지로 보기"), PAGE("첫 쪽으로 보기"), LIST("목록")
}

private enum class Order(val label: String) { MODIFIED("수정일"), CREATED("만든 날"), TITLE("제목") }

@Composable
internal fun NoteList(model: NotesModel, startReview: Boolean, scan: () -> Unit) {
    val book = bookPicker(model)
    val pages by model.studyPages.collectAsStateWithLifecycle(emptyList())
    val tabs by model.tabs.collectAsStateWithLifecycle(emptyList())
    val linked by model.linkedPages.collectAsStateWithLifecycle(emptyList())
    val books by model.books.collectAsStateWithLifecycle(initialValue = emptyList())
    val shelf = remember(books,pages,tabs,linked) {
        StudyShelf(books.associateBy { it.id }, pages.groupBy { it.noteId },tabs.groupBy { it.member.bookId },linked.toSet())
    }
    val folders by model.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    var creating by rememberSaveable { mutableStateOf(false) }
    var addFolder by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var shelf2 by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    val prefs = LocalContext.current.getSharedPreferences("library", 0)
    var mode by rememberSaveable {
        mutableStateOf(ViewMode.entries.find { it.name == prefs.getString("view", null) } ?: ViewMode.COVER)
    }
    val list = mode == ViewMode.LIST
    var views by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(Order.MODIFIED) }
    val folderId = model.folder
    val folder = folders.find { it.id == folderId }
    val back: (() -> Unit)? = if (folderId == null) null else ({ model.enter(null) })
    BackHandler(back != null) { model.enter(null) }
    var reviewing by rememberSaveable { mutableStateOf(startReview) }
    val due = dueReviews(model)
    if (reviewing) {
        ReviewScreen(model, due) { reviewing = false }
        return
    }
    if (creating) {
        NewBook(model) { creating = false }
        return
    }
    // 찾은 자리로 가면 공책이 열리므로 이 화면은 곧 사라진다.
    BackHandler(searching || shelf2) { searching = false; shelf2 = false }
    if (searching) {
        SearchScreen(model) { searching = false }
        return
    }
    if (shelf2) {
        ExcerptShelf(model) { shelf2 = false }
        return
    }
    val rows = remember(books, folderId, order) {
        val filtered = if (folderId == null) books else books.filter { it.folderId == folderId }
        when (order) {
            Order.MODIFIED -> filtered
            Order.CREATED -> filtered.sortedByDescending { it.createdAt }
            Order.TITLE -> filtered.sortedBy { it.displayTitle }
        }
    }
    val settings = BackupMenu(model, books)
    AppBar(folder?.name ?: "내 공책", back = back) {
        ToolIcon(Icons.Default.Settings, "설정", action = settings)
        ToolIcon(Icons.Default.Search, "검색") { searching = true }
        ToolIcon(Icons.Default.Bookmarks, "발췌 모음") { shelf2 = true }
        Box {
            ToolIcon(when (mode) {
                ViewMode.COVER -> Icons.Default.GridView
                ViewMode.PAGE -> Icons.Default.Description
                ViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
            }, "보기 방식") { views = true }
            GuardedMenu(views, { views = false }) {
                ViewMode.entries.forEach { option ->
                    DropdownMenuItem({ Text(option.label) }, {
                        mode = option
                        prefs.edit().putString("view", option.name).apply()
                        views = false
                    }, trailingIcon = {
                        if (option == mode) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                    })
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tablet = maxWidth >= 840.dp
        val cells = when {
            list -> GridCells.Fixed(1)
            tablet -> GridCells.Fixed((maxWidth / 200.dp).toInt().coerceIn(4, 6))
            else -> GridCells.Adaptive(104.dp)
        }
        key(folderId) {
            LazyVerticalGrid(cells,
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (folderId == null) {
                    if (due.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Panel(Modifier.fillMaxWidth().clickable { reviewing = true }) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Repeat, null, tint = MaterialTheme.colorScheme.primary)
                                SectionTitle("오늘 복습 ${due.size}")
                                Spacer(Modifier.weight(1f))
                                Icon(Icons.Default.ChevronRight, null)
                            }
                        }
                    }
                    if (books.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { Muted("최근", Modifier.padding(top = 8.dp)) }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(books.take(10)) { note ->
                                    BookTile(note, model, shelf, mode == ViewMode.PAGE, Modifier.width(96.dp), { model.open(note.id) }, { target = note.id })
                                }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) { Muted("폴더", Modifier.padding(top = 10.dp)) }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(folders, key = { it.id }) { item ->
                                FolderButton(Icons.Default.Folder, item.name) { model.enter(item.id) }
                            }
                            item {
                                if (folders.isEmpty()) SmallAction("폴더 만들기") { addFolder = true }
                                else IconAction(Icons.Default.Add, "폴더 추가") { addFolder = true }
                            }
                        }
                    }
                }
                if (rows.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Muted(if (folderId == null) "모든 공책" else "폴더 안 공책")
                            Box {
                                SmallAction("${order.label} ▾") { sorting = true }
                                GuardedMenu(sorting, { sorting = false }) {
                                    Order.entries.forEach { option ->
                                        DropdownMenuItem({ Text(option.label) }, { order = option; sorting = false })
                                    }
                                }
                            }
                        }
                    }
                    items(rows, key = { it.id }) { note ->
                        val open = { model.open(note.id) }
                        val options = { target = note.id }
                        if (list) EntryRow(note.displayTitle, DateFormat.getDateInstance().format(Date(note.updatedAt)),
                            open, options) { BookCover(note.cover, note.title, Modifier.width(56.dp)) }
                        else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            BookTile(note, model, shelf, mode == ViewMode.PAGE,
                                if (tablet) Modifier.width(148.dp) else Modifier.fillMaxWidth(), open, options)
                        }
                    }
                } else item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(horizontal = 32.dp, vertical = 120.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Muted("아직 공책이 없습니다.")
                        if (model.backups.page == null) PrimaryButton("새 공책") { creating = true }
                        else Spacer(Modifier.height(52.dp))
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            AddButton { menu = true }
            GuardedMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("새 공책") }, { menu = false; creating = true })
                DropdownMenuItem({ Text("PDF 불러오기") }, { menu = false; book() }, enabled = !model.busy)
                DropdownMenuItem({ Text("스캔해서 PDF 만들기") }, { menu = false; scan() })
            }
        }
    }
    if (addFolder) NameDialog("폴더 추가", "", { addFolder = false }) {
        model.addFolder(Folder(name = it, position = folders.size))
    }
    books.find { it.id == target }?.let { BookActions(it, folders, model) { target = null } }
}

private data class StudyShelf(val books: Map<String,Note>, val pages: Map<String,List<StudyPage>>,
    val tabs: Map<String,List<TabInfo>>, val linked: Set<String>)

@Composable
private fun BundleCover(note: Note, model: NotesModel, shelf: StudyShelf) {
    val tabs = shelf.tabs[note.id].orEmpty()
    val pages = shelf.pages.getValue(note.id)
    val current = model.views.getString("${note.id}.page",null)
    val progress = (pages.indexOfFirst { it.id == current } + 1f) / pages.size
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spread = if (tabs.isEmpty()) 0.dp else maxWidth * .32f
        val width = maxWidth - spread
        val shown = tabs.take(3)
        for (i in shown.indices.reversed()) {
            val book = shelf.books[shown[i].member.noteId] ?: continue
            BookCover(book.cover,null,Modifier.offset(x=spread*((i+1f)/shown.size)).width(width))
        }
        BookCover(note.cover,note.title,Modifier.width(width))
    }
    if (tabs.isNotEmpty()) {
        val shown = tabs.take(3)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End,verticalArrangement=Arrangement.spacedBy(3.dp)) {
            for (tab in shown) Text(tab.title.ifBlank { "제목 없음" },maxLines=1,
                style=MaterialTheme.typography.labelSmall,color=PaperColors.sheet,
                modifier=Modifier
                    .background(Color(tab.member.color),MaterialTheme.shapes.small).padding(3.dp))
            if (tabs.size > shown.size) Muted("+${tabs.size-shown.size}")
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val mark = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().padding(vertical=5.dp).height(6.dp)) {
        drawRect(accent.copy(alpha=.18f))
        drawRect(accent,size=Size(size.width*progress,size.height))
        for (page in pages) if (page.id in shelf.linked) {
            val x = size.width*(page.position+.5f)/pages.size
            drawLine(mark,Offset(x,0f),Offset(x,size.height),2.dp.toPx())
        }
    }
    Muted("공책 ${tabs.size} · 연결 ${tabs.sumOf { it.total }}", lines = 1)
}
