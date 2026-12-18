package app.tasbih.ble

import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogKind
import app.tasbih.diag.LogSource
import app.tasbih.protocol.RingCommands
import app.tasbih.protocol.RingTimestamp
import app.tasbih.protocol.toHex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Имитатор кольца для разработки без устройства.
 * Формат его сообщений повторяет ПРЕДПОЛОЖЕНИЯ из docs/iqibla-protocol.md и
 * ничего не доказывает о реальном кольце.
 */
class SimulatedRingTransport(
    private val log: DiagnosticLog,
    private val scope: CoroutineScope,
) : RingTransport {

    override val kind = TransportKind.SIMULATOR

    private val _state = MutableStateFlow(LinkState())
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _frames = MutableSharedFlow<ByteArray>(extraBufferCapacity = 256)
    override val frames = _frames.asSharedFlow()

    private val _services = MutableStateFlow<List<GattServiceInfo>>(emptyList())
    override val services: StateFlow<List<GattServiceInfo>> = _services.asStateFlow()

    private val _mtu = MutableStateFlow(DEFAULT_ATT_MTU)
    override val mtu: StateFlow<Int> = _mtu.asStateFlow()

    private val counts = mutableMapOf(1 to 0L, 2 to 0L, 3 to 0L)
    private var channel = 1
    private var tick = 0L
    private var lastQ07: String? = null

    private val ready get() = _state.value.phase == LinkPhase.READY

    override suspend fun connect(address: String, name: String?) {
        _state.value = LinkState(LinkPhase.CONNECTING, address, name)
        delay(300)
        _state.value = LinkState(LinkPhase.DISCOVERING, address, name)
        _services.value = listOf(
            GattServiceInfo(
                UUID.fromString("0000d000-0000-1000-8000-00805f9b34fb"),
                listOf(
                    GattCharInfo(RingUuids.NOTIFY, "NOTIFY", listOf(RingUuids.CCCD)),
                    GattCharInfo(RingUuids.COMMAND, "WRITE_NO_RESP", emptyList()),
                ),
            ),
        )
        delay(200)
        _state.value = LinkState(LinkPhase.SUBSCRIBING, address, name)
        delay(100)
        _mtu.value = 247
        _state.value = LinkState(LinkPhase.READY, address, name, "MTU 247 (имитация)", notifyFound = true, commandFound = true)
        log.info(LogSource.SIMULATOR, "Имитатор подключён")
    }

    override suspend fun disconnect() {
        if (_state.value.phase == LinkPhase.IDLE) return
        _state.value = _state.value.copy(phase = LinkPhase.DISCONNECTED, detail = "отключено пользователем")
        log.info(LogSource.SIMULATOR, "Имитатор отключён")
    }

    override suspend fun send(command: String): SendResult {
        if (!ready) return SendResult.Failed("нет подключения")
        val bytes = RingCommands.encode(command)
        log.add(LogKind.TX, LogSource.SIMULATOR, command, bytes.toHex())
        val code = command.substringBefore(',')
        val reply = when (code) {
            "P02" -> "Q02,${ts()},87,SIM-2.10.1"
            "P12" -> "Q12,${ts()},${counts[1]},${counts[2]},${counts[3]}"
            "P13" -> "Q13,${ts()},1,0,1,100"
            "P19" -> "Q19,${ts()},1"
            else -> null // P07 и неизвестное — без ответа
        }
        if (reply != null) scope.launch {
            delay(80)
            emit(reply)
        }
        return SendResult.Sent
    }

    // --- действия «на кольце»

    fun press(times: Int = 1) {
        repeat(times) {
            counts[channel] = counts.getValue(channel) + 1
            tick++
            emitQ07()
        }
    }

    /** Повтор последнего Q07 (дубликат). */
    fun duplicate() {
        lastQ07?.let(::emit)
    }

    /** Нажатие, уведомление о котором «потерялось». */
    fun pressSilently() {
        counts[channel] = counts.getValue(channel) + 1
        tick++
        log.info(LogSource.SIMULATOR, "Нажатие без уведомления (имитация пропуска)")
    }

    fun resetCounter() {
        counts[channel] = 0
        tick++
        emitQ07()
    }

    fun switchChannel() {
        channel = channel % 3 + 1
        tick++
        emitQ07()
    }

    fun shortForm() = emit("Q07,${counts[channel]}")

    fun garbage() = emit("Q07,${ts()},x,abc")

    fun dropLink() {
        if (!ready) return
        log.warn(LogSource.SIMULATOR, "Имитация обрыва связи")
        _state.value = _state.value.copy(phase = LinkPhase.DISCONNECTED, detail = "связь потеряна (имитация)")
    }

    private fun emitQ07() {
        val msg = "Q07,${ts()},$tick,${counts[channel]},$channel"
        lastQ07 = msg
        emit(msg)
    }

    private fun emit(text: String) {
        if (!ready) return
        _frames.tryEmit(text.toByteArray(Charsets.UTF_8))
    }

    private fun ts() = RingTimestamp.now()
}
