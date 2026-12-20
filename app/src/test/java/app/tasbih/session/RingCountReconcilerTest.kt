package app.tasbih.session

import app.tasbih.session.RingCountReconciler.Change
import org.junit.Assert.assertEquals
import org.junit.Test

class RingCountReconcilerTest {
    @Test fun firstValueIsBaseline() {
        val r = RingCountReconciler()
        assertEquals(Change.Baseline(42), r.onCount(42))
        assertEquals(42L, r.last)
    }

    @Test fun growthGivesDelta() {
        val r = RingCountReconciler(10)
        assertEquals(Change.Delta(1), r.onCount(11))
        assertEquals(Change.Delta(4), r.onCount(15)) // пропущенные уведомления
    }

    @Test fun duplicateIsIgnored() {
        val r = RingCountReconciler(10)
        assertEquals(Change.None, r.onCount(10))
    }

    @Test fun decreaseIsReset() {
        val r = RingCountReconciler(57)
        assertEquals(Change.Reset(from = 57, countSinceReset = 0), r.onCount(0))
        assertEquals(Change.Delta(1), r.onCount(1))
    }

    @Test fun resetWithPressesAlreadyMade() {
        val r = RingCountReconciler(57)
        assertEquals(Change.Reset(from = 57, countSinceReset = 2), r.onCount(2))
    }

    @Test fun forgetMakesNextBaseline() {
        val r = RingCountReconciler(5)
        r.forget()
        assertEquals(Change.Baseline(3), r.onCount(3))
    }

    @Test fun expectedRebaseTurnsDecreaseIntoBaseline() {
        val r = RingCountReconciler(500)
        r.expectRebase()
        assertEquals(Change.Baseline(0), r.onCount(0))
        assertEquals(Change.Delta(1), r.onCount(1))
    }

    @Test fun firstPressAfterTaskChangeIsCounted() {
        // Было: общий 0 + задание 44 = 44. Новое задание обнулило счётчик задания, первое нажатие — 0 + 1.
        val r = RingCountReconciler(44)
        r.expectRebase()
        assertEquals(Change.Delta(1), r.onCount(1, base = 0))
        assertEquals(Change.Delta(1), r.onCount(2, base = 0))
    }

    @Test fun expectedRebaseIsForgottenAfterGrowth() {
        val r = RingCountReconciler(500)
        r.expectRebase()
        assertEquals(Change.Delta(1), r.onCount(501))
        assertEquals(Change.Reset(501, 3), r.onCount(3))
    }
}
