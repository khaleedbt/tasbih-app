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
        assertEquals("0014", m.tick)
        assertEquals(14L, m.count)
        assertEquals("8866807", m.session)
        assertNull(m.channel)
        assertNull(m.raw.timestamp)
        assertEquals(false, m.isShort)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun realQ07ZeroAfterSessionEnd() {
        val m = parse("Q07,0000,8690497,0,0") as RingMessage.CounterUpdate
        assertEquals(0L, m.count)
        assertEquals("0000", m.tick)
    }

    @Test fun fullQ07WithTimestampAndChannelLayout() {
        val layout = Q07Layout(tickIndex = 0, countIndex = 1, channelIndex = 2, sessionIndex = -1)
        val m = parse("Q07,$ts,15,37,1", layout) as RingMessage.CounterUpdate
        assertEquals("15", m.tick)
        assertEquals(37L, m.count)
        assertEquals("1", m.channel)
        assertNull(m.session)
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
        val m = parse("Q07,abc,8866807,0,0") as RingMessage.CounterUpdate
        assertNull(m.count)
        assertEquals("abc", m.tick)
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
        val m = parse("Q07,$ts,2,37,15", Q07Layout(tickIndex = 2, countIndex = 1, channelIndex = 0, sessionIndex = -1)) as RingMessage.CounterUpdate
        assertEquals("15", m.tick)
        assertEquals(37L, m.count)
        assertEquals("2", m.channel)
    }

    @Test fun q07MissingCountFieldForLayout() {
        val m = parse("Q07,$ts,15,37", Q07Layout(countIndex = 5)) as RingMessage.CounterUpdate
        assertNull(m.count)
        assertTrue(m.problems.isNotEmpty())
    }

    // --- Q12

    @Test fun fullQ12() {
        val m = parse("Q12,$ts,10,0,250") as RingMessage.CounterSnapshot
        assertEquals(listOf(10L, 0L, 250L), m.values)
        assertTrue(m.problems.isEmpty())
    }

    @Test fun shortQ12() {
        val m = parse("Q12,5") as RingMessage.CounterSnapshot
        assertEquals(listOf(5L), m.values)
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

    @Test fun q02BatteryAndVersion() {
        val m = parse("Q02,$ts,87,V2.10.1") as RingMessage.DeviceInfo
        assertEquals(87, m.batteryPercent)
        assertEquals("V2.10.1", m.version)
    }

    @Test fun q02Missing() {
        val m = parse("Q02") as RingMessage.DeviceInfo
        assertNull(m.batteryPercent)
        assertNull(m.version)
        assertEquals(2, m.problems.size)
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
}
