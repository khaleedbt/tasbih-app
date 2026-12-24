package app.tasbih.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingMessageParserTest {
    private val ts = "20261219103000123"

    private fun parse(s: String, layout: Q07Layout = Q07Layout()) = RingMessageParser.parse(s, layout)

    // --- Q07

    /** Реальная строка с Zikr Ring Lite 1.1.7. */
    @Test fun realQ07FromRing() {
        val m = parse("Q07,0014,8866807,0,0") as RingMessage.CounterUpdate
        assertEquals(14L, m.count)
        assertEquals("8866807", m.tick)
        assertEquals(0, m.taskStatus)
        assertEquals(0L, m.taskCount)
        assertNull(m.channel)
        assertNull(m.dailyTotal)
        assertNull(m.raw.timestamp)
        assertEquals(false, m.isShort)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun realQ07ZeroAfterRecordClosed() {
        val m = parse("Q07,0000,8690497,0,0") as RingMessage.CounterUpdate
        assertEquals(0L, m.count)
        assertEquals("8690497", m.tick)
    }

    /** Полная форма по iQIBLA Life 2.10.1: задание, итог за день, канал, номер. */
    @Test fun fullQ07WithAllOptionalFields() {
        val m = parse("Q07,0037,9086447,2,0012,9086000,20261219015100,0450,1,3") as RingMessage.CounterUpdate
        assertEquals(37L, m.count)
        assertEquals("9086447", m.tick)
        assertEquals(2, m.taskStatus)
        assertEquals(12L, m.taskCount)
        assertEquals(450L, m.dailyTotal)
        assertEquals("1", m.channel)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun q07WithCustomLayoutAndTimestamp() {
        val layout = Q07Layout(tickIndex = 0, countIndex = 1, channelIndex = 2)
        val m = parse("Q07,$ts,15,37,1", layout) as RingMessage.CounterUpdate
        assertEquals("15", m.tick)
        assertEquals(37L, m.count)
        assertEquals("1", m.channel)
        assertNull(m.taskStatus)
        assertEquals(ts, m.raw.timestamp)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun shortQ07IsCountOnly() {
        val m = parse("Q07,37") as RingMessage.CounterUpdate
        assertTrue(m.isShort)
        assertEquals(37L, m.count)
        assertNull(m.tick)
    }

    @Test fun shortQ07WithTimestampOnly() {
        val m = parse("Q07,$ts,37") as RingMessage.CounterUpdate
        assertTrue(m.isShort)
        assertEquals(37L, m.count)
    }

    @Test fun q07WithoutFields() {
        val m = parse("Q07") as RingMessage.CounterUpdate
        assertNull(m.count)
        assertTrue(m.problems.isNotEmpty())
    }

    @Test fun q07WithBadNumberDoesNotThrow() {
        val m = parse("Q07,abc,8866807,x,0") as RingMessage.CounterUpdate
        assertNull(m.count)
        assertNull(m.taskStatus)
        assertEquals("8866807", m.tick)
        assertTrue(m.problems.any { "не число" in it })
    }

    @Test fun q07NegativeCountRejected() {
        val m = parse("Q07,-3,8866807") as RingMessage.CounterUpdate
        assertNull(m.count)
        assertTrue(m.problems.isNotEmpty())
    }

    @Test fun q07HugeNumberDoesNotThrow() {
        val m = parse("Q07,99999999999999999999999,1") as RingMessage.CounterUpdate
        assertNull(m.count)
    }

    @Test fun q07CustomLayout() {
        val m = parse("Q07,$ts,2,37,15", Q07Layout(tickIndex = 2, countIndex = 1, channelIndex = 0)) as RingMessage.CounterUpdate
        assertEquals("15", m.tick)
        assertEquals(37L, m.count)
        assertEquals("2", m.channel)
    }

    @Test fun q07MissingCountFieldForLayout() {
        val m = parse("Q07,0014,8866807", Q07Layout(countIndex = 5)) as RingMessage.CounterUpdate
        assertNull(m.count)
        assertTrue(m.problems.isNotEmpty())
    }

    // --- Q12

    /** Реальная строка: 0 непереданных, текущий счёт 1, счёт задания 0. */
    @Test fun realQ12FromRing() {
        val m = parse("Q12,0,1,0") as RingMessage.CounterSnapshot
        assertEquals(listOf(0L, 1L, 0L), m.values)
        assertEquals(0L, m.unsentRecords)
        assertEquals(1L, m.count)
        assertEquals(0L, m.taskCount)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun fullQ12() {
        val m = parse("Q12,2,37,5,450,1,3") as RingMessage.CounterSnapshot
        assertEquals(2L, m.unsentRecords)
        assertEquals(37L, m.count)
        assertEquals(5L, m.taskCount)
    }

    @Test fun shortQ12() {
        val m = parse("Q12,5") as RingMessage.CounterSnapshot
        assertEquals(listOf(5L), m.values)
        assertEquals(5L, m.unsentRecords)
        assertNull(m.count)
    }

    @Test fun q12WithGarbageAndEmptyFields() {
        val m = parse("Q12,$ts,1,,x") as RingMessage.CounterSnapshot
        assertEquals(listOf(1L, null, null), m.values)
        assertEquals(2, m.problems.size)
    }

    @Test fun q12Empty() {
        val m = parse("Q12") as RingMessage.CounterSnapshot
        assertTrue(m.values.isEmpty())
        assertTrue(m.problems.isNotEmpty())
    }

    // --- прочее

    /** Реальная строка с кольца. */
    @Test fun realQ02FromRing() {
        val m = parse("Q02,0,3,320,2024/08/15 19:45,4156,1.1.7") as RingMessage.DeviceInfo
        assertEquals(0, m.charging)
        assertEquals(3, m.batteryLevel)
        assertEquals("320", m.build)
        assertEquals("2024/08/15 19:45", m.buildTime)
        assertEquals(4156, m.voltageMv)
        assertEquals("1.1.7", m.version)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun q02WithoutVersionNameUsesBuild() {
        val m = parse("Q02,1,2,320,2024/08/15 19:45,4000") as RingMessage.DeviceInfo
        assertEquals("320", m.version)
        assertEquals(1, m.charging)
    }

    @Test fun q02Missing() {
        val m = parse("Q02") as RingMessage.DeviceInfo
        assertNull(m.batteryLevel)
        assertNull(m.version)
        assertTrue(m.problems.size >= 2)
    }

    @Test fun realQ06FromRing() {
        val m = parse("Q06,20261219014732,20261219015108,0015,8866807,1") as RingMessage.RecordClosed
        assertEquals("20261219014732", m.start)
        assertEquals("20261219015108", m.end)
        assertEquals(15L, m.count)
        assertEquals("8866807", m.tick)
        assertEquals(1, m.endFlag)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun shortQ06DoesNotThrow() {
        val m = parse("Q06,2026") as RingMessage.RecordClosed
        assertNull(m.count)
        assertTrue(m.problems.isNotEmpty())
    }

    @Test fun realQ13FromRing() {
        val m = parse("Q13,1,1#20261219003417,120#10:00#22:00,0,11,1,0,10000,1000,06:08#12:31#15:04#17:22#18:49#,231101") as RingMessage.Capabilities
        assertEquals(true, m.supportsTasks)
        assertEquals(0, m.taskStatus)
        assertEquals(10000L, m.goal)
        assertEquals("231101", m.protocolVersion)
        assertEquals(true, m.screenFlipped)
        assertEquals(true, m.prayerReminderOn)
        assertEquals(120, m.zikrReminderMinutes)
        assertEquals("10:00", m.zikrReminderFrom)
        assertEquals("22:00", m.zikrReminderTo)
        assertEquals(0, m.brightness)
        assertEquals(11, m.language)
        assertEquals(1000, m.zikrId)
        assertEquals(listOf("06:08", "12:31", "15:04", "17:22", "18:49"), m.prayerTimes)
        assertEquals(null, m.powerSave)
    }

    @Test fun q13ReminderOffHasNoTimes() {
        val m = parse("Q13,0,0,0#255#255,2,1,0") as RingMessage.Capabilities
        assertEquals(false, m.screenFlipped)
        assertEquals(false, m.prayerReminderOn)
        assertEquals(0, m.zikrReminderMinutes)
        assertEquals(null, m.zikrReminderFrom)
    }

    @Test fun r01IsTimeSyncRequest() {
        assertTrue(parse("R01") is RingMessage.TimeSyncRequest)
    }

    @Test fun q13AndQ19() {
        assertTrue(parse("Q13,$ts,1,0") is RingMessage.Capabilities)
        assertTrue(parse("Q19,$ts,1") is RingMessage.TaskReply)
    }

    @Test fun unknownCode() {
        val m = parse("Q99,$ts,1,2")
        assertTrue(m is RingMessage.Unknown)
        assertEquals(listOf("1", "2"), m.raw.payload)
    }

    @Test fun garbageIsMalformed() {
        assertTrue(parse("hello") is RingMessage.Malformed)
        assertTrue(parse("") is RingMessage.Malformed)
        assertTrue(parse(",,,") is RingMessage.Malformed)
        assertTrue(parse("��") is RingMessage.Malformed)
    }

    // --- кадры

    @Test fun splitFrameTrimsNulAndSplitsLines() {
        val bytes = "Q07,$ts,1,2\r\nQ07,$ts,2,3\u0000\u0000".toByteArray()
        assertEquals(listOf("Q07,$ts,1,2", "Q07,$ts,2,3"), RingMessageParser.splitFrame(bytes))
    }

    @Test fun splitFrameEmpty() {
        assertTrue(RingMessageParser.splitFrame(byteArrayOf(0, 0)).isEmpty())
    }

    @Test fun splitFrameInvalidUtf8DoesNotThrow() {
        val parts = RingMessageParser.splitFrame(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 'Q'.code.toByte()))
        assertEquals(1, parts.size)
        assertTrue(RingMessageParser.parse(parts[0]) is RingMessage.Malformed)
    }

    @Test fun timeSyncMessages() {
        assertTrue(parse("R01,20261219120000000") is RingMessage.TimeSyncRequest)
        assertTrue(parse("Q01,20261219120000000") is RingMessage.TimeSyncAck)
        assertTrue(parse("Q15") is RingMessage.BrightnessAck)
        assertTrue(parse("Q16") is RingMessage.LanguageAck)
        assertTrue(parse("Q09") is RingMessage.PrayerAck)
    }

    @Test fun taskDone() {
        val m = parse("Q20,33,1,20260101120000,20260101120500,20260101120000123") as RingMessage.TaskDone
        assertEquals(33, m.goal)
        assertEquals(1, m.taskId)
        assertEquals("20260101120500", m.end)
    }
}
