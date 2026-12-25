package app.tasbih.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogKind
import app.tasbih.diag.LogSource
import app.tasbih.protocol.RingCommands
import app.tasbih.protocol.toHex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * BLE GATT-транспорт кольца iQibla.
 *
 * Порядок подключения (см. docs/iqibla-protocol.md):
 * connectGatt(TRANSPORT_LE) → discoverServices → поиск d002/d004 во всех сервисах →
 * setCharacteristicNotification + запись 01 00 в CCCD (ждём onDescriptorWrite) →
 * requestMtu(512). Все GATT-операции идут строго по одной через [opMutex].
 *
 * Разрешения проверяются до вызова (экран разрешений), поэтому MissingPermission подавлен.
 */
@SuppressLint("MissingPermission")
class GattRingTransport(
    private val context: Context,
    private val log: DiagnosticLog,
) : RingTransport {

    override val kind = TransportKind.BLE

    private val _state = MutableStateFlow(LinkState())
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    // Проснувшись, Android отдаёт накопленные уведомления пачкой: 22 декабря пришло ~1400 за секунду,
    // 726 потерялись при буфере 512. Кадры маленькие (до 244 байт), запас не стоит памяти.
    private val _frames = MutableSharedFlow<ByteArray>(extraBufferCapacity = 8_192)
    override val frames = _frames.asSharedFlow()

    private val _services = MutableStateFlow<List<GattServiceInfo>>(emptyList())
    override val services: StateFlow<List<GattServiceInfo>> = _services.asStateFlow()

    private val _mtu = MutableStateFlow(DEFAULT_ATT_MTU)
    override val mtu: StateFlow<Int> = _mtu.asStateFlow()

    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    /** Последовательность GATT-операций: одна операция в полёте. */
    private val opMutex = Mutex()
    /** Подключение/отключение не должны пересекаться. */
    private val lifecycleMutex = Mutex()

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var notifyChar: BluetoothGattCharacteristic? = null
    @Volatile private var commandChar: BluetoothGattCharacteristic? = null
    @Volatile private var pending: Pending? = null
    @Volatile private var connectWaiter: CompletableDeferred<Int>? = null

    private enum class Op { DISCOVER, WRITE_DESCRIPTOR, MTU, WRITE_CHARACTERISTIC }

    private data class OpResult(val status: Int, val value: Int = 0) {
        val ok get() = status == BluetoothGatt.GATT_SUCCESS
    }

    private class Pending(val op: Op, val result: CompletableDeferred<OpResult> = CompletableDeferred())

    private fun info(text: String) = log.info(LogSource.BLE, text)
    private fun warn(text: String) = log.warn(LogSource.BLE, text)
    private fun error(text: String) = log.error(LogSource.BLE, text)

    // ---------------------------------------------------------------- connect

    override suspend fun connect(address: String, name: String?) = lifecycleMutex.withLock {
        if (gatt != null) disconnectLocked("переподключение")
        _services.value = emptyList()
        _mtu.value = DEFAULT_ATT_MTU

        val adapter = bluetoothManager?.adapter
        if (adapter == null) return@withLock fail(address, name, "Bluetooth недоступен на этом устройстве")
        if (!adapter.isEnabled) return@withLock fail(address, name, "Bluetooth выключен")
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            return@withLock fail(address, name, "Некорректный адрес: $address")
        }

        var attempt = 1
        while (true) {
            setPhase(LinkPhase.CONNECTING, address, name, "попытка $attempt")
            info("connectGatt($address, autoConnect=false, TRANSPORT_LE), попытка $attempt")
            val waiter = CompletableDeferred<Int>()
            connectWaiter = waiter
            val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (g == null) return@withLock fail(address, name, "connectGatt вернул null")
            gatt = g
            val status = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { waiter.await() }
            connectWaiter = null
            if (status == BluetoothGatt.GATT_SUCCESS) break
            closeGatt(g)
            val reason = if (status == null) "таймаут ${CONNECT_TIMEOUT_MS / 1000} с" else "status=$status (${statusName(status)})"
            // 133 (GATT_ERROR) часто бывает разовым — одна повторная попытка.
            if (attempt == 1 && status == 133) {
                warn("Подключение не удалось: $reason. Повтор через 1 с")
                attempt++
                delay(1_000)
                continue
            }
            return@withLock fail(address, name, "Подключение не удалось: $reason")
        }
        val g = gatt ?: return@withLock fail(address, name, "Соединение потеряно")
        info("Соединение установлено")

        // --- сервисы
        setPhase(LinkPhase.DISCOVERING, address, name)
        val discovered = runOp(Op.DISCOVER, DISCOVER_TIMEOUT_MS) { g.discoverServices() }
        if (!discovered.ok) return@withLock failAndClose(g, address, name, "Обнаружение сервисов: ${describe(discovered)}")
        val services = g.services.orEmpty()
        _services.value = services.map(::describeService)
        info("Найдено сервисов: ${services.size}")
        services.forEach { s ->
            info("  сервис ${s.uuid}")
            s.characteristics.forEach { c ->
                info("    характеристика ${c.uuid} [${propertiesString(c.properties)}]")
            }
        }

        val nc = findCharacteristic(services, RingUuids.NOTIFY)
        val cc = findCharacteristic(services, RingUuids.COMMAND)
        notifyChar = nc
        commandChar = cc
        if (nc == null) return@withLock failAndClose(g, address, name, "Не найдена характеристика уведомлений ${RingUuids.NOTIFY}")
        if (cc == null) warn("Не найдена характеристика команд ${RingUuids.COMMAND}: отправка команд невозможна")
        if (nc.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0) {
            warn("У d002 нет свойства NOTIFY (есть: ${propertiesString(nc.properties)}); пробуем всё равно")
        }

        // --- подписка
        setPhase(LinkPhase.SUBSCRIBING, address, name)
        if (!g.setCharacteristicNotification(nc, true)) {
            return@withLock failAndClose(g, address, name, "setCharacteristicNotification вернул false")
        }
        val cccd = nc.getDescriptor(RingUuids.CCCD)
            ?: return@withLock failAndClose(g, address, name, "У d002 нет дескриптора CCCD ${RingUuids.CCCD}")
        val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE // 01 00
        info("Запись CCCD: ${enable.toHex()}")
        val subscribed = runOp(Op.WRITE_DESCRIPTOR, OP_TIMEOUT_MS) { writeDescriptorCompat(g, cccd, enable) }
        if (!subscribed.ok) return@withLock failAndClose(g, address, name, "Запись CCCD: ${describe(subscribed)}")
        info("Подписка на уведомления включена")

        // --- MTU
        setPhase(LinkPhase.MTU, address, name)
        val mtuResult = runOp(Op.MTU, OP_TIMEOUT_MS) { g.requestMtu(REQUESTED_MTU) }
        if (mtuResult.ok) {
            _mtu.value = mtuResult.value
            info("MTU согласован: ${mtuResult.value} (полезная нагрузка до ${mtuResult.value - 3} байт)")
        } else {
            warn("MTU не согласован (${describe(mtuResult)}), используем $DEFAULT_ATT_MTU")
        }

        _state.value = LinkState(
            phase = LinkPhase.READY, address = address, name = name,
            detail = "MTU ${_mtu.value}", notifyFound = true, commandFound = cc != null,
        )
        info("Кольцо готово к обмену")
    }

    // ---------------------------------------------------------------- send

    override suspend fun send(command: String): SendResult {
        val g = gatt
        val cc = commandChar
        if (g == null || _state.value.phase != LinkPhase.READY) return sendFail(command, "нет подключения")
        if (cc == null) return sendFail(command, "нет характеристики команд d004")
        val bytes = try {
            RingCommands.encode(command)
        } catch (e: IllegalArgumentException) {
            return sendFail(command, e.message ?: "некорректная команда")
        }
        val maxPayload = _mtu.value - 3
        if (bytes.size > maxPayload) {
            // Дробить произвольно нельзя: поддержка кольцом неизвестна.
            return sendFail(command, "длина ${bytes.size} байт больше допустимых $maxPayload при MTU ${_mtu.value}; дробление не выполняется")
        }
        log.add(LogKind.TX, LogSource.BLE, command, bytes.toHex())
        val r = runOp(Op.WRITE_CHARACTERISTIC, WRITE_TIMEOUT_MS) { writeCharacteristicCompat(g, cc, bytes) }
        return when {
            r.ok -> SendResult.Sent
            r.status == STATUS_TIMEOUT -> {
                // Для WRITE_NO_RESPONSE стек обычно вызывает onCharacteristicWrite, но это не гарантировано.
                warn("Нет onCharacteristicWrite за ${WRITE_TIMEOUT_MS} мс; считаем отправленной")
                SendResult.Sent
            }
            else -> sendFail(command, describe(r))
        }
    }

    override suspend fun probe(uuid: UUID, command: String): SendResult {
        val g = gatt
        if (g == null || _state.value.phase != LinkPhase.READY) return sendFail(command, "нет подключения")
        val c = findCharacteristic(g.services.orEmpty(), uuid) ?: return sendFail(command, "нет характеристики $uuid")
        val bytes = try {
            RingCommands.encode(command)
        } catch (e: IllegalArgumentException) {
            return sendFail(command, e.message ?: "некорректная команда")
        }
        // С ответом, если характеристика это умеет: статус записи сам по себе что-то скажет.
        val withResponse = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
        log.add(LogKind.TX, LogSource.BLE, "ПРОБА → ${uuid.toString().substring(4, 8)}: $command", bytes.toHex())
        val r = runOp(Op.WRITE_CHARACTERISTIC, WRITE_TIMEOUT_MS) { writeCharacteristicCompat(g, c, bytes, withResponse) }
        return if (r.ok) {
            info("Проба ${uuid.toString().substring(4, 8)}: запись принята (status=${r.status}, ${if (withResponse) "с ответом" else "без ответа"})")
            SendResult.Sent
        } else sendFail(command, "проба ${uuid.toString().substring(4, 8)}: ${describe(r)}")
    }

    private fun sendFail(command: String, reason: String): SendResult {
        error("Не отправлено «$command»: $reason")
        return SendResult.Failed(reason)
    }

    // ---------------------------------------------------------------- disconnect

    override suspend fun disconnect() = lifecycleMutex.withLock { disconnectLocked("отключено пользователем") }

    private suspend fun disconnectLocked(reason: String) {
        val g = gatt ?: run {
            if (_state.value.phase != LinkPhase.IDLE) {
                _state.value = _state.value.copy(phase = LinkPhase.DISCONNECTED, detail = reason)
            }
            return
        }
        val s = _state.value
        _state.value = s.copy(phase = LinkPhase.DISCONNECTING, detail = null)
        info("disconnect(): $reason")
        g.disconnect()
        val done = withTimeoutOrNull(DISCONNECT_TIMEOUT_MS) {
            state.first { it.phase == LinkPhase.DISCONNECTED }
        }
        if (done == null) {
            warn("Нет подтверждения отключения, закрываем соединение")
            closeGatt(g)
        }
        _state.value = s.copy(phase = LinkPhase.DISCONNECTED, detail = reason, notifyFound = false, commandFound = false)
    }

    // ---------------------------------------------------------------- GATT ops

    private suspend fun runOp(op: Op, timeoutMs: Long, start: () -> Boolean): OpResult = opMutex.withLock {
        val p = Pending(op)
        pending = p
        try {
            val started = try {
                start()
            } catch (e: SecurityException) {
                error("Нет разрешения для $op: ${e.message}")
                false
            }
            if (!started) return@withLock OpResult(STATUS_NOT_STARTED)
            withTimeoutOrNull(timeoutMs) { p.result.await() } ?: OpResult(STATUS_TIMEOUT)
        } finally {
            if (pending === p) pending = null
        }
    }

    private fun complete(op: Op, result: OpResult) {
        val p = pending
        if (p != null && p.op == op) p.result.complete(result)
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val code = g.writeDescriptor(d, value)
            if (code != BluetoothStatusCodes.SUCCESS) warn("writeDescriptor вернул код $code")
            code == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, withResponse: Boolean = false,
    ): Boolean {
        val type = if (withResponse) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val code = g.writeCharacteristic(c, value, type)
            if (code != BluetoothStatusCodes.SUCCESS) warn("writeCharacteristic вернул код $code")
            code == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = type
            c.value = value
            g.writeCharacteristic(c)
        }
    }

    // ---------------------------------------------------------------- callback

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            info("onConnectionStateChange status=$status (${statusName(status)}) newState=${stateName(newState)}")
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> connectWaiter?.complete(status)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectWaiter?.complete(if (status == BluetoothGatt.GATT_SUCCESS) STATUS_DISCONNECTED else status)
                    pending?.result?.complete(OpResult(STATUS_DISCONNECTED))
                    val wasReady = _state.value.phase == LinkPhase.READY
                    val userInitiated = _state.value.phase == LinkPhase.DISCONNECTING
                    closeGatt(g)
                    if (wasReady && !userInitiated) warn("Связь с кольцом потеряна")
                    _state.value = _state.value.copy(
                        phase = LinkPhase.DISCONNECTED,
                        detail = if (userInitiated) null else "связь потеряна, status=$status",
                        notifyFound = false, commandFound = false,
                    )
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            complete(Op.DISCOVER, OpResult(status))
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            info("onDescriptorWrite ${d.uuid} status=$status")
            complete(Op.WRITE_DESCRIPTOR, OpResult(status))
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            info("onMtuChanged mtu=$mtu status=$status")
            if (pending?.op == Op.MTU) {
                complete(Op.MTU, OpResult(status, mtu))
            } else if (status == BluetoothGatt.GATT_SUCCESS) {
                _mtu.value = mtu // MTU поменялся по инициативе кольца
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) warn("onCharacteristicWrite ${c.uuid} status=$status")
            complete(Op.WRITE_CHARACTERISTIC, OpResult(status))
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onNotification(c, value)
        }

        @Deprecated("API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            // На API 33+ система вызывает и этот метод, и новый — берём только новый.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            onNotification(c, c.value ?: return)
        }
    }

    private fun onNotification(c: BluetoothGattCharacteristic, value: ByteArray) {
        if (c.uuid != RingUuids.NOTIFY) {
            log.add(LogKind.RX, LogSource.BLE, "уведомление от ${c.uuid}", value.toHex())
            return
        }
        if (!_frames.tryEmit(value.copyOf())) error("Буфер уведомлений переполнен, уведомление потеряно")
    }

    // ---------------------------------------------------------------- helpers

    private fun closeGatt(g: BluetoothGatt) {
        try {
            g.close()
        } catch (e: SecurityException) {
            error("close(): ${e.message}")
        }
        if (gatt === g) {
            gatt = null
            notifyChar = null
            commandChar = null
        }
    }

    private fun setPhase(phase: LinkPhase, address: String?, name: String?, detail: String? = null) {
        _state.value = LinkState(phase = phase, address = address, name = name, detail = detail)
    }

    private fun fail(address: String?, name: String?, message: String) {
        error(message)
        _state.value = LinkState(phase = LinkPhase.FAILED, address = address, name = name, detail = message)
    }

    private fun failAndClose(g: BluetoothGatt, address: String?, name: String?, message: String) {
        try {
            g.disconnect()
        } catch (_: SecurityException) {
        }
        closeGatt(g)
        fail(address, name, message)
    }

    private fun findCharacteristic(services: List<BluetoothGattService>, uuid: UUID): BluetoothGattCharacteristic? {
        val all = services.flatMap { s -> s.characteristics.orEmpty().filter { it.uuid == uuid }.map { s to it } }
        if (all.size > 1) warn("Характеристика $uuid найдена в ${all.size} сервисах, берём первую (${all.first().first.uuid})")
        all.firstOrNull()?.let { (s, _) -> info("$uuid найдена в сервисе ${s.uuid}") }
        return all.firstOrNull()?.second
    }

    private fun describeService(s: BluetoothGattService) = GattServiceInfo(
        uuid = s.uuid,
        characteristics = s.characteristics.orEmpty().map { c ->
            GattCharInfo(c.uuid, propertiesString(c.properties), c.descriptors.orEmpty().map { it.uuid })
        },
    )

    private fun describe(r: OpResult) = when (r.status) {
        STATUS_TIMEOUT -> "таймаут"
        STATUS_NOT_STARTED -> "операция не запущена стеком"
        STATUS_DISCONNECTED -> "соединение разорвано"
        else -> "status=${r.status} (${statusName(r.status)})"
    }

    companion object {
        const val REQUESTED_MTU = 512
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val DISCOVER_TIMEOUT_MS = 15_000L
        private const val OP_TIMEOUT_MS = 5_000L
        private const val WRITE_TIMEOUT_MS = 2_000L
        private const val DISCONNECT_TIMEOUT_MS = 3_000L

        // Внутренние коды (не пересекаются с кодами GATT 0..0xFF).
        private const val STATUS_TIMEOUT = -100
        private const val STATUS_NOT_STARTED = -101
        private const val STATUS_DISCONNECTED = -102

        fun propertiesString(p: Int): String = buildList {
            if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("READ")
            if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("WRITE")
            if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("WRITE_NO_RESP")
            if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("NOTIFY")
            if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("INDICATE")
        }.joinToString(",").ifEmpty { "—" }

        fun statusName(status: Int): String = when (status) {
            0 -> "SUCCESS"
            8 -> "CONN_TIMEOUT"
            19 -> "REMOTE_USER_TERMINATED"
            22 -> "LOCAL_HOST_TERMINATED"
            62 -> "FAILED_ESTABLISHMENT"
            133 -> "GATT_ERROR"
            257 -> "GATT_FAILURE"
            else -> "?"
        }

        private fun stateName(s: Int) = when (s) {
            BluetoothProfile.STATE_CONNECTED -> "CONNECTED"
            BluetoothProfile.STATE_CONNECTING -> "CONNECTING"
            BluetoothProfile.STATE_DISCONNECTED -> "DISCONNECTED"
            BluetoothProfile.STATE_DISCONNECTING -> "DISCONNECTING"
            else -> s.toString()
        }
    }
}
