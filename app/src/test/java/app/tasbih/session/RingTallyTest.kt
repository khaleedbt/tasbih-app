package app.tasbih.session

import app.tasbih.data.RingDayEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingTallyTest {
    private val d1 = "2026-01-01"
    private val d2 = "2026-01-02"

    @Test fun firstValueIsBaseline() {
        val r = RingTally.apply(null, null, d1, 500, offline = false, now = 1)!!
        assertEquals(0, r.taps)
        assertEquals(500, r.lastValue)
    }

    @Test fun growthAddsDifference() {
        val day = RingDayEntity(d1, 3, 0, 500, 1)
        val r = RingTally.apply(day, day, d1, 504, offline = false, now = 2)!!
        assertEquals(7, r.taps)
        assertEquals(504, r.lastValue)
    }

    @Test fun duplicateChangesNothing() {
        val day = RingDayEntity(d1, 3, 0, 500, 1)
        assertNull(RingTally.apply(day, day, d1, 500, offline = false, now = 2))
    }

    @Test fun snapshotGrowthIsOffline() {
        val day = RingDayEntity(d1, 3, 0, 500, 1)
        val r = RingTally.apply(day, null, d2, 600, offline = true, now = 2)!!
        assertEquals(d2, r.day)
        assertEquals(100, r.taps)
        assertEquals(100, r.offlineTaps)
    }

    @Test fun resetCountsNewValue() {
        val day = RingDayEntity(d1, 10, 0, 500, 1)
        val r = RingTally.apply(day, day, d1, 4, offline = false, now = 2)!!
        assertEquals(14, r.taps)
        assertEquals(4, r.lastValue)
    }
}
