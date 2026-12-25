package app.tasbih.protocol

/**
 * Построение команд кольца. Команды передаются строкой UTF-8 без перевода строки и NUL.
 * Дробление длинных команд не поддерживается (поддержка кольцом неизвестна).
 */
object RingCommands {
    /** Батарея и версия → ответ Q02. */
    fun deviceInfo(timestamp: String) = "P02,$timestamp"

    /** Снимок счётчиков → ответ Q12. */
    fun counterSnapshot(timestamp: String) = "P12,$timestamp"

    /** Настройки и возможности → ответ Q13. */
    fun capabilities(timestamp: String) = "P13,$timestamp"

    /** Штатное подтверждение после Q07: новый timestamp и tick из Q07. */
    fun counterAck(timestamp: String, tick: String) = "P07,$timestamp,$tick"

    /**
     * Задание на кольце (как «赞念任务» в iQIBLA Life): цель [goal] нажатий, режим 2 — новое задание.
     * По достижении цели кольцо присылает Q20. → Q19.
     */
    fun startTask(timestamp: String, goal: Int, taskId: Int): String {
        require(goal > 0) { "goal должен быть > 0" }
        require(taskId >= 0) { "taskId должен быть >= 0" }
        return "P19,$timestamp,1,$goal,$taskId,2,0,0,0"
    }

    /** Снять задание (iQIBLA Life шлёт ту же цель и taskId с вкл = 0). → Q19. */
    fun stopTask(timestamp: String, goal: Int, taskId: Int): String {
        require(goal > 0) { "goal должен быть > 0" }
        require(taskId >= 0) { "taskId должен быть >= 0" }
        return "P19,$timestamp,0,$goal,$taskId,2,0,0,0"
    }

    /**
     * Часы кольца (формат iQIBLA Life): локальное время в [timestamp], 12/24 ч,
     * смещение пояса в часах (с летним временем) и координаты для намазов и киблы. → Q01.
     */
    fun timeSync(timestamp: String, is24h: Boolean, utcOffsetHours: Double, lat: Double, lon: Double): String {
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "координаты вне диапазона" }
        require(utcOffsetHours in -14.0..14.0) { "смещение пояса -14…14 ч" }
        val fmt = { v: Double -> String.format(java.util.Locale.US, "%.5f", v) }
        return "P01,$timestamp,${if (is24h) 0 else 1},1,$utcOffsetHours,${fmt(lat)},${fmt(lon)}"
    }

    /**
     * Намазы на кольце (формат iQIBLA Life, «常规惯例»): метод расчёта, мазхаб для аср
     * (0 — стандарт, 1 — ханафи), координаты и пояс; кольцо само считает времена. → Q09.
     * [enabled] = false — `P09,ts,0`, выключить намазы на кольце.
     */
    fun prayerSettings(
        timestamp: String, enabled: Boolean, method: Int, hanafiAsr: Boolean,
        lat: Double, lon: Double, utcOffsetHours: Double,
    ): String {
        if (!enabled) return "P09,$timestamp,0"
        require(method in 0..20) { "метод 0–20" }
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "координаты вне диапазона" }
        val fmt = { v: Double -> String.format(java.util.Locale.US, "%.5f", v) }
        return "P09,$timestamp,1,$method,${if (hanafiAsr) 1 else 0},${fmt(lat)},${fmt(lon)},$utcOffsetHours"
    }

    /** Напоминание о намазе на кольце: включено и два сдвига в минутах (смысл проверяется). */
    data class PrayerReminder(val on: Boolean, val a: Int = 0, val b: Int = 0)

    private fun signed(v: Int) = (if (v >= 0) "+" else "-") + "%02d".format(kotlin.math.abs(v))

    /** Напоминания для пяти намазов (фаджр, зухр, аср, магриб, иша), формат iQIBLA Life. → Q23. */
    fun prayerReminders(timestamp: String, items: List<PrayerReminder>): String {
        require(items.size == 5) { "нужно 5 намазов" }
        require(items.all { it.a in -99..99 && it.b in -99..99 }) { "сдвиг -99…99 мин" }
        return "P23,$timestamp," + items.joinToString(":") { "${if (it.on) 1 else 0}#${signed(it.a)}#${signed(it.b)}" }
    }

    // ------------------------------------------------------------ настройки (формат из iQIBLA Life)

    private val HHMM = Regex("([01]\\d|2[0-3]):[0-5]\\d")

    /** Напоминание о зикре: интервал в минутах и окно «чч:мм–чч:мм»; 0 — выключить. → Q11. */
    fun zikrReminder(timestamp: String, minutes: Int, from: String, to: String): String {
        require(minutes in 0..1440) { "интервал 0–1440 мин" }
        if (minutes == 0) return "P11,$timestamp,0"
        require(HHMM.matches(from) && HHMM.matches(to)) { "время в формате чч:мм" }
        return "P11,$timestamp,$minutes,$from#$to"
    }

    /** Цель зикра на кольце. → Q70. */
    fun zikrGoal(timestamp: String, goal: Int): String {
        require(goal in 1..99_999) { "цель 1–99999" }
        return "P70,$timestamp,$goal"
    }

    /** Перевернуть экран кольца (переключатель, без значения). → Q03. */
    fun flipScreen(timestamp: String) = "P03,$timestamp"

    /** Время до погасания экрана. → Q22. */
    fun screenOffTime(timestamp: String, value: Int): String {
        require(value in 0..3600) { "значение 0–3600" }
        return "P22,$timestamp,$value"
    }

    /** Яркость экрана кольца: 0 — низкая, 1 — средняя, 2 — высокая (как в iQIBLA Life). Текущая — Q13 [3]. */
    fun brightness(timestamp: String, level: Int): String {
        require(level in 0..2) { "уровень 0–2" }
        return "P15,$timestamp,$level"
    }

    /**
     * Язык интерфейса кольца: индекс в списке iQIBLA Life (0 арабский, 1 английский, … 11 русский, 12 малайский).
     * Текущий — Q13 [4]. → Q16.
     */
    fun language(timestamp: String, index: Int): String {
        require(index in 0..12) { "язык 0–12" }
        return "P16,$timestamp,$index"
    }

    /**
     * Вибрация каждые [every] нажатий счётчика кольца (自定义计数提醒) → ответ Q24 без полей.
     * Включить — «1#1#N», выключить — «0#0#N». Проверено: оба флага по отдельности тоже включают вибрацию;
     * значение кольцо не сообщает.
     */
    fun countVibration(timestamp: String, enabled: Boolean, every: Int): String {
        require(every in COUNT_VIBRATION_RANGE) { "шаг $every вне ${COUNT_VIBRATION_RANGE.first}..${COUNT_VIBRATION_RANGE.last}" }
        val f = if (enabled) "1#1" else "0#0"
        return "P24,$timestamp,$f#$every"
    }

    val COUNT_VIBRATION_RANGE = 2..9999

    /** Настройки экрана и намаза → ответ Q25 (только чтение). */
    fun screenConfig(timestamp: String) = "P25,$timestamp"

    /**
     * «Найти телефон» на кольце: 1 — значок телефона и вибрация, пока не нажмут кнопку (кольцо шлёт R04); 0 — остановить.
     * → ответ Q04. Используем как «Найти кольцо».
     */
    fun findPhone(timestamp: String, on: Boolean) = "P04,$timestamp,${if (on) 1 else 0}"

    /** Команды, которые с экрана отладки не отправляются: перезагрузка, сброс, удаление, ключ, SOS, выгрузка истории. */
    val FORBIDDEN = setOf("P06", "P10", "P30", "P50", "P57", "P66")

    /**
     * Своя команда с экрана отладки: «P24,1#1#10» → «P24,<ts>,1#1#10» (метку времени ставим сами).
     * null — если это не команда P.. или она в [FORBIDDEN].
     */
    fun custom(input: String, timestamp: String): String? {
        val t = input.trim().replace(" ", "")
        val m = Regex("^(P\\d{2})(?:,(.*))?$").matchEntire(t) ?: return null
        val code = m.groupValues[1]
        if (code in FORBIDDEN) return null
        val rest = m.groupValues[2]
        return if (rest.isEmpty()) "$code,$timestamp" else "$code,$timestamp,$rest"
    }

    fun encode(command: String): ByteArray {
        require(command.none { it == '\n' || it == '\r' || it == '\u0000' }) {
            "Команда не должна содержать перевод строки или NUL"
        }
        return command.toByteArray(Charsets.UTF_8)
    }
}
