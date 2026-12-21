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

    @Test fun namesInThreeLanguages() {
        assertEquals("Al-Mulk", Quran.name(67, "en"))
        assertEquals("الملك", Quran.name(67, "ar"))
        assertEquals("Аль-Мульк", Quran.name(67))
        assertEquals("الناس", Quran.name(114, "ar"))
        assertEquals("An-Nas", Quran.name(114, "en"))
        (1..114).forEach { assertEquals(3, Quran.names(it).size) }
    }

    @Test fun labelsAndRefs() {
        assertEquals("الملك 1–5", Quran.label(67, 1, 5, "ar"))
        assertEquals("Al-Mulk", Quran.label(67, 1, 30, "en"))
        assertEquals(Triple(67, 1, 5), Quran.parseRef("67:1–5"))
        assertEquals(Triple(67, 3, 3), Quran.parseRef("67:3"))
        assertEquals(Triple(67, 1, 30), Quran.parseRef("67"))
        assertEquals(null, Quran.parseRef("سبحان الله"))
        assertEquals(null, Quran.parseRef("200:1"))
    }
}
