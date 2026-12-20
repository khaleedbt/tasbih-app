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

/** Запись нажатий за день. Чистая логика, без базы. */
object RingTally {
    /**
     * [taps] — сколько нажатий добавить (из [RingCountReconciler]), [value] — новое значение суммы
     * счётчиков кольца (хранится как точка отсчёта после перезапуска). null — ничего не изменилось.
     */
    fun apply(last: RingDayEntity?, today: RingDayEntity?, day: String, value: Long, taps: Int, offline: Boolean, now: Long): RingDayEntity? {
        if (last != null && taps == 0 && value == last.lastValue) return null
        val base = today ?: RingDayEntity(day, 0, 0, value, now)
        return base.copy(
            taps = base.taps + taps,
            offlineTaps = base.offlineTaps + if (offline) taps else 0,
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
    /** Точка отсчёта поднимается из базы при первом показании. */
    private var reconciler: RingCountReconciler? = null

    init {
        scope.launch {
            events.collect { e ->
                when (e) {
                    is RingCountEvent.Count -> record(e.value, e.base, offline = e.fromSnapshot)
                    RingCountEvent.Rebase -> mutex.withLock { reconciler?.expectRebase() }
                    is RingCountEvent.TaskDone -> recordTaskDone(e.goal)
                    else -> Unit
                }
            }
        }
    }

    private suspend fun recordTaskDone(goal: Int) = mutex.withLock {
        val r = reconciler ?: return@withLock
        val c = r.onTaskDone(goal) as? RingCountReconciler.Change.Delta ?: return@withLock
        val now = System.currentTimeMillis()
        val day = RingTally.dayOf(now)
        val last = dao.latest()
        val today = if (last?.day == day) last else dao.get(day)
        RingTally.apply(last, today, day, r.last ?: return@withLock, c.count, offline = true, now = now)?.let { dao.upsert(it) }
    }

    private suspend fun record(value: Long, base: Long, offline: Boolean) = mutex.withLock {
        val now = System.currentTimeMillis()
        val day = RingTally.dayOf(now)
        val last = dao.latest()
        val r = reconciler ?: RingCountReconciler(last?.lastValue).also { reconciler = it }
        val taps = when (val c = r.onCount(value, base)) {
            is RingCountReconciler.Change.Delta -> c.count
            is RingCountReconciler.Change.Reset -> c.countSinceReset
            else -> 0
        }
        val today = if (last?.day == day) last else dao.get(day)
        RingTally.apply(last, today, day, value, taps, offline, now)?.let { dao.upsert(it) }
    }

    companion object {
        fun today(): String = LocalDate.now().toString()
    }
}
