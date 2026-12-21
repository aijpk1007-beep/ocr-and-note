package kr.ocrnote.ui.note

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.fillMaxSize
import kr.ocrnote.core.note.PEN_SHORT_PRESS_MS
import kr.ocrnote.core.note.PenButtonMode
import kr.ocrnote.core.note.Formatting
import kr.ocrnote.core.note.Face
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kr.ocrnote.PenInputs
import kr.ocrnote.core.note.Dock
import kr.ocrnote.core.note.PAGE_GUTTER
import kr.ocrnote.core.note.Nib
import kr.ocrnote.core.note.predictFrom
import kr.ocrnote.data.*
import kr.ocrnote.pdf.openBookPdf
import kr.ocrnote.pdf.cacheText
import kr.ocrnote.pdf.cachedRows
import kr.ocrnote.core.note.InkPoint
import kr.ocrnote.core.note.InkPoints
import kr.ocrnote.core.note.LineStyle
import kr.ocrnote.ui.PaperColors
import kr.ocrnote.ui.theme.OcrNoteTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

// Robolectric 4.14.1의 SDK 35 네이티브 디코더는 Android 파일 디스크립터를 열 수 없다.
// 실제 파일의 바이트를 넘겨 ImageDecoder의 디코딩과 비동기 화면 반영은 그대로 검증한다.
@Implements(ImageDecoder::class, minSdk = 35, maxSdk = 35, callNativeMethodsByDefault = true)
class FileImageSourceShadow {
    companion object {
        @JvmStatic
        @Implementation
        fun createSource(file: File): ImageDecoder.Source =
            ImageDecoder.createSource(java.nio.ByteBuffer.wrap(file.readBytes()))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenPhotoTest {

    @Test fun rapidHangulAcrossPages() = replayHangul(staleHistory = false)

    @Test fun rapidHangulWithOverlappingHistory() = replayHangul(staleHistory = true)

    @Test fun rapidHangulWithRejectedPalm() = replayHangul(staleHistory = false, rejectPalm = true)

    private fun replayHangul(staleHistory: Boolean, rejectPalm: Boolean = false) {
        start()
        val note = Note()
        val pages = List(2) { Sheet(Page(noteId = note.id, position = it, paper = Paper.BLANK, height = 300f)) }
        ui.runOnIdle { model.open(newBook = Document(note, pages)) }
        ui.waitUntil(10000) { ui.waitForIdle(); !model.busy && model.document?.note?.id == note.id }
        val bounds = pages.map { ui.onNodeWithTag(it.page.id).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val pen = MotionEvent.PointerProperties().apply { id = 7; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val palm = MotionEvent.PointerProperties().apply { id = 2; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val expected = List(2) { mutableListOf<List<Offset>>() }
        var time = android.os.SystemClock.uptimeMillis()
        ui.runOnIdle {
            for (page in pages.indices) {
                model.ink.applyBrush(Brush(nib = if (page == 0) Nib.FOUNTAIN else Nib.SIGN, color = Color.GREEN))
                val origin = bounds[page].topLeft
                val scale = bounds[page].width / pages[page].page.width
                val hand = MotionEvent.PointerCoords().apply {
                    x = bounds[1 - page].center.x
                    y = bounds[1 - page].center.y
                    pressure = .6f
                    touchMajor = 160f
                }
                var previous: Offset? = null
                for (i in 0 until 16) {
                    // ㅇ, ㅣ, ㅏ의 짧은 가로획, ㄴ. 두 MOVE 묶음에 과거 점 4~8개씩.
                    val count = 5 + i % (if (staleHistory) 4 else 5)
                    val path = List(2 * count + 1) { j ->
                        val t = j.toFloat() / (2 * count)
                        val angle = 2 * Math.PI * t
                        Offset(60f + 72 * (i / 4), 60f + page * 40) + when (i % 4) {
                            0 -> Offset(9f * kotlin.math.cos(angle).toFloat(), 9f * kotlin.math.sin(angle).toFloat())
                            1 -> Offset(20f, 28f * t - 14)
                            2 -> Offset(20f + 9f * t, 0f)
                            else -> Offset(32f * (2 * t - 1).coerceAtLeast(0f), 19f + 10f * minOf(2 * t, 1f))
                        }
                    }
                    expected[page].add(path)
                    val previousUp = time
                    time += 10L * (1 + i % 4)
                    val down = time
                    fun coords(p: Offset) = MotionEvent.PointerCoords().apply {
                        x = origin.x + scale * p.x
                        y = origin.y + scale * p.y
                        pressure = .3f + (time - down) / 120f
                        setAxisValue(MotionEvent.AXIS_TILT, .4f)
                    }
                    fun send(action: Int, j: Int, multi: Boolean = false) {
                        val move = action == MotionEvent.ACTION_MOVE
                        // Inject the previous tip before DOWN to exercise a stale, overlapping batch.
                        val old = if (move && j == 1 && staleHistory) previous else null
                        fun pointers(point: Offset) = if (multi) arrayOf(coords(point), hand) else arrayOf(coords(point))
                        val rejected = rejectPalm && i % 3 == 1 &&
                            (action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_POINTER_UP
                        // A rejected contact may no longer be identified as a finger on pointer-up.
                        palm.toolType = if (rejected) MotionEvent.TOOL_TYPE_UNKNOWN else MotionEvent.TOOL_TYPE_FINGER
                        val props = if (multi) arrayOf(pen, palm) else arrayOf(pen)
                        val event = MotionEvent.obtain(down, if (old == null) time else previousUp,
                            action, props.size, props, pointers(old ?: path[j]), 0, 0,
                            1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS,
                            if (rejected) MotionEvent.FLAG_CANCELED else 0)
                        if (move) {
                            if (old != null) event.addBatch(time, pointers(path[j]), 0)
                            for (k in j + 1 until j + count) {
                                time += 3
                                event.addBatch(time, pointers(path[k]), 0)
                            }
                            check(event.historySize in 4..8)
                        }
                        try { host.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    send(MotionEvent.ACTION_DOWN, 0)
                    time += 3
                    send(MotionEvent.ACTION_MOVE, 1)
                    time += 1
                    send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), count, true)
                    time += 3
                    send(MotionEvent.ACTION_MOVE, count + 1, true)
                    time += 1
                    send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2 * count, true)
                    time += 2
                    send(MotionEvent.ACTION_UP, 2 * count)
                    previous = path.last()
                }
            }
        }
        val before = ui.runOnIdle { model.document!!.sheets.map { it.strokes }.also { model.close() } }
        ui.waitUntil(10000) { ui.waitForIdle(); model.document == null && !model.busy }
        check(before.map { it.size } == expected.map { it.size }) { "stroke counts: ${before.map { it.size }}" }
        val reopened = runBlocking(Dispatchers.IO) { checkNotNull(model.store.load(note.id)) }
        check(reopened.sheets.size == pages.size)
        reopened.sheets.forEachIndexed { page, sheet ->
            check(sheet.strokes.size == expected[page].size) { "page $page: ${sheet.strokes.size} strokes" }
            check(sheet.strokes == before[page])
            sheet.strokes.forEachIndexed { i, stroke ->
                val path = expected[page][i]
                val points = stroke.points.samples.map { Offset(it.x, it.y) }
                check(points.all { p -> path.any { (p - it).getDistance() <= 2f } }) { "page $page stroke $i: stray point" }
                check(path.all { p -> points.any { (p - it).getDistance() <= 1f } }) { "page $page stroke $i: missing samples" }
                // Palm transitions may repeat the stationary tip, but must not insert a
                // different point or reorder samples, even where two strokes intersect.
                val moves = points.filterIndexed { j, p -> j == 0 || p != points[j - 1] }
                check(moves.size == path.size && moves.indices.all { (moves[it] - path[it]).getDistance() < 1f })
                val samples = stroke.points.samples
                check(samples.first().dt == 0 && samples.drop(1).all { it.dt > 0 })
                check(samples[1].pressure < samples[2].pressure && samples.all { it.tilt == .4f })
            }
            assertSameInkAfterReload(before[page], sheet.strokes)
        }
    }

    // SurfaceView cannot run under the Compose test clock. Drive Ink's native incremental
    // model with predictions, then compare the cached handoff and the Room replay pixel by pixel.
    private fun assertSameInkAfterReload(before: List<Stroke>, reopened: List<Stroke>) {
        val live = InProgressStroke()
        val cache = TraceCache()
        val completed = before.map { line ->
            val points = line.points
            val stream = PenInputs(checkNotNull(points.nib), points.sensitivity)
            live.start(line.trace().meshes.single().brush)
            points.samples.forEachIndexed { i, p ->
                val real = MutableStrokeInputBatch().add(stream.input(p))
                val predicted = MutableStrokeInputBatch()
                if (i > 0 && i < points.samples.lastIndex) {
                    p.predictFrom(points.samples[i - 1])?.let { predicted.add(stream.input(it, prediction = true)) }
                }
                live.enqueueInputs(real, predicted)
                if (i == points.samples.lastIndex) live.finishInput()
                live.updateShape()
            }
            check(live.getPredictedInputCount() == 0)
            live.toImmutable()
        }
        @Suppress("RestrictedApi")
        val renderer = CanvasStrokeRenderer.create(forcePathRendering = true)
        fun render(trace: Trace) = Bitmap.createBitmap(360, 160, Bitmap.Config.ARGB_8888).also {
            trace.draw(Canvas(it), renderer, android.graphics.Matrix())
        }
        for (i in before.indices.reversed()) {
            val trace = cache.get(before[i], completed[i])
            check(trace.meshes.single() === completed[i])
            val replay = render(reopened[i].trace())
            check(render(trace).sameAs(replay))
            // Use a different stroke with the same number of inputs and the same brush.
            val other = completed.indices.first { j -> j != i && completed[i].inputs.size == completed[j].inputs.size }
            check(!render(before[other].trace()).sameAs(replay))
            check(render(before[i].trace(completed[other])).sameAs(replay))
        }
    }

    @Test fun tapeReviewPhotos() = tapeReviewPhotos("")

    @Test @Config(qualifiers = "ko-rKR-sw800dp-w1200dp-h800dp-land-mdpi")
    fun tapeReviewTabletPhotos() = tapeReviewPhotos("-tablet")

    private fun tapeReviewPhotos(suffix: String) {
        start()
        runBlocking(Dispatchers.IO) {
            val note = Note(title = "과학")
            val sheet = Sheet(Page(noteId = note.id, position = 0, paper = Paper.LINED))
            fun line(top: Float, text: String) = Element(layerId = sheet.activeId, z = 0,
                type = BlockType.TEXT, x = 48f, y = top, w = 490f, h = 30f, text = text)
            fun tape(top: Float) = Stroke(layerId = sheet.activeId, z = 1, tool = InkTool.TAPE,
                color = PaperColors.tape.first(), width = 32f,
                points = InkPoints(listOf(InkPoint(180f, top), InkPoint(292f, top))))
            val target = tape(90f)
            model.store.save(Document(note, listOf(sheet.copy(
                elements = listOf(line(76f, "물의 끓는점            100℃"), line(132f, "물의 어는점            0℃")),
                strokes = listOf(target, tape(146f))))))
            db.reviews().select(target.id, true)
        }
        ui.waitUntil(15000) { ui.onNodeWithText("오늘 복습 1").isDisplayed() }
        ui.onNodeWithText("오늘 복습 1").performClick()
        ui.waitUntil(15000) { ui.onNodeWithText("눌러서 답 보기").isDisplayed() }
        photos("review-tape-front" + suffix, "눌러서 답 보기")
        ui.onNodeWithText("눌러서 답 보기").performClick()
        photos("review-tape-back" + suffix, "모름")
        ui.onNodeWithText("원래 자리로").performClick()
        ui.waitUntil(15000) { ui.runOnIdle { model.document != null && !model.busy } }
    }

    @Test fun reviewPhotos() = reviewPhotos("")

    @Test @Config(qualifiers = "ko-rKR-sw800dp-w1200dp-h800dp-land-mdpi")
    fun reviewTabletPhotos() = reviewPhotos("-tablet")

    private fun reviewPhotos(suffix: String) {
        start()
        runBlocking(Dispatchers.IO) {
            val source = Document(Note(title = "과학")).insert(0,
                listOf(kr.ocrnote.core.note.Content("물의 끓는점은 1기압에서 100℃이다."))).first
            model.store.save(source)
            val sheet = source.sheets.first()
            val excerpt = model.store.createExcerpt(source.note, sheet.page, emptyList(),
                sheet.elements, "", emptyList())!!
            db.reviews().save(kr.ocrnote.data.Review(excerpt.id, true, 0, 7))
        }
        fun visible(text: String) = ui.waitUntil(15000) { ui.onNodeWithText(text).isDisplayed() }
        visible("오늘 복습 1")
        photos("review-library" + suffix, "오늘 복습 1")
        ui.onNodeWithContentDescription("서재 더보기").performClick()
        ui.onNodeWithText("설정").performClick()
        photos("review-settings" + suffix, "복습 알림")
        ui.onNodeWithText("취소").performClick()
        ui.onNodeWithText("오늘 복습 1").performClick()
        visible("눌러서 답 보기")
        photos("review-front" + suffix, "눌러서 답 보기")
        ui.onNodeWithText("눌러서 답 보기").performClick()
        photos("review-back-choices" + suffix, "헷갈림")
        for (label in listOf("내일", "3일 뒤", "14일 뒤")) ui.onNodeWithText(label).assertIsDisplayed()
        ui.onNodeWithText("앎").performClick()
        visible("오늘 남은 복습이 없습니다.")
    }

    @Test fun backupPhotos() = backupPhotos("")

    @Test @Config(qualifiers = "ko-rKR-sw800dp-w1200dp-h800dp-land-mdpi")
    fun backupTabletPhotos() = backupPhotos("-tablet")

    private fun backupPhotos(suffix: String) {
        start()
        ui.onNodeWithContentDescription("서재 더보기").performClick()
        ui.onNodeWithText("설정").performClick()
        ui.onNodeWithText("백업").performClick()
        photos("backup-menu" + suffix, "전체 백업")
        fun show(page: BackupPage, message: String) {
            ui.runOnIdle {
                model.backups.message = message
                model.backups.page = page
            }
            photos("backup-$page" + suffix, page.label)
        }
        show(BackupPage.BUSY, "백업 중")
        show(BackupPage.PREVIEW, "공책 3권\n2026. 12. 20. 오후 2:00")
        ui.onNodeWithText("새 공책으로 더하기").assertIsDisplayed()
        ui.onNodeWithText("전부 바꾸기").performClick()
        ui.onNodeWithText("계속").performClick()
        ui.onNodeWithText("모두 삭제하고 복원").assertExists()
        show(BackupPage.DONE, "공책을 복원했습니다.")
    }

    @Test fun tapeStylusAndPalm() {
        val (_, base) = exampleSheet()
        secondaryTool("가리개")
        val text = ui.onNodeWithText(base.elements.last().text).fetchSemanticsNode().boundsInRoot
        stylus(text.centerLeft, text.center)
        fun sheet() = model.document!!.sheets.single()
        val tape = sheet().tapes().single()
        check(tape.points.band && tape.points.nib == null)
        val point = text.centerLeft + Offset(text.width * .18f, 0f)
        panelTouch(point, major = 160f)
        panelTouch(point, hover = true)
        stylus(point, cancel = true)
        ui.runOnIdle { check(model.openedTapes.isEmpty()) }
        stylus(point)
        ui.runOnIdle { check(model.openedTapes[tape.id] == true) }
        stylus(point)
        ui.runOnIdle { check(model.openedTapes[tape.id] != true) }
        stylusPath(List(90) { point })
        ui.onNodeWithContentDescription("연분홍").performClick()
        ui.runOnIdle {
            val changed = sheet().tapes().single()
            check(changed.id == tape.id && changed.color != tape.color)
        }
        stylusPath(List(90) { point })
        ui.onNodeWithText("삭제").performClick()
        ui.runOnIdle { check(sheet().tapes().isEmpty()) }
    }
    @Test @Config(sdk=[35])
    fun practicePhone() = practicePhotos("phone")

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw390dp-w780dp-h390dp-land-mdpi")
    fun practiceWide() = practicePhotos("wide")

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun practiceLandscape() = practicePhotos("land")

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun practicePortrait() = practicePhotos("port")

    private fun practicePhotos(device: String) {
        openTextbook()
        ui.waitUntil(15000) { ui.onAllNodesWithText("불러오는 중").fetchSemanticsNodes().isEmpty() }
        fun sheet() = model.document!!.sheets.first()
        fun line(tool: InkTool, y: Float, color: Int) = Stroke(layerId = sheet().activeId,
            z = sheet().nextZ(), tool = tool, width = 4f, color = color,
            points = kr.ocrnote.core.note.InkPoints(listOf(kr.ocrnote.core.note.InkPoint(41f, y),
                kr.ocrnote.core.note.InkPoint(310f, y + 2)), 0,
                nib = if (tool == InkTool.PEN) kr.ocrnote.core.note.Nib.FOUNTAIN else null))
        fun add(line: Stroke) = model.commitInk(sheet().page.id, sheet().activeId, emptyList(), listOf(line))
        fun photo(state: String) = photos("practice-$device-$state", "1/8")
        secondaryTool("가리개")
        val page = sheet().page
        check(host.context.cacheText(page))
        val row = host.context.cachedRows(page).first()
        val y = (row.first().top + row.first().bottom) / 2
        val brush = model.ink.brush
        val tape = line(brush.tool, y, brush.color)
        val mark = kr.ocrnote.core.note.marks(tape.points, brush.width, brush.mode, listOf(row)).single()
        check(mark.points.band && mark.width == row.maxOf { it.bottom } - row.minOf { it.top })
        ui.runOnIdle { add(tape.copy(points = mark.points, width = mark.width)) }
        photo("closed")
        ui.onNodeWithText("모두 열기").assertIsDisplayed().performClick()
        photo("open")
        ui.onNodeWithContentDescription("펜").assertIsDisplayed().performClick()
        ui.runOnIdle {
            add(line(InkTool.PEN, 141f, Color.RED))
            model.retry(setOf(sheet().activeId))
            model.replay(true)
            check(sheet().strokes.size == 2)
            add(line(InkTool.PEN, 148f, Color.BLUE))
        }
        ui.onNodeWithText("끝내기").assertIsDisplayed()
        photo("retry")
        ui.onNodeWithText("비교").performClick()
        photo("compare")
        ui.runOnIdle {
            model.finishRetry(false)
            check(sheet().strokes.size == 2 && sheet().layer.visible)
            model.retry(setOf(sheet().activeId))
            add(line(InkTool.PEN, 150f, Color.BLUE))
            model.finishRetry(true)
            check(sheet().layers.size == 2 && sheet().strokes.size == 3)
            model.extend(true)
            model.extend(false)
            val p = sheet().page
            val start = p.width - p.rightMargin + 12f
            add(line(InkTool.PEN, 100f, Color.BLUE).copy(points = kr.ocrnote.core.note.InkPoints(listOf(
                kr.ocrnote.core.note.InkPoint(start, 110f), kr.ocrnote.core.note.InkPoint(start + 18f, 130f),
                kr.ocrnote.core.note.InkPoint(start + 55f, 75f)), nib = kr.ocrnote.core.note.Nib.FOUNTAIN)))
        }
        photo("margin")
        ui.onNodeWithText("1/8").performClick()
        ui.onNodeWithContentDescription("1쪽 뒤에 빈 쪽 끼우기").performClick()
        photos("practice-$device-blank", "1쪽 뒤에 빈 쪽 끼우기")
        ui.onNodeWithText("모눈").performClick()
        ui.runOnIdle {
            val pages = model.document!!.sheets
            check(pages[1].page.paper == Paper.GRID && pages[2].page.pdfPage == 1)
        }
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw800dp-w1200dp-h800dp-land-mdpi")
    fun linksLandscape() = links("land")

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw800dp-w800dp-h1200dp-port-mdpi")
    fun linksPortrait() = links("port")

    @Test @Config(sdk=[35])
    fun linksPhone() = links("phone")

    @Test @Config(qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-xhdpi")
    fun a4Landscape() = a4("land")

    @Test @Config(qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-xhdpi")
    fun a4Portrait() = a4("port")

    @Test fun a4Phone() = a4("phone")

    private fun a4(device: String) {
        start()
        val note = Note(title = "A4 공책", paper = Paper.LINED)
        val sheet = note.sheet(0)
        val page = ui.onNodeWithTag(sheet.page.id)
        ui.runOnIdle { model.open(newBook = Document(note, listOf(sheet))) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && page.isDisplayed() }
        // 한 쪽뿐인 공책은 태블릿 가로에서도 화면 너비에 맞춘다.
        check(model.pageView == PageView.CONTINUOUS && !model.wholePage)
        val bounds = page.fetchSemanticsNode().boundsInRoot
        fitsWidth(sheet.page.id)
        photos("a4-$device", note.title)
        if (device == "land") {
            val pen = ui.onNodeWithContentDescription("펜")
            pen.performClick()
            photos("a4-panel", "세부 설정 ▾")
            val point = bounds.centerRight - Offset(100f, 0f)
            stylus(point, point - Offset(90f, 0f))
            fun empty(open: Boolean = false) = ui.runOnIdle {
                check(model.ink.panel == open && !model.history.canUndo && model.document!!.sheets.single().strokes.isEmpty())
            }
            empty()
            ui.runOnIdle { model.ink.useFinger(true) }
            pen.performClick()
            ui.onRoot().performTouchInput { swipe(point, point - Offset(120f, 0f)) }
            empty(open = true)
            ui.onRoot().performTouchInput { longClick(point) }
            empty(open = true)
            ui.mainClock.advanceTimeBy(500)
            panelTouch(point, major = 180f)
            empty(open = true)
            panelTouch(point, hover = true)
            empty(open = true)
            ui.mainClock.advanceTimeBy(500)
            ui.onRoot().performTouchInput { click(point) }
            empty(open = true)
            ui.runOnIdle { model.ink.useFinger(false) }
            ui.onRoot().performTouchInput { click(point) }
            empty()
            stylus(point)
            ui.runOnIdle { check(model.document!!.sheets.single().strokes.size == 1 && model.history.canUndo) }
            secondaryTool("쪽 보기 방식")
            ui.onNodeWithText("쪽 전체 보기").performClick()
            ui.waitUntil(10000) { page.fetchSemanticsNode().boundsInRoot.width < bounds.width * .6f }
            photos("a4-whole", note.title)
            ui.runOnIdle { model.close() }
            ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.document == null }
            ui.runOnIdle { model.open(note.id) }
            ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && page.isDisplayed() }
            check(model.wholePage && page.fetchSemanticsNode().boundsInRoot.width < bounds.width * .6f)
            secondaryTool("쪽 보기 방식")
            ui.onNodeWithText("너비 맞춤").performClick()
            ui.waitUntil(10000) { page.fetchSemanticsNode().boundsInRoot.width == bounds.width }
        }
    }

    @Test @Config(qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-xhdpi")
    fun newBookFillsTabletPortrait() = newBook("tablet-port", tablet = true)

    @Test @Config(qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-xhdpi")
    fun newBookFillsTabletLandscape() = newBook("tablet-land", tablet = true)

    @Test fun newBookFillsPhone() = newBook("phone", tablet = false)

    private fun newBook(device: String, tablet: Boolean) {
        start()
        ui.onNodeWithContentDescription("추가").performClick()
        ui.onNodeWithText("새 공책").performClick()
        ui.onNodeWithText("속지").performClick()
        ui.onNodeWithText(if (tablet) "이 기기 화면에 맞춤" else "A4").assertIsSelected()
        ui.onNodeWithText("가는 줄").performClick()
        ui.onNodeWithText("만들기").performClick()
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.document != null }
        val page = ui.runOnIdle { model.document!!.sheets.single().page }
        val screen = model.getApplication<android.app.Application>().resources.configuration
        val ratio = if (!tablet) 842f / 595f
            else maxOf(screen.screenWidthDp, screen.screenHeightDp).toFloat() / minOf(screen.screenWidthDp, screen.screenHeightDp)
        check(page.width == 595f && kotlin.math.abs(page.height / page.width - ratio) < .001f) {
            "${page.width} x ${page.height}, $ratio"
        }
        fitsWidth(page.id)
        ui.waitUntil(10000) { ui.onAllNodesWithText("저장됨").fetchSemanticsNodes().isNotEmpty() }
        photos("042-$device", "저장됨")
    }

    private fun fitsWidth(pageId: String) {
        ui.waitForIdle()
        val width = ui.onNodeWithTag(pageId).fetchSemanticsNode().boundsInRoot.width
        val root = ui.onRoot().fetchSemanticsNode().boundsInRoot.width
        val gutter = PAGE_GUTTER * model.getApplication<android.app.Application>().resources.displayMetrics.density
        check(kotlin.math.abs(width - (root - 2 * gutter)) <= 1.5f) { "page $width, screen $root" }
    }

    @Test fun twoFingerDoubleTapFitsWidth() {
        start()
        val note = Note(title = "되돌리기")
        val sheet = note.sheet(0)
        ui.runOnIdle { model.open(newBook = Document(note, listOf(sheet))) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && ui.onNodeWithTag(sheet.page.id).isDisplayed() }
        fun tap() = ui.onRoot().performTouchInput {
            down(0, center - Offset(60f, 0f))
            down(1, center + Offset(60f, 0f))
            advanceEventTime(60)
            up(0)
            up(1)
        }
        for (whole in listOf(false, true)) {
            ui.runOnIdle { model.wholePage = whole; model.zoom = if (whole) 1f else 2.5f }
            ui.waitForIdle()
            tap()
            // 한 번만 쳐서는 돌아가지 않는다.
            ui.runOnIdle { check(model.wholePage || model.zoom > 1f || whole) }
            tap()
            ui.runOnIdle { check(!model.wholePage && model.zoom == 1f) { "${model.wholePage} ${model.zoom}" } }
            fitsWidth(sheet.page.id)
            ui.mainClock.advanceTimeBy(1000)
        }
        ui.runOnIdle { check(model.document!!.sheets.single().strokes.isEmpty()) }
    }

    @Test @Config(qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun landscapeTwoPagesShareTheWidth() {
        start()
        val note = Note(title = "두 쪽")
        val sheets = List(2) { note.sheet(it) }
        ui.runOnIdle { model.open(newBook = Document(note, sheets)) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && ui.onNodeWithTag(sheets[1].page.id).isDisplayed() }
        check(model.pageView == PageView.DOUBLE && !model.wholePage)
        val (left, right) = sheets.map { ui.onNodeWithTag(it.page.id).fetchSemanticsNode().boundsInRoot }
        val root = ui.onRoot().fetchSemanticsNode().boundsInRoot
        check(left.left <= PAGE_GUTTER + 1 && right.right >= root.right - PAGE_GUTTER - 1) { "$left $right $root" }
    }

    @Test fun reopenZoomedNotebook() {
        start()
        val note = Note(title = "읽던 위치")
        val sheets = List(3) { note.sheet(it) }
        val page = ui.onNodeWithTag(sheets[1].page.id)
        ui.runOnIdle { model.open(newBook = Document(note, sheets)) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.document != null }
        ui.runOnIdle { model.zoom = 2f; model.scrollTo = 1 }
        ui.waitUntil(15000) { ui.waitForIdle(); model.current == 1 && model.scrollTo == null && page.isDisplayed() }
        ui.onRoot().performTouchInput { swipe(center, center - Offset(0f, 460f), durationMillis = 1000) }
        ui.waitForIdle()
        val before = page.fetchSemanticsNode().positionInRoot
        check(before.y < 0f)
        ui.runOnIdle { model.close() }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.document == null }
        ui.runOnIdle { model.open(note.id) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.current == 1 && page.isDisplayed() }
        check(model.zoom == 2f && page.fetchSemanticsNode().positionInRoot == before)
    }

    private fun links(device: String) {
        openTextbook()
        val page = model.document!!.sheets.first().page
        val note = Note(title="요약",paper=Paper.LINED)
        ui.runOnIdle {
            val sheet = model.document!!.sheets.first()
            model.commitInk(page.id,sheet.activeId,emptyList(),listOf(Stroke(layerId=sheet.activeId,
                z=0,tool=InkTool.HIGHLIGHTER,color=Color.YELLOW,width=24f,
                points=kr.ocrnote.core.note.InkPoints(listOf(kr.ocrnote.core.note.InkPoint(130f,115f),
                    kr.ocrnote.core.note.InkPoint(330f,115f))))))
            if (device != "phone") model.manage(Member(page.noteId,note.id,notebookColors.getValue("파랑"),0),new=note)
        }
        if (device == "phone") {
            runBlocking(Dispatchers.IO) { model.store.save(Document(note)) }
            ui.onNodeWithContentDescription("더보기").performClick()
            ui.onNodeWithText("묶음 만들기").performClick()
            // 빈 묶음의 저장과 화면 반영이 끝나야 공책 추가를 받을 수 있다.
            val summary = ui.onNode(hasText("요약") and hasClickAction() and isEnabled())
            ui.waitUntil(10000) {
                ui.waitForIdle()
                model.links.exists && !model.busy && summary.isDisplayed()
            }
            summary.performClick()
        }
        ui.waitUntil(5000) { ui.waitForIdle(); !model.busy }
        check(model.error == null) { model.error.orEmpty() }
        ui.waitUntil(15000) { ui.waitForIdle(); model.links.members.isNotEmpty() && !model.busy }
        if (device == "phone") {
            ui.onNodeWithText("색 바꾸기").performClick()
            ui.onNodeWithContentDescription("초록").performClick()
            ui.waitUntil(10000) { ui.waitForIdle(); !model.busy && model.links.members.single().member.color == notebookColors.getValue("초록") }
            // 처음 묶은 공책은 바로 나란히 열린다. 묶음 창만 닫는다.
            ui.onNodeWithText("닫기").performClick()
        }
        ui.waitUntil(15000) { ui.waitForIdle(); model.partner.document != null && model.links.surfaces.isNotEmpty() }
        ui.waitUntil(15000) { ui.waitForIdle(); ui.onAllNodesWithText("불러오는 중").fetchSemanticsNodes().isEmpty() }
        photos("links-$device-pair","요약  연결 0곳")
        val partner = model.partner
        val target = partner.document!!.sheets.first().page
        check(!model.links.visible)
        check(model.paired)
        ui.waitForIdle()
        val source = ui.onNodeWithTag(page.id)
        secondaryTool("잇기")
        val bounds = source.fetchSemanticsNode().boundsInRoot
        val dest = ui.onNodeWithTag(target.id).fetchSemanticsNode().boundsInRoot
        val start = Offset(bounds.width*.04f,bounds.width*.13f)
        val end = Offset(bounds.width*.72f,bounds.width*.27f)
        source.performTouchInput { swipe(start,end) }
        check(model.links.area != null)
        val mid = (start+end)/2f
        val point = dest.topLeft + Offset(dest.width*.10f,dest.height*.24f) - bounds.topLeft
        source.performTouchInput { down(mid); moveTo((mid+point)/2f) }
        check(model.links.drag != null)
        photos("links-$device-drag","요약  연결 0곳")
        source.performTouchInput { moveTo(point); up() }
        ui.waitUntil(15000) { ui.waitForIdle(); ui.onAllNodesWithText("링크만").fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil(15000) { ui.waitForIdle(); ui.onAllNodes(hasText("그림으로") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        photos("links-$device-menu","그림으로")
        ui.onNodeWithText(if (device == "port") "그림으로" else "링크만").performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); !partner.busy }
        ui.runOnIdle { partner.flush() }
        ui.waitUntil(15000) { ui.waitForIdle(); partner.document!!.sheets.first().elements.isNotEmpty() && partner.isSaved }
        val e = partner.document!!.sheets.first().elements.single()
        if (device == "port") {
            check(e.imagePath != null)
            ui.waitUntil(10000) { ui.onAllNodesWithText("사진 미리보기 없음").fetchSemanticsNodes().isEmpty() }
            ui.onNodeWithText("사진 미리보기 없음").assertDoesNotExist()
        }
        val label = "① 교재 p.1 · ${e.link!!.label}"
        photos("links-$device-chip",label)
        // 잇기 → 배지 → 끊기 → 실행 취소
        ui.runOnIdle {
            model.links.selecting = true
            model.links.area = Area(page, kr.ocrnote.core.note.Region(.1f,.3f,.6f,.34f))
            model.links.noteTap(DropTarget(target.id, kr.ocrnote.core.note.Point(.1f,.6f)))
        }
        ui.waitUntil(15000) { ui.waitForIdle(); partner.document!!.sheets.first().elements.size == 2 }
        val second = partner.document!!.sheets.first().elements.first { it.id != e.id }
        ui.waitUntil(10000) { ui.waitForIdle(); model.links.numbers[second.id] != null }
        check(model.links.numbers.getValue(e.id) == 1 && model.links.numbers.getValue(second.id) == 2)
        ui.onNodeWithText("② 교재 p.1 · ${second.link!!.label}").assertExists()
        ui.runOnIdle { check(model.links.disconnect(second.id) === partner) }
        ui.waitUntil(10000) { ui.waitForIdle(); partner.document!!.sheets.first().elements.size == 1 }
        ui.runOnIdle { partner.replay(true) }
        ui.waitUntil(10000) { ui.waitForIdle(); partner.document!!.sheets.first().elements.size == 2 }
        ui.runOnIdle { model.links.disconnect(second.id) }
        ui.waitUntil(10000) { ui.waitForIdle(); partner.document!!.sheets.first().elements.size == 1 }
        ui.runOnIdle { model.links.selecting = false; model.links.undoable = null }
        ui.onNodeWithText(label).performClick()
        ui.runOnIdle { check(model.links.flash != null && model.links.chosen == e.id) }
        photos("links-$device-selected",label)
        ui.onNodeWithContentDescription("교재 여백 1").performClick()
        photos("links-$device-margin","교재 p.1을 쓴 공책 1곳")
        ui.onNodeWithText("닫기").performClick()
        ui.onNodeWithContentDescription("공부 지도 1").performClick()
        photos("links-$device-rail","교재 p.1을 쓴 공책 1곳")
        ui.onNodeWithText("열기").performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); partner.jump == null }
        ui.runOnIdle { model.scrollTo=2 }
        ui.waitUntil(15000) { ui.waitForIdle(); model.current == 2 }
        ui.onNodeWithText(label).performClick()
        ui.waitUntil(15000) { ui.waitForIdle(); ui.onAllNodesWithContentDescription("교재 원문").fetchSemanticsNodes().isNotEmpty() }
        photos("links-$device-peek","교재 그 쪽으로")
        val chip = ui.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        val title = ui.onNodeWithText("엿보기").fetchSemanticsNode().boundsInRoot
        val button = ui.onNodeWithText("교재 그 쪽으로").fetchSemanticsNode().boundsInRoot
        check(button.bottom <= chip.top || title.top >= chip.bottom)
        if (device == "phone") {
            val preview = ui.onNodeWithContentDescription("교재 원문")
            preview.performTouchInput { swipe(center, center + Offset(0f, 150f)) }
            ui.onNodeWithText("엿보기").assertDoesNotExist()
            check(model.current == 2)
            ui.onNodeWithText(label).performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("교재 원문").fetchSemanticsNodes().isNotEmpty() }
            preview.performTouchInput { swipe(center, center - Offset(0f, 150f)) }
        } else ui.onNodeWithText("교재 그 쪽으로").performClick()
        ui.waitUntil(15000) { ui.waitForIdle(); model.current == 0 }
        fun write() = ui.runOnIdle {
            val layer = partner.document!!.sheets.first().activeId
            partner.commitInk(target.id,layer,emptyList(),listOf(Stroke(layerId=layer,
                z=3,tool=InkTool.PEN,color=Color.BLACK,width=3f,
                points=kr.ocrnote.core.note.InkPoints(listOf(kr.ocrnote.core.note.InkPoint(60f,70f),
                    kr.ocrnote.core.note.InkPoint(130f,90f))))))
        }
        write()
        ui.mainClock.advanceTimeBy(1500)
        photos("links-$device-suggestion","괜찮아요")
        ui.onNodeWithText("괜찮아요").performClick()
        write()
        ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithText("괜찮아요").assertDoesNotExist()
        if (device == "land") {
            ui.runOnIdle { model.scrollTo=2; partner.addPage() }
            ui.waitUntil(10000) { ui.waitForIdle(); model.current == 2 && partner.current == 1 }
            ui.runOnIdle { rotate.value = true }
            ui.waitForIdle()
            val top = ui.onNodeWithTag(model.document!!.sheets[2].page.id).fetchSemanticsNode().boundsInRoot
            val bottom = ui.onNodeWithTag(partner.document!!.sheets[1].page.id).fetchSemanticsNode().boundsInRoot
            check(top.bottom <= bottom.top && model.current == 2 && partner.current == 1)
            check(model.paired && partner.document!!.note.id == note.id)
        }
        ui.runOnIdle { partner.replaceElement(target.id,e,null); partner.flush() }
        ui.waitUntil(15000) { ui.waitForIdle(); partner.isSaved }
        check(runBlocking(Dispatchers.IO) { partner.store.load(note.id)!! }.sheets.first().elements.isEmpty())
        ui.runOnIdle { partner.replay(true); partner.flush() }
        ui.waitUntil(15000) { ui.waitForIdle(); partner.isSaved }
        check(runBlocking(Dispatchers.IO) { partner.store.load(note.id)!! }.sheets.first().elements.single().link == e.link)
        if (device == "port") {
            val id = ui.runOnIdle {
                model.recognized.put("pdf:${page.pdfId}:${page.pdfPage}",
                    listOf(listOf(kr.ocrnote.core.note.PdfBox("수증기",.1f,.2f,.3f,.25f))))
                partner.addText()
                partner.editing = null
                checkNotNull(partner.selected).also { id -> partner.edit(id) { it.copy(text="수증기") } }
            }
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(1500)
            ui.waitUntil(15000) { ui.onAllNodesWithText("잇기").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("잇기").performClick()
            ui.runOnIdle {
                val added = partner.document!!.sheets.flatMap { it.elements }.single { it.id == id }
                check(added.link?.pageId == page.id)
                partner.edit(id) { null }
            }
        }
        ui.runOnIdle { rotate.value = false; model.close() }
        ui.waitUntil(10000) { ui.waitForIdle(); model.document == null && !model.busy }
        val summaryText = "공책 1 · 연결 1"
        ui.waitUntil(15000) { ui.onAllNodesWithText(summaryText).fetchSemanticsNodes().isNotEmpty() }
        photos("links-$device-cover","내 공책")
        if (device == "phone") {
            ui.runOnIdle { model.open(note.id) }
            ui.waitUntil(10000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(label).performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("교재 원문").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("교재 그 쪽으로").performClick()
            ui.waitUntil(10000) { ui.waitForIdle(); model.document?.note?.id == page.noteId }
            check(model.current == 0)
            ui.waitUntil(15000) { ui.onAllNodesWithContentDescription("공부 지도 1").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription("공부 지도 1").performClick()
            ui.onNodeWithText("열기").performClick()
            // 교재를 열면 자동으로 나란히 열리므로 공책은 오른쪽(아래) 칸에 열린다.
            ui.waitUntil(15000) { ui.waitForIdle(); model.partner.document?.note?.id == note.id && model.partner.jump == null }
            ui.onNodeWithText(label).assertExists()
        }
    }

    private fun openTextbook() {
        start()
        val context = host.context
        // Robolectric cannot detach an Android native file descriptor on the JVM.
        model.renderer.open = { file -> object : PdfImages {
            val pdf = context.openBookPdf(file)
            val images = com.tom_roush.pdfbox.rendering.PDFRenderer(pdf)
            override val count = pdf.numberOfPages
            @Synchronized override fun render(index: Int, edge: Int): Bitmap {
                val crop = pdf.getPage(index).cropBox
                return images.renderImage(index, edge / maxOf(crop.width, crop.height))
            }
            @Synchronized override fun close() = pdf.close()
        } }
        val source = File(context.cacheDir, "sample.pdf")
        val note = Note()
        val chapters = listOf("물의 순환", "구름과 비", "강과 바다", "지하수", "숲의 역할", "기후", "생태계", "물의 이용")
        val pages = List(chapters.size) { i ->
            val sheet = note.sheet(i)
            sheet.copy(elements = listOf(Element(layerId = sheet.activeId, z = 0, type = BlockType.TEXT,
                x = 40f, y = 90f, w = 490f, h = 90f, text = "제${i+1}장  ${chapters[i]}", textScale = 2f),
                Element(layerId = sheet.activeId, z = 1, type = BlockType.TEXT, x = 40f, y = 190f,
                    w = 510f, h = 300f, text = if (i == 0)
                        "바다에서 증발한 물은 어디로 갈까요?\n\n수증기는 공기와 함께 높이 올라가면서 식습니다.\n작은 물방울이 모이면 구름이 됩니다."
                        else "학습 활동\n\n주변에서 관찰한 현상을 기록해 봅시다.")))
        }
        val bytes = java.io.ByteArrayOutputStream()
        kr.ocrnote.pdf.writeNotePdf(context, pages, kr.ocrnote.pdf.PdfOptions(), { error("image") }, bytes)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(bytes.toByteArray()).use { pdf ->
            val outline = com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
            pdf.documentCatalog.documentOutline = outline
            chapters.forEachIndexed { i, chapter ->
                outline.addLast(com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem().apply {
                    title = chapter
                    setDestination(pdf.getPage(i))
                })
            }
            pdf.save(source)
        }
        val uri = android.net.Uri.fromFile(source)
        ui.runOnIdle { model.bookPdf(uri) }
        ui.waitUntil(15000) { ui.onAllNodesWithText("1/8").fetchSemanticsNodes().isNotEmpty() || model.importing is ImportStep.Failure }
        check(model.document != null) { model.importing.toString() }
    }

    @Test
    fun textbookPreviewReusesOnlyMatchingPagesAtSufficientResolution() {
        val renderer = BookRenderer()
        val source = File("book.pdf")
        renderer.open = { object : PdfImages {
            override val count = 2
            override fun render(index: Int, edge: Int) =
                Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            override fun close() = Unit
        } }
        val original = renderer.render(source, 0, 800)
        check(renderer.cachedPreview(source, 0, 400) === original)
        check(renderer.cachedPreview(source, 1, 400) == null)
        check(renderer.cachedPreview(File("other.pdf"), 0, 400) == null)
        check(renderer.cachedPreview(source, 0, 801) == null)
        renderer.release()
        check(renderer.cachedPreview(source, 0, 400) == null)
    }

    @Test
    @Config(sdk = [35])
    fun textbook() {
        openTextbook()
        val context = host.context
        val uri = android.net.Uri.fromFile(File(context.cacheDir, "sample.pdf"))
        ui.runOnIdle {
            val sheet = model.document!!.sheets.first()
            model.bookmark(0, "복습할 부분")
            model.commitInk(sheet.page.id, sheet.activeId, emptyList(), listOf(Stroke(
                layerId = sheet.activeId, z = 1, tool = InkTool.PEN, color = Color.BLUE, width = 3f,
                points = kr.ocrnote.core.note.InkPoints(listOf(
                    kr.ocrnote.core.note.InkPoint(40f, 145f), kr.ocrnote.core.note.InkPoint(145f, 148f),
                    kr.ocrnote.core.note.InkPoint(275f, 143f))))))
        }
        ui.waitUntil(10000) { ui.onAllNodesWithText("불러오는 중").fetchSemanticsNodes().isEmpty() }
        photos("pdf-book", "1/8")
        val page = model.document!!.sheets.first().page
        check(context.cacheText(page))
        val lines = context.cachedRows(page).filter { it.first().top > 160f }
        val bounds = ui.onNodeWithTag(page.id).fetchSemanticsNode().boundsInRoot
        fun at(row: Int, x: Float): Offset {
            val cell = lines[row].first()
            return bounds.topLeft + Offset(x, (cell.top + cell.bottom)/2) * (bounds.width / page.width)
        }
        fun strokes() = model.document!!.sheets.first().strokes
        ui.onNodeWithContentDescription("형광펜").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("글자 위치 확인 중").fetchSemanticsNodes().isEmpty() }
        stylusPath(listOf(at(1, 45f), at(1, 320f), at(2, 300f), at(2, 45f)))
        ui.runOnIdle {
            check(strokes().count { it.points.band } == 2)
            model.replay(true)
            check(strokes().size == 1)
            model.replay(false)
        }
        ui.onNodeWithContentDescription("형광펜").performClick()
        ui.onNodeWithText("밑줄").performClick()
        ui.onNodeWithText("물결").performClick()
        photos("marker-panel", "글자 맞춤")
        ui.onNodeWithContentDescription("즐겨찾기 추가").performClick()
        ui.runOnIdle {
            val saved = InkSettings(context).favorites.first()
            check(saved.style == LineStyle.WAVE && saved == model.ink.brush)
        }
        ui.onNodeWithContentDescription("도구 설정 닫기").performClick()
        stylus(at(0,45f), at(0,345f))
        ui.onNodeWithContentDescription("형광펜").performClick()
        ui.onNodeWithText("점선").performClick()
        ui.onNodeWithContentDescription("도구 설정 닫기").performClick()
        stylus(at(2,45f), at(2,320f))
        ui.runOnIdle {
            check(strokes().takeLast(2).map { it.points.style } == listOf(LineStyle.WAVE, LineStyle.DOT))
        }
        photos("pdf-markings", "1/8")
        ui.onNodeWithText("1/8").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("불러오는 중").fetchSemanticsNodes().isEmpty() }
        photos("pdf-two", "2열")
        ui.onNodeWithText("4열").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("불러오는 중").fetchSemanticsNodes().isEmpty() }
        photos("pdf-four", "4열")
        ui.onNodeWithText("목차").performClick()
        photos("pdf-index", "복습할 부분 · 1쪽")
        ui.onNodeWithText("복습할 부분 · 1쪽").performClick()
        ui.runOnIdle { model.bookPdf(uri) }
        ui.waitUntil(15000) { ui.onAllNodesWithText("PDF 쪽 고르기").fetchSemanticsNodes().isNotEmpty() || model.importing is ImportStep.Failure }
        ui.onNodeWithText("2쪽").performClick()
        photos("pdf-select", "PDF 쪽 고르기")
        ui.onNodeWithText("1쪽 넣기").performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithText("2/9").fetchSemanticsNodes().isNotEmpty() }
        check(model.document!!.sheets[1].page.pdfPage == 1)
        check(File(context.filesDir, "pdfs").listFiles()!!.count { it.extension == "pdf" } == 1)
        ui.onNodeWithText("2/9").performClick()
        ui.onNodeWithText("목차").performClick()
        ui.onNodeWithText("지하수 · 5쪽").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("5/9").fetchSemanticsNodes().isNotEmpty() }
    }
    @get:Rule val ui = createComposeRule()
    private val models = ViewModelStore()
    private val mounted = mutableStateOf(true)
    private val rotate = mutableStateOf(false)
    private val dark = mutableStateOf(false)
    private lateinit var db: NoteDatabase
    private lateinit var model: NotesModel
    private lateinit var host: android.view.View

    @OptIn(ExperimentalRoborazziApi::class)
    private fun photos(name: String, visible: String) {
        for (mode in listOf("light", "dark")) {
            ui.runOnIdle { dark.value = mode == "dark" }
            ui.waitForIdle()
            ui.onNodeWithText(visible).assertIsDisplayed()
            if (name.startsWith("practice-") && !name.endsWith("-blank")) {
                for (label in listOf("펜", "형광펜", "지우개", "올가미")) {
                    val node = ui.onNodeWithContentDescription(label).assertIsDisplayed().fetchSemanticsNode()
                    check(node.boundsInRoot.width >= node.size.width - 1 && node.boundsInRoot.height >= node.size.height - 1)
                }
            }
            val file = File("build/outputs/roborazzi/$name-$mode.png")
            file.parentFile!!.mkdirs()
            file.delete()
            captureScreenRoboImage(file)
            check(file.length() > 0)
        }
    }

    private fun secondaryTool(label: String) {
        if (ui.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
        } else {
            val menu = if (label in listOf("층", "쪽 추가", "쪽 보기 방식", "이 공책에서 찾기")) "더보기" else "도구 더보기"
            ui.onNodeWithContentDescription(menu).performClick()
            ui.onNodeWithText(label).performScrollTo().performClick()
        }
    }

    // ---- 035 여러 쪽 서식 세트: 태블릿 세로, 쪽 전체가 보이는 큰 화면 ----

    private val setPhotos = "ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi"

    @OptIn(ExperimentalRoborazziApi::class)
    private fun setShot(name: String, vararg modes: String) {
        for (mode in modes.ifEmpty { arrayOf("light") }) {
            ui.runOnIdle { dark.value = mode == "dark" }
            ui.waitForIdle()
            val file = File("build/outputs/roborazzi/035-$name-$mode.png")
            file.parentFile!!.mkdirs()
            file.delete()
            captureScreenRoboImage(file)
            check(file.length() > 0)
        }
        ui.runOnIdle { dark.value = false }
    }

    private fun openSet(options: kr.ocrnote.core.note.SetOptions, tint: Int = -1): Document {
        val note = Note(title = options.kind.label, paper = Paper.SET)
        val doc = Document(note, setSheets(options, note.id, 595f, 842f, tint))
        ui.runOnIdle { model.open(newBook = doc) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.document?.note?.id == note.id }
        return doc
    }

    private fun showPage(index: Int) {
        ui.runOnIdle { model.current = index; model.scrollTo = index }
        ui.waitForIdle()
        ui.waitUntil(10000) { ui.waitForIdle(); ui.runOnIdle { model.scrollTo == null } }
    }

    private fun pageOf(doc: Document, name: String) =
        doc.sheets.indexOfFirst { it.page.spec?.page == name }.also { check(it >= 0) { name } }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun setNewBookPhotos() {
        start()
        ui.onNodeWithContentDescription("추가").performClick()
        ui.onNode(hasText("새 공책") and hasAnyAncestor(isPopup())).performClick()
        ui.onNodeWithText("속지").performClick()
        for ((tab, kind) in listOf("공부" to "세이에스 코넬", "쓰기" to "리걸 패드", "계획" to "연간 플래너")) {
            ui.onNodeWithText(tab).performClick()
            ui.onNodeWithText(kind).assertIsDisplayed()
            setShot("new-$tab")
        }
        ui.onNodeWithText("연간 플래너").performClick()
        ui.onNodeWithText("색 테마").assertIsDisplayed()
        setShot("new-planner-options")
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun setCornellPhotos() {
        start()
        val cornell = kr.ocrnote.core.note.SetKind.CORNELL
        var doc = openSet(kr.ocrnote.core.note.SetOptions(cornell, count = 10))
        showPage(pageOf(doc, "toc"))
        setShot("cornell-toc")
        showPage(pageOf(doc, "c1"))
        setShot("cornell-chapter-water")
        showPage(pageOf(doc, "c1b"))
        setShot("cornell-back-water")
        ui.runOnIdle { model.close() }
        ui.waitUntil(10000) { ui.waitForIdle(); model.document == null && !model.busy }
        doc = openSet(kr.ocrnote.core.note.SetOptions(cornell, count = 10, cornell = kr.ocrnote.core.note.CornellTheme.GRASS))
        showPage(pageOf(doc, "c1"))
        setShot("cornell-chapter-grass")
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun setLegalPhotos() {
        start()
        val doc = openSet(kr.ocrnote.core.note.SetOptions(kr.ocrnote.core.note.SetKind.LEGAL, count = 6, perSection = 4))
        showPage(pageOf(doc, "s1"))
        setShot("legal-cream")
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun setPlannerPhotos() {
        start()
        val doc = openSet(kr.ocrnote.core.note.SetOptions(kr.ocrnote.core.note.SetKind.PLANNER, year = 2027,
            mondayStart = true, theme = kr.ocrnote.core.note.PlannerTheme.BLUE))
        for ((name, page) in listOf("index" to "idx", "year" to "cal", "month" to "m3", "week" to "w10",
            "day" to "d2027-03-08", "habit" to "r-habit")) {
            showPage(pageOf(doc, page))
            setShot("planner-$name", "light", "dark")
        }
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun setShortcutPressPhoto() {
        start()
        val doc = openSet(kr.ocrnote.core.note.SetOptions(kr.ocrnote.core.note.SetKind.CORNELL, count = 10))
        val toc = pageOf(doc, "toc")
        showPage(toc)
        val sheet = doc.sheets[toc]
        val quiet = kr.ocrnote.core.note.PaperSets.Pen({ _, _, _, _, _, _ -> }, { _, _, _, _, _ -> }, { _, _, _, _, _, _ -> })
        val spot = kr.ocrnote.core.note.PaperSets.draw(sheet.page.spec!!, sheet.page.width, sheet.page.height, quiet)
            .first { it.target == "c3" }
        val hit = checkNotNull(doc.shortcutAt(sheet, spot.x + 4f, spot.y + 4f))
        check(hit.index == pageOf(doc, "c3"))
        // 누른 직후: 쪽은 아직 목차이고 눌린 칸이 반짝인다(시계를 멈추고 한 프레임만 진행).
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { model.pressed = Flash(sheet.page.id, hit.box.x, hit.box.y, hit.box.w, hit.box.h) }
        // 테스트 시계에서는 반짝임이 몇 프레임 안에 끝나므로 한 프레임만 진행해 찍는다.
        ui.mainClock.advanceTimeBy(16)
        val file = File("build/outputs/roborazzi/035-shortcut-press-light.png")
        file.parentFile!!.mkdirs()
        file.delete()
        captureScreenRoboImage(file)
        check(file.length() > 0)
        ui.mainClock.autoAdvance = true
        // 이동 결과도 확인한다.
        ui.runOnIdle { model.followShortcut(sheet, hit) }
        ui.waitUntil(10000) { ui.waitForIdle(); ui.runOnIdle { model.current == hit.index } }
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw390dp-w780dp-h390dp-land-mdpi")
    fun penPhoneLandscape() = penPanel("phone-land")

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun penTabletPortrait() = penPanel("tablet-port")

    @Test fun penPhonePortrait() = penPanel("phone-port")

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun penTabletLandscape() = penPanel("tablet-land")

    private fun penPanel(device: String) {
        openTextbook()
        ui.waitUntil(15000) { ui.waitForIdle(); ui.onAllNodesWithText("불러오는 중").fetchSemanticsNodes().isEmpty() }
        photos("028-$device-tools", "1/8")
        if (device == "tablet-land") {
            ui.onNodeWithContentDescription("도구 더보기").assertDoesNotExist()
            ui.onNodeWithContentDescription("빠른 색 5").assertIsDisplayed().performClick()
            ui.runOnIdle { check(model.ink.brush.color == model.ink.shortcut(4)) }
            ui.onNodeWithContentDescription("빠른 굵기 3").assertIsDisplayed().performTouchInput { longClick() }
            ui.onNodeWithContentDescription("굵기 7단계").performScrollTo().performClick()
            ui.runOnIdle { check(InkSettings(host.context).shortcut(7) == 6 && model.ink.brush.size == 6) }
            ui.onNodeWithContentDescription("빠른 색 1").performTouchInput { longClick() }
            ui.onNodeWithContentDescription("주황").performScrollTo().performClick()
            ui.runOnIdle { check(InkSettings(host.context).shortcut(0) == model.ink.brush.color) }
            for (mode in listOf("두 쪽", "한 쪽", "세로 이어보기")) {
                secondaryTool("쪽 보기 방식")
                ui.onNodeWithText(mode).performClick()
                ui.waitForIdle()
                val second = ui.onNodeWithTag(model.document!!.sheets[1].page.id)
                if (mode == "두 쪽") second.assertIsDisplayed()
                if (mode == "한 쪽") second.assertIsNotDisplayed()
            }
        }
        ui.onNodeWithContentDescription("펜").performClick()
        photos("026-$device-panel", "만년필")
        if (device.startsWith("tablet")) {
            val button = ui.onNodeWithContentDescription("펜").fetchSemanticsNode().boundsInRoot
            val close = ui.onNodeWithContentDescription("도구 설정 닫기").fetchSemanticsNode().boundsInRoot
            check(close.top >= button.bottom && close.right - button.center.x < 432f)
        }
        ui.onNodeWithContentDescription("도구 설정 닫기").performClick()
        ui.onNodeWithContentDescription("더보기").performClick()
        photos("028-$device-more", "묶음 만들기")
        if (device == "tablet-land") {
            ui.onAllNodes(hasClickAction() and hasAnyAncestor(isPopup())).assertCountEquals(6)
        }
        ui.onNodeWithText("묶음 만들기").performScrollTo().performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); model.links.exists && !model.busy }
        ui.onNodeWithText("새 공책 추가").performScrollTo().performClick()
        ui.onNodeWithText("확인").assertIsDisplayed()
        val dialog = ui.runOnIdle { org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView }
        panelTouch(Offset(-60f, 100f), major = 180f, target = dialog)
        panelTouch(Offset(-60f, 100f), hover = true, target = dialog)
        photos("027-$device-palm", "확인")
        ui.runOnIdle {
            val pen = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val coords = MotionEvent.PointerCoords().apply { x = -60f; y = 100f }
            val event = MotionEvent.obtain(0, 10, MotionEvent.ACTION_DOWN, 1, arrayOf(pen), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0)
            dialog.dispatchTouchEvent(event)
            event.recycle()
        }
        ui.onNodeWithText("확인").assertDoesNotExist()
    }

    private val hoverButton = HoverButton()

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun penTools() = exercisePenTools("020")

    @Test fun phonePenTools() = exercisePenTools("020-phone")

    private fun exercisePenTools(prefix: String) {
        start()
        val note = Note(title = "필기 도구")
        val sheet = Sheet(Page(noteId = note.id, position = 0, paper = Paper.BLANK))
        ui.runOnIdle { model.open(newBook = Document(note, listOf(sheet))) }
        ui.waitUntil(10000) { ui.waitForIdle(); !model.busy && model.document?.note?.id == note.id }
        val ink = model.ink
        photos("$prefix-top", note.title)
        val root = ui.onRoot().fetchSemanticsNode().boundsInRoot
        for ((dock, point) in listOf(Dock.LEFT to root.centerLeft, Dock.RIGHT to root.centerRight,
            Dock.BOTTOM to root.bottomCenter, Dock.FLOAT to root.center, Dock.TOP to root.topCenter)) {
            val handle = ui.onNodeWithContentDescription("도구 막대 이동")
            val origin = handle.fetchSemanticsNode().boundsInRoot.topLeft
            handle.performTouchInput { swipe(center, point - origin, 400) }
            ui.runOnIdle { check(InkSettings(host.context).bar.dock == dock) { "Expected $dock, got ${ink.bar}" } }
            if (dock != Dock.TOP) photos("$prefix-${dock.name.lowercase()}", note.title)
        }
        ui.onNodeWithContentDescription("펜").performClick()
        for ((index, name) in listOf("기본", "파스텔", "선명", "차분", "내 색").withIndex()) {
            ui.onNodeWithText(name).performClick()
            photos("$prefix-palette-$index", name)
        }
        ui.onNodeWithText("내 색 추가").performClick()
        ui.onNodeWithText("연필").performScrollTo().performClick()
        ui.onNodeWithText("기본").performClick()
        ui.onNodeWithText("멈추면 도형 고치기").assertDoesNotExist()
        ui.onNodeWithText("세부 설정 ▾").performScrollTo().performClick()
        ui.onNodeWithText("멈추면 도형 고치기").performScrollTo().assertIsDisplayed()
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress))[0].performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress
        ) { it(.5f) }
        ui.onNodeWithText("세부 설정 ▴").performScrollTo().performClick()
        ui.onNodeWithContentDescription("즐겨찾기 추가").performClick()
        ui.runOnIdle {
            check(ink.brush.nib == Nib.PENCIL)
            val saved = InkSettings(host.context)
            check(saved.custom == ink.custom && saved.custom.isNotEmpty()) { "custom" }
            check(saved.favorites.first() == ink.brush) { "fav ${saved.favorites.first()} ${ink.brush}" }
            check(kotlin.math.abs(saved.brush.mm - 1.55f) < 1e-4f) { "mm ${saved.brush}" }
        }
        ui.onNodeWithContentDescription("도구 설정 닫기").performClick()
        fun event(action: Int, button: Int, at: Offset = Offset(root.right - 8f, root.bottom - 8f)) {
            val pen = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y }
            val motion = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), action, 1, arrayOf(pen), arrayOf(coords), 0,
                button, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0)
            hoverButton.observe(motion)
            motion.recycle()
        }
        fun press(at: Offset = Offset(root.right - 8f, root.bottom - 8f)) {
            ui.runOnIdle {
                event(MotionEvent.ACTION_HOVER_ENTER, 0, at)
                event(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.BUTTON_STYLUS_PRIMARY, at)
                event(MotionEvent.ACTION_HOVER_MOVE, 0, at)
            }
        }
        // 호버 버튼 신호 → 기다리지 않고 첫 프레임에 둥근 메뉴가 보인다
        press(root.center)
        ui.onNodeWithContentDescription("빠른 메뉴").assertIsDisplayed()
        photos("$prefix-round", note.title)
        press(root.center)
        ui.onNodeWithContentDescription("빠른 메뉴").assertDoesNotExist()
        press()
        ui.onNodeWithContentDescription("빠른 메뉴").assertIsDisplayed()
        photos("$prefix-round-edge", note.title)
        val menu = ui.onNodeWithContentDescription("빠른 메뉴").fetchSemanticsNode().boundsInRoot
        check(menu.left >= 0f && menu.top >= 0f && menu.right <= root.right && menu.bottom <= root.bottom)
        // 손바닥(펜 근처의 손가락)은 무시, 펜이 떠나면 손가락도 고를 수 있다
        ui.onNodeWithContentDescription("펜 종류").performClick()
        ui.onNodeWithContentDescription("펜 볼펜").assertDoesNotExist()
        ui.runOnIdle { event(MotionEvent.ACTION_HOVER_EXIT, 0) }
        ui.onNodeWithContentDescription("펜 종류").performClick()
        photos("$prefix-round-pens", note.title)
        ui.onNodeWithContentDescription("펜 볼펜").performClick()
        ui.runOnIdle { check(ink.brush.nib == Nib.BALL && !ink.panel) }
        // 항목을 고르면 메뉴가 닫힌다
        ui.onNodeWithContentDescription("빠른 메뉴").assertDoesNotExist()
        press(root.center)
        ui.runOnIdle { event(MotionEvent.ACTION_HOVER_EXIT, 0) }
        ui.onNodeWithContentDescription("색 고르기").performClick()
        photos("$prefix-round-colors", note.title)
        val colors = (ink.recent + ink.custom + kr.ocrnote.ui.PaperColors.palette).distinct().take(10)
        ui.onNodeWithContentDescription("고리 색 5").performClick()
        ui.runOnIdle { check(ink.brush.color == colors[4]) }
        ui.onNodeWithContentDescription("빠른 메뉴").assertDoesNotExist()
        press(root.center)
        ui.runOnIdle { event(MotionEvent.ACTION_HOVER_EXIT, 0) }
        ui.onNodeWithContentDescription("굵기 고르기").performClick()
        ui.onNodeWithContentDescription("굵기 호").performTouchInput { swipe(centerRight - Offset(40f, 80f), centerRight - Offset(20f, -80f), 100) }
        photos("$prefix-round-width", note.title)
        ui.runOnIdle { check(ink.brush.width != 2f && ink.brush.tenths > 0) }
        ui.onNodeWithContentDescription("펜 모양으로 돌아가기").performClick()
        // 메뉴 바깥에 바로 쓰면 메뉴가 닫히고 고른 색으로 써진다
        val before = model.document!!.sheets.single().strokes.size
        stylus(root.center - Offset(420f, 0f), root.center - Offset(360f, 0f), root.center - Offset(300f, 0f))
        ui.onNodeWithContentDescription("빠른 메뉴").assertDoesNotExist()
        ui.runOnIdle {
            val strokes = model.document!!.sheets.single().strokes
            check(strokes.size == before + 1 && strokes.last().color == colors[4]) { "color ${strokes.lastOrNull()?.color}" }
        }
        if (prefix == "020-phone") {
            val centers = listOf("펜", "형광펜", "지우개", "올가미", "도형", "글상자", "도구 더보기").map {
                ui.onNodeWithContentDescription(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
            }
            check(centers.max() - centers.min() <= 1f)
            photos("026-phone-toolbar", note.title)
            ui.onNodeWithContentDescription("도구 더보기").assertIsDisplayed().performClick()
            photos("026-phone-more", "사진")
            ui.onNodeWithContentDescription("빠른 색 1").assertIsDisplayed()
            ui.onNodeWithContentDescription("빠른 굵기 3").assertIsDisplayed()
        }
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun penSideButton() {
        start()
        val note = Note(title = "펜 버튼")
        val sheet = Sheet(Page(noteId = note.id, position = 0, paper = Paper.BLANK))
        ui.runOnIdle { model.open(newBook = Document(note, listOf(sheet))) }
        ui.waitUntil(10000) { ui.waitForIdle(); !model.busy && model.document?.note?.id == note.id }
        val center = ui.onRoot().fetchSemanticsNode().boundsInRoot.center
        val from = center - Offset(60f, 0f)
        val to = center + Offset(60f, 0f)
        fun count() = ui.runOnIdle { model.document!!.sheets.single().strokes.size }
        fun menu(open: Boolean) {
            val node = ui.onNodeWithContentDescription("빠른 메뉴")
            if (open) node.assertIsDisplayed() else node.assertDoesNotExist()
        }
        var clock = android.os.SystemClock.uptimeMillis()
        var downTime = clock
        // [after] is the time in ms since the previous event.
        fun pen(action: Int, button: Boolean, at: Offset = from, after: Long = 10) {
            ui.runOnIdle {
                clock += after
                if (action == MotionEvent.ACTION_DOWN) downTime = clock
                val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
                val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = .7f }
                val event = MotionEvent.obtain(downTime, clock, action, 1, arrayOf(properties), arrayOf(coords), 0,
                    if (button) MotionEvent.BUTTON_STYLUS_PRIMARY else 0,
                    1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0)
                hoverButton.observe(event)
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE ||
                    action == MotionEvent.ACTION_UP) host.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        fun line() {
            pen(MotionEvent.ACTION_DOWN, false)
            pen(MotionEvent.ACTION_MOVE, false, center)
            pen(MotionEvent.ACTION_MOVE, false, to)
            pen(MotionEvent.ACTION_UP, false, to)
        }
        fun hoverPress(held: Long) {
            pen(MotionEvent.ACTION_HOVER_MOVE, false)
            pen(MotionEvent.ACTION_HOVER_MOVE, true)
            menu(false)
            pen(MotionEvent.ACTION_HOVER_MOVE, false, after = held)
        }
        // 버튼을 [pressAfter]ms 늦게 (null이면 닿기 전에) 누르고 획을 따라 긋는다.
        fun pressedLine(pressAfter: Long?) {
            val early = pressAfter == null
            if (early) {
                pen(MotionEvent.ACTION_HOVER_MOVE, true)
                pen(MotionEvent.ACTION_HOVER_EXIT, true)
            }
            pen(MotionEvent.ACTION_DOWN, early)
            pen(MotionEvent.ACTION_MOVE, true, center, pressAfter ?: 10)
            menu(false)
            pen(MotionEvent.ACTION_MOVE, true, to)
            pen(MotionEvent.ACTION_UP, true, to)
            pen(MotionEvent.ACTION_HOVER_MOVE, true, to)
            pen(MotionEvent.ACTION_HOVER_MOVE, false, to)
            menu(false)
        }

        // 버튼 누름 → 닿기 → 이동 → 떼기
        line()
        check(count() == 1)
        pressedLine(null)
        check(count() == 0) { "erase ${count()}" }
        // 지우고 나면 원래 펜으로 쓴다
        line()
        check(count() == 1 && !model.ink.erasing)
        // 닿기가 버튼 누름보다 조금 먼저
        pressedLine(30)
        check(count() == 0) { "late button ${count()}" }
        // 한참 쓰다가 누른 버튼은 그 획을 바꾸지 않는다
        line()
        pressedLine(600)
        check(count() == 2) { "much later ${count()}" }

        // 짧게 누르기: 뗄 때 열리고, 다시 누르면 닫힌다
        hoverPress(PEN_SHORT_PRESS_MS)
        menu(true)
        hoverPress(100)
        menu(false)
        // 길게 누르기
        hoverPress(PEN_SHORT_PRESS_MS + 100)
        menu(false)
        // 메뉴가 열린 채 버튼을 누르고 닿으면 메뉴는 닫히고 지워진다
        hoverPress(100)
        menu(true)
        pressedLine(null)
        check(count() == 0) { "erase under menu ${count()}" }

        ui.runOnIdle { model.ink.usePenButton(PenButtonMode.ERASE) }
        line()
        hoverPress(100)
        menu(false)
        pressedLine(null)
        check(count() == 0)

        ui.runOnIdle { model.ink.usePenButton(PenButtonMode.MENU) }
        line()
        pressedLine(null)
        check(count() == 2) { "menu only ${count()}" }
        hoverPress(100)
        menu(true)
        hoverPress(100)
        menu(false)

        ui.runOnIdle { model.ink.usePenButton(PenButtonMode.NONE) }
        pressedLine(null)
        check(count() == 3) { "off ${count()}" }
        hoverPress(100)
        menu(false)
        ui.runOnIdle { check(InkSettings(host.context).penButton == PenButtonMode.NONE) }
    }

    private val rendered = mutableStateOf<Bitmap?>(null)

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    fun richText() {
        start()
        val note = Note(title = "과학 노트", paper = Paper.BLANK)
        val sheet = note.sheet(0)
        val text = "물의 순환\n태양열로 물이 증발합니다.\n수증기가 모여 구름이 됩니다.\n비가 되어 땅으로 돌아옵니다."
        val format = Formatting(fill = 0xfff5f9ff.toInt(), border = 0xff4567aa.toInt())
            .apply(0, 6) { it.copy(size = 36, face = Face.MYEONGJO, align = 1, ink = 0xff224488.toInt()) }
            .apply(6, 9) { it.copy(highlight = Color.YELLOW, underline = true) }
            .apply(14, 16) { it.copy(ink = Color.RED, italic = true) }
            .apply(text.lastIndexOf('\n') + 1, text.length) { it.copy(face = Face.PEN, size = 29) }
        val box = Element(layerId = sheet.activeId, z = 0, type = BlockType.TEXT,
            x = 50f, y = 65f, w = 480f, h = 160f).withFormatting(text, format)
        ui.runOnIdle { model.open(newBook = Document(note, listOf(sheet.copy(elements = listOf(box))))) }
        ui.waitUntil(10000) { ui.onAllNodesWithText("물의 순환", substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle {
            model.selected = box.id
            model.editing = NotesModel.TextEdit(box.id)
        }
        val field = ui.onNode(isFocused() and hasSetTextAction())
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(0, 5))
        ui.onNodeWithText("굵게").performClick()
        photos("022-bar", "굵게")
        val result = ui.runOnIdle {
            model.editing = null
            model.selected = null
            model.document!!.sheets.single()
        }
        val saved = Formatting.read(result.elements.single().formatting, text.length)
        check(saved.at(0).bold && !saved.at(5).bold)
        photos("022-text", "1/1")
        val bytes = java.io.ByteArrayOutputStream()
        kr.ocrnote.pdf.writeNotePdf(host.context, listOf(result), kr.ocrnote.pdf.PdfOptions(), { error("image") }, bytes)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(bytes.toByteArray()).use { pdf ->
            check(pdf.getPage(0).resources.fontNames.count() == 3)
            check(com.tom_roush.pdfbox.text.PDFTextStripper().getText(pdf).contains("물의 순환"))
            val page = com.tom_roush.pdfbox.rendering.PDFRenderer(pdf).renderImage(0, 2f)
            ui.runOnIdle { rendered.value = page }
            photos("022-pdf", "PDF")
        }
    }

    private fun start() {
        val app = RuntimeEnvironment.getApplication()
        // Robolectric은 테스트 메서드마다 새 임시 폴더에 앱 데이터를 만든다.
        val root = RuntimeEnvironment.getTempDirectory().basePath
        val database = "photo-${java.util.UUID.randomUUID()}.db"
        check(listOf(app.filesDir, app.cacheDir, app.getDatabasePath(database)).all { it.toPath().startsWith(root) })
        db = Room.databaseBuilder(app, NoteDatabase::class.java, database).build()
        val factory = viewModelFactory {
            initializer { NotesModel(app, SavedStateHandle(), db) }
        }
        model = ViewModelProvider(models, factory)[NotesModel::class.java]
        ui.setContent {
            if (!mounted.value) return@setContent
            OcrNoteTheme(dark.value) {
                host = androidx.compose.ui.platform.LocalView.current
                val config = androidx.compose.ui.platform.LocalConfiguration.current
                val screen = if (!rotate.value) config else android.content.res.Configuration(config).apply {
                    orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
                    screenWidthDp = config.screenHeightDp
                    screenHeightDp = config.screenWidthDp
                }
                // Ink schedules continuous vsync on SurfaceView, which never idles on Robolectric.
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalConfiguration provides screen, LocalFrontBuffer provides false, LocalHover provides hoverButton
                ) {
                    Surface {
                        val image = rendered.value
                        if (image == null) NotesScreen(model)
                        else androidx.compose.foundation.layout.Column {
                            kr.ocrnote.ui.SectionTitle("PDF")
                            androidx.compose.foundation.Image(image.asImageBitmap(), "PDF", androidx.compose.ui.Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }

    @After
    fun tearDown() {
        if (!::model.isInitialized) return
        try {
            mounted.value = false
            ui.waitForIdle()
        } finally {
            models.clear()
            // 취소된 IO 작업도 메인 루퍼에서 마무리될 수 있으므로 runBlocking으로 막지 않는다.
            val mainLooper = shadowOf(android.os.Looper.getMainLooper())
            ui.waitUntil("모델 및 연결 공책 종료와 DB 닫기", 10000) {
                mainLooper.idle()
                model.cleanup.isCompleted
            }
            check(!model.cleanup.isCancelled && !db.isOpen)
        }
    }

    @Test
    fun roomQueriesStopWithScreenAndDatabaseWaitsForPartner() {
        start()
        val rootJob = model.viewModelScope.coroutineContext.job
        ui.waitUntil(10000) { db.isOpen && rootJob.children.any() }
        mounted.value = false
        ui.waitForIdle()
        ui.waitUntil("서재 화면의 Room 구독 종료", 10000) { rootJob.children.none() }

        // 연결 공책에 취소 후에도 마무리해야 하는 저장 작업이 남은 상황을 재현한다.
        val release = CompletableDeferred<Unit>()
        val pending = model.partner.viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { release.await() }
            }
        }
        try {
            models.clear()
            check(rootJob.isCancelled && pending.isCancelled && !pending.isCompleted)
            check(db.isOpen && !model.cleanup.isCompleted)
        } finally {
            release.complete(Unit)
        }
        // @After에서 공책 작업과 DB 종료가 모두 끝났는지 검사한다.
    }

    @Test
    fun rememberBookChoicesAndAddPage() {
        start()
        ui.onNodeWithContentDescription("추가").performClick()
        ui.onNodeWithText("새 공책").performClick()
        val choices = listOf("체리", "속지", "모눈", "B5", "가로")
        choices.forEach { ui.onNodeWithText(it).performClick() }
        ui.onNodeWithText("만들기").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("저장됨").fetchSemanticsNodes().isNotEmpty() }
        secondaryTool("쪽 추가")
        val bookId = ui.runOnIdle {
            val doc = checkNotNull(model.document)
            check(doc.note.title.isEmpty() && doc.note.cover == "rose")
            check(doc.sheets.size == 2)
            check(doc.sheets.all { it.page.width == 709f && it.page.height == 499f && it.page.paper == Paper.GRID })
            model.title("기록")
            doc.note.id
        }
        ui.onNodeWithContentDescription("뒤로").performClick()
        ui.waitUntil("저장된 공책이 서재에 표시됨", 10000) {
            ui.waitForIdle()
            ui.onNodeWithText("내 공책").isDisplayed() && ui.onAllNodesWithText("기록")[0].isDisplayed()
        }
        val saved = runBlocking(Dispatchers.IO) { checkNotNull(model.store.load(bookId)) }
        check(saved.note.title == "기록" && saved.sheets.size == 2)
        check(saved.sheets.all { it.elements.isEmpty() })
        ui.onAllNodesWithText("기록")[0].assertIsDisplayed()
        ui.onNodeWithContentDescription("추가").performClick()
        ui.onNode(hasText("새 공책") and hasAnyAncestor(isPopup())).performClick()
        ui.onNodeWithText("체리").assertIsSelected()
        ui.onNodeWithText("속지").performClick()
        choices.drop(1).forEach { ui.onNodeWithText(it).assertIsSelected() }
    }

    @Test @Config(qualifiers = "ko-rKR-sw800dp-w1200dp-h800dp-land-mdpi")
    fun libraryLandscape() = libraryPhoto("landscape")

    @Test @Config(qualifiers = "ko-rKR-sw800dp-w800dp-h1200dp-port-mdpi")
    fun libraryPortrait() = libraryPhoto("portrait")

    private fun libraryPhoto(device: String) {
        start()
        runBlocking(Dispatchers.IO) {
            val covers = listOf("plain", "moss", "rose", "sand", "stripe", "dot", "grid", "band",
                "orange", "sunset", "leaves", "confetti")
            val titles = listOf("독서", "수학", "일기", "과학", "영어", "아이디어", "여행 계획", "생물",
                "요리", "하루 기록", "식물 관찰", "미술")
            covers.forEachIndexed { i, key ->
                model.store.save(Document(Note(title = titles[i], cover = key, createdAt = 1760000000000L - i * 86400000L)))
            }
        }
        ui.waitUntil(10000) { ui.onAllNodesWithText("독서").fetchSemanticsNodes().isNotEmpty() }
        photos("033-$device", "내 공책")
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
        photos("notes", "내 공책")
        fun view(label: String) {
            ui.onNodeWithContentDescription("보기 방식").performClick()
            ui.onNodeWithText(label).performClick()
        }
        view("첫 쪽으로 보기")
        // 첫 쪽 조회와 그림 디코딩이 끝나야 한다.
        val previews = ui.onAllNodes(hasText(note.title) and hasContentDescription("사진"))
        val mainLooper = shadowOf(android.os.Looper.getMainLooper())
        ui.waitUntil(10000) {
            // IO 결과를 메인 스레드에 반영하고 다음 프레임에서 재구성한다.
            mainLooper.idle()
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            previews.fetchSemanticsNodes().size == 1
        }
        photos("pages", "내 공책")
        view("목록")
        photos("list", "내 공책")
        view("표지 크게")
        runBlocking(Dispatchers.IO) {
            val file = model.store.image("note-images/illustration")
            val app = model.getApplication<android.app.Application>()
            val cropped = app.coverBitmap("pending:${android.net.Uri.fromFile(file)}")
            check(cropped.width == 710 && cropped.height == 1000)
            val key = model.store.copyCover(cropped)
            model.store.save(Document(Note(title = "여행 일지", cover = key)))
        }
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("사진 표지").fetchSemanticsNodes().size == 1 }
        photos("photo-covers", "내 공책")
        ui.onNodeWithContentDescription("추가").performClick()
        photos("add", "카메라로 찍기(스캔)")
        ui.onNodeWithText("새 공책").performClick()
        ui.onNodeWithText("사진으로").assertIsDisplayed()
        photos("create", "만들기")
        ui.onNodeWithText("속지").performClick()
        ui.onNodeWithText("공부").performClick()
        ui.onNodeWithText("코넬").performClick().assertIsSelected()
        ui.onNodeWithContentDescription("미색").performClick().assertIsSelected()
        photos("033-study", "코넬")
        ui.onNodeWithText("취소").performClick()
        ui.onNodeWithContentDescription("서재 메뉴").performClick()
        photos("033-drawer", "여행")
        ui.onNodeWithText("여행").performClick()
        ui.waitUntil(10000) { ui.runOnIdle { model.folder == "trip" } && ui.onAllNodesWithText(note.title)[0].isDisplayed() }
        photos("folder", "전체")
        ui.onAllNodesWithText(note.title)[0].performTouchInput { longClick() }
        photos("actions", "표지 바꾸기")
        ui.onNodeWithText("표지 바꾸기").performClick()
        ui.onNodeWithText("사진으로").assertIsDisplayed()
        ui.onNodeWithText("취소").performClick()
        ui.onAllNodesWithText(note.title)[0].performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("저장됨").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("글상자").assertIsDisplayed()
        ui.onNodeWithContentDescription("더보기").assertIsDisplayed()
        waitForPagePhoto()
        photos("toolbar", "1/2")
        ui.onNode(hasContentDescription("사진") and !hasClickAction()).performTouchInput { click() }
        ui.runOnIdle { check(model.selected != null) }
        photos("editor", "저장됨")
        val photo = ui.onNode(hasContentDescription("사진") and !hasClickAction())
        photo.performTouchInput { pinch(centerLeft, centerRight, topLeft, bottomRight) }
        ui.runOnIdle { check(model.zoom > 1f) }
        photos("zoom", "저장됨")
        secondaryTool("쪽 보기 방식")
        ui.onNodeWithText("너비 맞춤").performClick()
        ui.waitForIdle()
        fun picture() = checkNotNull(model.document).sheets.first().elements.last()
        // 그림이 작아져 확대·메뉴 조작 뒤 선택이 풀릴 수 있으므로 다시 눌러 고른 뒤 끌어 옮긴다.
        photo.performTouchInput { click() }
        ui.runOnIdle { check(model.selected != null) }
        val before = ui.runOnIdle { picture() }
        photo.performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 80f)) }
        val moved = ui.runOnIdle { picture().also { check(it.y > before.y) } }
        ui.onNodeWithContentDescription("실행 취소").performClick()
        ui.runOnIdle { check(picture() == before) }
        ui.onNodeWithContentDescription("다시 실행").performClick()
        ui.runOnIdle { check(picture() == moved) }
        photo.performTouchInput { click() }
        photo.performTouchInput {
            val start = bottomRight - androidx.compose.ui.geometry.Offset(8f, 8f)
            swipe(start, start - androidx.compose.ui.geometry.Offset(100f, 50f))
        }
        ui.runOnIdle { check(picture().w < before.w) }
        photo.performTouchInput { longClick() }
        ui.onNodeWithText("복사").performClick()
        ui.runOnIdle { check(picture().id != before.id) }
        secondaryTool("쪽 추가")
        ui.waitForIdle()
        ui.waitUntil(10000) { ui.onAllNodesWithText("3/3").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("글상자").assertIsDisplayed().performClick()
        ui.onNode(isFocused() and hasSetTextAction()).performTextInput("새 쪽")
        ui.runOnIdle { check(model.document!!.sheets.last().elements.single().text == "새 쪽") }
    }

    private fun panelTouch(point: Offset, major: Float = 20f, hover: Boolean = false, target: android.view.View = host) {
        ui.runOnIdle {
            val start = android.os.SystemClock.uptimeMillis()
            fun send(action: Int, pen: Boolean, delay: Long) {
                val properties = MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = if (pen) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
                }
                val coords = MotionEvent.PointerCoords().apply {
                    x = point.x
                    y = point.y
                    touchMajor = major
                }
                val source = if (pen) android.view.InputDevice.SOURCE_STYLUS else android.view.InputDevice.SOURCE_TOUCHSCREEN
                val event = MotionEvent.obtain(start, start + delay, action, 1, arrayOf(properties),
                    arrayOf(coords), 0, 0, 1f, 1f, 0, 0, source, 0)
                if (pen) target.dispatchGenericMotionEvent(event) else target.dispatchTouchEvent(event)
                event.recycle()
            }
            if (hover) send(MotionEvent.ACTION_HOVER_ENTER, true, 0)
            send(MotionEvent.ACTION_DOWN, false, 10)
            send(MotionEvent.ACTION_UP, false, 60)
            if (hover) send(MotionEvent.ACTION_HOVER_EXIT, true, 70)
        }
    }

    private fun stylus(a: Offset, b: Offset? = null, c: Offset? = null, button: Boolean = false, cancel: Boolean = false) {
        stylusPath(listOfNotNull(a, b, c), button, cancel)
    }

    private fun stylusPath(points: List<Offset>, button: Boolean = false, cancel: Boolean = false) {
        ui.runOnIdle {
            val start = android.os.SystemClock.uptimeMillis()
            val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            for (i in 0..points.size) {
                val point = points[minOf(i, points.lastIndex)]
                val coords = MotionEvent.PointerCoords().apply {
                    x = point.x
                    y = point.y
                    pressure = if (i == 0) .3f else .85f
                }
                val action = when (i) {
                    0 -> MotionEvent.ACTION_DOWN
                    points.size -> if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val event = MotionEvent.obtain(start, start + i * 8L, action, 1, arrayOf(properties),
                    arrayOf(coords), 0, if (button) MotionEvent.BUTTON_STYLUS_PRIMARY else 0,
                    1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0)
                hoverButton.observe(event)
                host.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    private fun waitForPagePhoto() {
        // Photo는 IO에서 디코딩에 성공한 뒤에만 Image를 만든다. 도구 막대 버튼은 제외한다.
        val photo = hasContentDescription("사진") and !hasClickAction()
        val mainLooper = shadowOf(android.os.Looper.getMainLooper())
        ui.waitUntil("쪽 그림 디코딩 후 Image 생성", 10000) {
            mainLooper.idle()
            ui.mainClock.advanceTimeByFrame()
            ui.onAllNodes(photo).fetchSemanticsNodes().isNotEmpty()
        }
        // 디코딩 대기와 구분해 실제 화면에서 잘못 배치된 경우 즉시 실패시킨다.
        ui.waitForIdle()
        ui.onNode(photo).assertIsDisplayed()
    }

    private fun exampleSheet(): Pair<Note, Sheet> {
        start()
        val note = Note(title = "벡터와 방향", paper = Paper.GRID)
        val base = note.sheet(0)
        val art = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        Canvas(art).apply {
            drawColor(Color.rgb(224, 238, 248))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(92, 153, 195) }
            drawCircle(102f, 95f, 59f, paint)
            paint.color = Color.rgb(217, 148, 69)
            drawCircle(292f, 95f, 35f, paint)
        }
        val path = "note-images/sample"
        val file = model.store.image(path)
        file.parentFile!!.mkdirs()
        file.outputStream().use { check(art.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val image = Element(layerId = base.activeId, z = 0, type = BlockType.IMAGE,
            x = 48f, y = 120f, w = 480f, h = 240f, imagePath = path)
        val label = Element(layerId = base.activeId, z = 1, type = BlockType.TEXT,
            x = 48f, y = 62f, w = 490f, h = 28f, text = "두 점을 연결하고 방향을 표시해 보세요.")
        ui.runOnIdle { model.open(newBook = Document(note, listOf(base.copy(elements = listOf(image, label))))) }
        ui.waitUntil("예제 공책 열기", 10000) {
            ui.waitForIdle()
            check(model.error == null) { "예제 공책 열기 실패" }
            !model.busy && model.document?.note?.id == note.id
        }
        ui.onNodeWithText(label.text).assertIsDisplayed()
        waitForPagePhoto()
        return note to base.copy(elements = listOf(image, label))
    }

    @Test @Config(sdk=[35], qualifiers="ko-rKR-sw390dp-w780dp-h390dp-land-mdpi")
    fun linksPhoneWide() {
        openTextbook()
        val page = model.document!!.sheets.first().page
        val note = Note(title = "요약")
        val sheet = note.sheet(0)
        val link = SourceLink(page.noteId, page.id, 1, .1f, .08f, .5f, .16f, "물의 순환")
        val label = Element(layerId = sheet.activeId, z = 0, type = BlockType.TEXT,
            x = 40f, y = 40f, w = 250f, h = 32f, text = link.label, link = link)
        runBlocking(Dispatchers.IO) { model.store.save(Document(note, listOf(sheet.copy(elements = listOf(label))))) }
        ui.runOnIdle { model.manage(Member(page.noteId, note.id, notebookColors.getValue("초록"), 0)) }
        ui.waitUntil(15000) { ui.waitForIdle(); !model.busy && model.links.members.isNotEmpty() }
        ui.runOnIdle { model.links.pair(model, true) }
        ui.waitUntil(15000) { ui.onAllNodesWithContentDescription("공부 지도 1").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("공부 지도 1").performClick()
        photos("links-phone-wide-rail", "교재 p.1을 쓴 공책 1곳")
        val strokes = model.document!!.sheets.first().strokes
        stylus(Offset(24f, 112f))
        ui.onNodeWithText("교재 p.1을 쓴 공책 1곳").assertDoesNotExist()
        check(model.document!!.sheets.first().strokes == strokes)
        ui.runOnIdle { model.close() }
        ui.waitUntil(15000) { ui.onAllNodesWithText("공책 1 · 연결 1").fetchSemanticsNodes().isNotEmpty() }
        photos("links-phone-wide-cover", "내 공책")
    }

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class])
    fun searchPhone() = searchPhotos("phone")

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class], qualifiers="ko-rKR-sw390dp-w780dp-h390dp-land-mdpi")
    fun searchPhoneWide() = searchPhotos("phone-wide")

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun searchLandscape() = searchPhotos("land")

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun searchPortrait() = searchPhotos("port")

    private fun searchPhotos(device: String) {
        val (note, sheet) = exampleSheet()
        val label = sheet.elements.last()
        val prefix = "search-$device"
        fun type(text: String) = ui.onAllNodes(hasSetTextAction() and !hasAnyAncestor(isDialog()))[0].performTextInput(text)
        // 공책 안 찾기: 초성으로 찾고, 찾은 자리가 반짝인다.
        secondaryTool("이 공책에서 찾기")
        type("ㄷㅈㅇㅇㄱ")
        ui.waitUntil("공책 안 찾기", 10000) { ui.waitForIdle(); ui.onAllNodes(hasTestTag("찾은 개수") and hasText("1/1")).fetchSemanticsNodes().isNotEmpty() }
        photos("$prefix-note", "ㄷㅈㅇㅇㄱ")
        ui.onNode(hasTestTag("찾은 개수")).assertTextEquals("1/1")
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { model.flash = Flash(sheet.page.id, label.x, label.y, label.w, label.h) }
        ui.mainClock.advanceTimeBy(200)
        for (mode in listOf("light", "dark")) {
            ui.runOnIdle { dark.value = mode == "dark" }
            ui.mainClock.advanceTimeBy(50)
            val file = File("build/outputs/roborazzi/$prefix-flash-$mode.png")
            file.parentFile!!.mkdirs()
            file.delete()
            captureScreenRoboImage(file)
            check(file.length() > 0)
        }
        ui.mainClock.autoAdvance = true
        ui.runOnIdle { dark.value = false; model.finder.open = false; model.flash = null }
        // 발췌 만들기: 올가미 메뉴와 태그 고르기
        ui.runOnIdle {
            model.ink.lasso = true
            model.picked = LassoSelection(sheet.page.id, sheet.activeId, Picked(elements = listOf(label)))
        }
        photos("$prefix-excerpt-menu", "발췌")
        ui.onNodeWithText("발췌").performClick()
        ui.runOnIdle { check(model.picked == null) }
        photos("$prefix-excerpt-tags", "태그를 여러 개 고를 수 있습니다.")
        // 글자 입력 창을 휴대폰 크기에서 띄우면 Robolectric이 끝나지 않는다(기존 폴더 추가 창도 같다). 태블릿에서만 확인한다.
        val extra = if (device.startsWith("phone")) "중요" else "시험"
        if (extra == "시험") {
            ui.onNodeWithText("새 태그 만들기").performClick()
            ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(extra)
            photos("$prefix-new-tag", "새 태그")
            ui.onNodeWithText("확인").performClick()
            photos("$prefix-tag-color", "태그 색")
            ui.onAllNodes(hasClickAction() and hasAnyAncestor(isDialog()) and !hasText("취소"))[1].performClick()
            ui.waitUntil("새 태그 저장", 10000) { ui.waitForIdle(); ui.onAllNodesWithText(extra).fetchSemanticsNodes().isNotEmpty() }
        }
        ui.onNodeWithText("오답").performClick()
        ui.onNodeWithText(extra).performClick()
        ui.onNodeWithText("저장").performClick()
        ui.waitUntil("발췌 저장", 10000) {
            ui.waitForIdle()
            runBlocking(Dispatchers.IO) { db.search().tagCount("default-0") } == 1 &&
                ui.runOnIdle { model.excerptTarget == null && !model.busy }
        }
        ui.runOnIdle { model.clearSelection(); model.ink.exitSpecial() }
        // 서재: 검색(초성 포함)과 발췌 모음
        ui.onNodeWithContentDescription("뒤로").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("내 공책").fetchSemanticsNodes().isNotEmpty() }
        if (!ui.onNodeWithText("검색").isDisplayed()) ui.onNodeWithContentDescription("서재 메뉴").performClick()
        ui.onNodeWithText("검색").performScrollTo().performClick()
        type("ㅇㄱㅎㄱ")
        ui.waitUntil("서재 검색", 10000) { ui.waitForIdle(); ui.onAllNodesWithText("1쪽 · 글").fetchSemanticsNodes().isNotEmpty() }
        photos("$prefix-library", "1쪽 · 글")
        // 결과를 눌러서 반짝임이 생기는지 확인한다(model.flash를 직접 넣지 않는다).
        ui.runOnIdle { check(model.flash == null) }
        ui.onNodeWithText("1쪽 · 글").performClick()
        ui.waitUntil("검색 결과로 이동", 10000) { ui.waitForIdle(); model.document?.note?.id == note.id }
        ui.runOnIdle {
            val flash = checkNotNull(model.flash) { "검색 결과를 눌러도 반짝임이 없음" }
            check(flash.pageId == sheet.page.id && flash.w > 0f && flash.h > 0f)
            model.close()
        }
        ui.waitUntil("서재로 돌아오기", 10000) { ui.waitForIdle(); model.document == null && !model.busy }
        ui.waitUntil("서재 화면", 10000) { ui.waitForIdle(); ui.onAllNodesWithText("내 공책").fetchSemanticsNodes().isNotEmpty() ||
            ui.onAllNodesWithContentDescription("뒤로").fetchSemanticsNodes().isNotEmpty() }
        if (ui.onAllNodesWithText("내 공책").fetchSemanticsNodes().isEmpty()) ui.onNodeWithContentDescription("뒤로").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("내 공책").fetchSemanticsNodes().isNotEmpty() }
        if (!ui.onNodeWithText("발췌 모음").isDisplayed()) ui.onNodeWithContentDescription("서재 메뉴").performClick()
        ui.onNodeWithText("발췌 모음").performScrollTo().performClick()
        ui.waitUntil("발췌 모음", 10000) { ui.waitForIdle(); ui.onAllNodesWithText("${note.title} · 1쪽").fetchSemanticsNodes().isNotEmpty() }
        photos("$prefix-shelf", "모든 태그")
        ui.onNodeWithText(extra).performClick()
        photos("$prefix-shelf-tag", "${note.title} · 1쪽")
        ui.onNodeWithText("${note.title} · 1쪽").performClick()
        ui.waitUntil("원래 자리로 이동", 10000) { ui.waitForIdle(); model.document?.note?.id == note.id }
        ui.runOnIdle { check(model.flash?.pageId == sheet.page.id) { "발췌 카드를 눌러도 반짝임이 없음" } }
        ui.mainClock.autoAdvance = false
        ui.mainClock.advanceTimeBy(200)
        val file = File("build/outputs/roborazzi/$prefix-jump.png")
        file.parentFile!!.mkdirs()
        file.delete()
        captureScreenRoboImage(file)
        check(file.length() > 0)
        ui.mainClock.autoAdvance = true
    }

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class])
    fun interfacePhone() = interfacePhotos("phone")

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class], qualifiers="ko-rKR-sw390dp-w780dp-h390dp-land-mdpi")
    fun interfacePhoneWide() = interfacePhotos("phone-wide")

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class], qualifiers="ko-rKR-sw924dp-w1480dp-h924dp-land-mdpi")
    fun interfaceLandscape() = interfacePhotos("land")

    @Test @Config(sdk=[35], shadows=[FileImageSourceShadow::class], qualifiers="ko-rKR-sw924dp-w924dp-h1480dp-port-mdpi")
    fun interfacePortrait() = interfacePhotos("port")

    private fun interfacePhotos(device: String) {
        val (_, sheet) = exampleSheet()
        val (image, label) = sheet.elements
        val prefix = "interface-$device"
        val back = ui.onNodeWithContentDescription("뒤로").fetchSemanticsNode().boundsInRoot
        val pen = ui.onNodeWithContentDescription("펜").fetchSemanticsNode().boundsInRoot
        check(pen.top >= back.bottom)
        ui.runOnIdle {
            model.edit(image.id) { it.copy(x = sheet.page.width - 120f, y = 8f, w = 120f, h = 60f) }
            model.selected = image.id
        }
        photos("$prefix-edge", "글자 인식")
        ui.onNodeWithText("더보기").assertIsDisplayed().performClick()
        ui.onNodeWithText("앞으로").assertIsDisplayed().performClick()
        ui.runOnIdle { model.selected = label.id }
        photos("$prefix-text", "글 수정")
        val before = ui.onNodeWithText(label.text).fetchSemanticsNode().boundsInRoot
        ui.runOnIdle {
            model.selected = null
            model.ink.lasso = true
            model.picked = LassoSelection(sheet.page.id, sheet.activeId, Picked(elements = listOf(label)))
        }
        photos("$prefix-lasso", "삭제")
        check(ui.onNodeWithText(label.text).fetchSemanticsNode().boundsInRoot == before)
        ui.runOnIdle {
            model.clearSelection()
            model.ink.exitSpecial()
        }
        ui.onNodeWithContentDescription("도형").assertIsDisplayed().performTouchInput { longClick() }
        photos("$prefix-tooltip", "도형")
        ui.mainClock.advanceTimeBy(2000)
        ui.onNodeWithText("1/1").performClick()
        ui.onNodeWithText("쪽 추가").performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); model.current == 1 }
        ui.onNodeWithText("2/2").performClick()
        photos("$prefix-pages", "쪽 미리보기")
        if (device == "port") {
            val first = ui.onNodeWithText("1쪽")
            val delta = ui.onNodeWithText("2쪽").fetchSemanticsNode().boundsInRoot.center -
                first.fetchSemanticsNode().boundsInRoot.center
            first.performTouchInput {
                down(center)
                advanceEventTime(800)
                moveTo(center + delta)
                up()
            }
            ui.runOnIdle { check(model.document!!.sheets[1].page.id == sheet.page.id) }
            ui.onNodeWithContentDescription("1쪽 삭제").performClick()
            ui.onNodeWithText("삭제").performClick()
            ui.runOnIdle { check(model.document!!.sheets.single().page.id == sheet.page.id) }
            return
        }
        ui.onNodeWithText("1쪽").performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); model.current == 0 }
        ui.runOnIdle {
            model.movePage(0, 1)
            check(model.current == 1 && model.document!!.sheets[1].page.id == sheet.page.id)
            check(model.document!!.sheets.map { it.page.position } == listOf(0, 1))
            model.deletePage(model.document!!.sheets.first().page.id)
            model.deletePage(sheet.page.id)
            check(model.current == 0 && model.document!!.sheets.single().page.id == sheet.page.id)
        }
    }

    @Test fun elementActions() {
        val (_, sheet) = exampleSheet()
        val (image, label) = sheet.elements
        fun page() = model.document!!.sheets.single()
        fun picture() = page().elements.single { it.type == BlockType.IMAGE }
        val photo = ui.onNode(hasContentDescription("사진") and !hasClickAction())
        val bounds = photo.fetchSemanticsNode().boundsInRoot
        val text = ui.onNodeWithText(label.text).fetchSemanticsNode().boundsInRoot.center
        stylus(text)
        photos("text-selection", "글 수정")
        stylus(text)
        ui.onNode(isFocused() and hasSetTextAction()).assertExists()
        ui.onNodeWithText("잘라내기").performClick()
        ui.runOnIdle {
            check(page().elements.single() == image && model.clipboard?.elements == listOf(label))
            model.replay(true)
        }
        stylus(bounds.center)
        photos("image-selection", "글자 인식")
        stylus(bounds.bottomRight, bounds.bottomRight - Offset(100f, 50f))
        ui.runOnIdle {
            check(picture().w < image.w && page().strokes.isEmpty())
            model.replay(true)
        }
        stylus(bounds.center)
        stylus(bounds.center, bounds.center + Offset(0f, 60f))
        ui.runOnIdle { check(picture().y > image.y && page().strokes.isEmpty()) }
        stylus(bounds.bottomCenter + Offset(0f, 180f))
        ui.runOnIdle {
            check(model.selected == null && page().strokes.isEmpty())
            model.replay(true)
        }
        ui.onNodeWithText("자르기").assertDoesNotExist()
        photo.performTouchInput { click() }
        ui.onNodeWithText("자르기").performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); check(model.importing !is ImportStep.Failure); model.importing is ImportStep.Crop }
        ui.runOnIdle {
            (model.importing as ImportStep.Crop).box = kr.ocrnote.core.note.PixelBox(0, 0, 200, 100)
        }
        ui.onNode(hasText("자르기") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil(10000) { ui.waitForIdle(); check(model.importing !is ImportStep.Failure); model.importing == null }
        ui.runOnIdle {
            check(picture().w == image.w / 2 && picture().imagePath != image.imagePath)
            check(model.store.image(image.imagePath!!).exists())
            model.replay(true)
            check(picture() == image)
            model.pictureAction(image, true) { bitmap ->
                check(bitmap.width == 400)
                kr.ocrnote.core.scan.OcrPage(listOf(kr.ocrnote.core.scan.OcrBlock(listOf("인식한 글"))))
            }
        }
        ui.waitUntil(10000) { ui.waitForIdle(); check(model.importing !is ImportStep.Failure); model.importing == null }
        ui.runOnIdle {
            val added = page().elements.last()
            check(added.text == "인식한 글" && added.y > image.y + image.h)
        }
        ui.onNodeWithText("삭제").assertIsDisplayed().performClick()
        ui.runOnIdle {
            check(page().elements.size == 2)
            model.replay(true)
            check(page().elements.size == 3)
        }
    }

    @Test fun cachedImageRowFitsPhotoAndUndo() {
        val (_, sheet) = exampleSheet()
        val picture = sheet.elements.first()
        val cell = kr.ocrnote.core.note.PdfBox("글", .25f, .4f, .75f, .6f)
        ui.runOnIdle { model.recognized.put(checkNotNull(picture.imagePath), listOf(listOf(cell))) }
        ui.onNodeWithContentDescription("형광펜").performClick()
        val photo = ui.onNode(hasContentDescription("사진") and !hasClickAction()).fetchSemanticsNode().boundsInRoot
        stylus(photo.centerLeft, photo.centerRight - Offset(10f, 0f))
        ui.runOnIdle {
            val mark = model.document!!.sheets.single().strokes.single()
            check(mark.points.band)
            org.junit.Assert.assertEquals(picture.h * .2f, mark.width, .001f)
            org.junit.Assert.assertEquals(picture.x + picture.w * .25f, mark.points.samples.first().x, .001f)
            model.replay(true)
            check(model.document!!.sheets.single().strokes.isEmpty())
        }
    }

    @Test fun inkScreens() {
        val (note, base) = exampleSheet()
        val label = base.elements.last()
        val photo = ui.onNode(hasContentDescription("사진") and !hasClickAction())
        fun strokes() = model.document!!.sheets.single().strokes
        fun click(label: String) = ui.onNodeWithContentDescription(label).performClick()
        val center = photo.fetchSemanticsNode().boundsInRoot.center
        val text = ui.onNodeWithText(label.text).fetchSemanticsNode().boundsInRoot
        click("형광펜")
        stylus(text.centerLeft, text.center)
        ui.runOnIdle { check(strokes().single().points.band) }
        stylus(center - Offset(180f, 10f), center + Offset(156f, 0f))
        click("펜")
        stylus(center, center + Offset(0f, 80f), cancel = true)
        ui.runOnIdle { org.junit.Assert.assertEquals(2, strokes().size) }
        stylus(center - Offset(140f, 6f), center - Offset(40f, 8f), center + Offset(116f, 2f))
        stylus(center + Offset(94f, -18f), center + Offset(116f, 2f), center + Offset(90f, 18f))
        stylus(text.centerRight - Offset(110f, 0f), text.centerRight - Offset(94f, -15f),
            text.centerRight - Offset(72f, 25f))
        ui.runOnIdle {
            check(strokes().size == 5 && strokes()[2].points.samples.map { it.pressure }.distinct().size > 1)
            check(strokes()[2].points.nib == kr.ocrnote.core.note.Nib.FOUNTAIN)
            check(strokes().first().tool == InkTool.HIGHLIGHTER)
        }
        photos("ink", note.title)
        stylus(center, button = true)
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithContentDescription("빠른 지우개").assertDoesNotExist()
        ui.runOnIdle { check(strokes().size == 3 && !model.ink.erasing) }
        click("실행 취소")
        ui.runOnIdle { check(strokes().size == 5) }
        click("다시 실행")
        ui.runOnIdle { check(strokes().size == 3) }
        click("실행 취소")
        click("펜")
        ui.onNodeWithText("붓펜").performClick()
        ui.runOnIdle { check(InkSettings(host.context).brush.nib == kr.ocrnote.core.note.Nib.BRUSH) }
        click("파랑")
        ui.onNode(hasContentDescription("굵기 점 4 ", substring = true)).performClick()
        click("즐겨찾기 추가")
        ui.onNodeWithText("손떨림 보정").performScrollTo()
        photos("pen-panel", "손떨림 보정")
        click("지우개")
        ui.onNodeWithText("부분 지우기").performClick()
        photos("eraser", "부분 지우기")
        click("도구 설정 닫기")
        stylus(center)
        ui.runOnIdle { check(strokes().size == 7) }
        click("실행 취소")
        secondaryTool("층")
        click("층 추가")
        click("층 2 숨기기")
        click("층 추가")
        photos("layers", "현재 층")
        val dialog = ui.runOnIdle { org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView }
        val outside = Offset(100f, 100f)
        ui.onNodeWithContentDescription("층 닫기").assertIsDisplayed()
        panelTouch(outside, major = 180f, target = dialog)
        ui.onNodeWithContentDescription("층 닫기").assertIsDisplayed()
        panelTouch(outside, hover = true, target = dialog)
        ui.onNodeWithContentDescription("층 닫기").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(500)
        panelTouch(outside, target = dialog)
        ui.onNodeWithContentDescription("층 닫기").assertDoesNotExist()
        // The eraser must leave the visible ink on the base layer alone.
        stylus(center)
        ui.runOnIdle { check(strokes().size == 5) }
        click("펜")
        stylus(center - Offset(35f, 0f), center + Offset(35f, 0f))
        ui.runOnIdle {
            check(strokes().size == 6)
            check(strokes().count { it.layerId != base.activeId } == 1)
        }
        stylus(center, button = true)
        ui.runOnIdle { check(strokes().size == 7 && strokes().count { it.layerId == base.activeId } == 5) }
        click("실행 취소")
        secondaryTool("층")
        click("층 3 아래로")
        ui.runOnIdle { check(model.document!!.sheets.single().layer.position == 1) }
        ui.onNodeWithText("아래 층과 합치기").performClick()
        ui.runOnIdle {
            check(model.document!!.sheets.single().layers.size == 2)
            check(strokes().size == 6 && strokes().all { it.layerId == base.activeId })
        }
        click("층 닫기")
        photo.performTouchInput { pinch(centerLeft, centerRight, topLeft, bottomRight) }
        val zoomed = photo.fetchSemanticsNode().boundsInRoot.center
        stylus(zoomed - Offset(120f, -80f), zoomed - Offset(90f, -108f), zoomed - Offset(46f, -51f))
        ui.runOnIdle {
            check(model.zoom > 1f && strokes().size == 7)
            val settings = InkSettings(model.getApplication())
            check(settings.brush == settings.favorites.single() && !settings.whole)
            model.ink.useFinger(true)
        }
        photos("ink-zoom", note.title)
        photo.performTouchInput { swipe(topLeft + Offset(60f, 60f), topLeft + Offset(200f, 80f)) }
        ui.runOnIdle { check(strokes().size == 8) }
    }

    @Test fun lectureRecordingScreens() {
        val (note, base) = exampleSheet()
        val id = "123e4567-e89b-12d3-a456-426614174222"
        val center = ui.onNode(hasContentDescription("사진") and !hasClickAction()).fetchSemanticsNode().boundsInRoot.center
        fun line(ms: Long, y: Float, z: Int) = Stroke(layerId = base.activeId, z = z, tool = InkTool.PEN,
            color = 0xFF1B3A6B.toInt(), width = 3f, recordingId = id, recordingMs = ms,
            points = InkPoints(listOf(InkPoint(60f, y), InkPoint(160f, y + 10), InkPoint(260f, y))))
        ui.runOnIdle {
            kr.ocrnote.Recorder.live = kr.ocrnote.LiveRecording(id, note.id, android.os.SystemClock.elapsedRealtime() - 65_000)
        }
        // 녹음 중 쓴 필기는 시점이 붙는다.
        ui.runOnIdle {
            val stamp = checkNotNull(model.stamp(listOf(0, 40, 60)))
            check(stamp.recordingId == id && stamp.ms >= 64_900)
            model.commitInk(base.page.id, base.activeId, emptyList(), listOf(line(stamp.ms, 420f, 5)))
        }
        ui.waitForIdle()
        photos("recording-live", "1:05")
        ui.runOnIdle {
            kr.ocrnote.Recorder.live = null
            model.commitInk(base.page.id, base.activeId, emptyList(), listOf(line(1_000, 460f, 6), line(9_000, 500f, 7)))
        }
        runBlocking(Dispatchers.IO) { model.store.addRecording(Recording(id, note.id, 1, 90_000)) }
        ui.runOnIdle { kr.ocrnote.Recorder.version++ }
        ui.waitUntil("녹음 목록 읽기", 10000) { ui.waitForIdle(); model.player.recordings.size == 1 }
        ui.runOnIdle {
            model.player.open = true
            model.player.showAt(model.player.recordings.single(), 10_500)
        }
        ui.waitForIdle()
        check(model.document!!.sheets.single().strokes.count { model.player.dims(it) } == 1)
        photos("playback-bar", "0:10 / 1:30")
        ui.runOnIdle { model.player.showAt(model.player.recordings.single(), 2_000) }
        ui.waitForIdle()
        check(model.document!!.sheets.single().strokes.count { model.player.dims(it) } == 2)
        photos("playback-dim", "0:02 / 1:30")
        // 재생 막대를 열면 녹음 목록이 먼저 보인다(날짜·길이·쪽).
        val date = java.text.SimpleDateFormat("M월 d일 HH:mm", java.util.Locale.KOREA).format(java.util.Date(1))
        photos("playback-list", "녹음 1 · $date · 1:30 · 1쪽")
        // 녹음을 지워도 필기는 남고 시점만 사라진다.
        ui.runOnIdle { model.deleteRecording(model.player.recordings.single()) }
        ui.waitUntil("녹음 지우기", 10000) { ui.waitForIdle(); model.player.recordings.isEmpty() }
        ui.runOnIdle {
            val strokes = model.document!!.sheets.single().strokes
            check(strokes.size == 3 && strokes.all { it.recordingId == null && it.recordingMs == 0L })
            check(strokes.none { model.player.dims(it) })
        }
    }

    @Test fun penHoldRespectsSetting() {
        start()
        val book = Note(title = "선")
        val page = book.sheet(0)
        ui.runOnIdle {
            model.ink.useFinger(true)
            model.open(newBook = Document(book, listOf(page)))
        }
        ui.waitUntil(10000) { ui.onAllNodesWithText("저장됨").fetchSemanticsNodes().isNotEmpty() }
        fun hold(duration: Long = 950, half: Offset = Offset(100f, 40f)): Stroke {
            ui.onRoot().performTouchInput {
                down(center - half)
                moveTo(center + half * .1f)
                moveTo(center + half)
            }
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(duration)
            ui.onRoot().performTouchInput { up() }
            return ui.runOnIdle { model.document!!.sheets.single().strokes.last() }
        }
        check(hold(duration = 680).tool == InkTool.PEN)
        check(hold(half = Offset(0f, 16f)).tool == InkTool.PEN)
        check(hold().tool == InkTool.SHAPE)
        ui.runOnIdle { model.ink.autoShape(false) }
        check(hold().tool == InkTool.PEN)
        ui.runOnIdle { check(!InkSettings(model.getApplication()).straighten) }
    }

    @Test fun vectorToolsAndExport() {
        start()
        val book = Note(title = "도형 그리기", paper = Paper.DOT)
        val sheet = book.sheet(0)
        val other = Layer(pageId = sheet.page.id, position = 1, name = "정리")
        val label = Element(layerId = sheet.activeId, z = 0, type = BlockType.TEXT, text = "도형의 이동",
            x = 48f, y = 52f, w = 240f, h = 28f)
        val page = sheet.copy(layers = sheet.layers + other, elements = listOf(label))
        ui.runOnIdle { model.open(newBook = Document(book, listOf(page))) }
        ui.waitUntil(10000) { ui.onAllNodesWithText(label.text).fetchSemanticsNodes().isNotEmpty() }
        fun icon(name: String) = ui.onNodeWithContentDescription(name).performClick()
        fun choose(name: String) = ui.onNodeWithText(name).performClick()
        fun origin() = ui.onNodeWithText(label.text).fetchSemanticsNode().boundsInRoot.topLeft
        fun current() = model.document!!.sheets.single()
        icon("도형")
        icon("사각형")
        photos("shape-tools", "비율 고정 · 정사각형")
        icon("별")
        photos("shape-star", "별 5개 꼭짓점")
        icon("꼭짓점 늘리기")
        ui.onNodeWithText("별 6개 꼭짓점").assertIsDisplayed()
        icon("꼭짓점 줄이기")
        ui.onNodeWithContentDescription("X 표시").assertIsDisplayed()
        icon("사각형")
        fun drag(x: Int, y: Int, x2: Int, y2: Int) {
            val o = origin()
            stylus(o + Offset(x.toFloat(), y.toFloat()), o + Offset(x2.toFloat(), y2.toFloat()))
        }
        stylus(origin() + Offset(50f, 80f))
        drag(10, 100, 202, 230)
        icon("도형")
        icon("화살표")
        stylus(origin() + Offset(50f, 80f))
        drag(235, 165, 344, 165)
        icon("도형")
        icon("타원")
        ui.onNode(isToggleable()).performClick()
        stylus(origin() + Offset(50f, 80f))
        drag(375, 91, 525, 241)
        icon("도형")
        icon("삼각형")
        stylus(origin() + Offset(50f, 80f))
        drag(125, 320, 340, 480)
        ui.runOnIdle { check(current().strokes.size == 4 && current().strokes.all { it.tool == InkTool.SHAPE }) }
        val pageOrigin = origin()
        stylus(origin() + Offset(95f,160f))
        check(origin() == pageOrigin)
        ui.onNodeWithText("삭제").assertIsDisplayed()
        fun closeShapeMenu() {
            ui.onNode(hasText("더보기") and hasClickAction()).performClick()
            choose("도형 메뉴 닫기")
        }
        photos("shape-edit", "선 색")
        choose("채우기")
        choose("반투명")
        closeShapeMenu()
        val before = ui.runOnIdle { current().strokes.first().points }
        drag(95,160,120,190)
        ui.runOnIdle {
            check(current().strokes.size == 4)
            check(current().strokes.first().points.samples.first().x > before.samples.first().x)
            check(before.figure!!.fill ushr 24 == 105)
            model.replay(true)
            check(current().strokes.first().points == before)
            model.replay(true)
        }
        stylus(origin() + Offset(290f,165f))
        choose("화살촉")
        photos("arrow-grips", "열린 삼각")
        closeShapeMenu()
        drag(290,165,290,250)
        photos("arrow-bend", label.text)
        ui.runOnIdle {
            val arrow = current().strokes[1].points.samples
            check(current().strokes.size == 4 && arrow[32].y > arrow.first().y)
            model.replay(true)
        }
        icon("펜")
        photos("shapes", label.text)
        icon("올가미")
        val o = origin()
        stylusPath(listOf(Offset(-24f,-25f),Offset(300f,-15f),Offset(265f,50f),Offset(220f,270f),
            Offset(-22f,280f),Offset(-24f,-25f)).map { o + it })
        ui.runOnIdle { check(model.picked?.items?.elements == listOf(label) && model.picked?.items?.strokes?.size == 1) }
        photos("lasso", "잘라내기")
        drag(80, 90, 135, 140)
        val moved = ui.runOnIdle { current().elements.single().also { check(it.x > label.x && it.y > label.y) } }
        val corner = origin() + Offset(0f, 230f)
        stylus(corner, corner + Offset(-40f,55f))
        ui.runOnIdle { check(current().elements.single().textScale > 1f) }
        icon("실행 취소")
        ui.runOnIdle { check(current().elements.single() == moved) }
        icon("다시 실행")
        val start = origin()
        stylusPath(listOf(Offset(-32f,-26f), Offset(257f,-25f), Offset(248f,200f),
            Offset(-20f,200f), Offset(-32f,-26f)).map { start + it })
        choose("색")
        photos("lasso-menu", "복사")
        icon("파랑")
        ui.runOnIdle { check(current().strokes.first().color == kr.ocrnote.ui.PaperColors.palette[1]) }
        choose("굵기")
        choose("4단계")
        ui.runOnIdle { check(current().strokes.first().width == 5f) }
        choose("복사")
        choose("더보기")
        choose("붙여넣기")
        ui.runOnIdle { check(current().elements.size == 2 && current().strokes.size == 5) }
        choose("잘라내기")
        ui.runOnIdle { check(current().elements.size == 1) }
        choose("붙여넣기")
        choose("더보기")
        choose("다른 층으로 옮기기")
        choose("정리")
        ui.runOnIdle { check(current().strokes.count { it.layerId == other.id } == 1) }
        icon("실행 취소")
        ui.runOnIdle { check(current().elements.all { it.layerId == sheet.activeId }) }
        if (model.picked == null) icon("올가미 닫기") else { choose("더보기"); choose("올가미 닫기") }
        icon("더보기")
        choose("PDF로 내보내기")
        choose("쪽 범위")
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("1")
        photos("note-pdf", "속지 포함")
        choose("취소")
        icon("뒤로")
        ui.waitUntil("저장된 공책이 서재에 표시됨", 10000) {
            ui.waitForIdle()
            ui.onNodeWithText("내 공책").isDisplayed() && ui.onAllNodesWithText(book.title)[0].isDisplayed()
        }
        ui.onAllNodesWithText(book.title)[0].performTouchInput { longClick() }
        choose("인쇄")
        ui.waitUntil(10000) { ui.onAllNodesWithText("숨긴 층 포함").fetchSemanticsNodes().isNotEmpty() }
        choose("지금 쪽")
        choose("취소")
    }
}
