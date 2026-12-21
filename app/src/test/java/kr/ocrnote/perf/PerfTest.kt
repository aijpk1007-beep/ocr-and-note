package kr.ocrnote.perf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Picture
import android.net.Uri
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kr.ocrnote.core.note.InkPoint
import kr.ocrnote.core.note.eraseInk
import kr.ocrnote.data.*
import kr.ocrnote.pdf.bookPages
import kr.ocrnote.pdf.cacheText
import kr.ocrnote.pdf.openBookPdf
import kr.ocrnote.pdf.stagePdf
import kr.ocrnote.scan.AndroidPages
import kr.ocrnote.ui.note.TraceCache
import kr.ocrnote.ui.note.pick
import kr.ocrnote.ui.note.readPhoto
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

/**
 * 작업 034 "1. 먼저 재기". 기본(`./gradlew check`)은 작은 크기로 코드가 도는지만 본다.
 * 큰 크기는 `-Docrnote.perf=full`로 켠다(docs/034/README.md). 시간은 기계마다 달라 통과 조건으로 쓰지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PerfTest {
    private val full = System.getProperty("ocrnote.perf") == "full"
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private var db: NoteDatabase? = null
    private val database = "perf-${UUID.randomUUID()}"

    // 탭 세로 화면에 가까운 크기.
    private val screenWidth = if (full) 1848 else 360
    private val screenHeight = if (full) 2960 else 640

    @Suppress("RestrictedApi")
    private val renderer by lazy { CanvasStrokeRenderer.create(forcePathRendering = true) }

    private fun openStore(): NoteStore {
        db?.close()
        val next = Room.databaseBuilder(context, NoteDatabase::class.java, database).allowMainThreadQueries().build()
        db = next
        return NoteStore(next, context.filesDir)
    }

    @After fun close() { db?.close() }

    /** InkCanvas의 Vectors와 같은 순서로 쪽의 모든 획을 그린다. */
    private fun paint(canvas: Canvas, sheet: Sheet, cache: TraceCache, zoom: Float) {
        val scale = screenWidth * zoom / sheet.page.width
        val matrix = Matrix().apply { setScale(scale, scale) }
        canvas.scale(scale, scale)
        for (line in sheet.strokes) cache.get(line).draw(canvas, renderer, matrix)
    }

    private fun raster(screen: Bitmap, sheet: Sheet, cache: TraceCache, zoom: Float = 1f) {
        screen.eraseColor(-1)
        paint(Canvas(screen), sheet, cache, zoom)
    }

    private fun record(sheet: Sheet, cache: TraceCache) {
        val picture = Picture()
        paint(picture.beginRecording(screenWidth, screenHeight), sheet, cache, 1f)
        picture.endRecording()
    }

    private fun create(store: NoteStore, report: PerfReport, pages: Int, strokes: Int, points: Int): String {
        val doc = PerfFixtures.notebook(pages, strokes, points)
        report.ms("처음 저장(시험 자료 만들기)", timed { store.save(doc) }.second)
        return doc.note.id
    }

    /** 처음 한 번의 네이티브 라이브러리 준비가 시간에 섞이지 않게 미리 한 번 그린다. */
    private fun warmUp() {
        val cache = TraceCache()
        PerfFixtures.notebook(1, 30, 40).sheets.first().strokes.forEach { cache.get(it) }
    }

    private fun notebook(name: String, title: String, pages: Int, strokes: Int, points: Int) {
        val report = PerfReport(name, "$title (${pages}쪽 × 획 $strokes × 점 $points)")
        var store = openStore()
        // 별도 함수에서 만들어 원본이 아래 메모리 기준값에 섞이지 않게 한다.
        val id = create(store, report, pages, strokes, points)
        warmUp()
        report.bytes("DB 파일 크기", context.getDatabasePath(database).length() +
            File(context.getDatabasePath(database).path + "-wal").length())

        store = openStore()
        val base = usedHeap()
        var loadMs = 0.0
        val (loaded, peak) = peakHeap {
            val result = timed { store.load(id)!! }
            loadMs = result.second
            result.first
        }
        var doc = loaded
        val retained = usedHeap() - base
        assertEquals(pages, doc.sheets.size)
        assertEquals(pages * strokes, doc.sheets.sumOf { it.strokes.size })
        report.ms("열기: 공책 전체 읽기", loadMs)
        report.bytes("읽은 뒤 남는 힙", retained)
        report.bytes("읽는 중 힙 최대 증가", peak)
        // 고칠 때의 효과를 가늠하는 참고값(지금 앱의 열기는 위의 전체 읽기다).
        report.ms("참고: 첫 쪽만 읽기", median(3) { store.firstSheet(id) })
        report.ms("참고: 모든 쪽을 한 쪽씩 나눠 읽기", timed {
            db!!.notes().pages(id).forEach { store.readSheet(it) }
        }.second)

        val screen = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
        val cache = TraceCache()
        val first = doc.sheets.first()
        val beforeTraces = usedHeap()
        val traces = timed { first.strokes.forEach { cache.get(it) } }.second
        report.ms("열기: 첫 쪽 획 모양 만들기", traces)
        report.bytes("첫 쪽 획 모양이 쓰는 힙(네이티브 제외)", usedHeap() - beforeTraces)
        val firstDraw = timed { raster(screen, first, cache) }.second
        report.ms("열기: 첫 쪽 처음 그리기(소프트웨어)", firstDraw)
        report.ms("열기 합계(읽기+모양+그리기, 화면 구성 제외)", loadMs + traces + firstDraw)

        val second = doc.sheets[minOf(1, doc.sheets.lastIndex)]
        report.ms("쪽 넘기기(획 모양 새로 만들기+그리기)", median(3) { raster(screen, second, TraceCache()) })
        report.ms("프레임: 명령 기록만(모양 재사용)", median(5) { record(first, cache) })
        report.ms("프레임: 그리기까지 1배(소프트웨어)", median(5) { raster(screen, first, cache) })
        report.ms("프레임: 그리기까지 3배 확대(소프트웨어)", median(5) { raster(screen, first, cache, 3f) })
        raster(screen, first, cache)
        val frame = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
        report.ms("참고: 그려 둔 그림 한 장 붙이기(소프트웨어)", median(5) { Canvas(frame).drawBitmap(screen, 0f, 0f, null) })
        frame.recycle()

        // 지우개: Session.add의 검사 반복과 같은 일. 한 번의 움직임(12pt)을 모든 획에 검사한다.
        val target = first.strokes[first.strokes.size / 2]
        val at = target.points.samples[target.points.samples.size / 2]
        val from = InkPoint(at.x - 6f, at.y)
        val to = InkPoint(at.x + 6f, at.y)
        fun erase() = buildList {
            for (stroke in first.strokes) {
                val pieces = eraseInk(stroke.points, stroke.width, from, to, 12f, false)
                if (pieces == null) add(stroke)
                else pieces.forEach { add(stroke.copy(id = UUID.randomUUID().toString(), points = it)) }
            }
        }
        val erased = erase()
        assertNotEquals(first.strokes, erased)
        report.ms("지우개 한 번: 획 검사·자르기", median(9) { erase() })
        val next = first.copy(strokes = erased)
        report.ms("지우개 한 번: 바뀐 조각 모양+다시 그리기", timed { raster(screen, next, cache) }.second)

        // 올가미: 쪽의 왼쪽 위 4분의 1을 점 200개 고리로 두른다.
        val w = first.page.width / 2
        val h = first.page.height / 2
        val loop = List(200) {
            val angle = it * 2 * Math.PI / 200
            InkPoint(w / 2 + w / 2 * cos(angle).toFloat(), h / 2 + h / 2 * sin(angle).toFloat())
        }
        assertNotNull(first.pick(loop))
        report.ms("올가미 선택", median(5) { first.pick(loop) })

        // 저장: 획 하나 더하기(빠른 길)와 쪽 더하기(전체 다시 쓰기).
        val extra = first.strokes.first().copy(id = UUID.randomUUID().toString(), z = first.nextZ())
        val added = doc.copy(sheets = listOf(first.copy(strokes = first.strokes + extra)) + doc.sheets.drop(1))
        report.ms("저장: 획 하나 추가", timed { store.save(added, previous = doc) }.second)
        doc = added
        val grown = doc.copy(sheets = doc.sheets + doc.newSheet(doc.sheets.size))
        val (ms, savePeak) = peakHeap { timed { store.save(grown, previous = doc) }.second }
        report.ms("저장: 쪽 하나 추가(공책 전체 다시 쓰기)", ms)
        report.bytes("전체 다시 쓰는 중 힙 최대 증가", savePeak)
        assertEquals(pages + 1, store.load(id)!!.sheets.size)
        screen.recycle()
        report.write()
    }

    @Test fun densePage() = if (full) notebook("dense", "빽빽한 쪽", 1, 5000, 200)
        else notebook("dense", "빽빽한 쪽", 1, 100, 40)

    @Test fun thickNotebook100() = if (full) notebook("thick100", "두꺼운 공책(비교용)", 100, 300, 40)
        else notebook("thick100", "두꺼운 공책(비교용)", 3, 20, 20)

    @Test fun thickNotebook500() = if (full) notebook("thick500", "두꺼운 공책", 500, 300, 40)
        else notebook("thick500", "두꺼운 공책", 6, 20, 20)

    @Test fun largeTextbook() {
        val pages = if (full) 1000 else 5
        val width = if (full) 1240 else 120
        val height = if (full) 1754 else 170
        // 실제 300dpi 흑백 스캔처럼 쪽당 약 0.5MB가 되도록 잡티를 넣는다.
        val jpeg = PerfFixtures.scanJpeg(width, height, noise = 40, quality = 72)
        pdfBook("textbook", "큰 교재", pages, jpeg, width, height, 595f, 842f)
    }

    @Test fun largeScanPage() {
        val width = if (full) 3508 else 140
        val height = if (full) 4961 else 198
        val jpeg = PerfFixtures.scanJpeg(width, height, noise = 40)
        val report = pdfBook("scanpage", "큰 쪽(A3, ${width}×${height} 스캔)", 1, jpeg, width, height, 842f, 1191f)
        val photo = File(context.cacheDir, "scan.jpg").apply { writeBytes(jpeg) }
        var bitmap: Bitmap? = null
        report.ms("같은 그림을 그림 요소로: 화면용 해독(1/3)", median(3) {
            bitmap = BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply {
                inSampleSize = (maxOf(width, height) / 1600).coerceAtLeast(1)
            })
        })
        report.bytes("화면용 그림 비트맵", bitmap!!.byteCount.toLong())
        report.ms("같은 그림 글자 인식용 해독(긴 변 최대 4096)", median(3) { bitmap = readPhoto(photo) })
        report.bytes("글자 인식용 비트맵", bitmap!!.byteCount.toLong())
        report.write()
    }

    private fun pdfBook(name: String, title: String, pages: Int, jpeg: ByteArray, width: Int, height: Int,
        pageWidth: Float, pageHeight: Float): PerfReport {
        val report = PerfReport(name, "$title (PDF ${pages}쪽)")
        val source = File(context.cacheDir, "source.pdf")
        PerfFixtures.scanPdf(source, pages, jpeg, width, height, pageWidth, pageHeight)
        report.bytes("PDF 파일 크기", source.length())
        val store = openStore()
        val temp = File(context.cacheDir, "staged.pdf")

        // 가져오기: NotesModel.bookPdf와 같은 순서.
        var pdfId = ""
        report.ms("가져오기: 복사+SHA-256", timed { pdfId = runBlocking { context.stagePdf(Uri.fromFile(source), temp) } }.second)
        var doc = Document(Note(title = "PDF 시험"), emptyList())
        val (readMs, readPeak) = peakHeap {
            timed {
                context.openBookPdf(temp).use { pdf ->
                    doc = doc.insertPdf(-1, pdf.bookPages(pdfId, null) {})
                }
            }.second
        }
        report.ms("가져오기: PDFBox로 쪽 정보 읽기", readMs)
        report.bytes("가져오기: 쪽 정보 읽는 중 힙 최대 증가", readPeak)
        val target = pdfFile(context.filesDir, pdfId).apply { parentFile!!.mkdirs() }
        assertTrue(temp.renameTo(target))
        report.ms("가져오기: 공책 저장", timed { store.save(doc) }.second)

        val reopened = openStore()
        val base = usedHeap()
        var loaded: Document? = null
        report.ms("열기: 공책 읽기(PDF 그리기 제외)", timed { loaded = reopened.load(doc.note.id) }.second)
        report.bytes("읽은 뒤 남는 힙", usedHeap() - base)
        val open = loaded!!
        assertEquals(pages, open.sheets.size)

        // 화면의 PDF 그림은 Android PdfRenderer가 그린다. 이 시험 환경에서 안 되면 그대로 적는다.
        try {
            AndroidPages(target).use { system ->
                for (edge in if (full) listOf(1920, 3072) else listOf(256)) {
                    var bitmap: Bitmap? = null
                    report.ms("시스템 PdfRenderer 첫 쪽(긴 변 $edge)", timed { bitmap = system.render(0, edge) }.second)
                    report.bytes("그 비트맵", bitmap!!.byteCount.toLong())
                    bitmap!!.recycle()
                }
            }
        } catch (e: Throwable) {
            report.row("시스템 PdfRenderer 그리기", "실행하지 못함(${e.javaClass.simpleName})")
        }

        // 글자 위치: 쪽을 볼 때마다 저장된 것이 없으면 PDF 전체를 PDFBox로 다시 연다.
        val (textMs, textPeak) = peakHeap { timed { context.cacheText(open.sheets.first().page) }.second }
        report.ms("첫 쪽 글자 위치 뽑기", textMs)
        report.bytes("글자 위치 뽑는 중 힙 최대 증가", textPeak)
        report.ms("가운데 쪽 글자 위치 뽑기", timed { context.cacheText(open.sheets[pages / 2].page) }.second)
        report.ms("뽑아 둔 쪽 다시 보기", median(5) { context.cacheText(open.sheets.first().page) })
        report.ms("앱 시작 때 색인 확인(ensureIndex)", median(3) { reopened.ensureIndex() })

        val extra = PerfFixtures.stroke(open.sheets.first().activeId, 0, 40, pageWidth, pageHeight, kotlin.random.Random(1))
        val written = open.copy(sheets = listOf(open.sheets.first().copy(strokes = listOf(extra))) + open.sheets.drop(1))
        report.ms("저장: 획 하나 추가", timed { reopened.save(written, previous = open) }.second)
        val grown = written.copy(sheets = written.sheets + written.newSheet(written.sheets.size))
        report.ms("저장: 쪽 하나 추가(공책 전체 다시 쓰기)", timed { reopened.save(grown, previous = written) }.second)
        report.write()
        return report
    }
}
