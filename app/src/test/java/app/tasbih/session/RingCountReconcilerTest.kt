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
        val r = RingCountReconciler()
        r.onCount(10)
        assertEquals(Change.Delta(1), r.onCount(11))
        assertEquals(Change.Delta(4), r.onCount(15)) // пропущенные уведомления
    }

    @Test fun duplicateIsIgnored() {
        val r = RingCountReconciler()
        r.onCount(10)
        assertEquals(Change.None, r.onCount(10))
    }

    @Test fun decreaseIsReset() {
        val r = RingCountReconciler()
        r.onCount(57)
        assertEquals(Change.Reset(from = 57, countSinceReset = 0), r.onCount(0))
        assertEquals(Change.Delta(1), r.onCount(1))
    }

    @Test fun resetWithPressesAlreadyMade() {
        val r = RingCountReconciler()
        r.onCount(57)
        assertEquals(Change.Reset(from = 57, countSinceReset = 2), r.onCount(2))
    }

    @Test fun forgetMakesNextBaseline() {
        val r = RingCountReconciler(5)
        r.forget()
        assertEquals(Change.Baseline(3), r.onCount(3))
    }

    @Test fun afterRestartGrowthSinceSavedSumIsCounted() {
        val r = RingCountReconciler(145)
        assertEquals(Change.Delta(3), r.onCount(148, base = 101)) // задание продолжалось: 101 + 47
    }

    @Test fun afterRestartDroppedTaskIsBaseline() {
        val r = RingCountReconciler(145)
        assertEquals(Change.Baseline(101), r.onCount(101, base = 101)) // кольцо сбросило задание
        assertEquals(Change.Delta(1), r.onCount(102, base = 101))
    }

    @Test fun pressesInTaskCount() {
        val r = RingCountReconciler()
        r.onCount(101, base = 101)
        assertEquals(Change.Delta(1), r.onCount(102, base = 101))
        assertEquals(Change.Delta(1), r.onCount(103, base = 101))
    }

    @Test fun firstPressAfterNewTaskIsCounted() {
        // Сегодняшний случай: общий 101, задание 1 выполнено (сумма 102); новое задание обнулило
        // счётчик задания, первое нажатие — снова сумма 102. Это нажатие, а не повтор.
        val r = RingCountReconciler()
        r.onCount(101, base = 101)
        assertEquals(Change.Delta(1), r.onCount(102, base = 101))
        r.expectRebase()
        assertEquals(Change.Delta(1), r.onCount(102, base = 101))
        assertEquals(Change.Delta(1), r.onCount(103, base = 101))
    }

    @Test fun taskAbsorbedIntoMainIsNotPresses() {
        // Кольцо перенесло 10 нажатий задания в общий счётчик: 0+10 → 10+0.
        val r = RingCountReconciler()
        r.onCount(0, base = 0)
        assertEquals(Change.Delta(10), r.onCount(10, base = 0))
        r.expectRebase()
        assertEquals(Change.None, r.onCount(10, base = 10))
        assertEquals(Change.Delta(1), r.onCount(11, base = 10))
    }

    @Test fun replacedTaskDroppedByRingIsNotReset() {
        // Задание с 44 заменено новым: кольцо 44 нажатия выбросило, общий не изменился.
        val r = RingCountReconciler()
        r.onCount(44, base = 0)
        r.expectRebase()
        assertEquals(Change.Delta(1), r.onCount(1, base = 0))
    }

    @Test fun taskDoneOfflineAddsMissingPresses() {
        // Задание 5000: набрано 4000, связь пропала, на кольце досчитали до конца; после подключения
        // счётчик задания уже 0, а Q20 сообщает о выполнении.
        val r = RingCountReconciler()
        r.onCount(342, base = 342)
        r.expectRebase() // поставили задание
        assertEquals(Change.Delta(4000), r.onCount(4342, base = 342))
        assertEquals(Change.None, r.onCount(342, base = 342)) // после выполнения счётчик задания обнулён
        assertEquals(Change.Delta(1000), r.onTaskDone(5000))
        assertEquals(Change.None, r.onTaskDone(5000)) // повтор Q20
    }

    @Test fun taskDoneOnlineAddsNothingExtra() {
        val r = RingCountReconciler()
        r.onCount(101, base = 101)
        r.expectRebase()
        assertEquals(Change.Delta(9), r.onCount(110, base = 101))
        assertEquals(Change.Delta(1), r.onTaskDone(10)) // Q20 раньше последнего Q07
        assertEquals(Change.None, r.onCount(111, base = 101)) // последний Q07 уже учтён
    }
}
