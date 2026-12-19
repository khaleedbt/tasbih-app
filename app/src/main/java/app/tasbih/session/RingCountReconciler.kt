package app.tasbih.session

/**
 * Превращает абсолютные значения счётчика кольца (Q07, Q12) в приращения.
 *
 * - первое значение — точка отсчёта;
 * - рост — приращение на разницу (пропущенные уведомления не теряются, повторы не считаются);
 * - уменьшение — кольцо сброшено: приложение тоже сбрасывает текущий пункт, а новое
 *   значение кольца считается набранным после сброса.
 */
class RingCountReconciler(initial: Long? = null) {

    sealed interface Change {
        data object None : Change
        data class Baseline(val value: Long) : Change
        data class Delta(val count: Int) : Change
        /** Кольцо сброшено; [countSinceReset] — сколько уже набрано после сброса. */
        data class Reset(val from: Long, val countSinceReset: Int) : Change
    }

    var last: Long? = initial
        private set

    /** Ждём возможного обнуления (после смены задания на кольце): уменьшение — новая точка отсчёта. */
    private var rebaseExpected = false

    fun expectRebase() {
        rebaseExpected = true
    }

    fun onCount(value: Long): Change {
        val prev = last
        last = value
        val rebase = rebaseExpected && value != prev
        if (value != prev) rebaseExpected = false
        return when {
            prev == null -> Change.Baseline(value)
            rebase && value < prev -> Change.Baseline(value)
            value == prev -> Change.None
            value > prev -> Change.Delta((value - prev).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            else -> Change.Reset(prev, value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }

    /** Забыть точку отсчёта: следующее значение станет новой. */
    fun forget() {
        last = null
    }
}
