package app.tasbih.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingTaskDriftTest {
    @Test
    fun inStep() {
        assertNull(RingTaskDrift.correctedGoal(goal = 98, taskCount = 23, left = 75))
    }

    @Test
    fun pressOutsideTaskAfterGoalWasSent() {
        // 24.12 06:26: цель 98 отправлена, следом нажатие вне задания — остаток пункта 97.
        assertEquals(97, RingTaskDrift.correctedGoal(goal = 98, taskCount = 0, left = 97))
    }

    @Test
    fun runningTaskIsLeftAlone() {
        assertNull(RingTaskDrift.correctedGoal(goal = 98, taskCount = 5, left = 90))
    }

    @Test
    fun itemDone() {
        assertNull(RingTaskDrift.correctedGoal(goal = 98, taskCount = 97, left = 0))
    }
}
