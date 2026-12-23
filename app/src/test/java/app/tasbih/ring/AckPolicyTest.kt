package app.tasbih.ring

import app.tasbih.ring.AckPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AckPolicyTest {
    private val p = AckPolicy(maxAcks = 3, windowMs = 1_000)

    @Test fun acksEachNewTickOnce() {
        assertEquals(Decision.Send, p.decide("1", 0, true))
        assertTrue(p.decide("1", 10, true) is Decision.Skip)
        assertEquals(Decision.Send, p.decide("2", 20, true))
    }

    @Test fun disabledOrNoTickSkips() {
        assertTrue(p.decide("1", 0, false) is Decision.Skip)
        assertTrue(p.decide(null, 0, true) is Decision.Skip)
    }

    @Test fun rateLimitTripsAndBlocksUntilReset() {
        assertEquals(Decision.Send, p.decide("1", 0, true))
        assertEquals(Decision.Send, p.decide("2", 100, true))
        assertEquals(Decision.Send, p.decide("3", 200, true))
        assertTrue(p.decide("4", 300, true) is Decision.Skip)
        assertTrue(p.tripped)
        assertTrue(p.decide("5", 5_000, true) is Decision.Skip)
        p.reset()
        assertEquals(Decision.Send, p.decide("5", 5_000, true))
    }

    @Test fun blockLiftsAfterCooldown() {
        p.decide("1", 0, true); p.decide("2", 100, true); p.decide("3", 200, true)
        assertTrue(p.decide("4", 300, true) is Decision.Skip)
        assertTrue(p.decide("5", 29_000, true) is Decision.Skip)
        assertEquals(Decision.Send, p.decide("6", 30_300, true))
        assertTrue(!p.tripped)
    }

    @Test fun windowSlides() {
        p.decide("1", 0, true)
        p.decide("2", 100, true)
        p.decide("3", 200, true)
        assertEquals(Decision.Send, p.decide("4", 1_050, true))
    }

    /** На кольце tick постоянен в пределах записи: подтверждаем каждое новое сообщение. */
    @Test fun sameTickDifferentCountIsAcked() {
        assertEquals(Decision.Send, p.decide("8866807", 0, true, key = "8866807|1"))
        assertEquals(Decision.Send, p.decide("8866807", 100, true, key = "8866807|2"))
        assertTrue(p.decide("8866807", 150, true, key = "8866807|2") is Decision.Skip)
    }

    @Test fun resetAllowsSameTickAgain() {
        p.decide("1", 0, true)
        p.reset()
        assertEquals(Decision.Send, p.decide("1", 10, true))
    }
}
