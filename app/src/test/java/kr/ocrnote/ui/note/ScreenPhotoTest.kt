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
import kr.ocrnote.core.note.PixelBox
import kr.ocrnote.data.*
import kr.ocrnote.ui.theme.OcrNoteTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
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
    @Config(shadows = [TestMagnifier::class])
    fun textMenuAndConfirmedDeletion() {
        start()
        ui.onNodeWithText("새 노트").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("글을 입력하세요").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(hasSetTextAction())[1].performTextInput("연습 문장")
        ui.onNodeWithText("연습 문장").performTouchInput { longClick() }
        ui.onNodeWithText("위로").assertIsNotEnabled()
        ui.onNodeWithText("아래로").assertIsNotEnabled()
        ui.onNodeWithText("삭제").performClick()
        ui.onNodeWithText("연습 문장").assertDoesNotExist()
        ui.onNodeWithContentDescription("더보기").performClick()
        ui.onNodeWithText("노트 삭제").performClick()
        ui.onNodeWithText("취소").performClick()
        val id = ui.runOnIdle { checkNotNull(model.document).note.id }
        ui.onNodeWithContentDescription("더보기").performClick()
        ui.onNodeWithText("노트 삭제").performClick()
        ui.onNodeWithText("삭제").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("첫 노트를 만들어 보세요").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("첫 노트를 만들어 보세요").assertIsDisplayed()
        runBlocking(Dispatchers.IO) { check(model.store.load(id) == null) }
    }

    @Test
    fun screens() {
        start()
        photos("empty", "첫 노트를 만들어 보세요")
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
        val note = Note(title = "산책 기록", createdAt = 1760000000000L)
        runBlocking(Dispatchers.IO) {
            val path = "note-images/illustration"
            val file = model.store.image(path)
            file.parentFile!!.mkdirs()
            file.outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) }
            model.store.save(Document(note, listOf(
                NoteBlock(noteId = note.id, text = "아침 햇살이 능선을 따라 번졌다.\n다음에는 호수 쪽 길로 걸어 보자."),
                NoteBlock(noteId = note.id, type = BlockType.IMAGE, imagePath = path),
            )))
            listOf("준비물" to "물병, 연필, 작은 수첩과 돗자리", "독서 모임" to "다음 달에 함께 읽을 책 고르기\n각자 마음에 남은 문장을 한 구절씩 적어 오기\n다음 모임 장소와 시간 정하기", "" to "가을의 색을 모으는 중").forEachIndexed { index, (title, text) ->
                val other = Note(title = title, createdAt = note.createdAt - (index + 1) * 86400000L)
                model.store.save(Document(other, listOf(NoteBlock(noteId = other.id, text = text))))
            }
        }
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("노트 그림 미리보기").fetchSemanticsNodes().isNotEmpty() }
        photos("notes", note.title)
        ui.onNodeWithText(note.title).performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("사진").fetchSemanticsNodes().isNotEmpty() }
        photos("editor", "저장됨")
        ui.onNodeWithText("가져오기").performClick()
        photos("sources", "찍기")
        val crop = ImportStep.Crop(art).apply { box = PixelBox(100, 60, 620, 396) }
        ui.runOnIdle { model.importing = crop }
        ui.onNodeWithText("영역 고르기").assertIsDisplayed()
        ui.onNodeWithContentDescription("닫기").assertHasClickAction()
        photos("crop", "다음")
        ui.onNodeWithText("다음").performClick()
        photos("options", "그림으로")
        ui.onNodeWithText("취소").performClick()
        ui.onNodeWithContentDescription("뒤로").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("스캔").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("스캔").performClick()
        ui.onNodeWithText("여기를 눌러 촬영하세요").assertHasClickAction()
        ui.onNodeWithText("촬영").assertIsEnabled()
        ui.onNodeWithText("PDF 저장").assertDoesNotExist()
        ui.onNodeWithText("닫기").assertDoesNotExist()
        photos("scan", "문서 스캔")
    }
}

// Robolectric의 텍스트 확대경은 그리기용 Surface를 만들지 못한다.
// 실제 터치 전달과 글 선택, 메뉴 동작은 그대로 검사한다.
@Implements(android.widget.Magnifier::class, minSdk = 28)
class TestMagnifier {
    @Implementation fun show(x: Float, y: Float) = Unit
    @Implementation fun show(x: Float, y: Float, windowX: Float, windowY: Float) = Unit
    @Implementation fun dismiss() = Unit
}
