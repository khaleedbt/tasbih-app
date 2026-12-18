package app.tasbih.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RingTimestampTest {
    @Test fun formatsSeventeenDigitsWithMillis() {
        val ts = RingTimestamp.format(LocalDateTime.of(2026, 3, 7, 9, 5, 4, 12_000_000))
        assertEquals("20260307090504012", ts)
        assertEquals(17, ts.length)
    }

    @Test fun detectsTimestamps() {
        assertTrue(RingTimestamp.looksLikeTimestamp("20260307090504012"))
        assertFalse(RingTimestamp.looksLikeTimestamp("2026030709050401"))
        assertFalse(RingTimestamp.looksLikeTimestamp("12345678901234567"))
        assertFalse(RingTimestamp.looksLikeTimestamp("2026030709050401x"))
    }
}
