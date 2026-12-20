package kr.ocrnote.ui.note

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kr.ocrnote.data.*
import kr.ocrnote.ui.theme.OcrNoteTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenPhotoTest {
    @get:Rule val ui = createComposeRule()
    private val dark = mutableStateOf(false)
    private lateinit var model: NotesModel

    @OptIn(ExperimentalRoborazziApi::class)
    private fun photos(name: String, visible: String) {
        for (mode in listOf("light", "dark")) {
            ui.runOnIdle { dark.value = mode == "dark" }
            ui.waitForIdle()
            ui.onNodeWithText(visible).assertIsDisplayed()
            val file = File("build/outputs/roborazzi/$name-$mode.png")
            file.parentFile!!.mkdirs()
            file.delete()
            captureScreenRoboImage(file)
            check(file.length() > 0)
        }
    }

    private fun start() {
        ui.setContent {
            OcrNoteTheme(dark.value) {
                model = viewModel()
                Surface { NotesScreen(model) }
            }
        }
    }

    @Test
    fun rememberBookChoicesAndAddPage() {
        start()
        ui.onNodeWithText("새 공책").performClick()
        val choices = listOf("장미", "모눈", "B5", "가로")
        choices.forEach { ui.onNodeWithText(it).performClick() }
        ui.onNodeWithText("만들기").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("저장됨").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("쪽 추가").performClick()
        val bookId = ui.runOnIdle {
            val doc = checkNotNull(model.document)
            check(doc.note.title.isEmpty() && doc.note.cover == "rose")
            check(doc.sheets.size == 2)
            check(doc.sheets.all { it.page.width == 709f && it.page.height == 499f && it.page.paper == Paper.GRID })
            model.title("기록")
            doc.note.id
        }
        ui.onNodeWithContentDescription("뒤로").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("최근").fetchSemanticsNodes().isNotEmpty() }
        val saved = runBlocking(Dispatchers.IO) { checkNotNull(model.store.load(bookId)) }
        check(saved.note.title == "기록" && saved.sheets.size == 2)
        check(saved.sheets.all { it.elements.isEmpty() })
        // 같은 제목이 최근과 모든 공책에 함께 표시된다.
        ui.onAllNodesWithText("기록")[0].assertIsDisplayed()
        ui.onNodeWithContentDescription("추가").performClick()
        ui.onNode(hasText("새 공책") and hasAnyAncestor(isPopup())).performClick()
        choices.forEach { ui.onNodeWithText(it).assertIsSelected() }
    }

    @Test
    fun screens() {
        start()
        photos("empty", "아직 공책이 없습니다.")
        ui.runOnIdle { model.addFolder(Folder("trip", "여행", position = 0)) }
        ui.waitUntil(10000) { ui.onAllNodesWithText("여행").fetchSemanticsNodes().isNotEmpty() }
        val art = Bitmap.createBitmap(720, 480, Bitmap.Config.ARGB_8888)
        Canvas(art).apply {
            drawColor(Color.rgb(192, 220, 238))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.rgb(255, 229, 165)
            drawCircle(490f, 150f, 72f, paint)
            paint.color = Color.rgb(91, 140, 156)
            drawOval(-180f, 210f, 620f, 780f, paint)
            paint.color = Color.rgb(44, 83, 111)
            drawOval(130f, 290f, 980f, 680f, paint)
        }
        val note = Note(title = "산책 기록", folderId = "trip", paper = Paper.LINED, createdAt = 1760000000000L)
        runBlocking(Dispatchers.IO) {
            listOf("moss", "stripe", "rose", "grid", "dot").forEachIndexed { i, cover ->
                model.store.save(Document(Note(title = listOf("독서", "수학", "일기", "과학", "아이디어")[i],
                    cover = cover, createdAt = note.createdAt - (i + 1) * 86400000L)))
            }
            val path = "note-images/illustration"
            val file = model.store.image(path)
            file.parentFile!!.mkdirs()
            file.outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val doc = Document(note, listOf(note.sheet(0), note.sheet(1)))
            model.store.save(doc.insert(0, listOf(
                kr.ocrnote.core.note.Content("아침 햇살이 능선을 따라 번졌다.\n다음에는 호수 쪽 길로 걸어 보자."),
                kr.ocrnote.core.note.Content(path = path, ratio = 1.5f),
            )).first)
        }
        ui.waitUntil(10000) { ui.onAllNodesWithText(note.title).fetchSemanticsNodes().isNotEmpty() }
        photos("notes", "최근")
        fun view(label: String) {
            ui.onNodeWithContentDescription("보기 방식").performClick()
            ui.onNodeWithText(label).performClick()
        }
        view("첫 쪽으로 보기")
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("사진").fetchSemanticsNodes().size == 2 }
        photos("pages", "최근")
        view("목록")
        photos("list", "모든 공책")
        view("표지로 보기")
        runBlocking(Dispatchers.IO) {
            val file = model.store.image("note-images/illustration")
            val app = model.getApplication<android.app.Application>()
            val cropped = app.coverBitmap("pending:${android.net.Uri.fromFile(file)}")
            check(cropped.width == 710 && cropped.height == 1000)
            val key = model.store.copyCover(cropped)
            model.store.save(Document(Note(title = "여행 일지", cover = key)))
        }
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("사진 표지").fetchSemanticsNodes().size == 2 }
        photos("photo-covers", "최근")
        ui.onNodeWithContentDescription("추가").performClick()
        photos("add", "스캔해서 PDF 만들기")
        ui.onNodeWithText("새 공책").performClick()
        ui.onNodeWithText("사진으로").assertIsDisplayed()
        photos("create", "만들기")
        ui.onNodeWithContentDescription("닫기").performClick()
        ui.onNodeWithText("여행").performClick()
        photos("folder", "폴더 안 공책")
        ui.onAllNodesWithText(note.title)[0].performTouchInput { longClick() }
        photos("actions", "표지 바꾸기")
        ui.onNodeWithText("표지 바꾸기").performClick()
        ui.onNodeWithText("사진으로").assertIsDisplayed()
        ui.onNodeWithText("취소").performClick()
        ui.onAllNodesWithText(note.title)[0].performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("저장됨").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("글상자").assertIsDisplayed()
        ui.onNodeWithContentDescription("쪽 추가").assertIsDisplayed()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("사진").fetchSemanticsNodes().size == 2 }
        photos("toolbar", "1/2")
        ui.onNode(hasContentDescription("사진") and !hasClickAction()).performTouchInput { click() }
        ui.runOnIdle { check(model.selected != null) }
        photos("editor", "저장됨")
        val photo = ui.onNode(hasContentDescription("사진") and !hasClickAction())
        photo.performTouchInput { pinch(centerLeft, centerRight, topLeft, bottomRight) }
        ui.runOnIdle { check(model.zoom > 1f) }
        photos("zoom", "저장됨")
        ui.onNodeWithContentDescription("더보기").performClick()
        ui.onNodeWithText("쪽 너비에 맞추기").performClick()
        ui.waitForIdle()
        fun picture() = checkNotNull(model.document).sheets.first().elements.last()
        val before = ui.runOnIdle { picture() }
        photo.performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 80f)) }
        ui.runOnIdle { check(picture().y > before.y) }
        photo.performTouchInput {
            val start = bottomRight - androidx.compose.ui.geometry.Offset(8f, 8f)
            swipe(start, start - androidx.compose.ui.geometry.Offset(100f, 50f))
        }
        ui.runOnIdle { check(picture().w < before.w) }
        photo.performTouchInput { longClick() }
        ui.onNodeWithText("복사").performClick()
        ui.runOnIdle { check(picture().id != before.id) }
        ui.onNodeWithContentDescription("쪽 추가").performClick()
        ui.waitForIdle()
        ui.waitUntil(10000) { ui.onAllNodesWithText("3/3").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("글상자").performClick()
        ui.onNode(isFocused() and hasSetTextAction()).performTextInput("새 쪽")
        ui.runOnIdle { check(model.document!!.sheets.last().elements.single().text == "새 쪽") }
    }
}
