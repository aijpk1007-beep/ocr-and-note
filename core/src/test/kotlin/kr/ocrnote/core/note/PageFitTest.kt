package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageFitTest {
    @Test fun portraitLandscapeAndSplit() {
        for ((w, h) in listOf(390f to 740f, 1152f to 1740f, 1840f to 1050f, 900f to 980f)) {
            for ((pw, ph) in listOf(210f to 297f, 297f to 210f, 500f to 500f)) {
                val fit = pageFit(w, h, pw, ph)
                assertEquals(w - 2 * PAGE_GUTTER, fit.width)
                val width = fit.width * fit.wholeZoom
                assertEquals(minOf(w - 8f, (h - 8f) * pw / ph), width, .001f)
            }
        }
    }

    @Test fun screenPaperKeepsDeviceRatio() {
        for ((w, h) in listOf(1848 to 2960, 2960 to 1848)) {
            assertEquals(PAGE_WIDTH * 2960 / 1848, screenPaperHeight(w, h), .001f)
        }
        assertEquals(PAGE_HEIGHT, screenPaperHeight(0, 0))
    }

    @Test fun twoFingerDoubleTap() {
        val taps = TwoFingerTaps()
        assertFalse(taps.finished(0, 100, 2, false))
        assertTrue(taps.finished(200, 300, 2, false))
        // 세 번째 톡은 새로 시작한다.
        assertFalse(taps.finished(400, 500, 2, false))
        assertFalse(taps.finished(1000, 1100, 2, false))
        for ((fingers, moved) in listOf(1 to false, 3 to false, 2 to true)) {
            assertFalse(taps.finished(2000, 2100, 2, false))
            assertFalse(taps.finished(2200, 2300, fingers, moved))
            assertFalse(taps.finished(2350, 2400, 2, false))
            taps.finished(3000, 3001, 0, true)
        }
        // 오래 누른 것은 톡이 아니다.
        assertFalse(taps.finished(4000, 4100, 2, false))
        assertFalse(taps.finished(4200, 4900, 2, false))
    }
}
