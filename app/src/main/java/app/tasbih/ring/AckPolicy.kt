package app.tasbih.ring

/**
 * Решает, отправлять ли P07 в ответ на Q07.
 * Защита от цикла: каждый tick подтверждается один раз, и не больше
 * [maxAcks] подтверждений за [windowMs]. При превышении — автоответ блокируется
 * до [reset] (например, до переподключения).
 */
class AckPolicy(
    private val maxAcks: Int = 10,
    private val windowMs: Long = 2_000,
) {
    sealed interface Decision {
        data object Send : Decision
        data class Skip(val reason: String) : Decision
    }

    private var lastAckedTick: String? = null
    private val sentAt = ArrayDeque<Long>()
    var tripped: Boolean = false
        private set

    fun decide(tick: String?, nowMs: Long, enabled: Boolean): Decision {
        if (!enabled) return Decision.Skip("автоответ P07 выключен")
        if (tick == null) return Decision.Skip("в Q07 нет tick")
        if (tripped) return Decision.Skip("автоответ заблокирован: слишком частые запросы")
        if (tick == lastAckedTick) return Decision.Skip("tick $tick уже подтверждён")
        while (sentAt.isNotEmpty() && nowMs - sentAt.first() >= windowMs) sentAt.removeFirst()
        if (sentAt.size >= maxAcks) {
            tripped = true
            return Decision.Skip("больше $maxAcks подтверждений за ${windowMs} мс — автоответ заблокирован")
        }
        sentAt.addLast(nowMs)
        lastAckedTick = tick
        return Decision.Send
    }

    fun reset() {
        lastAckedTick = null
        sentAt.clear()
        tripped = false
    }
}
