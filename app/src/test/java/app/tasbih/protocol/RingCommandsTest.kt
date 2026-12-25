package app.tasbih.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class RingCommandsTest {
    private val ts = "20261219103000123"

    @Test fun diagnosticCommands() {
        assertEquals("P02,$ts", RingCommands.deviceInfo(ts))
        assertEquals("P12,$ts", RingCommands.counterSnapshot(ts))
        assertEquals("P13,$ts", RingCommands.capabilities(ts))
    }

    @Test fun ackEchoesTickVerbatim() {
        assertEquals("P07,$ts,0042", RingCommands.counterAck(ts, "0042"))
    }

    @Test fun startTaskFormat() {
        assertEquals("P19,$ts,1,100,7,2,0,0,0", RingCommands.startTask(ts, goal = 100, taskId = 7))
    }

    @Test(expected = IllegalArgumentException::class)
    fun startTaskRejectsZeroGoal() {
        RingCommands.startTask(ts, goal = 0, taskId = 1)
    }

    @Test fun encodeIsPlainUtf8WithoutTerminator() {
        val bytes = RingCommands.encode("P02,$ts")
        assertArrayEquals("P02,$ts".toByteArray(Charsets.US_ASCII), bytes)
        assertEquals(21, bytes.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsNewline() {
        RingCommands.encode("P02,$ts\n")
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsNul() {
        RingCommands.encode("P02,$ts\u0000")
    }

    @Test fun zikrReminderOnAndOff() {
        assertEquals("P11,T,120,10:00#22:00", RingCommands.zikrReminder("T", 120, "10:00", "22:00"))
        assertEquals("P11,T,0", RingCommands.zikrReminder("T", 0, "", ""))
    }

    @Test(expected = IllegalArgumentException::class) fun zikrReminderRejectsBadTime() {
        RingCommands.zikrReminder("T", 60, "25:00", "22:00")
    }

    @Test fun goalFlipScreenOff() {
        assertEquals("P70,T,10000", RingCommands.zikrGoal("T", 10000))
        assertEquals("P03,T", RingCommands.flipScreen("T"))
        assertEquals("P22,T,15", RingCommands.screenOffTime("T", 15))
        assertEquals("P15,T,2", RingCommands.brightness("T", 2))
        assertEquals("P16,T,1", RingCommands.language("T", 1))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { RingCommands.language("T", 13) }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { RingCommands.brightness("T", 3) }
        assertEquals("P25,T", RingCommands.screenConfig("T"))
    }

    @Test fun timeSyncFormat() {
        // Как в iQIBLA Life: 24ч → 0, флаг 1, пояс Double, координаты %.5f с точкой.
        assertEquals("P01,T,0,1,3.0,55.75000,37.62000", RingCommands.timeSync("T", true, 3.0, 55.75, 37.62))
        assertEquals("P01,T,1,1,-5.5,-33.87000,-151.21000", RingCommands.timeSync("T", false, -5.5, -33.87, -151.21))
    }

    @Test fun prayerSettingsFormat() {
        assertEquals("P09,T,1,3,0,55.75000,37.62000,3.0", RingCommands.prayerSettings("T", true, 3, false, 55.75, 37.62, 3.0))
        assertEquals("P09,T,1,12,1,55.75000,37.62000,3.0", RingCommands.prayerSettings("T", true, 12, true, 55.75, 37.62, 3.0))
        assertEquals("P09,T,0", RingCommands.prayerSettings("T", false, 3, false, 0.0, 0.0, 3.0))
    }

    @Test(expected = IllegalArgumentException::class) fun timeSyncRejectsBadLatitude() {
        RingCommands.timeSync("T", true, 3.0, 91.0, 0.0)
    }

    @Test(expected = IllegalArgumentException::class) fun goalMustBePositive() {
        RingCommands.zikrGoal("T", 0)
    }

    @Test fun taskStartAndStop() {
        assertEquals("P19,20260101120000000,1,33,1,2,0,0,0", RingCommands.startTask("20260101120000000", 33, 1))
        assertEquals("P19,20260101120000000,0,33,1,2,0,0,0", RingCommands.stopTask("20260101120000000", 33, 1))
    }

    @Test
    fun customInsertsTimestampAndBlocksDangerous() {
        assertEquals("P24,T,1#1#10", RingCommands.custom(" P24, 1#1#10 ", "T"))
        assertEquals("P20,T", RingCommands.custom("P20", "T"))
        assertEquals(null, RingCommands.custom("P10,aa", "T"))
        assertEquals(null, RingCommands.custom("P66,1", "T"))
        assertEquals(null, RingCommands.custom("Q13", "T"))
        assertEquals(null, RingCommands.custom("hello", "T"))
    }

    @Test
    fun countVibration() {
        assertEquals("P24,T,1#1#33", RingCommands.countVibration("T", true, 33))
        assertEquals("P24,T,0#0#10", RingCommands.countVibration("T", false, 10))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { RingCommands.countVibration("T", true, 1) }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { RingCommands.countVibration("T", true, 10_000) }
    }

    @Test
    fun findPhone() {
        assertEquals("P04,T,1", RingCommands.findPhone("T", true))
        assertEquals("P04,T,0", RingCommands.findPhone("T", false))
    }
}
