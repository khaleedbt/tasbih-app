package app.tasbih.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WeeklyStatsTest {
    private val json = """
    {"weekStart":"2026-12-14","weekEnd":"2026-12-20","tz":"Asia/Damascus",
     "totals":{"zikrCount":26250,"sessions":25,"completedSessions":22,"memorizeRepetitions":45,"ringTaps":17389,"activeDays":2},
     "previous":{"zikrCount":0,"sessions":0,"completedSessions":0,"memorizeRepetitions":0,"ringTaps":0,"activeDays":0},
     "days":[{"date":"2026-12-14","zikrCount":0,"memorizeRepetitions":0,"ringTaps":0,"sessions":0},
             {"date":"2026-12-20","zikrCount":14350,"memorizeRepetitions":15,"ringTaps":15781,"sessions":9}],
     "tasks":[{"sequenceId":"s1","title":"Истигфар","sessions":3,"completed":3,"count":15000,"days":[0,0,0,0,0,5000,10000]}],
     "zikrs":[{"zikrId":null,"title":"أَسْتَغْفِرُ اللهَ","count":22900,"completed":10,"days":[0,0,0,0,0,1,2]}],
     "memorize":[{"memorizeId":"m","title":"Тест","reference":null,"repetitions":30,"sessions":2,"completed":1,"days":[0,0,0,0,0,30,0],"ayahs":[]},
                 {"memorizeId":"n","title":"Ан-Наба 1–10","reference":"78:1–10","repetitions":15,"sessions":1,"completed":1,"days":[0,0,0,0,0,0,15],
                  "ayahs":[{"surah":78,"ayah":1,"repetitions":15},{"surah":78,"ayah":2,"repetitions":15}]}]}
    """.trimIndent()

    @Test fun parsesServerResponse() {
        val s = WeeklyStats.parse(JSONObject(json))
        assertEquals(26250, s.totals.zikrCount)
        assertEquals(17389, s.totals.ringTaps)
        assertEquals(listOf(0, 14350), s.days.map { it.zikrCount })
        assertEquals("Истигфар", s.tasks.single().title)
        assertEquals(listOf(0, 0, 0, 0, 0, 5000, 10000), s.tasks.single().days)
        assertEquals(0, s.zikrs.single().sessions)
        assertNull(s.memorize[0].reference)
        assertEquals(2, s.memorize[1].ayahs)
        assertFalse(s.isEmpty)
    }
}
