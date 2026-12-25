package app.tasbih.protocol

/** Сообщение, разбитое на код и поля. timestamp вынут, если первое поле похоже на метку времени. */
data class RawMessage(
    val text: String,
    val code: String,
    val timestamp: String?,
    /** Поля после кода и (если есть) метки времени. */
    val payload: List<String>,
)

/**
 * Сообщения кольца. Раскладка полей — по разбору iQIBLA Life 2.10.1 (класс RingCommandParser)
 * и проверке на Zikr Ring Lite 1.1.7, см. docs/iqibla-protocol.md.
 */
sealed interface RingMessage {
    val raw: RawMessage
    /** Проблемы разбора: некорректные числа, отсутствующие поля. Не мешают работе. */
    val problems: List<String>

    /** Q02: `Q02,<зарядка>,<уровень 0–3>,<сборка>,<время сборки>,<напряжение мВ>,<версия>`. */
    data class DeviceInfo(
        override val raw: RawMessage,
        /** 0 — не заряжается, 1 — заряжается, 2 — заряжено. */
        val charging: Int?,
        /** Уровень батареи в делениях 0–3 (в штатном приложении — иконки ring_battery_0…3). */
        val batteryLevel: Int?,
        val build: String?,
        val buildTime: String?,
        val voltageMv: Int?,
        val version: String?,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /**
     * Q07: текущий счёт.
     * `Q07,<счёт>,<tick>,<статус задания>,<счёт задания>[,<tick задания>,<начало задания>,
     * <итог за день>,<канал>,<номер>]`. tick — идентификатор записи счёта (время в мс по часам кольца).
     */
    data class CounterUpdate(
        override val raw: RawMessage,
        val tick: String?,
        val count: Long?,
        val channel: String?,
        /** Короткая форма: одно поле — только значение счётчика, без tick. */
        val isShort: Boolean,
        val taskStatus: Int? = null,
        val taskCount: Long? = null,
        val dailyTotal: Long? = null,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q06: закрытая запись счёта. `Q06,<начало>,<конец>,<итог>,<tick>,<флаг завершения>[,<канал>]`. */
    data class RecordClosed(
        override val raw: RawMessage,
        val start: String?,
        val end: String?,
        val count: Long?,
        val tick: String?,
        val endFlag: Int?,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /**
     * Q12: `Q12,<непереданных записей>,<текущий счёт>,<счёт задания>[,<итог за день>,<канал>,<номер>]`.
     */
    data class CounterSnapshot(
        override val raw: RawMessage,
        val values: List<Long?>,
        val unsentRecords: Long?,
        val count: Long?,
        val taskCount: Long?,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q13: настройки устройства (ориентация, напоминания, яркость, язык, задания, …). */
    data class Capabilities(
        override val raw: RawMessage,
        val supportsTasks: Boolean? = null,
        val taskStatus: Int? = null,
        val goal: Long? = null,
        val protocolVersion: String? = null,
        /** [0]: 0 — экран в обычном положении, иначе перевёрнут. */
        val screenFlipped: Boolean? = null,
        /** [1]: напоминание о намазе, первое поле до «#»: 0 выкл, 1 вкл. */
        val prayerReminderOn: Boolean? = null,
        /** [2]: напоминание о зикре «интервал#начало#конец», интервал в минутах, 0 — выключено. */
        val zikrReminderMinutes: Int? = null,
        val zikrReminderFrom: String? = null,
        val zikrReminderTo: String? = null,
        /** [3]: яркость. */
        val brightness: Int? = null,
        /** [4]: язык интерфейса кольца, индекс (11 — русский). */
        val language: Int? = null,
        /** [8]: ID зикра на кольце. */
        val zikrId: Int? = null,
        /** [9]: времена намазов «чч:мм#…». */
        val prayerTimes: List<String> = emptyList(),
        /** [17]: энергосбережение, если кольцо присылает. */
        val powerSave: Boolean? = null,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q25: время погасания экрана [0] и настройки напоминаний о намазе [1]. */
    data class ScreenConfig(
        override val raw: RawMessage,
        val screenOffTime: Int? = null,
        /** Напоминания о пяти намазах: Q25 [1], `вкл#±a#±b` через «:». */
        val prayerReminders: List<RingCommands.PrayerReminder> = emptyList(),
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q19: ответ на настройку задания (не завершение зикра). */
    data class TaskReply(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q20: задание выполнено — `Q20,<цель>,<taskId>,<начало>,<конец>,<tick>`. */
    data class TaskDone(
        override val raw: RawMessage,
        val goal: Int? = null,
        val taskId: Int? = null,
        val start: String? = null,
        val end: String? = null,
        val tick: String? = null,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q01: кольцо приняло время (ответ на P01). */
    data class TimeSyncAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q23: кольцо приняло напоминания о намазах (ответ на P23). */
    data class PrayerReminderAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q16: кольцо приняло язык (ответ на P16). */
    data class LanguageAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q04: кольцо приняло P04 (режим «найти телефон»: значок телефона и вибрация до нажатия кнопки). */
    data class FindPhoneAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** R04: на кольце нажали кнопку и остановили режим «найти телефон». */
    data class FindPhoneStopped(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q24: кольцо приняло вибрацию каждые N нажатий (ответ на P24). */
    data class CountVibrationAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q15: кольцо приняло яркость (ответ на P15). */
    data class BrightnessAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** Q09: кольцо приняло настройки намазов (ответ на P09). */
    data class PrayerAck(
        override val raw: RawMessage,
        override val problems: List<String> = emptyList(),
    ) : RingMessage

    /** R01: кольцо просит синхронизировать время (штатно — P01). */
    data class TimeSyncRequest(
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
 * Где в полезных полях Q07 лежат tick, значение счётчика и канал.
 * Индексы считаются после кода и метки времени. -1 — поля нет.
 * По умолчанию — как в iQIBLA Life 2.10.1; подтверждено на Zikr Ring Lite 1.1.7.
 */
data class Q07Layout(
    val tickIndex: Int = 1,
    val countIndex: Int = 0,
    val channelIndex: Int = 7,
)
