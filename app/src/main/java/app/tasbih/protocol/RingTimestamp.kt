package app.tasbih.protocol

import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Временная метка команд: yyyyMMddHHmmssSSS, локальное время. */
object RingTimestamp {
    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS", Locale.US)

    fun format(dateTime: LocalDateTime): String = FORMAT.format(dateTime)

    fun now(clock: Clock = Clock.systemDefaultZone()): String = format(LocalDateTime.now(clock))

    /** 17 цифр, начинается с «20» — похоже на метку времени. Эвристика, см. docs/iqibla-protocol.md. */
    fun looksLikeTimestamp(value: String): Boolean =
        value.length == 17 && value.startsWith("20") && value.all { it in '0'..'9' }
}
