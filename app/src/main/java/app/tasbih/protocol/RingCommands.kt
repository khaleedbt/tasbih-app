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
     * Запуск задания на кольце (этап 4, пока не используется в интерфейсе).
     * Поддержка произвольного taskId не подтверждена.
     */
    fun startTask(timestamp: String, goal: Int, taskId: Int): String {
        require(goal > 0) { "goal должен быть > 0" }
        require(taskId >= 0) { "taskId должен быть >= 0" }
        return "P19,$timestamp,1,$goal,$taskId,2,0,0,0"
    }

    fun encode(command: String): ByteArray {
        require(command.none { it == '\n' || it == '\r' || it == '\u0000' }) {
            "Команда не должна содержать перевод строки или NUL"
        }
        return command.toByteArray(Charsets.UTF_8)
    }
}
