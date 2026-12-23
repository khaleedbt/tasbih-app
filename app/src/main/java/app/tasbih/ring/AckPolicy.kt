package app.tasbih.ring

/**
 * Решает, отправлять ли P07 в ответ на Q07.
 * Штатное приложение отвечает P07 с tick на каждый Q07. tick постоянен в пределах записи,
 * поэтому повтором считается одно и то же сообщение (tick + счёт).
 * Защита от цикла: каждое сообщение подтверждается один раз, и не больше
 * [maxAcks] подтверждений за [windowMs]. При превышении — автоответ блокируется
 * на [cooldownMs] или до [reset] (переподключения).
 *
 * Раньше блок держался до переподключения: 22 декабря он простоял четыре часа, кольцо
 * копило неподтверждённые записи. Всплеск разных Q07 бывает и штатно: Android, проснувшись,
 * отдаёт накопленные уведомления пачкой.
 */
class AckPolicy(
    private val maxAcks: Int = 10,
    private val windowMs: Long = 2_000,
    private val cooldownMs: Long = 30_000,
) {
    sealed interface Decision {
        data object Send : Decision
        data class Skip(val reason: String) : Decision
    }

    private var lastAcked: String? = null
    private val sentAt = ArrayDeque<Long>()
    var tripped: Boolean = false
        private set
    private var trippedAt = 0L

    /** [key] — что считать одним и тем же сообщением; по умолчанию сам tick. */
    fun decide(tick: String?, nowMs: Long, enabled: Boolean, key: String? = tick): Decision {
        if (!enabled) return Decision.Skip("автоответ P07 выключен")
        if (tick == null) return Decision.Skip("в Q07 нет tick")
        if (tripped && nowMs - trippedAt >= cooldownMs) reset()
        if (tripped) return Decision.Skip("автоответ заблокирован: слишком частые запросы")
        if (key == lastAcked) return Decision.Skip("сообщение ($key) уже подтверждено")
        while (sentAt.isNotEmpty() && nowMs - sentAt.first() >= windowMs) sentAt.removeFirst()
        if (sentAt.size >= maxAcks) {
            tripped = true
            trippedAt = nowMs
            return Decision.Skip("больше $maxAcks подтверждений за ${windowMs} мс — автоответ заблокирован")
        }
        sentAt.addLast(nowMs)
        lastAcked = key
        return Decision.Send
    }

    fun reset() {
        lastAcked = null
        sentAt.clear()
        tripped = false
    }
}
