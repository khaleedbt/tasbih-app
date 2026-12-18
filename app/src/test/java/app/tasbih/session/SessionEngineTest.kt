package app.tasbih.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEngineTest {
    private fun state(vararg targets: Int) = EngineState(targets.map { EngineItem(it) })

    @Test fun countsWithinItem() {
        val r = SessionEngine.add(state(100, 100), 37, now = 1)
        assertEquals(37, r.state.items[0].counted)
        assertEquals(0, r.state.currentIndex)
        assertTrue(r.completed.isEmpty())
        assertEquals(0, r.overflow)
    }

    @Test fun exactBoundaryMovesToNext() {
        val r = SessionEngine.add(state(3, 3).copy(items = listOf(EngineItem(3, 2), EngineItem(3))), 1, now = 5)
        assertEquals(1, r.state.currentIndex)
        assertEquals(listOf(0), r.completed)
        assertEquals(5L, r.state.items[0].completedAt)
        assertEquals(0, r.state.items[1].counted)
        assertFalse(r.justFinished)
    }

    @Test fun carriesOverBoundary() {
        val r = SessionEngine.add(EngineState(listOf(EngineItem(100, 98), EngineItem(100))), 5, now = 1)
        assertEquals(100, r.state.items[0].counted)
        assertEquals(3, r.state.items[1].counted)
        assertEquals(1, r.state.currentIndex)
    }

    @Test fun carriesAcrossSeveralItems() {
        val r = SessionEngine.add(state(2, 2, 2, 2), 7, now = 1)
        assertEquals(listOf(0, 1, 2), r.completed)
        assertEquals(3, r.state.currentIndex)
        assertEquals(1, r.state.items[3].counted)
    }

    @Test fun finishesAndReportsOverflow() {
        val r = SessionEngine.add(state(2, 2), 6, now = 1)
        assertTrue(r.state.finished)
        assertTrue(r.justFinished)
        assertEquals(2, r.overflow)
        val again = SessionEngine.add(r.state, 3, now = 2)
        assertFalse(again.justFinished)
        assertEquals(3, again.overflow)
    }

    @Test fun zeroDeltaChangesNothing() {
        val s = state(5)
        val r = SessionEngine.add(s, 0, now = 1)
        assertEquals(s, r.state)
    }

    @Test fun resetCurrentKeepsCompleted() {
        val s = SessionEngine.add(state(2, 10), 6, now = 1).state
        val reset = SessionEngine.resetCurrent(s)
        assertEquals(2, reset.items[0].counted)
        assertEquals(0, reset.items[1].counted)
        assertNull(reset.items[1].completedAt)
        assertEquals(1, reset.currentIndex)
    }

    @Test fun resetOnFinishedIsNoop() {
        val s = SessionEngine.add(state(1), 1, now = 1).state
        assertEquals(s, SessionEngine.resetCurrent(s))
    }
}
