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
                "Q07" -> parseCounter(raw, layout)
                "Q12" -> parseSnapshot(raw)
                "Q13" -> RingMessage.Capabilities(raw)
                "Q19" -> RingMessage.TaskReply(raw)
                else -> RingMessage.Unknown(raw)
            }
        } catch (e: RuntimeException) {
            // Страховка: разбор не должен ронять приложение.
            RingMessage.Malformed(raw, listOf("Ошибка разбора: ${e.javaClass.simpleName}: ${e.message}"))
        }
    }

    private fun parseDeviceInfo(raw: RawMessage): RingMessage.DeviceInfo {
        val problems = mutableListOf<String>()
        val battery = raw.payload.firstNotNullOfOrNull { f -> f.toIntOrNull()?.takeIf { it in 0..100 } }
        val version = raw.payload.firstOrNull { f -> f.any { it.isLetter() } || '.' in f }
        if (battery == null) problems += "Не найдено поле батареи (целое 0–100)"
        if (version == null) problems += "Не найдено поле версии"
        return RingMessage.DeviceInfo(raw, battery, version, problems)
    }

    private fun parseCounter(raw: RawMessage, layout: Q07Layout): RingMessage.CounterUpdate {
        val problems = mutableListOf<String>()
        val p = raw.payload
        if (p.isEmpty()) {
            problems += "Q07 без полей"
            return RingMessage.CounterUpdate(raw, null, null, null, isShort = true, problems = problems)
        }
        if (p.size == 1) {
            val count = parseCount(p[0], problems)
            return RingMessage.CounterUpdate(raw, null, count, null, isShort = true, problems = problems)
        }
        val tick = p.getOrNull(layout.tickIndex)?.takeIf { it.isNotEmpty() }
        if (layout.tickIndex >= 0 && tick == null) problems += "Нет поля tick (индекс ${layout.tickIndex})"
        val countField = p.getOrNull(layout.countIndex)
        val count = if (countField == null) {
            if (layout.countIndex >= 0) problems += "Нет поля счётчика (индекс ${layout.countIndex})"
            null
        } else {
            parseCount(countField, problems)
        }
        val channel = if (layout.channelIndex >= 0) p.getOrNull(layout.channelIndex)?.takeIf { it.isNotEmpty() } else null
        val session = if (layout.sessionIndex >= 0) p.getOrNull(layout.sessionIndex)?.takeIf { it.isNotEmpty() } else null
        return RingMessage.CounterUpdate(raw, tick, count, channel, session, isShort = false, problems = problems)
    }

    private fun parseCount(field: String, problems: MutableList<String>): Long? {
        val value = field.toLongOrNull()
        when {
            value == null -> problems += "Счётчик не число: «${field.take(20)}»"
            value < 0 -> problems += "Отрицательный счётчик: $value"
        }
        return value?.takeIf { it >= 0 }
    }

    private fun parseSnapshot(raw: RawMessage): RingMessage.CounterSnapshot {
        val problems = mutableListOf<String>()
        val values = raw.payload.mapIndexed { i, f ->
            f.toLongOrNull().also { if (it == null) problems += "Поле $i не число: «${f.take(20)}»" }
        }
        if (values.isEmpty()) problems += "Q12 без полей"
        return RingMessage.CounterSnapshot(raw, values, problems)
    }
}
