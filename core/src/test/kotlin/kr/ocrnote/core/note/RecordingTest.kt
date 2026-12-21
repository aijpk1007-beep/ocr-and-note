package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RecordingTest {
    @Test fun strokeStartRewindsPointTimes() {
        assertEquals(7000, strokeStartMs(10_000, listOf(0, 1000, 2000)))
        assertEquals(0, strokeStartMs(500, listOf(0, 900)))
    }

    @Test fun seekStaysInsideRecording() {
        assertEquals(0, seekPosition(4000, -SKIP_MS, 60_000))
        assertEquals(14_000, seekPosition(4000, SKIP_MS, 60_000))
        assertEquals(60_000, seekPosition(55_000, SKIP_MS, 60_000))
        assertEquals(0, seekPosition(0, SKIP_MS, 0))
    }

    @Test fun speedCyclesWithinRange() {
        assertEquals(1.25f, nextSpeed(1f))
        assertEquals(.75f, nextSpeed(2f))
        assertEquals(1f, nextSpeed(.75f))
        assertTrue(PLAYBACK_SPEEDS.all { it in .75f..2f })
        assertEquals("1.25배", speedLabel(1.25f))
        assertEquals("2배", speedLabel(2f))
        assertEquals("0.75배", speedLabel(.75f))
    }

    @Test fun clockFormats() {
        assertEquals("0:00", clock(-5))
        assertEquals("1:05", clock(65_900))
        assertEquals("1:02:03", clock(3_723_000))
    }

    @Test fun onlyLaterStrokesOfThePlayingRecordingAreDimmed() {
        val later = Stamp("a", 5000)
        assertTrue(isDimmed(later, "a", 4000, true))
        assertFalse(isDimmed(later, "a", 5000, true))
        assertFalse(isDimmed(later, "b", 0, true))
        assertFalse(isDimmed(null, "a", 0, true))
        assertFalse(isDimmed(later, null, 0, true))
        assertFalse(isDimmed(later, "a", 0, false))
    }

    @Test fun pathRejectsTraversal() {
        val id = "123e4567-e89b-12d3-a456-426614174000"
        assertEquals("recordings/$id.m4a", recordingPath(id))
        assertThrows(IllegalArgumentException::class.java) { recordingPath("../x") }
    }
}
