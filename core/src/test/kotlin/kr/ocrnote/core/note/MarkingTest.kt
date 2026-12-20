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
}
