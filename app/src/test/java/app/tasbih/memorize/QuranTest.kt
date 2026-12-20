package app.tasbih.memorize

import org.junit.Assert.assertEquals
import org.junit.Test

class QuranTest {
    @Test fun allSurahsAndAyahs() {
        assertEquals(114, Quran.surahs.size)
        assertEquals(6236, Quran.surahs.sumOf { it.ayahs })
        assertEquals(30, Quran.surah(67)!!.ayahs)
        assertEquals("Ан-Нас", Quran.surah(114)!!.name)
    }

    @Test fun labels() {
        assertEquals("Аль-Мульк 1–5", Quran.label(67, 1, 5))
        assertEquals("Аль-Бакара 255", Quran.label(2, 255, 255))
        assertEquals("Аль-Ихлас", Quran.label(112, 1, 4))
    }
}
