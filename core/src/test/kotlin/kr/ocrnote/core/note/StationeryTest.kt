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
}
