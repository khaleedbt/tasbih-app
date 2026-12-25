package app.tasbih.ble

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

object RingUuids {
    val NOTIFY: UUID = UUID.fromString("0000d002-0000-1000-8000-00805f9b34fb")
    val COMMAND: UUID = UUID.fromString("0000d004-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    /** Записываемые характеристики того же сервиса, iQIBLA Life их не использует: назначение неизвестно. */
    val UNKNOWN_D001: UUID = UUID.fromString("0000d001-0000-1000-8000-00805f9b34fb")
    val UNKNOWN_D003: UUID = UUID.fromString("0000d003-0000-1000-8000-00805f9b34fb")
}

enum class TransportKind { BLE, SIMULATOR }

enum class LinkPhase(val title: String) {
    IDLE("Не подключено"),
    CONNECTING("Подключение…"),
    DISCOVERING("Поиск сервисов…"),
    SUBSCRIBING("Подписка на уведомления…"),
    MTU("Согласование MTU…"),
    READY("Готово"),
    DISCONNECTING("Отключение…"),
    DISCONNECTED("Отключено"),
    FAILED("Ошибка"),
}

data class LinkState(
    val phase: LinkPhase = LinkPhase.IDLE,
    val address: String? = null,
    val name: String? = null,
    val detail: String? = null,
    val notifyFound: Boolean = false,
    val commandFound: Boolean = false,
) {
    val isBusy: Boolean
        get() = phase in setOf(
            LinkPhase.CONNECTING, LinkPhase.DISCOVERING, LinkPhase.SUBSCRIBING,
            LinkPhase.MTU, LinkPhase.DISCONNECTING,
        )
}

data class GattCharInfo(val uuid: UUID, val properties: String, val descriptors: List<UUID>)
data class GattServiceInfo(val uuid: UUID, val characteristics: List<GattCharInfo>)

sealed interface SendResult {
    data object Sent : SendResult
    data class Failed(val reason: String) : SendResult
}

/** Транспорт до кольца: настоящий BLE или имитатор. */
interface RingTransport {
    val kind: TransportKind
    val state: StateFlow<LinkState>
    /** Сырые уведомления характеристики d002, по одному на уведомление. */
    val frames: SharedFlow<ByteArray>
    val services: StateFlow<List<GattServiceInfo>>
    val mtu: StateFlow<Int>

    suspend fun connect(address: String, name: String?)
    suspend fun disconnect()
    suspend fun send(command: String): SendResult

    /** Диагностика: записать [command] не в d004, а в характеристику [uuid], с подтверждением записи. */
    suspend fun probe(uuid: UUID, command: String): SendResult = SendResult.Failed("не поддерживается")
}

const val DEFAULT_ATT_MTU = 23
