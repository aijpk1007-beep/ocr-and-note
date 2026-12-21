package kr.ocrnote.ui.note

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import kr.ocrnote.ChiselWet
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Task043Test {
    private val ink = 0xff173355.toInt()
    private val matrix = android.graphics.Matrix()
    private val renderer by lazy {
        @Suppress("RestrictedApi")
        CanvasStrokeRenderer.create(forcePathRendering = true)
    }

    private fun stroke(samples: List<InkPoint>, nib: Nib, width: Float = 8f, color: Int = ink) =
        Stroke(layerId = "l", z = 0, tool = if (nib == Nib.HIGHLIGHT) InkTool.HIGHLIGHTER else InkTool.PEN,
            color = color, width = width, points = InkPoints(samples, 30, nib = nib, smoothing = 30))

    private fun render(line: Stroke, w: Int = 240, h: Int = 100) =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { line.trace().draw(Canvas(it), renderer, matrix) }

    // 좌우로 빠르게 오가며 조금씩 내려가는 지그재그. 필압도 들쭉날쭉하다.
    private val zigzag = (0..10).flatMap { leg ->
        (0..8).map { i ->
            val x = if (leg % 2 == 0) 30f + i * 20 else 190f - i * 20
            InkPoint(x, 30f + leg * 3 + i * 3f / 9, if (i % 2 == 0) .45f else .6f, 4)
        }
    }

    @Test fun zigzagHasOneColorWhereItCoversItself() {
        for (nib in Nib.entries) {
            val color = if (nib == Nib.HIGHLIGHT) 0xffffcc00.toInt() else ink
            val bitmap = render(stroke(zigzag, nib, 14f, color))
            // 겹침이 두껍게 쌓이는 가운데 부분의 불투명한 안쪽 픽셀은 모두 같은 색이어야 한다.
            val alphas = (80..140).flatMap { x -> (40..52).map { y -> Color.alpha(bitmap.getPixel(x, y)) } }
            val full = alphas.max()
            assertTrue("$nib $full", full > 0)
            assertEquals("$nib", full, alphas.min())
        }
    }

    // 앞 버퍼에는 달라진 곳만 덧칠한다. 그 결과가 처음부터 끝까지, 펜을 뗀 뒤 저장된 획과 픽셀이 같아야 한다.
    @Test fun frontBufferCalligraphyMatchesTheSavedStroke() {
        val zoom = 2.5f
        val origin = IntOffset(13, 7)
        val wave = (0..90).map { InkPoint(12f + it, 40f + 20 * sin(it / 6f), .3f + it % 5 * .15f, 4) }
        for (path in listOf(zigzag, wave, circle(80, 50, 30), listOf(InkPoint(40f, 40f)))) {
            val wet = ChiselWet(30, 45, origin)
            val front = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888)
            val samples = ArrayList<InkPoint>()
            fun patch(predicted: InkPoint?, whole: Boolean = false) {
                wet.patch(samples, predicted, 10f, ink, 30, zoom, whole)?.draw(Canvas(front))
            }
            fun saved(): Bitmap {
                val line = stroke(samples.toList(), Nib.CALLIGRAPHY, 10f)
                val kept = line.copy(points = decodeInk(encodeInk(line.points.copy(angle = 45))))
                return Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888).also {
                    Canvas(it).apply {
                        translate(-origin.x.toFloat(), -origin.y.toFloat())
                        scale(zoom, zoom)
                        kept.trace().draw(this, renderer, matrix)
                    }
                }
            }
            for ((i, p) in path.withIndex()) {
                val previous = samples.lastOrNull()
                samples.add(p)
                patch(previous?.let { p.predictFrom(it) })
                // 그리는 중: 다른 곳은 선 가장자리의 옅은 번짐뿐이다(남은 조각이나 빈틈이 없다).
                if (i % 17 == 0) {
                    patch(null)
                    val expected = saved()
                    val worst = (0 until 600).maxOf { x -> (0 until 300).maxOf { y ->
                        abs(Color.alpha(front.getPixel(x, y)) - Color.alpha(expected.getPixel(x, y)))
                    } }
                    assertTrue("wet $i $worst", worst < 96)
                }
            }
            // 펜 떼기: 예측 없이 전체를 다시 칠하면 저장된 획과 똑같다.
            patch(null, whole = true)
            assertTrue("${path.size}", front.sameAs(saved()))
        }
    }

    // 점이 늘어나는 획을 trace()로 그려도 저장 뒤 다시 읽은 것과 같아야 한다(안드로이드 9 이하).
    @Test fun wetCalligraphyMatchesTheSavedStroke() {
        val samples = ArrayList<InkPoint>()
        val line = stroke(samples, Nib.CALLIGRAPHY, 10f).let { it.copy(points = it.points.copy(angle = 45)) }
        var wet = render(line)
        for (p in zigzag) {
            samples.add(p)
            wet = render(line)
        }
        val saved = render(line.copy(points = decodeInk(encodeInk(line.points))))
        assertTrue(wet.sameAs(saved))
        assertTrue(line.trace().meshes.isEmpty())
    }

    // 같은 글과 도형을 펜마다 재생한 비교 사진.
    private fun poly(vararg xy: Int): List<InkPoint> {
        val corners = xy.toList().chunked(2)
        val out = mutableListOf<InkPoint>()
        corners.zipWithNext { a, b ->
            for (i in 0..11) out += InkPoint(a[0] + (b[0] - a[0]) * i / 12f, a[1] + (b[1] - a[1]) * i / 12f, dt = 6)
        }
        out += InkPoint(corners.last()[0].toFloat(), corners.last()[1].toFloat(), dt = 6)
        return out.mapIndexed { i, p ->
            p.copy(pressure = .25f + .6f * sin(PI.toFloat() * (i + 1) / (out.size + 1)))
        }
    }

    private fun circle(x: Int, y: Int, r: Int) = (0..48).map {
        val a = it * 2 * PI.toFloat() / 48 - PI.toFloat() / 2
        InkPoint(x + r * cos(a), y + r * sin(a), .55f, 6)
    }

    // 안녕하세요. 반갑습니다. 를 획 단위로 적는다. 한 글자는 18×24 칸.
    private fun text(): List<List<InkPoint>> {
        val strokes = mutableListOf<List<InkPoint>>()
        var left = 0
        fun p(vararg v: Int) {
            strokes += poly(*IntArray(v.size) { v[it] + if (it % 2 == 0) left else 0 })
        }
        fun o(x: Int, y: Int, r: Int) { strokes += circle(left + x, y, r) }
        fun syllable(draw: () -> Unit) { draw(); left += 24 }
        fun dot() { p(1, 21, 3, 23); left += 12 }
        syllable { o(5, 6, 4); p(13, 0, 13, 14); p(13, 7, 17, 7); p(3, 13, 3, 21, 17, 21) } // 안
        syllable { p(2, 1, 2, 10, 9, 10); p(13, 0, 13, 15); p(9, 4, 13, 4); p(9, 8, 13, 8); o(10, 19, 4) } // 녕
        syllable { p(5, 1, 7, 3); p(1, 6, 12, 6); o(6, 14, 4); p(14, 0, 14, 23); p(14, 11, 18, 11) } // 하
        syllable { p(7, 2, 6, 9, 1, 18); p(6, 9, 11, 18); p(12, 0, 12, 23); p(8, 10, 12, 10); p(17, 0, 17, 23) } // 세
        syllable { o(9, 6, 5); p(5, 12, 5, 19); p(12, 12, 12, 19); p(0, 19, 18, 19) } // 요
        dot()
        left += 8
        syllable { p(2, 1, 2, 11, 10, 11, 10, 1); p(2, 6, 10, 6); p(14, 0, 14, 14); p(14, 7, 18, 7); p(4, 14, 4, 22, 17, 22) } // 반
        syllable { p(2, 2, 10, 2, 7, 10); p(14, 0, 14, 12); p(14, 6, 18, 6); p(4, 14, 4, 23, 14, 23, 14, 14); p(4, 18, 14, 18) } // 갑
        syllable { p(9, 0, 3, 6); p(8, 2, 15, 6); p(0, 10, 18, 10); p(3, 14, 3, 23, 15, 23, 15, 14); p(3, 18, 15, 18) } // 습
        syllable { p(1, 1, 1, 12, 10, 12); p(15, 0, 15, 23) } // 니
        syllable { p(10, 2, 1, 2, 1, 16, 11, 16); p(15, 0, 15, 23); p(15, 9, 19, 9) } // 다
        dot()
        return strokes
    }

    private val shapes = listOf(
        poly(0, 12, 26, 12), poly(44, 0, 44, 26), poly(84, 0, 66, 26), poly(96, 0, 114, 26),
        poly(128, 0, 150, 26), poly(150, 0, 128, 26), poly(164, 1, 190, 1, 190, 25, 164, 25, 164, 1),
        circle(218, 13, 13),
        poly(244, 2, 262, 24, 266, 2, 284, 24, 288, 2, 306, 24, 310, 2, 328, 24, 332, 2),
    )

    private fun save(bitmap: Bitmap, name: String) {
        val file = File("build/outputs/roborazzi/043-$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun Canvas.write(nib: Nib, strokes: List<List<InkPoint>>, width: Float, scale: Float, x: Float, y: Float) {
        save()
        scale(scale, scale)
        for (path in strokes) {
            val line = stroke(path.map { it.copy(x = it.x + x, y = it.y + y) }, nib, width)
            line.trace().draw(this, renderer, android.graphics.Matrix().apply { setScale(scale, scale) })
        }
        restore()
    }

    @Test fun comparisonPhotos() {
        val nibs = Nib.pens
        val photo = Bitmap.createBitmap(1440, nibs.size * 280 + 20, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.WHITE)
            val caption = android.graphics.Paint(1).apply { color = ink; textSize = 32f }
            nibs.forEachIndexed { i, nib ->
                val top = i * 70f
                drawText(nib.label, 24f, (top + 12) * 4, caption)
                write(nib, text(), 2.2f, 4f, 40f, top + 8)
                write(nib, shapes, 2.2f, 4f, 14f, top + 40)
            }
        }
        save(photo, "pens-light")

        val zoom = Bitmap.createBitmap(1800, 640, Bitmap.Config.ARGB_8888)
        Canvas(zoom).apply {
            drawColor(Color.WHITE)
            write(Nib.CALLIGRAPHY, text().take(23), 2.4f, 10f, 4f, 3f)
            write(Nib.CALLIGRAPHY, shapes, 3f, 5f, 14f, 80f)
        }
        save(zoom, "calligraphy-zoom")
    }
}
