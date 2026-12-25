package app.tasbih.session

import app.tasbih.ble.LinkPhase
import app.tasbih.data.Session
import app.tasbih.data.SessionKind
import app.tasbih.data.SessionStatus
import app.tasbih.data.SequenceStep
import app.tasbih.data.Zikr
import app.tasbih.data.ZikrRepository
import app.tasbih.data.ZikrSequence
import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogSource
import app.tasbih.ring.RingController
import app.tasbih.ring.RingCountEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SessionEvent {
    data class ItemCompleted(val title: String, val nextTitle: String?) : SessionEvent
    data class Finished(val title: String, val kind: SessionKind = SessionKind.ZIKR, val sourceId: String? = null) : SessionEvent
    data class RingReset(val title: String) : SessionEvent
}

/**
 * Текущее занятие: принимает повторения от кольца или экранной кнопки, двигает пункты,
 * сохраняет результат в базе одной транзакцией.
 *
 * Источники счёта не смешиваются: пока кольцо подключено, экранная кнопка не считает.
 */
class SessionController(
    private val scope: CoroutineScope,
    private val repo: ZikrRepository,
    private val ring: RingController,
    private val log: DiagnosticLog,
    /** Не дать процессору уснуть на время короткой паузы: во сне delay() стоит. */
    private val stayAwake: (Long) -> AutoCloseable = { AutoCloseable {} },
) {
    private val _current = MutableStateFlow<Session?>(null)
    val current: StateFlow<Session?> = _current.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SessionEvent> = _events

    /** Кольцо подключено — считает оно, экранная кнопка отключена. */
    val ringCounting: StateFlow<Boolean> = ring.link.map { it.phase == LinkPhase.READY }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val mutex = Mutex()
    private var reconciler = RingCountReconciler()

    init {
        scope.launch {
            mutex.withLock {
                repo.seedIfEmpty()
                val s = repo.currentSession()
                _current.value = s
                reconciler = RingCountReconciler(s?.ringLastCount)
                _loaded.value = true
            }
        }
        scope.launch { ring.countEvents.collect(::onRing) }
        // Задание на кольце = остаток текущего зикра: кольцо само вибрирует, когда цель набрана.
        scope.launch {
            // Решаем только после Q12: он говорит, идёт ли на кольце задание.
            combine(current, ring.link.map { it.phase == LinkPhase.READY }.distinctUntilChanged(), ring.taskOnConnect) { s, ready, task ->
                Triple(s, ready && task != null, task)
            }.collect { (s, ready, task) -> syncRingTask(s, ready, task ?: 0) }
        }
    }

    // ------------------------------------------------------------------ задание на кольце

    /** Что сейчас поставлено на кольцо: занятие|пункт и цель. */
    private var ringTask: Pair<String, Int>? = null

    private suspend fun syncRingTask(emitted: Session?, ready: Boolean, taskOnRing: Long) {
        if (!ready) {
            ringTask = null // после переподключения решим заново
            return
        }
        var s = emitted
        val itemKey = s?.takeIf { it.status == SessionStatus.ACTIVE }?.current?.let { "${s!!.id}|${s!!.currentIndex}" }
        if (itemKey == ringTask?.first) return
        // Переподключение (или перезапуск приложения): наше задание для этого же пункта на кольце
        // ещё идёт — оставляем его, иначе новое P19 обнулит счёт задания на кольце.
        if (ringTask == null && s != null && itemKey != null && taskOnRing > 0 &&
            s.ringTaskIndex == s.currentIndex && s.ringTaskGoal != null
        ) {
            ringTask = itemKey to s.ringTaskGoal!!
            log.info(LogSource.APP, "Задание на кольце продолжается (цель ${s.ringTaskGoal}, набрано на кольце $taskOnRing)")
            return
        }
        if (ringTask != null) {
            // Цель только что набрана: дать кольцу довибрировать, потом менять задание.
            // Телефон с погашенным экраном засыпает между событиями BLE, и delay() не идёт:
            // 23 декабря пауза растянулась на 5 с, нажатие ушло мимо задания.
            stayAwake(5_000).use { kotlinx.coroutines.delay(1_500) }
            if (ring.link.value.phase != LinkPhase.READY) return
            s = _current.value
        }
        val item = s?.takeIf { it.status == SessionStatus.ACTIVE }?.current
        val key = item?.let { "${s.id}|${s.currentIndex}" }
        if (key == ringTask?.first) return
        mutex.withLock {
            val goal = item?.let { it.target - it.counted }?.takeIf { it > 0 }
            val prev = ringTask
            if (goal == null && prev == null) return@withLock
            reconciler.expectRebase() // и ещё раз через RingCountEvent.Rebase — на случай чужого вызова
            if (ring.setZikrTask(goal, previousGoal = prev?.second)) {
                ringTask = if (key != null && goal != null) key to goal else null
                // Запомнить в занятии — пригодится после перезапуска.
                _current.value?.let { cur ->
                    val idx = if (goal != null && key == "${cur.id}|${cur.currentIndex}") cur.currentIndex else null
                    if (cur.ringTaskIndex != idx || cur.ringTaskGoal != goal) save(cur.copy(ringTaskIndex = idx, ringTaskGoal = goal.takeIf { idx != null }))
                }
            }
        }
    }

    /**
     * После засчитанного нажатия: если оно пришло вне только что поставленного задания, цель на кольце
     * больше остатка пункта — ставим задание заново на остаток. Под [mutex].
     */
    private suspend fun fixRingTaskDrift(taskCount: Long) {
        val s = _current.value?.takeIf { it.status == SessionStatus.ACTIVE } ?: return
        val item = s.current ?: return
        val (key, goal) = ringTask ?: return
        if (key != "${s.id}|${s.currentIndex}") return
        val left = item.target - item.counted
        val fixed = RingTaskDrift.correctedGoal(goal, taskCount, left) ?: return
        log.info(LogSource.APP, "Нажатие вне задания: на кольце цель $goal, в пункте осталось $left — ставлю цель $fixed")
        reconciler.expectRebase()
        if (ring.setZikrTask(fixed, previousGoal = goal)) {
            ringTask = key to fixed
            save(s.copy(ringTaskIndex = s.currentIndex, ringTaskGoal = fixed))
        }
    }

    // ------------------------------------------------------------------ кольцо

    private var lastIdleSaveAt = 0L

    private suspend fun onRing(e: RingCountEvent) {
        if (e is RingCountEvent.Rebase) {
            mutex.withLock { reconciler.expectRebase() }
            return
        }
        if (e is RingCountEvent.TaskDone) {
            mutex.withLock {
                val change = reconciler.onTaskDone(e.goal)
                val s = _current.value
                val item = s?.current
                // Только для пункта, под который стоит задание, и не больше его остатка.
                if (change is RingCountReconciler.Change.Delta && s != null && item != null &&
                    s.status == SessionStatus.ACTIVE && s.ringTaskIndex == s.currentIndex
                ) {
                    val add = minOf(change.count, item.target - item.counted)
                    log.info(LogSource.APP, "Q20: задание на кольце выполнено, досчитываю $add (без отдельных нажатий: ${change.count})")
                    if (add > 0) apply(s, add, ringValue = reconciler.last, source = "кольцо, Q20")
                }
            }
            return
        }
        if (e !is RingCountEvent.Count) return
        mutex.withLock {
            val change = reconciler.onCount(e.value, e.base)
            val s = _current.value ?: return@withLock
            if (s.status != SessionStatus.ACTIVE) {
                // Вне занятия повторения не считаются, но точку отсчёта двигаем, чтобы не было скачка.
                // В базу — только для паузы (после перезапуска с ней сверяется кольцо) и не чаще раза в 2 с:
                // 24.12 после конца занятия каждое из 939 нажатий свободного счёта писалось в базу,
                // очередь событий переполнилась, и 11 нажатий попали в следующее занятие.
                if (s.ringLastCount != e.value) {
                    val moved = s.copy(ringLastCount = e.value)
                    val t = now()
                    if (s.status == SessionStatus.PAUSED && t - lastIdleSaveAt >= 2_000) {
                        lastIdleSaveAt = t
                        save(moved)
                    } else {
                        _current.value = moved
                    }
                }
                return@withLock
            }
            when (change) {
                RingCountReconciler.Change.None -> Unit
                is RingCountReconciler.Change.Baseline -> {
                    log.info(LogSource.APP, "Счёт: точка отсчёта кольца ${e.value} (было ${s.ringLastCount ?: "—"}), занятие не меняется")
                    save(s.copy(ringLastCount = e.value))
                }
                is RingCountReconciler.Change.Delta -> {
                    apply(s, change.count, ringValue = e.value, source = "кольцо: общий ${e.base}, задание ${e.value - e.base}" + if (e.fromSnapshot) ", Q12" else "")
                    fixRingTaskDrift(taskCount = e.value - e.base)
                }
                is RingCountReconciler.Change.Reset -> {
                    val title = s.current?.label ?: s.title
                    log.info(LogSource.APP, "Кольцо сброшено (${change.from} → ${e.value}): сбрасываю текущий зикр «$title»")
                    val reset = resetCurrentItem(s)
                    _events.tryEmit(SessionEvent.RingReset(title))
                    apply(reset, change.countSinceReset, ringValue = e.value, source = "кольцо после сброса")
                }
            }
        }
    }

    // ------------------------------------------------------------------ действия

    fun startSequence(sequence: ZikrSequence) = start(sequence.name, sequence.id, sequence.steps)

    fun startSingle(zikr: Zikr) = start(zikr.label, null, listOf(SequenceStep(zikr, null)))

    /** Заучивание: обратный отсчёт повторений — для отрывка целиком или для каждого аята. */
    fun startMemorize(item: app.tasbih.memorize.MemorizeItem) {
        scope.launch {
            mutex.withLock {
                _current.value = repo.startMemorizeSession(
                    item.id, item.label, item.repetitions, reconciler.last,
                    item.surah, item.ayahFrom, item.ayahTo, item.perAyah,
                )
                log.info(LogSource.APP, "Начато заучивание «${item.label}»: ${item.repetitions} повторений" + if (item.perAyah) " каждого аята" else "")
            }
        }
    }

    private fun start(title: String, sequenceId: String?, steps: List<SequenceStep>) {
        if (steps.isEmpty()) return
        scope.launch {
            mutex.withLock {
                val s = repo.startSession(title, sequenceId, steps, reconciler.last)
                _current.value = s
                log.info(LogSource.APP, "Начато занятие «$title»: ${steps.size} пунктов, точка отсчёта кольца ${reconciler.last ?: "—"}")
            }
        }
    }

    /** Экранная кнопка. Возвращает false, если сейчас считает кольцо. */
    fun tap(): Boolean {
        if (ringCounting.value) return false
        scope.launch {
            mutex.withLock {
                val s = _current.value ?: return@withLock
                // Счёт с экрана — задание на кольце (если было) уже не совпадает с остатком.
                if (s.status == SessionStatus.ACTIVE) apply(s.copy(ringTaskIndex = null, ringTaskGoal = null), 1, ringValue = s.ringLastCount, source = "экран")
            }
        }
        return true
    }

    fun pause() = setStatus(SessionStatus.PAUSED)

    fun resume() = setStatus(SessionStatus.ACTIVE)

    /** Завершить досрочно: занятие остаётся в истории как незавершённое. */
    fun stop() = setStatus(SessionStatus.STOPPED)

    /** Сбросить текущий пункт вручную. */
    fun resetCurrent() {
        scope.launch {
            mutex.withLock {
                _current.value?.let {
                    val reset = resetCurrentItem(it)
                    log.info(LogSource.APP, "Счёт: сброшен вручную, ${position(it)} → ${position(reset)}")
                    save(reset)
                }
            }
        }
    }

    /** Продолжить незавершённое занятие из истории. */
    fun resumeFromHistory(id: String) {
        scope.launch {
            mutex.withLock {
                val s = repo.session(id) ?: return@withLock
                if (s.currentIndex >= s.items.size) return@withLock
                _current.value?.takeIf { it.id != id && it.isOpen }?.let {
                    repo.saveSession(it.copy(status = SessionStatus.STOPPED, finishedAt = now(), updatedAt = now()))
                }
                val resumed = s.copy(status = SessionStatus.ACTIVE, finishedAt = null, ringLastCount = reconciler.last)
                save(resumed)
            }
        }
    }

    /** Закрыть экран итога: завершённое занятие больше не «текущее». */
    fun dismissFinished() {
        scope.launch {
            mutex.withLock { if (_current.value?.isOpen == false) _current.value = null }
        }
    }

    private fun setStatus(status: SessionStatus) {
        scope.launch {
            mutex.withLock {
                val s = _current.value ?: return@withLock
                if (!s.isOpen) return@withLock
                val t = now()
                val updated = s.copy(
                    status = status,
                    updatedAt = t,
                    finishedAt = if (status == SessionStatus.STOPPED) t else null,
                    ringLastCount = reconciler.last ?: s.ringLastCount,
                )
                save(updated)
                if (status == SessionStatus.STOPPED) _current.value = null
            }
        }
    }

    // ------------------------------------------------------------------ подсчёт

    /** Где занятие сейчас: «пункт 2/11 «…» 5 из 33» — для журнала. */
    private fun position(s: Session): String {
        val item = s.current ?: return "завершено (${s.items.size}/${s.items.size})"
        return "пункт ${s.currentIndex + 1}/${s.items.size} «${item.label.take(30)}» ${item.counted} из ${item.target}"
    }

    /** [source] — откуда повторения (кольцо, экран): пишется в журнал вместе с «было → стало». */
    private suspend fun apply(s: Session, delta: Int, ringValue: Long?, source: String) {
        val t = now()
        val result = SessionEngine.add(s.toEngine(), delta, t)
        val items = s.items.mapIndexed { i, item ->
            val e = result.state.items[i]
            item.copy(counted = e.counted, completedAt = e.completedAt)
        }
        val finished = result.state.finished
        val updated = s.copy(
            items = items,
            currentIndex = result.state.currentIndex.coerceAtMost(items.size),
            status = if (finished) SessionStatus.COMPLETED else s.status,
            finishedAt = if (finished) t else s.finishedAt,
            updatedAt = t,
            ringLastCount = ringValue,
        )
        save(updated)
        log.info(LogSource.APP, "Счёт +$delta ($source): ${position(s)} → ${position(updated)}")
        for (i in result.completed) {
            _events.tryEmit(SessionEvent.ItemCompleted(items[i].label, items.getOrNull(i + 1)?.label))
        }
        if (result.justFinished) {
            _events.tryEmit(SessionEvent.Finished(s.title, s.kind, s.sequenceId))
            log.info(LogSource.APP, "Занятие «${s.title}» завершено")
        }
        if (result.overflow > 0) log.info(LogSource.APP, "Лишние повторения после завершения: ${result.overflow}")
    }

    private fun resetCurrentItem(s: Session): Session {
        val state = SessionEngine.resetCurrent(s.toEngine())
        return s.copy(
            items = s.items.mapIndexed { i, item -> item.copy(counted = state.items[i].counted, completedAt = state.items[i].completedAt) },
            updatedAt = now(),
        )
    }

    private suspend fun save(s: Session) {
        repo.saveSession(s)
        _current.value = s
    }

    private fun Session.toEngine() = EngineState(items.map { EngineItem(it.target, it.counted, it.completedAt) }, currentIndex)

    private fun now() = System.currentTimeMillis()
}
