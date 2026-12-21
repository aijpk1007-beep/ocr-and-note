package kr.ocrnote.ui.note

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.drawBehind
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.Sort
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
import kr.ocrnote.ui.theme.createCard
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
    MENU("공책"), NAME("이름 바꾸기"), COVER("표지 바꾸기"), MOVE("폴더로 옮기기"), COPY("복제"), TAG("태그"), STAR("즐겨찾기"), DELETE("삭제"), PDF(EXPORT), PRINTER(PRINT), SHARE(".ocrnote로 공유")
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
        Action.TAG -> BookTags(model, note.tagNames, cancel) { update(note.copy(tagNames = it)) }
        Action.DELETE -> ConfirmDelete(if (note.trashed) "공책과 사진을 영구 삭제할까요?" else "휴지통으로 옮길까요?", cancel) {
            if (note.trashed) model.delete(note.id) else model.update(note.copy(trashed = true))
            cancel()
        }
        else -> GuardedAlert(onDismissRequest = cancel,
            title = { SectionTitle(if (action == Action.MENU) note.displayTitle else action.label, 1) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (action) {
                        Action.MENU -> if (note.trashed) {
                            SmallAction("복원") { update(note.copy(trashed = false)) }
                            SmallAction("영구 삭제") { action = Action.DELETE }
                        } else Action.entries.drop(1).forEach { option ->
                            SmallAction(if (option == Action.STAR && note.favorite) "즐겨찾기 해제" else option.label) {
                                if (option == Action.STAR) update(note.copy(favorite = !note.favorite))
                                else if (option == Action.COPY) {
                                    model.copyBook(note.id)
                                    cancel()
                                } else if (option == Action.SHARE) {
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

@Composable
private fun FirstPageTile(note: Note, model: NotesModel) {
    val first by produceState<Sheet?>(null, note.id, note.updatedAt) {
        value = model.firstSheet(note.id)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(.71f), contentAlignment = Alignment.Center) {
        first?.let { sheet ->
            val width = minOf(maxWidth, maxHeight * (sheet.page.width / sheet.page.height))
            PaperSheet(sheet, model, width, preview = true)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(note: Note, model: NotesModel, shelf: StudyShelf, preview: Boolean, modifier: Modifier, open: () -> Unit, menu: () -> Unit) {
    val date = remember(note.updatedAt) { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(note.updatedAt)) }
    Column(modifier.combinedClickable(onLongClick = menu, onClick = open)) {
        if (preview || note.cover == "none") {
            FirstPageTile(note, model)
        } else if (note.id in shelf.pages) BundleCover(note,model,shelf)
        else BookCover(note.cover, note.title, Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle(note.displayTitle, 1)
                Muted(date, lines = 1)
            }
            IconAction(Icons.Default.ExpandMore, "공책 메뉴", action = menu)
        }
    }
}

private enum class ViewMode(val label: String) {
    COVER("표지 크게"), SMALL("표지 작게"), PAGE("첫 쪽으로 보기"), LIST("목록")
}

private enum class Order(val label: String) { MODIFIED("최근"), CREATED("만든 날"), TITLE("이름") }

@Composable
internal fun NoteList(model: NotesModel, startReview: Boolean, scan: () -> Unit) {
    val book = bookPicker(model)
    val pages by model.studyPages.collectAsStateWithLifecycle(emptyList())
    val tabs by model.tabs.collectAsStateWithLifecycle(emptyList())
    val linked by model.linkedPages.collectAsStateWithLifecycle(emptyList())
    val all by model.books.collectAsStateWithLifecycle(initialValue = emptyList())
    val books = remember(all) { all.filterNot { it.trashed } }
    val pdfs by model.textbooks.collectAsStateWithLifecycle(emptyList())
    val tags by model.tags.collectAsStateWithLifecycle(emptyList())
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
    val settings = BackupMenu(model, books)
    val image = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) model.open(newBook = Document(Note(folderId = folderId)), image = uri)
    }
    var tab by rememberSaveable { mutableStateOf("전체") }
    var section by rememberSaveable { mutableStateOf("내 공책") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    var addingTag by rememberSaveable { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val trash = section == "휴지통"
    val rows = remember(all, folderId, section, tag, tab, pdfs, shelf, order) {
        val ids = pdfs.toSet()
        val filtered = all.filter { note ->
            note.trashed == trash && (folderId == null || note.folderId == folderId) &&
                (section != "즐겨찾기" || note.favorite) && (tag == null || tag in note.tagNames.lines()) &&
                when (tab) {
                    "공책" -> note.id !in ids && note.id !in shelf.pages
                    "교재(PDF)" -> note.id in ids
                    "묶음" -> note.id in shelf.pages
                    else -> true
                }
        }.let { if (section == "최근") it.take(10) else it }
        when (order) {
            Order.MODIFIED -> filtered
            Order.CREATED -> filtered.sortedByDescending { it.createdAt }
            Order.TITLE -> filtered.sortedBy { it.displayTitle }
        }
    }
    fun closeDrawer() { scope.launch { drawer.close() } }
    fun navigate(name: String = "내 공책", location: String? = null, label: String? = null) {
        section = name
        tag = label
        model.enter(location)
        tab = "전체"
        selecting = false
        selected = emptySet()
        closeDrawer()
    }
    BackHandler(drawer.isOpen || selecting || folderId != null || tag != null || section != "내 공책" || tab != "전체") {
        when {
            drawer.isOpen -> closeDrawer()
            selecting -> { selecting = false; selected = emptySet() }
            else -> navigate()
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    if (addingTag) NameDialog("새 태그", "", { addingTag = false }) {
        model.addTag(it.replace('\n', ' ').take(20), accent.toArgb(), tags.size)
    }
    val home = section == "내 공책" && folderId == null && tag == null
    val navigation: @Composable () -> Unit = {
        Column(Modifier.width(248.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer)
            .verticalScroll(rememberScrollState()).padding(12.dp)) {
            FolderButton(Icons.Default.Search, "검색") { closeDrawer(); searching = true }
            FolderButton(Icons.AutoMirrored.Filled.LibraryBooks, "모든 공책 (${books.size})", home && tab != "묶음") { navigate() }
            FolderButton(Icons.Default.CollectionsBookmark, "교재 묶음", home && tab == "묶음") { navigate(); tab = "묶음" }
            FolderButton(Icons.Default.Schedule, "최근", section == "최근") { navigate("최근") }
            FolderButton(Icons.Default.Star, "즐겨찾기", section == "즐겨찾기") { navigate("즐겨찾기") }
            FolderButton(Icons.Default.Bookmarks, "발췌 모음") { closeDrawer(); shelf2 = true }
            FolderButton(Icons.Default.Repeat, "복습할 것 (${due.size})") { closeDrawer(); reviewing = true }
            FolderButton(Icons.Default.Delete, "휴지통", trash) { navigate("휴지통") }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallAction(if (expanded) "폴더 ∧" else "폴더 ∨") { expanded = !expanded }
                Spacer(Modifier.weight(1f))
                IconAction(Icons.Default.Add, "폴더 추가") { addFolder = true; expanded = true }
            }
            if (expanded) folders.forEach { item ->
                FolderButton(Icons.Default.Folder, item.name, folderId == item.id) { navigate(location = item.id) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("태그")
                Spacer(Modifier.weight(1f))
                IconAction(Icons.Default.Add, "태그 추가") { addingTag = true }
            }
            (tags.map { it.name } + books.flatMap { it.tagNames.lines() }).filter(String::isNotBlank).distinct().forEach {
                FolderButton(Icons.Default.Tag, it, tag == it) { navigate(label = it) }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp && maxWidth > maxHeight
        var pinned by rememberSaveable { mutableStateOf(true) }
        val body: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ToolIcon(Icons.Default.Menu, "서재 메뉴") {
                        if (wide) pinned = !pinned else scope.launch { drawer.open() }
                    }
                    Box(Modifier.weight(1f)) { SectionTitle(folder?.name ?: tag ?: section, 1) }
                    Box {
                        ToolIcon(Icons.AutoMirrored.Filled.Sort, "정렬") { sorting = true }
                        GuardedMenu(sorting, { sorting = false }) {
                            Order.entries.forEach { option ->
                                DropdownMenuItem({ Text(option.label) }, { order = option; sorting = false },
                                    trailingIcon = { if (order == option) Icon(Icons.Default.Check, null) })
                            }
                        }
                    }
                    Box {
                        ToolIcon(when (mode) {
                            ViewMode.COVER, ViewMode.SMALL -> Icons.Default.GridView
                            ViewMode.PAGE -> Icons.Default.Description
                            ViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                        }, "보기 방식") { views = true }
                        GuardedMenu(views, { views = false }) {
                            ViewMode.entries.forEach { option ->
                                DropdownMenuItem({ Text(option.label) }, {
                                    mode = option
                                    prefs.edit().putString("view", option.name).apply()
                                    views = false
                                }, trailingIcon = { if (option == mode) Icon(Icons.Default.Check, null) })
                            }
                        }
                    }
                    ToolIcon(Icons.Default.Checklist, "선택", !trash) { selecting = !selecting; selected = emptySet() }
                    Box {
                        ToolIcon(Icons.Default.MoreHoriz, "서재 더보기") { more = true }
                        GuardedMenu(more, { more = false }) {
                            DropdownMenuItem({ Text("백업") }, { more = false; model.backups.page = BackupPage.MENU })
                            DropdownMenuItem({ Text("설정") }, { more = false; settings() })
                        }
                    }
                }
                Box(Modifier.padding(horizontal = 16.dp)) {
                    ChoiceRow(listOf("전체", "공책", "교재(PDF)", "묶음"), tab, true, { it }, true) {
                        tab = it
                        selected = emptySet()
                    }
                }
                if (selecting) Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallAction("전체 선택") { selected = rows.map { it.id }.toSet() }
                    SmallAction("즐겨찾기 ${selected.size}개", selected.isNotEmpty()) {
                        model.setFavorite(rows.filter { it.id in selected }, true)
                        selected = emptySet()
                        selecting = false
                    }
                    SmallAction("취소") { selecting = false; selected = emptySet() }
                }
                val cells = if (list) GridCells.Fixed(1) else GridCells.Adaptive(if (mode == ViewMode.SMALL) 104.dp else 148.dp)
                key(section, tag, folderId, tab) {
                    LazyVerticalGrid(cells, contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (due.isNotEmpty() && !trash && folderId == null) item(span = { GridItemSpan(maxLineSpan) }) {
                            Panel(Modifier.fillMaxWidth().clickable { reviewing = true }) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Repeat, null, tint = accent)
                                    SectionTitle("오늘 복습 ${due.size}")
                                    Spacer(Modifier.weight(1f))
                                    Icon(Icons.Default.ChevronRight, null)
                                }
                            }
                        }
                        if (rows.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                                Muted(if (trash) "휴지통이 비었습니다." else if (books.isEmpty()) "아직 공책이 없습니다." else "표시할 공책이 없습니다.")
                            }
                        }
                        if (!trash && !selecting) item(span = { GridItemSpan(if (rows.isEmpty()) maxLineSpan else 1) }) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                val size = when {
                                    rows.isEmpty() -> Modifier.width(180.dp).height(224.dp)
                                    list -> Modifier.fillMaxWidth().height(80.dp)
                                    else -> Modifier.fillMaxWidth().aspectRatio(.71f)
                                }
                                Box(size.background(MaterialTheme.colorScheme.createCard, MaterialTheme.shapes.medium).drawBehind {
                                    drawRoundRect(accent, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(),
                                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
                                }.clickable { menu = true }, contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Default.Add, "추가", Modifier.size(32.dp), tint = accent)
                                        SectionTitle("만들기")
                                    }
                                    GuardedMenu(menu, { menu = false }) {
                                        DropdownMenuItem({ Text("새 공책") }, { menu = false; creating = true })
                                        DropdownMenuItem({ Text("무한 캔버스 · 다음 단계") }, {}, enabled = false)
                                        DropdownMenuItem({ Text("PDF 교재 가져오기") }, { menu = false; book() }, enabled = !model.busy)
                                        DropdownMenuItem({ Text("그림 가져오기") }, {
                                            menu = false
                                            image.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                                        })
                                        DropdownMenuItem({ Text("카메라로 찍기(스캔)") }, { menu = false; scan() })
                                        DropdownMenuItem({ Text("빠른 메모") }, { menu = false; model.open(newBook = Document(Note(folderId = folderId))) })
                                    }
                                }
                            }
                        }
                        items(rows, key = { it.id }) { note ->
                            val options = { target = note.id }
                            val open: () -> Unit = {
                                when {
                                    selecting -> selected = if (note.id in selected) selected - note.id else selected + note.id
                                    trash -> options()
                                    else -> {
                                        // 묶음의 공책을 열면 교재와 나란히 연다.
                                        val book = shelf.tabs.entries.find { (id, tabs) ->
                                            id != note.id && tabs.any { it.member.noteId == note.id }
                                        }?.key
                                        if (book != null && note.id !in shelf.tabs) {
                                            model.views.edit().putString("$book.member", note.id)
                                                .putBoolean("$book.paired", true).apply()
                                            model.open(book)
                                        } else model.open(note.id)
                                    }
                                }
                            }
                            Box {
                                if (list) EntryRow(note.displayTitle, DateFormat.getDateInstance().format(Date(note.updatedAt)),
                                    open, options) {
                                    if (note.cover == "none") Box(Modifier.width(56.dp)) { FirstPageTile(note, model) }
                                    else BookCover(note.cover, note.title, Modifier.width(56.dp))
                                    IconAction(Icons.Default.ExpandMore, "공책 메뉴", action = options)
                                } else BookTile(note, model, shelf, mode == ViewMode.PAGE, Modifier.fillMaxWidth(), open, options)
                                if (note.id in selected || note.favorite && !selecting)
                                    Icon(if (selecting) Icons.Default.Check else Icons.Default.Star,
                                        if (selecting) "선택됨" else "즐겨찾기", Modifier.background(MaterialTheme.colorScheme.surface), tint = accent)
                            }
                        }
                    }
                }
            }
        }
        if (wide) Row {
            if (pinned) navigation()
            Box(Modifier.weight(1f)) { body() }
        } else ModalNavigationDrawer(drawerContent = {
            ModalDrawerSheet(Modifier.width(248.dp)) { navigation() }
        }, drawerState = drawer) { body() }
    }
    if (addFolder) NameDialog("폴더 추가", "", { addFolder = false }) {
        model.addFolder(Folder(name = it, position = folders.size))
    }
    all.find { it.id == target }?.let { BookActions(it, folders, model) { target = null } }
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
            val tile = Modifier.offset(x = spread * ((i + 1f) / shown.size)).width(width)
            if (book.cover == "none") Box(tile) { FirstPageTile(book, model) }
            else BookCover(book.cover, null, tile)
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
