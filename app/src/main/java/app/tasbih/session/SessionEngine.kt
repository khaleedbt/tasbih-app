package app.tasbih.session

/** Пункт занятия с точки зрения подсчёта. */
data class EngineItem(val target: Int, val counted: Int = 0, val completedAt: Long? = null) {
    val done get() = counted >= target
}

data class EngineState(val items: List<EngineItem>, val currentIndex: Int = 0) {
    val finished get() = currentIndex >= items.size
    val current get() = items.getOrNull(currentIndex)
}

data class EngineResult(
    val state: EngineState,
    /** Индексы пунктов, завершённых этим обновлением (по порядку). */
    val completed: List<Int>,
    /** Повторения, которые не поместились: занятие уже закончено. */
    val overflow: Int,
) {
    val justFinished get() = completed.isNotEmpty() && state.finished
}

/**
 * Подсчёт по пунктам. Чистые функции — состояние возвращается, а не меняется.
 *
 * Правило границы: в режиме непрерывного абсолютного счётчика одно обновление может
 * пересечь границу пунктов (например, пропущено уведомление). Остаток переносится на
 * следующий пункт, и так далее — через любое число пунктов.
 */
object SessionEngine {

    fun add(state: EngineState, delta: Int, now: Long): EngineResult {
        require(delta >= 0) { "delta должен быть >= 0" }
        var left = delta
        var index = state.currentIndex
        val items = state.items.toMutableList()
        val completed = mutableListOf<Int>()
        while (left > 0 && index < items.size) {
            val item = items[index]
            val take = minOf(left, item.target - item.counted)
            left -= take
            val counted = item.counted + take
            if (counted >= item.target) {
                items[index] = item.copy(counted = counted, completedAt = now)
                completed += index
                index++
            } else {
                items[index] = item.copy(counted = counted)
            }
        }
        return EngineResult(EngineState(items, index), completed, overflow = left)
    }

    /** Сброс текущего пункта (например, сброшено кольцо). Завершённые пункты не трогаются. */
    fun resetCurrent(state: EngineState): EngineState {
        if (state.finished) return state
        val items = state.items.toMutableList()
        items[state.currentIndex] = items[state.currentIndex].copy(counted = 0, completedAt = null)
        return state.copy(items = items)
    }
}
