package app.tasbih.ring

import app.tasbih.ble.BleScanner
import app.tasbih.ble.GattRingTransport
import app.tasbih.ble.LinkPhase
import app.tasbih.ble.LinkState
import app.tasbih.ble.RingTransport
import app.tasbih.ble.SimulatedRingTransport
import app.tasbih.ble.TransportKind
import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogKind
import app.tasbih.diag.LogSource
import app.tasbih.protocol.Q07Layout
import app.tasbih.protocol.RingCommands
import app.tasbih.protocol.RingMessage
import app.tasbih.protocol.RingMessageParser
import app.tasbih.protocol.RingTimestamp
import app.tasbih.protocol.toHex
import app.tasbih.settings.DiagSettings
import app.tasbih.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Последние разобранные сообщения каждого типа. */
data class LatestMessages(
    val deviceInfo: RingMessage.DeviceInfo? = null,
    val counter: RingMessage.CounterUpdate? = null,
    val counterAtMs: Long? = null,
    val snapshot: RingMessage.CounterSnapshot? = null,
    val capabilities: RingMessage.Capabilities? = null,
    val screen: RingMessage.ScreenConfig? = null,
    val taskReply: RingMessage.TaskReply? = null,
    val recordClosed: RingMessage.RecordClosed? = null,
    val q07Received: Int = 0,
    val unknownCount: Int = 0,
    val malformedCount: Int = 0,
    /** Текущий общий счёт на кольце: последнее значение из Q07 или Q12. */
    val ringCount: Long? = null,
)

/** Показания счётчика для занятий (см. session/SessionController). */
sealed interface RingCountEvent {
    /**
     * Нажатия на кольце: общий счётчик + счётчик задания. Пока идёт задание (P19), кольцо копит
     * нажатия в счётчике задания, а общий стоит, поэтому считаем по сумме. Из Q07 или Q12 ([fromSnapshot]).
     */
    data class Count(val value: Long, val tick: String?, val fromSnapshot: Boolean, val base: Long = value) : RingCountEvent
    /** Задание на кольце сменилось: сумма может упасть — следующее уменьшение не сброс, а новая точка отсчёта. */
    data object Rebase : RingCountEvent
    /** Q20: задание [taskId] выполнено — на кольце набрано [goal] нажатий задания (в том числе без связи). */
    data class TaskDone(val goal: Int, val taskId: Int?) : RingCountEvent
    data object LinkReady : RingCountEvent
    data object LinkLost : RingCountEvent
}

private const val LOCATE_TIMEOUT_MS = 60_000L

enum class DiagCommand(val code: String, val title: String) {
    DEVICE_INFO("P02", "Батарея и версия"),
    SNAPSHOT("P12", "Снимок счётчиков"),
    CAPABILITIES("P13", "Возможности"),
}

/**
 * Связка транспорт → кодек → подсчёт. Живёт на уровне приложения,
 * поэтому соединение переживает поворот экрана.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RingController(
    private val scope: CoroutineScope,
    val log: DiagnosticLog,
    private val settingsRepo: SettingsRepository,
    val scanner: BleScanner,
    private val ble: GattRingTransport,
    val simulator: SimulatedRingTransport,
    private val is24Hour: () -> Boolean = { true },
) {
    private val _mode = MutableStateFlow(TransportKind.BLE)
    val mode: StateFlow<TransportKind> = _mode.asStateFlow()

    private val transport: RingTransport get() = transportFor(_mode.value)
    private fun transportFor(kind: TransportKind): RingTransport =
        if (kind == TransportKind.BLE) ble else simulator

    val link: StateFlow<LinkState> = _mode.flatMapLatest { transportFor(it).state }
        .stateIn(scope, SharingStarted.Eagerly, LinkState())
    val services = _mode.flatMapLatest { transportFor(it).services }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    val mtu = _mode.flatMapLatest { transportFor(it).mtu }
        .stateIn(scope, SharingStarted.Eagerly, 23)

    val settings: StateFlow<DiagSettings> = settingsRepo.settings
        .stateIn(scope, SharingStarted.Eagerly, DiagSettings())

    private val tracker = CounterTracker()
    private val _trackerState = MutableStateFlow(tracker.state)
    val trackerState: StateFlow<CounterTracker.State> = _trackerState.asStateFlow()

    private val _latest = MutableStateFlow(LatestMessages())
    val latest: StateFlow<LatestMessages> = _latest.asStateFlow()

    private val _locating = MutableStateFlow(false)
    /** Кольцо сейчас вибрирует по «Найти кольцо» (P04,1), пока на нём не нажмут кнопку. */
    val locating: StateFlow<Boolean> = _locating.asStateFlow()
    private var locateTimeout: kotlinx.coroutines.Job? = null

    private val _lastSent = MutableStateFlow<String?>(null)
    val lastSent: StateFlow<String?> = _lastSent.asStateFlow()

    /**
     * Счётчик задания из первого Q12 после подключения: > 0 — на кольце идёт задание.
     * null — ещё не известно (нет связи или Q12 не пришёл).
     */
    private val _taskOnConnect = MutableStateFlow<Long?>(null)
    val taskOnConnect: StateFlow<Long?> = _taskOnConnect.asStateFlow()

    // Как у кадров транспорта: после сна телефона приходит пачка в сотни Q07 (24.12 — 939 подряд).
    private val _countEvents = kotlinx.coroutines.flow.MutableSharedFlow<RingCountEvent>(extraBufferCapacity = 8_192)
    private var droppedCountEvents = 0

    /** Событие счёта; если очередь полна — пишем в журнал (каждое сотое), чтобы потеря была видна. */
    private fun emitCount(e: RingCountEvent) {
        if (!_countEvents.tryEmit(e) && droppedCountEvents++ % 100 == 0) {
            log.warn(source, "Очередь событий счёта полна: событие потеряно (всего $droppedCountEvents)")
        }
    }
    val countEvents: kotlinx.coroutines.flow.SharedFlow<RingCountEvent> = _countEvents

    /** Устройство, к которому нужно держать соединение (null — пользователь отключился). */
    @Volatile private var wanted: Pair<String, String?>? = null
    private var keeper: kotlinx.coroutines.Job? = null
    private var batteryPoll: kotlinx.coroutines.Job? = null
    /** Когда последний раз отправлен P01: после подключения кольцо часто само шлёт R01. */
    @Volatile private var lastTimeSyncSentMs = 0L

    private val ackPolicy = AckPolicy()
    /** Входящие обрабатываются по одному: трекер и политика не потокобезопасны. */
    private val processing = Mutex()

    private val source get() = if (_mode.value == TransportKind.BLE) LogSource.BLE else LogSource.SIMULATOR

    init {
        scope.launch {
            _mode.flatMapLatest { kind -> transportFor(kind).frames.map { kind to it } }
                .collect { (kind, bytes) -> onFrame(kind, bytes) }
        }
        scope.launch {
            var previous = LinkPhase.IDLE
            link.collect { s ->
                if (previous == LinkPhase.READY && s.phase != LinkPhase.READY) onLinkLost()
                if (s.phase == LinkPhase.READY && previous != LinkPhase.READY) onLinkReady()
                previous = s.phase
            }
        }
    }

    // ------------------------------------------------------------- actions

    fun setMode(kind: TransportKind) {
        if (kind == _mode.value) return
        wanted = null
        keeper?.cancel()
        scope.launch {
            transport.disconnect()
            scanner.stop()
            _mode.value = kind
            resetSessionState()
            log.info(LogSource.APP, "Режим: ${if (kind == TransportKind.BLE) "кольцо (BLE)" else "ИМИТАТОР"}")
        }
    }

    /**
     * Подключиться и держать соединение: при обрыве — переподключение с нарастающей
     * паузой (1, 2, 5, 10, 20, 30 с), пока пользователь не нажмёт «Отключить».
     */
    fun connect(address: String, name: String?) {
        scanner.stop()
        wanted = address to name
        keeper?.cancel()
        keeper = scope.launch {
            if (_mode.value == TransportKind.BLE) settingsRepo.setLastDevice(address, name, connectOnStart = true)
            keepConnected()
        }
    }

    private suspend fun keepConnected() {
        var failures = 0
        while (true) {
            val (address, name) = wanted ?: return
            if (link.value.phase != LinkPhase.READY) transport.connect(address, name)
            if (link.value.phase == LinkPhase.READY) {
                failures = 0
                link.first { it.phase != LinkPhase.READY }
                if (wanted == null || !settings.value.autoReconnect) return
                log.info(source, "Связь потеряна — переподключаюсь автоматически")
            } else {
                failures++
            }
            val pause = RECONNECT_DELAYS_MS[minOf(failures, RECONNECT_DELAYS_MS.lastIndex)]
            if (failures > 0) log.info(source, "Повторная попытка через ${pause / 1000} с")
            kotlinx.coroutines.delay(pause)
        }
    }

    /** При запуске: если кольцо было подключено к приложению и не отключено вручную — подключиться. */
    fun autoConnectIfRemembered() {
        if (wanted != null || _mode.value != TransportKind.BLE) return
        scope.launch {
            val s = settingsRepo.settings.first()
            val address = s.lastAddress ?: return@launch
            if (!s.connectOnStart || !s.autoReconnect) return@launch
            if (wanted != null || link.value.phase == LinkPhase.READY || link.value.isBusy) return@launch
            log.info(LogSource.APP, "Автоподключение к ${s.lastName ?: address}")
            connect(address, s.lastName)
        }
    }

    fun reconnect() {
        val s = link.value
        val address = s.address ?: settings.value.lastAddress ?: return
        connect(address, s.name ?: settings.value.lastName)
    }

    fun disconnect() {
        wanted = null
        keeper?.cancel()
        keeper = null
        scope.launch {
            transport.disconnect()
            if (_mode.value == TransportKind.BLE) settingsRepo.setConnectOnStart(false)
        }
    }

    /** Сохранить координаты для кольца (округляются до ~1 км) и сразу сверить часы. null — забыть. */
    fun setRingLocation(lat: Double?, lon: Double?) {
        scope.launch {
            settingsRepo.setRingLocation(lat, lon)
            if (lat == null || lon == null) return@launch
            val la = app.tasbih.settings.roundCoord(lat)
            val lo = app.tasbih.settings.roundCoord(lon)
            withTimeoutOrNull(2_000) { settings.first { it.ringLat == la && it.ringLon == lo } }
            syncTime("место изменено")
        }
    }

    fun setKeepScreenOn(value: Boolean) {
        scope.launch { settingsRepo.setKeepScreenOn(value) }
    }

    /** Запомнить, что про язык кольца [key] («адрес|индекс») уже спросили. */
    fun markRingLanguageAsked(key: String) {
        scope.launch { settingsRepo.setRingLanguageAsked(key) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        scope.launch { settingsRepo.setAutoReconnect(enabled) }
    }

    fun send(command: DiagCommand) {
        val ts = RingTimestamp.now()
        val text = when (command) {
            DiagCommand.DEVICE_INFO -> RingCommands.deviceInfo(ts)
            DiagCommand.SNAPSHOT -> RingCommands.counterSnapshot(ts)
            DiagCommand.CAPABILITIES -> RingCommands.capabilities(ts)
        }
        sendRaw(text)
    }

    /** «Найти кольцо»: кольцо вибрирует, пока не нажмут его кнопку; через [LOCATE_TIMEOUT_MS] — останавливаем сами. */
    fun locateRing() {
        if (link.value.phase != LinkPhase.READY) return
        log.info(source, "Найти кольцо: вибрация до нажатия кнопки")
        _locating.value = true
        sendRaw(RingCommands.findPhone(RingTimestamp.now(), true))
        locateTimeout?.cancel()
        locateTimeout = scope.launch {
            kotlinx.coroutines.delay(LOCATE_TIMEOUT_MS)
            if (_locating.value) {
                log.info(source, "Найти кольцо: за ${LOCATE_TIMEOUT_MS / 1000} с кнопку не нажали, останавливаем")
                stopLocating()
            }
        }
    }

    fun stopLocating() {
        locateTimeout?.cancel()
        if (!_locating.value) return
        _locating.value = false
        if (link.value.phase == LinkPhase.READY) sendRaw(RingCommands.findPhone(RingTimestamp.now(), false))
    }

    /** Вибрация каждые [every] нажатий; 0 — выключить. Запоминается в приложении и повторяется при подключении. */
    fun setCountVibration(every: Int) {
        if (every != 0 && every !in RingCommands.COUNT_VIBRATION_RANGE) return
        if (link.value.phase != LinkPhase.READY) return
        scope.launch { settingsRepo.setCountVibration(every) }
        val text = RingCommands.countVibration(RingTimestamp.now(), every > 0, if (every > 0) every else 10)
        log.info(source, "Изменение настройки: вибрация ${if (every > 0) "каждые $every" else "выкл"}")
        sendRaw(text)
    }

    /** Своя команда с экрана отладки; false — не отправлена (не P.. или запрещённая). */
    fun sendCustom(input: String): Boolean {
        val text = RingCommands.custom(input, RingTimestamp.now()) ?: run {
            log.warn(LogSource.APP, "Своя команда «$input» не отправлена: не P.. или запрещена")
            return false
        }
        log.warn(LogSource.APP, "СВОЯ КОМАНДА: $text")
        sendRaw(text)
        return true
    }

    /** Проба неизвестной характеристики: безобидный запрос P13 туда вместо d004. Ответ, если будет, придёт в d002. */
    fun probeCharacteristic(uuid: java.util.UUID) {
        val text = RingCommands.capabilities(RingTimestamp.now())
        log.warn(LogSource.APP, "ПРОБА: $text в ${uuid.toString().substring(4, 8)}")
        scope.launch {
            _lastSent.value = text
            transport.probe(uuid, text)
        }
    }

    /** Экспериментальная операция: P07 с tick 0 (не из штатного обмена). */
    fun sendExperimentalP07Zero() {
        log.warn(LogSource.APP, "ЭКСПЕРИМЕНТ: отправка P07 с tick 0")
        sendRaw(RingCommands.counterAck(RingTimestamp.now(), "0"))
    }

    // ------------------------------------------------------------ настройки кольца

    fun setZikrReminder(minutes: Int, from: String, to: String) =
        applySetting("напоминание о зикре") { RingCommands.zikrReminder(it, minutes, from, to) }

    /**
     * Намазы на кольце: метод, аср и включение. Координаты и пояс — те же, что для часов.
     * Метод запоминается в приложении: кольцо его не сообщает.
     */
    fun setPrayer(enabled: Boolean, method: Int, hanafiAsr: Boolean) {
        val st = settings.value
        val lat = st.ringLat
        val lon = st.ringLon
        if (lat == null || lon == null) {
            log.warn(source, "P09 не отправлен: координаты для кольца не заданы")
            return
        }
        scope.launch { settingsRepo.setPrayer(method, hanafiAsr) }
        applySetting("намазы: ${if (enabled) "метод $method, аср ${if (hanafiAsr) "ханафи" else "стандарт"}" else "выкл"}") {
            RingCommands.prayerSettings(it, enabled, method, hanafiAsr, lat, lon, utcOffsetHours())
        }
    }

    fun setPrayerReminders(items: List<RingCommands.PrayerReminder>) =
        applySetting("напоминания о намазах") { RingCommands.prayerReminders(it, items) }

    /**
     * Задание на кольце: по достижении [goal] нажатий кольцо вибрирует (Q20).
     * null — снять задание [previousGoal]. Возвращает false, если кольцо не на связи.
     */
    fun setZikrTask(goal: Int?, previousGoal: Int? = null): Boolean {
        if (link.value.phase != LinkPhase.READY) return false
        val ts = RingTimestamp.now()
        val text = when {
            goal != null && goal > 0 -> RingCommands.startTask(ts, goal, ZIKR_TASK_ID)
            previousGoal != null && previousGoal > 0 -> RingCommands.stopTask(ts, previousGoal, ZIKR_TASK_ID)
            else -> return false
        }
        log.info(source, if (goal != null) "Задание на кольце: цель $goal" else "Снимаю задание на кольце")
        emitCount(RingCountEvent.Rebase)
        sendRaw(text)
        return true
    }

    /** Только для отладки (debug-сборка, adb): разрешены чтение и P23. */
    fun debugSend(text: String) {
        val code = text.substringBefore(',')
        if (code !in setOf("P02", "P12", "P13", "P23", "P25")) {
            log.warn(source, "Отладочная команда $code не разрешена")
            return
        }
        if (code == "P23") applySetting("отладка P23") { ts -> "P23,$ts," + text.substringAfter(',') }
        else sendRaw("$code,${RingTimestamp.now()}")
    }

    private fun utcOffsetHours(): Double =
        java.time.ZoneId.systemDefault().rules.getOffset(java.time.Instant.now()).totalSeconds / 3600.0

    fun setGoal(goal: Int) = applySetting("цель $goal") { RingCommands.zikrGoal(it, goal) }

    fun flipScreen() = applySetting("переворот экрана") { RingCommands.flipScreen(it) }

    fun setLanguage(index: Int) = applySetting("язык кольца $index") { RingCommands.language(it, index) }

    fun setBrightness(level: Int) = applySetting("яркость $level") { RingCommands.brightness(it, level) }

    fun setScreenOffTime(value: Int) = applySetting("время погасания экрана $value") { RingCommands.screenOffTime(it, value) }

    /** Отправить настройку и перечитать настройки кольца, чтобы показать то, что оно приняло. */
    /**
     * Часы кольца (P01): время, пояс и координаты. Без заданных пользователем координат
     * не отправляется — иначе кольцо посчитает намазы и киблу для чужого места.
     * @return false, если координаты не заданы или нет связи.
     */
    fun syncTime(reason: String = "вручную", skipIfRecent: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (skipIfRecent && now - lastTimeSyncSentMs < 5_000) return true
        val st = settings.value
        val lat = st.ringLat
        val lon = st.ringLon
        if (lat == null || lon == null) {
            log.info(source, "P01 не отправлен ($reason): координаты для кольца не заданы")
            return false
        }
        if (link.value.phase != LinkPhase.READY) return false
        val cmd = RingCommands.timeSync(RingTimestamp.now(), is24Hour(), utcOffsetHours(), lat, lon)
        log.info(source, "Синхронизация часов кольца ($reason)")
        lastTimeSyncSentMs = now
        sendRaw(cmd)
        return true
    }

    private fun applySetting(title: String, build: (String) -> String) {
        if (link.value.phase != LinkPhase.READY) return
        val text = try {
            build(RingTimestamp.now())
        } catch (e: IllegalArgumentException) {
            log.warn(source, "Настройка «$title» не отправлена: ${e.message}")
            return
        }
        log.info(source, "Изменение настройки: $title")
        scope.launch {
            transport.send(text)
            _lastSent.value = text
            kotlinx.coroutines.delay(700)
            transport.send(RingCommands.capabilities(RingTimestamp.now()))
            kotlinx.coroutines.delay(400)
            transport.send(RingCommands.screenConfig(RingTimestamp.now()))
        }
    }

    private fun sendRaw(text: String) {
        scope.launch {
            _lastSent.value = text
            transport.send(text)
        }
    }

    fun setAutoAck(enabled: Boolean) {
        scope.launch { settingsRepo.setAutoAck(enabled) }
        if (enabled) ackPolicy.reset()
    }

    fun setLayout(layout: Q07Layout) {
        scope.launch { settingsRepo.setLayout(layout) }
    }

    fun resetLayout() {
        scope.launch { settingsRepo.resetLayout() }
    }

    fun resumeCounting() = withTracker {
        tracker.resume()
        log.info(LogSource.APP, "Подсчёт продолжен с новой точки отсчёта: ${tracker.state.baseline ?: "следующее показание"}")
    }

    fun pauseCounting() = withTracker { tracker.pause(PauseReason.USER) }

    fun resetCounting() = withTracker {
        tracker.reset()
        log.info(LogSource.APP, "Подсчёт сброшен, ждём новую точку отсчёта")
    }

    fun clearLog() = log.clear()

    fun exportText(): String {
        val s = link.value
        val st = settings.value
        val l = _latest.value
        val header = buildString {
            appendLine("Tasbih — журнал диагностики кольца")
            appendLine("Режим: ${if (_mode.value == TransportKind.BLE) "кольцо (BLE)" else "ИМИТАТОР — данные не от кольца"}")
            appendLine("Телефон: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            appendLine("Устройство: ${s.name ?: "?"} ${s.address ?: "?"}; состояние: ${s.phase.title}; MTU ${mtu.value}")
            appendLine("Версия (Q02): ${l.deviceInfo?.version ?: "?"}, батарея: ${l.deviceInfo?.batteryLevel ?: "?"}/3, ${l.deviceInfo?.voltageMv ?: "?"} мВ")
            appendLine("Автоответ P07: ${st.autoAck}; раскладка Q07: tick=${st.q07Layout.tickIndex}, count=${st.q07Layout.countIndex}, channel=${st.q07Layout.channelIndex}")
            appendLine("Подсчёт: ${_trackerState.value}")
            appendLine("Сервисы:")
            services.value.forEach { svc ->
                appendLine("  ${svc.uuid}")
                svc.characteristics.forEach { c -> appendLine("    ${c.uuid} [${c.properties}]") }
            }
        }
        return log.render(header)
    }

    // ------------------------------------------------------------- incoming

    private suspend fun onFrame(kind: TransportKind, bytes: ByteArray) = processing.withLock {
        val src = if (kind == TransportKind.BLE) LogSource.BLE else LogSource.SIMULATOR
        val messages = RingMessageParser.splitFrame(bytes)
        log.add(LogKind.RX, src, messages.joinToString(" ⏎ ").ifEmpty { "(пусто)" }, bytes.toHex())
        for (text in messages) handleMessage(src, RingMessageParser.parse(text, settings.value.q07Layout))
    }

    private fun handleMessage(src: LogSource, msg: RingMessage) {
        msg.problems.forEach { log.warn(src, "${msg.raw.code}: $it") }
        when (msg) {
            is RingMessage.DeviceInfo -> {
                _latest.value = _latest.value.copy(deviceInfo = msg)
                log.add(
                    LogKind.PARSED, src,
                    "Q02: батарея ${msg.batteryLevel ?: "?"}/3, ${chargingText(msg.charging)}, ${msg.voltageMv ?: "?"} мВ, версия ${msg.version ?: "?"}",
                )
            }
            is RingMessage.CounterUpdate -> onCounter(src, msg)
            is RingMessage.RecordClosed -> {
                _latest.value = _latest.value.copy(recordClosed = msg)
                log.add(LogKind.PARSED, src, "Q06: запись закрыта, ${msg.start} → ${msg.end}, итог ${msg.count ?: "?"}, tick ${msg.tick ?: "?"}, флаг ${msg.endFlag ?: "?"}")
                // После P12 кольцо присылает и старые, не выгруженные записи. Закрытием текущей
                // считаем только Q06 с tick текущего Q07. P06 (выгрузку) не шлём: записи нужны iQIBLA Life.
                val currentTick = _latest.value.counter?.tick
                if (msg.tick != null && msg.tick == currentTick) {
                    tracker.onRecordClosed()
                    _trackerState.value = tracker.state
                    log.add(LogKind.PARSED, src, "Это текущая запись: следующее обнуление счётчика — штатное")
                } else {
                    log.add(LogKind.PARSED, src, "Это сохранённая ранее запись, на подсчёт не влияет")
                }
            }
            is RingMessage.CounterSnapshot -> {
                _latest.value = _latest.value.copy(snapshot = msg, ringCount = msg.count ?: _latest.value.ringCount)
                log.add(LogKind.PARSED, src, "Q12: непереданных записей ${msg.unsentRecords ?: "?"}, текущий счёт ${msg.count ?: "?"}, счёт задания ${msg.taskCount ?: "?"}")
                // Q12 даёт исходное значение до первого нажатия.
                val count = msg.count
                if (count != null && _taskOnConnect.value == null) _taskOnConnect.value = msg.taskCount ?: 0
                if (count != null) emitCount(RingCountEvent.Count(count + (msg.taskCount ?: 0), null, fromSnapshot = true, base = count))
                if (count != null && tracker.state.status == CounterTracker.Status.WAITING_BASELINE) {
                    val event = tracker.onReading(CounterReading(count, null))
                    _trackerState.value = tracker.state
                    log.add(LogKind.PARSED, src, "Подсчёт (из Q12): ${describe(event)}")
                }
            }
            is RingMessage.Capabilities -> {
                _latest.value = _latest.value.copy(capabilities = msg)
                log.add(LogKind.PARSED, src, "Q13: задания ${msg.supportsTasks ?: "?"}, цель ${msg.goal ?: "?"}, версия протокола ${msg.protocolVersion ?: "?"}")
            }
            is RingMessage.ScreenConfig -> {
                _latest.value = _latest.value.copy(screen = msg)
                log.add(LogKind.PARSED, src, "Q25: время погасания экрана ${msg.screenOffTime ?: "?"}, напоминания о намазах ${msg.prayerReminders}")
            }
            is RingMessage.TimeSyncRequest -> {
                log.add(LogKind.PARSED, src, "R01: кольцо просит синхронизацию времени")
                syncTime("ответ на R01")
            }
            is RingMessage.PrayerReminderAck -> log.add(LogKind.PARSED, src, "Q23: кольцо приняло напоминания о намазах")
            is RingMessage.BrightnessAck -> log.add(LogKind.PARSED, src, "Q15: кольцо приняло яркость")
            is RingMessage.CountVibrationAck -> log.add(LogKind.PARSED, src, "Q24: кольцо приняло вибрацию каждые N")
            is RingMessage.FindPhoneAck -> log.add(LogKind.PARSED, src, "Q04: кольцо приняло «найти телефон»")
            is RingMessage.FindPhoneStopped -> {
                log.add(LogKind.PARSED, src, "R04: на кольце нажали кнопку, «найти телефон» остановлен")
                locateTimeout?.cancel()
                _locating.value = false
            }
            is RingMessage.LanguageAck -> log.add(LogKind.PARSED, src, "Q16: кольцо приняло язык")
            is RingMessage.PrayerAck -> log.add(LogKind.PARSED, src, "Q09: кольцо приняло настройки намазов")
            is RingMessage.TimeSyncAck -> {
                log.add(LogKind.PARSED, src, "Q01: кольцо приняло время")
                scope.launch { settingsRepo.setLastTimeSync(System.currentTimeMillis()) }
            }
            is RingMessage.TaskDone -> {
                log.add(LogKind.PARSED, src, "Q20: задание выполнено, цель ${msg.goal ?: "?"}, taskId ${msg.taskId ?: "?"}, ${msg.start ?: "?"} → ${msg.end ?: "?"}")
                if (msg.goal != null && msg.taskId == ZIKR_TASK_ID) emitCount(RingCountEvent.TaskDone(msg.goal, msg.taskId))
            }
            is RingMessage.TaskReply -> {
                _latest.value = _latest.value.copy(taskReply = msg)
                log.add(LogKind.PARSED, src, "Q19 (ответ на настройку задания): ${msg.raw.payload}")
            }
            is RingMessage.Unknown -> {
                _latest.value = _latest.value.copy(unknownCount = _latest.value.unknownCount + 1)
                log.add(LogKind.PARSED, src, "Неизвестное сообщение ${msg.raw.code}: ${msg.raw.payload}")
            }
            is RingMessage.Malformed -> {
                _latest.value = _latest.value.copy(malformedCount = _latest.value.malformedCount + 1)
                log.warn(src, "Некорректные данные: «${msg.raw.text.take(80)}»")
            }
        }
    }

    private fun onCounter(src: LogSource, msg: RingMessage.CounterUpdate) {
        _latest.value = _latest.value.copy(
            counter = msg, counterAtMs = System.currentTimeMillis(), ringCount = msg.count ?: _latest.value.ringCount,
            q07Received = _latest.value.q07Received + 1,
        )
        log.add(
            LogKind.PARSED, src,
            "Q07${if (msg.isShort) " (короткий)" else ""}: счётчик ${msg.count ?: "?"}, tick ${msg.tick ?: "—"}, канал ${msg.channel ?: "—"}" +
                (msg.dailyTotal?.let { ", за день $it" } ?: ""),
        )
        msg.count?.let { count ->
            emitCount(RingCountEvent.Count(count + (msg.taskCount ?: 0), msg.tick, fromSnapshot = false, base = count))
            val event = tracker.onReading(CounterReading(count, msg.channel))
            _trackerState.value = tracker.state
            log.add(LogKind.PARSED, src, "Подсчёт: ${describe(event)}")
        }
        val key = "${msg.tick}|${msg.count}"
        when (val d = ackPolicy.decide(msg.tick, System.currentTimeMillis(), settings.value.autoAck, key)) {
            AckPolicy.Decision.Send -> sendRaw(RingCommands.counterAck(RingTimestamp.now(), msg.tick!!))
            is AckPolicy.Decision.Skip -> {
                if (ackPolicy.tripped) log.error(src, "P07 не отправлен: ${d.reason}") else log.info(src, "P07 не отправлен: ${d.reason}")
            }
        }
    }

    /** После подключения: сбросить защиту P07 и запросить Q12 — текущий счёт как точку отсчёта. */
    private fun onLinkReady() {
        ackPolicy.reset()
        _taskOnConnect.value = null
        emitCount(RingCountEvent.LinkReady)
        scope.launch {
            kotlinx.coroutines.delay(300)
            log.info(source, "Запрос текущего счёта (P12) после подключения")
            send(DiagCommand.SNAPSHOT)
        }
        // Заряд: P02 сразу после подключения и затем раз в 15 минут, пока связь есть.
        batteryPoll?.cancel()
        batteryPoll = scope.launch {
            kotlinx.coroutines.delay(1_000)
            if (link.value.phase == LinkPhase.READY) {
                if (syncTime("после подключения", skipIfRecent = true)) kotlinx.coroutines.delay(500)
                send(DiagCommand.CAPABILITIES) // настройки кольца (P13) — только чтение
                kotlinx.coroutines.delay(500)
                sendRaw(RingCommands.screenConfig(RingTimestamp.now())) // экран (P25) — только чтение
                // Вибрация каждые N: кольцо её не сообщает, поэтому повторяем сохранённую (только если включена).
                val every = settings.value.countVibration
                if (every in RingCommands.COUNT_VIBRATION_RANGE) {
                    kotlinx.coroutines.delay(500)
                    log.info(source, "Повтор вибрации каждые $every после подключения")
                    sendRaw(RingCommands.countVibration(RingTimestamp.now(), true, every))
                }
                kotlinx.coroutines.delay(500)
            }
            while (link.value.phase == LinkPhase.READY) {
                send(DiagCommand.DEVICE_INFO)
                kotlinx.coroutines.delay(BATTERY_POLL_MS)
            }
        }
    }

    private fun chargingText(c: Int?) = when (c) {
        0 -> "не заряжается"
        1 -> "заряжается"
        2 -> "заряжено"
        else -> "зарядка ?"
    }

    private fun onLinkLost() = withTracker {
        _taskOnConnect.value = null
        locateTimeout?.cancel()
        _locating.value = false
        emitCount(RingCountEvent.LinkLost)
        if (tracker.state.baseline != null) {
            tracker.markUncertain()
            log.warn(source, "Связь прервалась: подсчёт на паузе до подтверждения новой точки отсчёта")
        }
    }

    private fun resetSessionState() = withTracker {
        tracker.reset()
        ackPolicy.reset()
        _latest.value = LatestMessages()
        _lastSent.value = null
    }

    private companion object {
        /** Номер задания от этого приложения (у iQIBLA Life — номера с сервера). */
        const val ZIKR_TASK_ID = 1

        const val BATTERY_POLL_MS = 15 * 60_000L
        val RECONNECT_DELAYS_MS = longArrayOf(1_000, 1_000, 2_000, 5_000, 10_000, 20_000, 30_000)
    }

    private fun withTracker(block: () -> Unit) {
        scope.launch {
            processing.withLock {
                block()
                _trackerState.value = tracker.state
            }
        }
    }

    private fun describe(e: CounterTracker.Event): String = when (e) {
        is CounterTracker.Event.Baseline -> "точка отсчёта = ${e.value}"
        is CounterTracker.Event.Counted -> "+${e.delta}, прогресс ${e.progress}"
        CounterTracker.Event.Duplicate -> "повтор значения, без изменений"
        is CounterTracker.Event.RecordRestarted -> "кольцо начало новую запись (${e.from} → ${e.to}), новая точка отсчёта, прогресс сохранён"
        is CounterTracker.Event.Decreased -> "значение уменьшилось ${e.from} → ${e.to}: пауза (возможен сброс)"
        is CounterTracker.Event.ChannelChanged -> "смена канала ${e.from} → ${e.to}: пауза"
        is CounterTracker.Event.IgnoredWhilePaused -> "на паузе, показание ${e.reading.value} не учтено"
    }
}
