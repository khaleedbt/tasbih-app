package app.tasbih.session

import app.tasbih.data.RingDayEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingTallyTest {
    private val d1 = "2026-01-01"
    private val d2 = "2026-01-02"

    @Test fun firstValueStartsDay() {
        val r = RingTally.apply(null, null, d1, 500, taps = 0, offline = false, now = 1)!!
        assertEquals(0, r.taps)
        assertEquals(500, r.lastValue)
    }

    @Test fun tapsAreAdded() {
        val day = RingDayEntity(d1, 3, 0, 500, 1)
        val r = RingTally.apply(day, day, d1, 504, taps = 4, offline = false, now = 2)!!
        assertEquals(7, r.taps)
        assertEquals(504, r.lastValue)
    }

    @Test fun nothingChanged() {
        val day = RingDayEntity(d1, 3, 0, 500, 1)
        assertNull(RingTally.apply(day, day, d1, 500, taps = 0, offline = false, now = 2))
    }

    @Test fun offlineTapsGoToNewDay() {
        val day = RingDayEntity(d1, 3, 0, 500, 1)
        val r = RingTally.apply(day, null, d2, 600, taps = 100, offline = true, now = 2)!!
        assertEquals(d2, r.day)
        assertEquals(100, r.taps)
        assertEquals(100, r.offlineTaps)
    }
}
