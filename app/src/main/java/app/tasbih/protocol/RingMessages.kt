package app.tasbih.protocol

/** Сообщение, разбитое на код и поля. timestamp вынут, если первое поле похоже на метку времени. */
data class RawMessage(
    val text: String,
    val code: String,
    val timestamp: String?,
    /** Поля после кода и (если есть) метки времени. */
    val payload: List<String>,
)

sealed interface RingMessage {
    val raw: RawMessage
    /** Проблемы разбора: некорректные числа, отсутствующие поля. Не мешают работе. */
    val problems: List<String>

    /** Q02: батарея и версия. Положение полей угадывается эвристикой. */
    data class DeviceInfo(
        override val raw: RawMessage,
        val batteryPercent: Int?,
        val version: String?,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q07: текущее (абсолютное) значение счётчика. */
    data class CounterUpdate(
        override val raw: RawMessage,
        val tick: String?,
        val count: Long?,
        val channel: String?,
        /** Идентификатор сессии кольца (меняется при новой сессии). */
        val session: String? = null,
        /** Короткая форма: одно поле — только значение счётчика, без tick. */
        val isShort: Boolean,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q12: снимок состояния счётчиков. Значения в порядке следования полей. */
    data class CounterSnapshot(
        override val raw: RawMessage,
        val values: List<Long?>,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q13: настройки и возможности. Смысл полей пока не подтверждён. */
    data class Capabilities(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q19: ответ на настройку задания (не завершение зикра). */
    data class TaskReply(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    data class Unknown(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Текст не похож на сообщение протокола. */
    data class Malformed(
        override val raw: RawMessage,
        override val problems: List<String>,
    ) : RingMessage
}

/**
 * Где в полезных полях Q07 лежат tick, значение счётчика, сессия и канал.
 * Индексы считаются после кода и метки времени. -1 — поля нет.
 *
 * По умолчанию — как на Zikr Ring Lite, прошивка 1.1.7 (проверено 2026-12-19):
 * `Q07,<счётчик 0001>,<id сессии>,0,0`. Счётчик и tick — одно поле:
 * штатный P07 возвращает его же. Смысл двух последних полей неизвестен.
 */
data class Q07Layout(
    val tickIndex: Int = 0,
    val countIndex: Int = 0,
    val channelIndex: Int = -1,
    val sessionIndex: Int = 1,
)
