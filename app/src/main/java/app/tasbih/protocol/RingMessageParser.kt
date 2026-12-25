package app.tasbih.protocol

/** Разбор входящих данных. Никогда не бросает исключений на некорректных данных. */
object RingMessageParser {
    private val CODE = Regex("^[A-Z][0-9]{2}$")

    /**
     * Разделяет одно уведомление на сообщения. Обычно уведомление = одно сообщение;
     * если внутри встречаются CR/LF, режем по ним. Хвостовые NUL и пробелы отбрасываем.
     */
    fun splitFrame(bytes: ByteArray): List<String> {
        val text = bytes.toString(Charsets.UTF_8)
        return text.split('\r', '\n')
            .map { it.trim { ch -> ch == '\u0000' || ch.isWhitespace() } }
            .filter { it.isNotEmpty() }
    }

    fun tokenize(text: String): RawMessage {
        val parts = text.split(',').map { it.trim() }
        val code = parts.first()
        val rest = parts.drop(1)
        val timestamp = rest.firstOrNull()?.takeIf { RingTimestamp.looksLikeTimestamp(it) }
        val payload = if (timestamp != null) rest.drop(1) else rest
        return RawMessage(text = text, code = code, timestamp = timestamp, payload = payload)
    }

    fun parse(text: String, layout: Q07Layout = Q07Layout()): RingMessage {
        val raw = tokenize(text)
        if (!CODE.matches(raw.code)) {
            return RingMessage.Malformed(raw, listOf("Нет кода сообщения вида Q07: «${raw.code.take(16)}»"))
        }
        return try {
            when (raw.code) {
                "Q02" -> parseDeviceInfo(raw)
                "Q06" -> parseRecordClosed(raw)
                "Q07" -> parseCounter(raw, layout)
                "Q12" -> parseSnapshot(raw)
                "Q13" -> parseCapabilities(raw)
                "Q19" -> RingMessage.TaskReply(raw)
                "Q20" -> RingMessage.TaskDone(
                    raw,
                    goal = raw.payload.getOrNull(0)?.trim()?.toIntOrNull(),
                    taskId = raw.payload.getOrNull(1)?.trim()?.toIntOrNull(),
                    start = raw.payload.getOrNull(2)?.trim(),
                    end = raw.payload.getOrNull(3)?.trim(),
                    tick = raw.payload.getOrNull(4)?.trim(),
                )
                "Q25" -> RingMessage.ScreenConfig(
                    raw,
                    screenOffTime = raw.payload.getOrNull(0)?.trim()?.toIntOrNull(),
                    prayerReminders = parsePrayerReminders(raw.payload.getOrNull(1)),
                )
                "Q01" -> RingMessage.TimeSyncAck(raw)
                "Q09" -> RingMessage.PrayerAck(raw)
                "Q23" -> RingMessage.PrayerReminderAck(raw)
                "Q15" -> RingMessage.BrightnessAck(raw)
                "Q24" -> RingMessage.CountVibrationAck(raw)
                "Q04" -> RingMessage.FindPhoneAck(raw)
                "R04" -> RingMessage.FindPhoneStopped(raw)
                "Q16" -> RingMessage.LanguageAck(raw)
                "R01" -> RingMessage.TimeSyncRequest(raw)
                else -> RingMessage.Unknown(raw)
            }
        } catch (e: RuntimeException) {
            // Страховка: разбор не должен ронять приложение.
            RingMessage.Malformed(raw, listOf("Ошибка разбора: ${e.javaClass.simpleName}: ${e.message}"))
        }
    }

    private fun parsePrayerReminders(field: String?): List<RingCommands.PrayerReminder> {
        if (field.isNullOrBlank()) return emptyList()
        return field.split(':').mapNotNull { item ->
            val p = item.split('#')
            val on = p.getOrNull(0)?.trim()?.toIntOrNull() ?: return@mapNotNull null
            RingCommands.PrayerReminder(
                on == 1,
                p.getOrNull(1)?.trim()?.removePrefix("+")?.toIntOrNull() ?: 0,
                p.getOrNull(2)?.trim()?.removePrefix("+")?.toIntOrNull() ?: 0,
            )
        }
    }

    // ------------------------------------------------------------------ поля

    private class Fields(private val raw: RawMessage, val problems: MutableList<String> = mutableListOf()) {
        val p get() = raw.payload
        fun str(i: Int): String? = p.getOrNull(i)?.takeIf { it.isNotEmpty() }

        fun long(i: Int, name: String, required: Boolean = false): Long? {
            val f = p.getOrNull(i)
            if (f == null) {
                if (required) problems += "Нет поля «$name» (индекс $i)"
                return null
            }
            val v = f.toLongOrNull()
            when {
                v == null -> problems += "Поле «$name» не число: «${f.take(20)}»"
                v < 0 -> problems += "Поле «$name» отрицательное: $v"
            }
            return v?.takeIf { it >= 0 }
        }

        fun int(i: Int, name: String, required: Boolean = false): Int? =
            long(i, name, required)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
    }

    private fun parseDeviceInfo(raw: RawMessage): RingMessage.DeviceInfo {
        val f = Fields(raw)
        val charging = f.int(0, "зарядка", required = true)
        val level = f.int(1, "уровень батареи", required = true)
        if (level != null && level > 3) f.problems += "Уровень батареи $level вне ожидаемых 0–3"
        val build = f.str(2)
        val buildTime = f.str(3)
        val voltage = f.int(4, "напряжение")
        // Штатное приложение: если поля версии нет, версией считается номер сборки.
        val version = f.str(5) ?: build
        if (version == null) f.problems += "Нет поля версии"
        return RingMessage.DeviceInfo(raw, charging, level, build, buildTime, voltage, version, f.problems)
    }

    private fun parseCounter(raw: RawMessage, layout: Q07Layout): RingMessage.CounterUpdate {
        val f = Fields(raw)
        val p = raw.payload
        if (p.isEmpty()) {
            f.problems += "Q07 без полей"
            return RingMessage.CounterUpdate(raw, null, null, null, isShort = true, problems = f.problems)
        }
        if (p.size == 1) {
            val count = f.long(0, "счётчик")
            return RingMessage.CounterUpdate(raw, null, count, null, isShort = true, problems = f.problems)
        }
        val tick = if (layout.tickIndex >= 0) f.str(layout.tickIndex) else null
        if (layout.tickIndex >= 0 && tick == null) f.problems += "Нет поля tick (индекс ${layout.tickIndex})"
        val count = if (layout.countIndex >= 0) f.long(layout.countIndex, "счётчик", required = true) else null
        val channel = if (layout.channelIndex >= 0) f.str(layout.channelIndex) else null
        val defaultLayout = layout == Q07Layout()
        return RingMessage.CounterUpdate(
            raw, tick, count, channel, isShort = false,
            taskStatus = if (defaultLayout) f.int(2, "статус задания") else null,
            taskCount = if (defaultLayout) f.long(3, "счёт задания") else null,
            dailyTotal = if (defaultLayout) f.long(6, "итог за день") else null,
            problems = f.problems,
        )
    }

    private fun parseRecordClosed(raw: RawMessage): RingMessage.RecordClosed {
        val f = Fields(raw)
        if (raw.payload.size < 4) f.problems += "Q06: ожидалось не меньше 4 полей, есть ${raw.payload.size}"
        return RingMessage.RecordClosed(
            raw,
            start = f.str(0),
            end = f.str(1),
            count = f.long(2, "итог"),
            tick = f.str(3),
            endFlag = f.int(4, "флаг завершения"),
            problems = f.problems,
        )
    }

    private fun parseSnapshot(raw: RawMessage): RingMessage.CounterSnapshot {
        val f = Fields(raw)
        val values = raw.payload.mapIndexed { i, s ->
            s.toLongOrNull().also { if (it == null) f.problems += "Поле $i не число: «${s.take(20)}»" }
        }
        if (values.isEmpty()) f.problems += "Q12 без полей"
        return RingMessage.CounterSnapshot(
            raw, values,
            unsentRecords = values.getOrNull(0),
            count = values.getOrNull(1),
            taskCount = values.getOrNull(2),
            problems = f.problems,
        )
    }

    private fun parseCapabilities(raw: RawMessage): RingMessage.Capabilities {
        val f = Fields(raw)
        // Разбор по образцу iQIBLA Life (qa/g.java, ветка "Q13").
        val reminder = f.str(2)?.split('#')
        val interval = reminder?.getOrNull(0)?.toIntOrNull()
        fun time(s: String?) = s?.takeIf { it.isNotBlank() && !it.startsWith("255") }
        return RingMessage.Capabilities(
            raw,
            supportsTasks = f.str(5)?.let { it == "1" },
            taskStatus = f.int(6, "статус задания"),
            goal = f.long(7, "цель"),
            protocolVersion = f.str(10),
            screenFlipped = f.str(0)?.let { it != "0" },
            prayerReminderOn = f.str(1)?.substringBefore('#')?.toIntOrNull()?.let { it == 1 },
            zikrReminderMinutes = interval,
            zikrReminderFrom = if (interval != null && interval != 0) time(reminder.getOrNull(1)) else null,
            zikrReminderTo = if (interval != null && interval != 0) time(reminder.getOrNull(2)) else null,
            brightness = f.str(3)?.toIntOrNull(),
            language = f.str(4)?.toIntOrNull(),
            zikrId = f.str(8)?.toIntOrNull(),
            prayerTimes = f.str(9)?.split('#')?.filter { it.isNotBlank() }.orEmpty(),
            powerSave = f.str(17)?.toIntOrNull()?.let { it == 1 },
            problems = f.problems,
        )
    }
}
