package app.tasbih.ring

/** Показание кольца: абсолютное значение счётчика и (если известен) канал. */
data class CounterReading(val value: Long, val channel: String? = null)

enum class PauseReason {
    /** Значение уменьшилось: сброс счётчика или смена состояния кольца. */
    DECREASE,
    /** Показание пришло с другого канала. */
    CHANNEL_CHANGE,
    /** Связь прерывалась: неизвестно, что происходило с кольцом. */
    RECONNECT,
    /** Пауза по запросу пользователя. */
    USER,
}

/**
 * Подсчёт прироста по абсолютным значениям кольца.
 *
 * Правила:
 * - первое показание — точка отсчёта, прогресс не меняется;
 * - прогресс растёт на разницу с предыдущим значением, поэтому пропущенное
 *   уведомление не теряет повторений, а повторное — ничего не добавляет;
 * - уменьшение значения, смена канала или переподключение ставят подсчёт на паузу;
 *   продолжение — только явно, с новой точки отсчёта ([resume]);
 * - исключение: после закрытия записи кольцом (Q06, [onRecordClosed]) счётчик штатно
 *   обнуляется — такое уменьшение становится новой точкой отсчёта без паузы.
 *
 * Класс не потокобезопасен; вызывать из одного потока/корутины.
 */
class CounterTracker {

    enum class Status { WAITING_BASELINE, COUNTING, PAUSED }

    data class State(
        val status: Status = Status.WAITING_BASELINE,
        val channel: String? = null,
        val baseline: Long? = null,
        val last: Long? = null,
        val progress: Long = 0,
        val pauseReason: PauseReason? = null,
        /** Последнее показание, в том числе полученное на паузе. */
        val lastSeen: CounterReading? = null,
        /** Кольцо закрыло запись (Q06): следующее уменьшение — штатное обнуление. */
        val resetExpected: Boolean = false,
    )

    sealed interface Event {
        data class Baseline(val value: Long) : Event
        data class Counted(val delta: Long, val progress: Long) : Event
        data object Duplicate : Event
        data class Decreased(val from: Long, val to: Long) : Event
        /** Штатное обнуление после Q06: новая точка отсчёта, прогресс сохранён. */
        data class RecordRestarted(val from: Long, val to: Long) : Event
        data class ChannelChanged(val from: String?, val to: String?) : Event
        data class IgnoredWhilePaused(val reading: CounterReading) : Event
    }

    var state: State = State()
        private set

    fun onReading(reading: CounterReading): Event {
        val s = state
        state = s.copy(lastSeen = reading)
        return when (s.status) {
            Status.PAUSED -> Event.IgnoredWhilePaused(reading)
            Status.WAITING_BASELINE -> {
                state = state.copy(
                    status = Status.COUNTING,
                    channel = reading.channel,
                    baseline = reading.value,
                    last = reading.value,
                )
                Event.Baseline(reading.value)
            }
            Status.COUNTING -> counting(s, reading)
        }
    }

    private fun counting(s: State, reading: CounterReading): Event {
        val last = s.last ?: error("COUNTING без last")
        if (reading.channel != null && s.channel != null && reading.channel != s.channel) {
            pause(PauseReason.CHANNEL_CHANGE)
            return Event.ChannelChanged(s.channel, reading.channel)
        }
        return when {
            reading.value == last -> Event.Duplicate
            reading.value < last && s.resetExpected -> {
                state = state.copy(baseline = reading.value, last = reading.value, resetExpected = false)
                Event.RecordRestarted(last, reading.value)
            }
            reading.value < last -> {
                pause(PauseReason.DECREASE)
                Event.Decreased(last, reading.value)
            }
            else -> {
                val delta = reading.value - last
                val progress = s.progress + delta
                state = state.copy(
                    last = reading.value,
                    progress = progress,
                    channel = s.channel ?: reading.channel,
                )
                Event.Counted(delta, progress)
            }
        }
    }

    /** Кольцо прислало Q06: запись закрыта, ждём обнуления счётчика. */
    fun onRecordClosed() {
        state = state.copy(resetExpected = true)
    }

    /** Поставить на паузу. Если точки отсчёта ещё нет, паузить нечего. */
    fun pause(reason: PauseReason) {
        if (state.baseline == null && reason != PauseReason.USER) return
        state = state.copy(status = Status.PAUSED, pauseReason = reason)
    }

    /** Признак неопределённости после обрыва связи. */
    fun markUncertain() = pause(PauseReason.RECONNECT)

    /**
     * Продолжить с новой точки отсчёта. Если показание на паузе было — оно становится
     * точкой отсчёта; иначе точкой станет следующее показание. Прогресс сохраняется.
     */
    fun resume() {
        val seen = state.lastSeen
        state = if (seen != null) {
            state.copy(
                status = Status.COUNTING,
                channel = seen.channel,
                baseline = seen.value,
                last = seen.value,
                pauseReason = null,
                resetExpected = false,
            )
        } else {
            state.copy(status = Status.WAITING_BASELINE, baseline = null, last = null, pauseReason = null)
        }
    }

    /** Полный сброс: прогресс 0, ждём новую точку отсчёта. */
    fun reset() {
        state = State()
    }
}
