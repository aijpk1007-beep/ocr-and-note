package kr.ocrnote.core.note

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class ChiselTest {
    private val width = 20f
    private fun line(degrees: Float) = (0..40).map {
        val a = degrees * PI.toFloat() / 180
        InkPoint(100 + cos(a) * it * 3, 100 + sin(a) * it * 3, .5f, 4)
    }

    // 획 가운데에서 진행 방향에 수직인 폭.
    private fun thickness(degrees: Float, angle: Int): Float {
        val a = degrees * PI.toFloat() / 180
        val across = Chisel.outline(line(degrees), width, 0, 0, angle).flatten()
            .map { -(it.x - 100) * sin(a) + (it.y - 100) * cos(a) }
        return across.max() - across.min()
    }

    @Test fun thinAlongTheNibAndFullAcrossIt() {
        for (angle in listOf(0, Chisel.DEFAULT_ANGLE, 30, 60, 90)) {
            assertTrue(thickness(angle.toFloat(), angle) <= width * .1f, "along $angle")
            assertTrue(thickness(angle + 90f, angle) >= width * .9f, "across $angle")
        }
    }

    @Test fun endsAreCutAtTheNibAngle() {
        for (angle in listOf(8, 15, 30, 45)) {
            val polygons = Chisel.outline(line(0f), width, 0, 0, angle)
            // 끝에서 가장 긴 변이 잘린 면이다.
            val end = polygons.last()
            val edge = end.indices.map { end[it] to end[(it + 1) % end.size] }
                .filter { (a, b) -> (a.x + b.x) / 2 > 219.5f }
                .maxBy { (a, b) -> hypot(b.x - a.x, b.y - a.y) }
            val (a, b) = edge
            val measured = (atan2(b.y - a.y, b.x - a.x) * 180 / PI.toFloat() + 180) % 180
            assertEquals(angle.toFloat(), measured, 1f)
        }
    }

    @Test fun everyPolygonWindsTheSameWaySoOverlapsNeverCancel() {
        val zigzag = (0..200).map { InkPoint(it % 40 * 3f, 50f + it / 8f, .5f, 2) }
        for (polygon in Chisel.outline(zigzag, width, 30, 30)) {
            var area = 0f
            polygon.indices.forEach {
                val a = polygon[it]
                val b = polygon[(it + 1) % polygon.size]
                area += a.x * b.y - b.x * a.y
            }
            assertTrue(area > 0)
        }
    }

    @Test fun pressureChangesTheWidthOnlyALittle() {
        assertEquals(.7f, Chisel.pressureScale(0f, 30), 1e-4f)
        assertEquals(1.15f, Chisel.pressureScale(1f, 100), 1e-4f)
        assertEquals(1f, Chisel.pressureScale(1f, 0), 1e-4f)
    }

    @Test fun growingStrokeGivesTheSameOutlineAsTheWholeStroke() {
        val samples = (0..60).map { InkPoint(it * 3f, 40f + it % 7 * 2f, .3f + it % 5 * .15f, 4, .8f + it % 4 * .2f) }
        for (first in listOf(1, 2, 5)) {
            val stream = Chisel.Stream(width, 30, 60, 8)
            var shown = emptyList<List<InkPoint>>()
            for (n in first..samples.size) {
                val seen = samples.take(n)
                // 다음 번에 사라지는 예측 점을 하나 붙여도 결과가 같아야 한다.
                val guess = seen.last().copy(x = seen.last().x + 9)
                val from = stream.update(seen + guess, n)
                assertEquals(shown.take(from), stream.polygons.take(from), "kept $n")
                assertEquals(Chisel.outline(seen + guess, width, 30, 60, 8), stream.polygons, "predicted $n")
                stream.update(seen)
                assertEquals(Chisel.outline(seen, width, 30, 60, 8), stream.polygons, "length $n")
                shown = stream.polygons.toList()
            }
        }
    }

    @Test fun smoothingKeepsTheExactEnds() {
        val shaky = (0..20).map { InkPoint(it * 4f, if (it % 2 == 0) 0f else 2f, .5f, 4) }
        val rough = Chisel.outline(shaky, width, 0, 0)
        val smooth = Chisel.outline(shaky, width, 0, 100)
        fun edge(p: List<List<InkPoint>>) = p.first().minOf { it.x } to p.last().maxOf { it.x }
        assertEquals(edge(rough), edge(smooth))
    }

    @Test fun angleSurvivesReloadAndDefaultKeepsTheOldBytes() {
        val plain = InkPoints(line(0f), nib = Nib.CALLIGRAPHY)
        val turned = plain.copy(angle = 45)
        assertEquals(plain, decodeInk(encodeInk(plain)))
        assertEquals(turned, decodeInk(encodeInk(turned)))
        // 30도로 적은 획은 30도로, 표기가 없는 획은 새 기본값(8도)으로 읽는다.
        assertEquals(30, decodeInk(encodeInk(plain.copy(angle = 30))).angle)
        assertEquals(8, decodeInk(encodeInk(plain)).angle)
        // 다른 펜에는 각도를 적지 않는다.
        val ball = InkPoints(line(0f), nib = Nib.BALL, angle = 45)
        assertTrue(encodeInk(ball).contentEquals(encodeInk(ball.copy(angle = Chisel.DEFAULT_ANGLE))))
    }
}
