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

/** Журнал в памяти (кольцевой буфер). Потокобезопасен. */
class DiagnosticLog(private val capacity: Int = 5_000) {
    companion object {
        const val TAG = "TasbihDiag"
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

    private fun writeToFile(timeMs: Long, line: String) {
        val f = file ?: return
        writer.execute {
            runCatching {
                if (f.length() > 4L * 1024 * 1024) f.renameTo(java.io.File(f.parentFile, "diag.1.log"))
                f.appendText(fileFmt.format(Date(timeMs)) + "  " + line + "\n")
            }
        }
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
