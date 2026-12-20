package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PageFitTest {
    @Test fun portraitLandscapeAndSplit() {
        for ((w, h) in listOf(390f to 740f, 1152f to 1740f, 1840f to 1050f, 900f to 980f)) {
            for ((pw, ph) in listOf(210f to 297f, 297f to 210f, 500f to 500f)) {
                val fit = pageFit(w, h, pw, ph)
                assertEquals(w - 6f, fit.width)
                val width = fit.width * fit.wholeZoom
                assertEquals(minOf(w - 6f, (h - 6f) * pw / ph), width, .001f)
            }
        }
    }
}
