package kr.ocrnote.core.note

import java.time.ZonedDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReviewTest {
    @Test fun intervals() {
        assertEquals(listOf(1,3,7,14,28), generateSequence(0) { nextInterval(it, Recall.KNOWN) }.drop(1).take(5).toList())
        assertEquals(365, nextInterval(365, Recall.KNOWN))
        assertEquals(1, nextInterval(0, Recall.UNSURE))
        assertEquals(7, nextInterval(14, Recall.UNSURE))
        assertEquals(1, nextInterval(14, Recall.FORGOT))
    }

    @Test fun localTimeAcrossClockChange() {
        val now = ZonedDateTime.parse("2026-03-07T20:00-05:00[America/New_York]")
        assertEquals(now, nextReminder(now.minusMinutes(1), 1200))
        assertEquals(now.plusHours(23), nextReminder(now, 1200))
    }
}
