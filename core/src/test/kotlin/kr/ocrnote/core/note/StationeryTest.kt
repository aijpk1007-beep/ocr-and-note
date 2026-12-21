package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class StationeryTest {
    @Test fun templatesStayInsidePage() {
        for (paper in Stationery.entries) {
            var count = 0
            paper.draw(595f, 842f) { x, y, endX, endY ->
                assertTrue(x in 0f..endX && endX <= 595f && y in 0f..endY && endY <= 842f)
                count++
            }
            assertEquals(paper == Stationery.BLANK || paper == Stationery.SET, count == 0)
        }
    }

    @Test fun tallerPaperKeepsLineSpacing() {
        fun ys(paper: Stationery, h: Float) = buildList {
            paper.draw(595f, h) { _, y, _, endY -> if (y == endY) add(y) }
        }.distinct().sorted()
        for (paper in listOf(Stationery.LINED, Stationery.GRID, Stationery.MUSIC)) {
            val a4 = ys(paper, 842f)
            val tall = ys(paper, 952f)
            assertTrue(tall.size > a4.size)
            assertEquals(a4, tall.take(a4.size))
        }
    }
}
