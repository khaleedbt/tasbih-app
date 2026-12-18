package app.tasbih.ring

import app.tasbih.ring.CounterTracker.Event
import app.tasbih.ring.CounterTracker.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CounterTrackerTest {
    private val t = CounterTracker()
    private fun read(v: Long, ch: String? = "1") = t.onReading(CounterReading(v, ch))

    @Test fun firstReadingIsBaselineNotProgress() {
        assertEquals(Event.Baseline(500), read(500))
        assertEquals(0, t.state.progress)
        assertEquals(Status.COUNTING, t.state.status)
    }

    @Test fun countsDeltasNotNotifications() {
        read(500)
        read(501)
        read(502)
        assertEquals(2, t.state.progress)
    }

    @Test fun duplicatesDoNotAddProgress() {
        read(10)
        read(11)
        assertEquals(Event.Duplicate, read(11))
        assertEquals(Event.Duplicate, read(11))
        assertEquals(1, t.state.progress)
    }

    @Test fun skippedNotificationDoesNotLoseRepetitions() {
        read(10)
        read(11)
        // 12 и 13 потерялись
        assertEquals(Event.Counted(3, 4), read(14))
        assertEquals(4, t.state.progress)
    }

    @Test fun tenPressesInOneJump() {
        read(0)
        read(10)
        assertEquals(10, t.state.progress)
    }

    @Test fun decreasePausesAndIsNotCounted() {
        read(50)
        read(55)
        assertEquals(Event.Decreased(55, 0), read(0))
        assertEquals(Status.PAUSED, t.state.status)
        assertEquals(PauseReason.DECREASE, t.state.pauseReason)
        assertTrue(read(1) is Event.IgnoredWhilePaused)
        assertEquals(5, t.state.progress)
    }

    @Test fun resumeAfterResetUsesLastSeenAsBaseline() {
        read(50)
        read(55)
        read(0) // сброс
        read(2) // нажатия на паузе
        t.resume()
        assertEquals(2L, t.state.baseline)
        read(4)
        assertEquals(7, t.state.progress) // 5 до сброса + 2 после продолжения
    }

    @Test fun channelChangePauses() {
        read(10, "1")
        read(12, "1")
        assertEquals(Event.ChannelChanged("1", "2"), read(300, "2"))
        assertEquals(PauseReason.CHANNEL_CHANGE, t.state.pauseReason)
        t.resume()
        assertEquals("2", t.state.channel)
        read(301, "2")
        assertEquals(3, t.state.progress)
    }

    @Test fun unknownChannelIsTreatedAsSame() {
        read(10, null)
        read(11, null)
        read(12, "1")
        assertEquals(2, t.state.progress)
        assertEquals("1", t.state.channel)
    }

    @Test fun reconnectPausesUntilResume() {
        read(10)
        read(11)
        t.markUncertain()
        assertEquals(PauseReason.RECONNECT, t.state.pauseReason)
        assertTrue(read(20) is Event.IgnoredWhilePaused)
        t.resume()
        read(21)
        assertEquals(2, t.state.progress)
    }

    @Test fun reconnectWithoutBaselineDoesNotPause() {
        t.markUncertain()
        assertEquals(Status.WAITING_BASELINE, t.state.status)
    }

    @Test fun resumeWithoutLastSeenWaitsForNextReading() {
        t.pause(PauseReason.USER)
        t.resume()
        assertEquals(Status.WAITING_BASELINE, t.state.status)
        assertEquals(Event.Baseline(7), read(7))
    }

    /** Как на реальном кольце: Q06 → Q07,0000 (старый tick) → Q07,0001 (новый tick). */
    @Test fun decreaseAfterRecordClosedIsNotAPause() {
        read(10, null)
        read(15, null)
        t.onRecordClosed()
        assertEquals(Event.RecordRestarted(15, 0), read(0, null))
        assertEquals(Status.COUNTING, t.state.status)
        read(1, null)
        read(2, null)
        assertEquals(7, t.state.progress)
    }

    @Test fun recordClosedAllowsOnlyOneRestart() {
        read(10, null)
        t.onRecordClosed()
        read(0, null)
        read(3, null)
        assertTrue(read(1, null) is Event.Decreased)
        assertEquals(Status.PAUSED, t.state.status)
    }

    @Test fun recordClosedWithoutDecreaseKeepsCounting() {
        read(10, null)
        t.onRecordClosed()
        read(11, null) // уменьшения не было — флаг остаётся до первого уменьшения
        assertEquals(1, t.state.progress)
        assertTrue(t.state.resetExpected)
    }

    @Test fun resetClearsProgress() {
        read(1)
        read(5)
        t.reset()
        assertEquals(0, t.state.progress)
        assertEquals(Status.WAITING_BASELINE, t.state.status)
    }
}
