package app.tasbih.cloud

import app.tasbih.data.RingDayEntity
import app.tasbih.data.SequenceEntity
import app.tasbih.data.SequenceItemEntity
import app.tasbih.data.SessionEntity
import app.tasbih.data.SessionItemEntity
import app.tasbih.data.SessionKind
import app.tasbih.data.SessionStatus
import app.tasbih.data.SyncTriggers
import app.tasbih.data.ZikrEntity
import app.tasbih.memorize.remote.MemorizeItemDto
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudJsonTest {
    @Test fun zikrRoundTrip() {
        val z = ZikrEntity("z1", "Subhānallāh", "سُبْحَانَ ٱللَّٰهِ", null, 33, 1, 2)
        val json = CloudJson.zikr(z)
        assertFalse(json.has("transliteration"))
        assertEquals(z, CloudJson.zikr(JSONObject(json.toString())))
    }

    @Test fun longTitleIsCut() {
        val z = ZikrEntity("z1", "x".repeat(500), "t", null, 33, 1, 2)
        assertEquals(200, CloudJson.zikr(z).getString("title").length)
    }

    @Test fun sequenceKeepsOrderAndNullTarget() {
        val s = SequenceEntity("s1", "Утро", 1, 2)
        val items = listOf(SequenceItemEntity("s1", 1, "b", null), SequenceItemEntity("s1", 0, "a", 100))
        val json = CloudJson.sequence(s, items)
        assertEquals("""[{"zikrId":"a","target":100},{"zikrId":"b"}]""", json.getJSONArray("items").toString())
        val (back, backItems) = CloudJson.sequence(JSONObject(json.toString()))
        assertEquals(s, back)
        assertEquals(listOf("a" to 100, "b" to null), backItems.map { it.zikrId to it.target })
        assertEquals(listOf(0, 1), backItems.map { it.position })
    }

    @Test fun sessionKeepsPhoneOnlyFields() {
        val s = SessionEntity("x", "m1", "Аль-Мульк 1–2", SessionStatus.COMPLETED, 1, 10, 20, 30, 555, SessionKind.MEMORIZE, 1, 25)
        val items = listOf(SessionItemEntity("x", 0, null, "Аль-Мульк, аят 1", "t", "67:1", 25, 25, 15, 67, 1))
        val json = CloudJson.session(s, items)
        assertFalse(json.has("ringLastCount"))
        assertEquals("MEMORIZE", json.getString("kind"))

        val (fresh, freshItems) = CloudJson.session(JSONObject(json.toString()), null)
        assertNull(fresh.ringLastCount)
        assertEquals(items, freshItems)
        val (merged, _) = CloudJson.session(JSONObject(json.toString()), s)
        assertEquals(s, merged)
    }

    @Test fun ringDayFromServerIsNeverABaseline() {
        val json = CloudJson.ringDay(RingDayEntity("2026-12-21", 500, 120, 9999, 77))
        assertEquals("2026-12-21", json.getString("id"))
        assertFalse(json.has("lastValue"))
        assertEquals(RingDayEntity("2026-12-21", 500, 120, 0, 0), CloudJson.ringDay(JSONObject(json.toString())))
    }

    @Test fun memorizeRoundTrip() {
        val m = MemorizeItemDto("m1", "Аль-Мульк 1–5", 25, 2, null, 1, 2, null, 67, 1, 5, true)
        assertEquals(m, CloudJson.memorize(JSONObject(CloudJson.memorize(m).toString())))
    }

    @Test fun ringSettingsHaveNoLocation() {
        val o = RingSettingsSnapshot.build(100, 10, false, true, true, 240, "08:00", "22:00", true, 3, false)
        assertEquals(setOf("goal", "screenOffTime", "screenFlipped", "keepScreenOn", "autoReconnect", "zikrReminder", "prayer"), o.keys().asSequence().toSet())
        // Напоминание выключено — время подставляется, чтобы сервер принял.
        val off = RingSettingsSnapshot.build(null, null, null, true, true, 0, null, null, null, null, false)
        assertEquals("00:00", off.getJSONObject("zikrReminder").getString("from"))
        assertFalse(off.has("prayer"))
    }

    @Test fun triggersCoverAllTablesAndOperations() {
        val sql = SyncTriggers.statements()
        assertEquals(18, sql.size)
        assertTrue(sql.any { "AFTER DELETE ON session_item" in it && "OLD.sessionId" in it && "'sessions'" in it })
        assertTrue(sql.any { "AFTER UPDATE ON ring_day" in it && "NEW.day" in it && "'ringDays'" in it })
    }
}
