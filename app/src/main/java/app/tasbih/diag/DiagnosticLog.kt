package app.tasbih.diag

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogKind { TX, RX, PARSED, INFO, WARN, ERROR }

/** Источник записи — чтобы результаты имитатора не смешивались с кольцом. */
enum class LogSource(val label: String) { BLE("BLE"), SIMULATOR("ИМИТАТОР"), APP("APP") }

data class LogEntry(
    val id: Long,
    val timeMs: Long,
    val kind: LogKind,
    val source: LogSource,
    val text: String,
    val hex: String? = null,
)

/**
 * Журнал в памяти (кольцевой буфер). Потокобезопасен.
 * [rotateBytes] — размер diag.log, после которого он уходит в diag.1.log.
 */
class DiagnosticLog(private val capacity: Int = 5_000, private val rotateBytes: Long = 4L * 1024 * 1024) {
    companion object {
        const val TAG = "TasbihDiag"
        private const val STAMP_LEN = 23
        private val STAMP = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}""")
        private val COORD = Regex("""-?\d{1,3}\.\d{4,}""")
    }

    private val lock = Any()
    private var nextId = 0L
    private val buffer = ArrayDeque<LogEntry>()
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    /**
     * Журнал на диске (files/diag.log, при 4 МБ уходит в diag.1.log): чтобы разобрать случай
     * и через несколько часов. Только на телефоне, без байтов (hex).
     */
    private var file: java.io.File? = null
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val fileFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    fun persistTo(dir: java.io.File) {
        file = java.io.File(dir, "diag.log")
    }

    /**
     * Файл ушёл в diag.1.log: прежний diag.1.log при этом удалён. Чтобы строки не пропадали до отправки
     * на сервер раз в сутки (23 декабря за день набралось больше 8 МБ), журнал отправляется при каждой смене файла.
     * Вызывается в потоке записи.
     */
    @Volatile var onRotate: (() -> Unit)? = null

    private fun writeToFile(timeMs: Long, line: String) {
        val f = file ?: return
        writer.execute {
            runCatching {
                if (f.length() > rotateBytes && f.renameTo(java.io.File(f.parentFile, "diag.1.log"))) {
                    onRotate?.let { runCatching(it) }
                }
                f.appendText(fileFmt.format(Date(timeMs)) + "  " + line + "\n")
            }
        }
    }

    /** Строки файла журнала за период: для отправки на сервер. */
    data class FileChunk(val text: String, val lines: Int, val fromMs: Long, val toMs: Long)

    /**
     * Строки файла журнала (diag.1.log, затем diag.log) новее [afterMs]; если их больше [maxChars],
     * остаются последние. Координаты (числа с 4+ знаками после точки, как в P01/P09) вырезаны.
     * Читает с диска — вызывать не в главном потоке. null — новых строк нет.
     */
    fun fileLinesSince(afterMs: Long, maxChars: Int = 16 * 1024 * 1024): FileChunk? {
        val f = file ?: return null
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        // Время в начале строки сортируется как текст: сравниваем строки, а не разбираем даты.
        val after = fmt.format(Date(afterMs))
        val lines = ArrayDeque<String>()
        var chars = 0
        var include = false
        for (part in listOf(java.io.File(f.parentFile, "diag.1.log"), f)) {
            if (!part.exists()) continue
            part.forEachLine(Charsets.UTF_8) { line ->
                val stamp = line.take(STAMP_LEN)
                if (STAMP.matches(stamp)) include = stamp > after
                if (!include) return@forEachLine
                val clean = COORD.replace(line, "•")
                lines.addLast(clean)
                chars += clean.length + 1
                while (chars > maxChars && lines.isNotEmpty()) chars -= lines.removeFirst().length + 1
            }
        }
        val stamps = lines.asSequence().map { it.take(STAMP_LEN) }.filter { STAMP.matches(it) }
        val from = stamps.firstOrNull()?.let { fmt.parse(it)?.time } ?: return null
        val to = lines.reversed().asSequence().map { it.take(STAMP_LEN) }.first { STAMP.matches(it) }.let { fmt.parse(it)!!.time }
        return FileChunk(lines.joinToString("\n", postfix = "\n"), lines.size, from, to)
    }

    fun add(kind: LogKind, source: LogSource, text: String, hex: String? = null) {
        // Дублируем в logcat: `adb logcat -s TasbihDiag` — обмен видно в реальном времени.
        android.util.Log.i(TAG, "${source.label} ${kind.name} $text${hex?.let { "  [$it]" } ?: ""}")
        writeToFile(System.currentTimeMillis(), "${source.label} ${kind.name} $text")
        synchronized(lock) {
            buffer.addLast(LogEntry(nextId++, System.currentTimeMillis(), kind, source, text, hex))
            while (buffer.size > capacity) buffer.removeFirst()
            _entries.value = buffer.toList()
        }
    }

    fun info(source: LogSource, text: String) = add(LogKind.INFO, source, text)
    fun warn(source: LogSource, text: String) = add(LogKind.WARN, source, text)
    fun error(source: LogSource, text: String) = add(LogKind.ERROR, source, text)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun render(header: String, includeHex: Boolean = true): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val sb = StringBuilder(header.trimEnd()).append("\n\n")
        for (e in entries.value) {
            sb.append(fmt.format(Date(e.timeMs))).append("  ")
                .append(e.source.label.padEnd(8)).append(' ')
                .append(e.kind.name.padEnd(6)).append(' ')
                .append(e.text)
            if (includeHex && e.hex != null) sb.append("  [").append(e.hex).append(']')
            sb.append('\n')
        }
        return sb.toString()
    }
}
