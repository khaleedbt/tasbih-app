package app.tasbih.session

/**
 * Превращает показания кольца (Q07, Q12) в приращения.
 *
 * У кольца два счётчика: общий ([onCount] base) и счётчик задания (value − base). Пока идёт задание
 * (P19), нажатия идут в счётчик задания, общий стоит. Поэтому оба счётчика отслеживаются отдельно:
 * по сумме нельзя — после обнуления задания первое нажатие даёт ту же сумму, что и до обнуления.
 *
 * - первое значение — точка отсчёта;
 * - рост любого счётчика — приращение (пропущенные уведомления не теряются, повторы не считаются);
 * - приложение само обнулило задание ([expectRebase]): счётчик задания с этого момента 0; если кольцо
 *   при этом перенесло набранное в общий счётчик, этот перенос не считается нажатиями;
 * - общий счётчик уменьшился — кольцо сброшено: приложение тоже сбрасывает текущий пункт.
 */
class RingCountReconciler(initial: Long? = null) {

    sealed interface Change {
        data object None : Change
        data class Baseline(val value: Long) : Change
        data class Delta(val count: Int) : Change
        /** Кольцо сброшено; [countSinceReset] — сколько уже набрано после сброса. */
        data class Reset(val from: Long, val countSinceReset: Int) : Change
    }

    /** После перезапуска известна только сумма (из базы): первое показание сравнивается с ней. */
    private var savedSum: Long? = initial
    private var lastMain: Long? = null
    private var lastTask: Long = 0
    /** Набранное в снятом задании: кольцо может перенести его в общий счётчик. */
    private var pendingAbsorb: Long = 0
    /** Сколько нажатий учтено в текущем задании с тех пор, как приложение его поставило. */
    private var taskSoFar: Long = 0

    /** Последняя учтённая сумма (общий + задание) — хранится в занятии. */
    val last: Long? get() = lastMain?.let { it + lastTask } ?: savedSum

    /** Приложение поставило или сняло задание: счётчик задания на кольце обнулился. */
    fun expectRebase() {
        if (lastMain == null) return
        pendingAbsorb += lastTask
        lastTask = 0
        taskSoFar = 0
    }

    /**
     * Кольцо сообщило (Q20), что задание выполнено: счётчик задания дошёл до [goal]. Недостающее до
     * [goal] — нажатия, которые не пришли отдельными Q07 (например, сделаны без связи, а после
     * выполнения кольцо обнулило счётчик задания). Возвращает их как приращение.
     */
    fun onTaskDone(goal: Int): Change {
        if (lastMain == null || pendingAbsorb > 0) return Change.None // задание уже сменили — это о старом
        val missing = goal - taskSoFar
        if (missing <= 0) return Change.None
        taskSoFar = goal.toLong()
        if (lastTask < goal) lastTask = goal.toLong()
        return delta(missing)
    }

    /** [value] — сумма, [base] — общий счётчик (по умолчанию задания нет). */
    fun onCount(value: Long, base: Long = value): Change {
        val main = base
        val task = (value - base).coerceAtLeast(0)
        val prevMain = lastMain
        if (prevMain == null) {
            val saved = savedSum
            savedSum = null
            lastMain = main
            lastTask = task
            taskSoFar = task
            // После перезапуска: прирост суммы — нажатия, сделанные пока приложение не работало.
            return if (saved != null && value > saved) delta(value - saved) else Change.Baseline(value)
        }
        var dMain = main - prevMain
        if (pendingAbsorb > 0) {
            if (dMain >= pendingAbsorb) dMain -= pendingAbsorb
            pendingAbsorb = 0 // перенос, если он есть, приходит сразу; дальше не ждём
        }
        val dTask = if (task >= lastTask) task - lastTask else task // задание обнулилось само — новое значение
        taskSoFar += dTask
        val prevSum = prevMain + lastTask
        lastMain = main
        lastTask = task
        return when {
            dMain < 0 -> Change.Reset(prevSum, (main + task).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            dMain + dTask == 0L -> Change.None
            else -> delta(dMain + dTask)
        }
    }

    private fun delta(n: Long) = Change.Delta(n.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

    /** Забыть точку отсчёта: следующее значение станет новой. */
    fun forget() {
        savedSum = null
        lastMain = null
        lastTask = 0
        pendingAbsorb = 0
    }
}
