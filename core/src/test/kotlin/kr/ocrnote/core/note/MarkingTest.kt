package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class MarkingTest {
    private val rows = listOf(0f, 20f).map { PdfBox("가나다라", 0f, it, 40f, it+10).cells() }
    private fun stroke(vararg points: InkPoint) = InkPoints(points.toList())

    @Test fun shortFontMetricsStillCoverTheCell() {
        val cell = pdfCell("글", 12f, 100f, 20f, 10f, 20f)
        assertEquals(20f, cell.bottom - cell.top, .0001f)
        assertTrue(cell.bottom > 100f)
        assertEquals(PdfBox("글", 10f, 20f, 110f, 70f),
            PdfBox("글", 0f, 0f, 1f, 1f).place(10f, 20f, 100f, 50f))
    }

    @Test fun tiltedPartialRowAndRoundedBounds() {
        val ink = stroke(InkPoint(12f,2f), InkPoint(29f,9f))
        val mark = marks(ink, 18f, MarkerMode.FIT, rows).single()
        assertEquals(10f, mark.width)
        val path = mark.points.bandOutline(mark.width)
        assertArrayEquals(floatArrayOf(10f, 30f, 0f, 10f), floatArrayOf(path.minOf { it.x }, path.maxOf { it.x },
            path.minOf { it.y }, path.maxOf { it.y }), .0001f)
        assertEquals(mark.points, decodeInk(encodeInk(mark.points)))
        assertEquals(13f, marks(ink, 2f, MarkerMode.UNDERLINE, rows).single().points.samples.first().y)
    }

    @Test fun sparseDiagonalClipsEachRowSeparately() {
        val ink = stroke(InkPoint(2f,2f), InkPoint(38f,28f))
        val result = marks(ink, 8f, MarkerMode.FIT, rows)
        assertEquals(listOf(InkPoint(0f,5f), InkPoint(20f,5f)), result.first().points.samples)
        assertEquals(listOf(InkPoint(20f,25f), InkPoint(40f,25f)), result.last().points.samples)
        assertEquals(2, result.size)
    }

    @Test fun patternedBandStaysWithinRow() {
        val ink = stroke(InkPoint(1f, 5f), InkPoint(39f, 5f)).copy(style = LineStyle.WAVE)
        val mark = marks(ink, 18f, MarkerMode.FIT, rows).single()
        val radius = mark.width / 2
        assertTrue(mark.points.paths(mark.width).single().all {
            it.x in radius-.001f..40f-radius+.001f && it.y in radius-.001f..10f-radius+.001f
        })
    }

    @Test fun horizontalAndFallback() {
        val ink = stroke(InkPoint(30f,3f), InkPoint(19f,50f), InkPoint(5f,7f))
        val straight = marks(ink, 8f, MarkerMode.STRAIGHT, rows)
        assertEquals(listOf(InkPoint(30f,5f), InkPoint(5f,5f)), straight.single().points.samples)
        assertEquals(straight, marks(ink, 8f, MarkerMode.FIT, emptyList()))
        assertEquals(ink, marks(ink, 8f, MarkerMode.FREE, rows).single().points)
    }

    @Test fun stylesAndEncoding() {
        val ink = stroke(InkPoint(0f,0f), InkPoint(3f,0f), InkPoint(24f,0f))
        for (style in LineStyle.entries) {
            val styled = ink.copy(style = style)
            assertEquals(styled, decodeInk(encodeInk(styled)))
            val paths = styled.paths(2f)
            when (style) {
                LineStyle.SOLID -> assertEquals(ink.samples, paths.single())
                LineStyle.WAVE -> {
                    assertEquals(2f, paths.single().maxOf { it.y })
                    assertEquals(-2f, paths.single().minOf { it.y })
                }
                LineStyle.DOUBLE -> assertEquals(listOf(2f,-2f), paths.map { it.first().y })
                LineStyle.DOT -> assertArrayEquals(floatArrayOf(0f,5f,10f,15f,20f), paths.map { it.first().x }.toFloatArray(), .0001f)
                LineStyle.DASH -> assertArrayEquals(floatArrayOf(8f,22f), paths.map { it.last().x }.toFloatArray(), .0001f)
            }
        }
    }

    @Test fun oldInkStillLoads() {
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(java.util.zip.DeflaterOutputStream(bytes)).use {
            it.writeByte(1)
            it.writeByte(50)
            it.writeInt(1)
            it.writeFloat(3f)
            it.writeFloat(4f)
            it.writeFloat(.5f)
            it.writeInt(0)
        }
        assertEquals(stroke(InkPoint(3f,4f)), decodeInk(bytes.toByteArray()))
    }

    @Test fun reachPaintsOnlyTheLowerPartOfEachRow() {
        val ink = stroke(InkPoint(2f,2f), InkPoint(38f,28f))
        val bands = MarkerReach.entries.map { marks(ink, 8f, MarkerMode.FIT, rows, it) }
        // 줄 높이 10: 전체 10, 아래 절반 5, 아래 1/3. 모두 줄 아래(10, 30)에 붙는다.
        for ((reach, result) in MarkerReach.entries.zip(bands)) {
            assertEquals(2, result.size)
            assertEquals(10f * reach.fraction, result.first().width, .001f)
            assertEquals(10f, result.first().points.samples.first().y + result.first().width / 2, .001f)
            assertEquals(30f, result.last().points.samples.first().y + result.last().width / 2, .001f)
        }
        val free = stroke(InkPoint(0f,0f), InkPoint(9f,1f))
        assertEquals(4f, marks(free, 8f, MarkerMode.FREE, rows, MarkerReach.HALF).single().width)
        assertEquals(8f, marks(free, 8f, MarkerMode.STRAIGHT, rows, MarkerReach.FULL).single().width)
    }

    // 칠하는 도중(점이 늘어나는 중간 상태)에도 줄마다 한 칸만 나온다: 같은 줄을 오가며 칠해도 겹친 칸이 없다.
    @Test fun midStrokePreviewIsOneRectanglePerRow() {
        val samples = listOf(InkPoint(2f,4f), InkPoint(38f,5f), InkPoint(3f,6f), InkPoint(37f,5f), InkPoint(2f,24f), InkPoint(38f,25f))
        for (n in 1..samples.size) {
            val result = marks(stroke(*samples.take(n).toTypedArray()), 8f, MarkerMode.FIT, rows)
            val tops = result.map { it.points.samples.first().y }
            assertEquals(tops.distinct().size, tops.size)
            assertTrue(result.size <= 2)
        }
    }

    @Test fun tapesTouchingOnTheSameLineOpenTogether() {
        val tapes = listOf(TapeBox("a", 0f, 0f, 40f, 12f), TapeBox("b", 44f, 1f, 90f, 13f),
            TapeBox("c", 94f, 0f, 120f, 12f), TapeBox("far", 200f, 0f, 230f, 12f), TapeBox("below", 0f, 40f, 40f, 52f))
        assertEquals(setOf("a", "b", "c"), tapeGroup(tapes, "c"))
        assertEquals(setOf("a", "b", "c"), tapeGroup(tapes, "a"))
        assertEquals(setOf("far"), tapeGroup(tapes, "far"))
        assertEquals(setOf("below"), tapeGroup(tapes, "below"))
        assertEquals(setOf("missing"), tapeGroup(tapes, "missing"))
    }
}
