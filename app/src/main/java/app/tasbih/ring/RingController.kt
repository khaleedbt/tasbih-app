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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Последние разобранные сообщения каждого типа. */
data class LatestMessages(
    val deviceInfo: RingMessage.DeviceInfo? = null,
    val counter: RingMessage.CounterUpdate? = null,
    val counterAtMs: Long? = null,
    val snapshot: RingMessage.CounterSnapshot? = null,
    val capabilities: RingMessage.Capabilities? = null,
    val taskReply: RingMessage.TaskReply? = null,
    val q07Received: Int = 0,
    val unknownCount: Int = 0,
    val malformedCount: Int = 0,
)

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

    private val _lastSent = MutableStateFlow<String?>(null)
    val lastSent: StateFlow<String?> = _lastSent.asStateFlow()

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
                if (s.phase == LinkPhase.READY && previous != LinkPhase.READY) ackPolicy.reset()
                previous = s.phase
            }
        }
    }

    // ------------------------------------------------------------- actions

    fun setMode(kind: TransportKind) {
        if (kind == _mode.value) return
        scope.launch {
            transport.disconnect()
            scanner.stop()
            _mode.value = kind
            resetSessionState()
            log.info(LogSource.APP, "Режим: ${if (kind == TransportKind.BLE) "кольцо (BLE)" else "ИМИТАТОР"}")
        }
    }

    fun connect(address: String, name: String?) {
        scanner.stop()
        scope.launch {
            if (_mode.value == TransportKind.BLE) settingsRepo.setLastDevice(address, name)
            transport.connect(address, name)
        }
    }

    fun reconnect() {
        val s = link.value
        val address = s.address ?: settings.value.lastAddress ?: return
        connect(address, s.name ?: settings.value.lastName)
    }

    fun disconnect() {
        scope.launch { transport.disconnect() }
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

    /** Экспериментальная операция: P07 с tick 0 (не из штатного обмена). */
    fun sendExperimentalP07Zero() {
        log.warn(LogSource.APP, "ЭКСПЕРИМЕНТ: отправка P07 с tick 0")
        sendRaw(RingCommands.counterAck(RingTimestamp.now(), "0"))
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
            appendLine("Версия (Q02): ${l.deviceInfo?.version ?: "?"}, батарея: ${l.deviceInfo?.batteryPercent ?: "?"}")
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
                log.add(LogKind.PARSED, src, "Q02: батарея ${msg.batteryPercent ?: "?"}%, версия ${msg.version ?: "?"}")
            }
            is RingMessage.CounterUpdate -> onCounter(src, msg)
            is RingMessage.CounterSnapshot -> {
                _latest.value = _latest.value.copy(snapshot = msg)
                log.add(LogKind.PARSED, src, "Q12: значения ${msg.values.joinToString { it?.toString() ?: "?" }}")
            }
            is RingMessage.Capabilities -> {
                _latest.value = _latest.value.copy(capabilities = msg)
                log.add(LogKind.PARSED, src, "Q13: поля ${msg.raw.payload}")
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
            counter = msg, counterAtMs = System.currentTimeMillis(),
            q07Received = _latest.value.q07Received + 1,
        )
        log.add(
            LogKind.PARSED, src,
            "Q07${if (msg.isShort) " (короткий)" else ""}: счётчик ${msg.count ?: "?"}, tick ${msg.tick ?: "—"}, сессия ${msg.session ?: "—"}, канал ${msg.channel ?: "—"}",
        )
        msg.count?.let { count ->
            val event = tracker.onReading(CounterReading(count, msg.channel))
            _trackerState.value = tracker.state
            log.add(LogKind.PARSED, src, "Подсчёт: ${describe(event)}")
        }
        when (val d = ackPolicy.decide(msg.tick, System.currentTimeMillis(), settings.value.autoAck)) {
            AckPolicy.Decision.Send -> sendRaw(RingCommands.counterAck(RingTimestamp.now(), msg.tick!!))
            is AckPolicy.Decision.Skip -> {
                if (ackPolicy.tripped) log.error(src, "P07 не отправлен: ${d.reason}") else log.info(src, "P07 не отправлен: ${d.reason}")
            }
        }
    }

    private fun onLinkLost() = withTracker {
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
        is CounterTracker.Event.Decreased -> "значение уменьшилось ${e.from} → ${e.to}: пауза (возможен сброс)"
        is CounterTracker.Event.ChannelChanged -> "смена канала ${e.from} → ${e.to}: пауза"
        is CounterTracker.Event.IgnoredWhilePaused -> "на паузе, показание ${e.reading.value} не учтено"
    }
}
