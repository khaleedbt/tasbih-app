package app.tasbih.cloud

import org.json.JSONObject

/** Недельная статистика с сервера (GET /stats/weekly). */
data class WeeklyStats(
    val weekStart: String,
    val weekEnd: String,
    val totals: Totals,
    val previous: Totals,
    val days: List<Day>,
    val tasks: List<Row>,
    val zikrs: List<Row>,
    val memorize: List<Memorize>,
) {
    data class Totals(
        val zikrCount: Int,
        val sessions: Int,
        val completedSessions: Int,
        val memorizeRepetitions: Int,
        val ringTaps: Int,
        val activeDays: Int,
    )

    data class Day(val date: String, val zikrCount: Int, val memorizeRepetitions: Int, val ringTaps: Int, val sessions: Int)

    /** Задание (поминание или отдельный зикр) или зикр. [sessions] у зикров нет — 0. */
    data class Row(val title: String, val count: Int, val sessions: Int, val completed: Int, val days: List<Int>)

    data class Memorize(
        val title: String,
        val reference: String?,
        val repetitions: Int,
        val sessions: Int,
        val completed: Int,
        val ayahs: Int,
    )

    val isEmpty get() = totals.sessions == 0 && totals.ringTaps == 0

    companion object {
        fun parse(o: JSONObject): WeeklyStats = WeeklyStats(
            weekStart = o.getString("weekStart"),
            weekEnd = o.getString("weekEnd"),
            totals = totals(o.getJSONObject("totals")),
            previous = totals(o.getJSONObject("previous")),
            days = o.getJSONArray("days").objects().map {
                Day(it.getString("date"), it.getInt("zikrCount"), it.getInt("memorizeRepetitions"), it.getInt("ringTaps"), it.getInt("sessions"))
            },
            tasks = o.getJSONArray("tasks").objects().map {
                Row(it.getString("title"), it.getInt("count"), it.getInt("sessions"), it.getInt("completed"), ints(it))
            },
            zikrs = o.getJSONArray("zikrs").objects().map {
                Row(it.getString("title"), it.getInt("count"), 0, it.getInt("completed"), ints(it))
            },
            memorize = o.getJSONArray("memorize").objects().map {
                Memorize(
                    it.getString("title"), it.str("reference"), it.getInt("repetitions"), it.getInt("sessions"),
                    it.getInt("completed"), it.getJSONArray("ayahs").length(),
                )
            },
        )

        private fun totals(o: JSONObject) = Totals(
            o.getInt("zikrCount"), o.getInt("sessions"), o.getInt("completedSessions"),
            o.getInt("memorizeRepetitions"), o.getInt("ringTaps"), o.getInt("activeDays"),
        )

        private fun ints(o: JSONObject): List<Int> = o.getJSONArray("days").let { a -> List(a.length()) { a.getInt(it) } }
    }
}
