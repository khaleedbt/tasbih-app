package app.tasbih.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PrayerCalculatorTest {
    private fun calc(date: LocalDate, lat: Double, lon: Double, tz: Double, method: Int = PrayerMethods.DEFAULT, hanafi: Boolean = false) =
        PrayerCalculator.compute(date, lat, lon, tz, PrayerMethods.byIndex(method), hanafi)

    @Test fun ringIndexMatchesPosition() {
        PrayerMethods.all.forEachIndexed { i, m -> assertEquals(i, m.ringIndex) }
        assertEquals(21, PrayerMethods.all.size)
    }

    @Test fun orderIsChronological() {
        val t = calc(LocalDate.of(2026, 3, 20), 41.0, 29.0, 3.0)
        val all = listOf(t.fajr, t.sunrise, t.dhuhr, t.asr, t.maghrib, t.isha)
        assertEquals(all.sorted(), all)
    }

    @Test fun dhuhrIsSolarNoonOnGreenwich() {
        // Около равноденствия уравнение времени ~ −7 мин: полдень на 0° ≈ 12:07 UTC.
        val t = calc(LocalDate.of(2026, 3, 20), 0.0, 0.0, 0.0)
        assertTrue(hhmm(t.dhuhr), t.dhuhr in (12 * 60 + 5)..(12 * 60 + 9))
    }

    @Test fun hanafiAsrIsLater() {
        val d = LocalDate.of(2026, 6, 1)
        assertTrue(calc(d, 55.75, 37.62, 3.0, hanafi = true).asr > calc(d, 55.75, 37.62, 3.0).asr)
    }

    @Test fun ishaMinutesAfterMaghrib() {
        val t = calc(LocalDate.of(2026, 1, 10), 21.42, 39.83, 3.0, method = 4)
        assertEquals(90, t.isha - t.maghrib)
    }

    @Test fun highLatitudeSummerStillHasFajrAndIsha() {
        // В июне на 60° угол 18° не достигается — берётся доля ночи.
        val t = calc(LocalDate.of(2026, 6, 21), 60.0, 30.0, 3.0)
        assertTrue(t.fajr < t.sunrise)
        assertTrue(t.isha > t.maghrib)
    }
}
