package app.tasbih.session

import app.tasbih.data.RingDayDao
import app.tasbih.data.RingDayEntity
import app.tasbih.ring.RingCountEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Пересчёт значения счётчика кольца в нажатия за день. Чистая логика, без базы.
 *
 * - первое значение вообще — точка отсчёта (0 нажатий);
 * - рост — прибавляется разница; если она пришла из Q12 после подключения, это нажатия без связи;
 * - уменьшение — кольцо обнулило счётчик: новое значение и есть нажатия после обнуления
 *   (что было набрано без связи до обнуления, без выгрузки истории P06 не узнать).
 */
object RingTally {
    fun apply(
        last: RingDayEntity?, today: RingDayEntity?, day: String, value: Long, offline: Boolean, now: Long,
        rebase: Boolean = false,
        base: Long = value,
    ): RingDayEntity? {
        val prev = last?.lastValue
        val delta = when {
            prev == null -> 0L
            rebase && value < prev -> (value - base).coerceAtLeast(0) // смена задания: считаем только новые нажатия
            value >= prev -> value - prev
            else -> value
        }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (prev != null && delta == 0 && value == prev) return null
        val base = today ?: RingDayEntity(day, 0, 0, value, now)
        return base.copy(
            taps = base.taps + delta,
            offlineTaps = base.offlineTaps + if (offline) delta else 0,
            lastValue = value,
            updatedAt = now,
        )
    }

    fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()
}

/** Сохраняет все нажатия на кольце — и во время зикра, и вне его — по дням. */
class RingTapLog(
    private val scope: CoroutineScope,
    private val dao: RingDayDao,
    events: SharedFlow<RingCountEvent>,
) {
    val days: Flow<List<RingDayEntity>> = dao.observeAll()

    private val mutex = Mutex()
    private var rebaseExpected = false

    init {
        scope.launch {
            events.collect { e ->
                when (e) {
                    is RingCountEvent.Count -> record(e.value, e.base, offline = e.fromSnapshot)
                    RingCountEvent.Rebase -> mutex.withLock { rebaseExpected = true }
                    else -> Unit
                }
            }
        }
    }

    private suspend fun record(value: Long, base: Long, offline: Boolean) = mutex.withLock {
        val now = System.currentTimeMillis()
        val day = RingTally.dayOf(now)
        val last = dao.latest()
        val today = if (last?.day == day) last else dao.get(day)
        val rebase = rebaseExpected
        if (last == null || value != last.lastValue) rebaseExpected = false
        RingTally.apply(last, today, day, value, offline, now, rebase, base)?.let { dao.upsert(it) }
    }

    companion object {
        fun today(): String = LocalDate.now().toString()
    }
}
