package app.tasbih.prayer

import app.tasbih.R
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Метод расчёта, как в iQIBLA Life (`Cb/a.java`). [ringIndex] — номер метода в команде P09.
 * Магриб: закат, либо угол [maghribAngle]. Иша: угол [isha] либо [isha] минут после магриба.
 */
data class PrayerMethod(
    val ringIndex: Int,
    /** Полное название (английское, как принято у методов). */
    val title: String,
    /** Коротко — для строки настроек. */
    val short: String,
    val fajr: Double,
    val maghribAngle: Double? = null,
    val isha: Double,
    val ishaMinutes: Boolean = false,
)

object PrayerMethods {
    /** Порядок и параметры — как в iQIBLA Life; индекс в списке = номер метода на кольце. */
    val all: List<PrayerMethod> = listOf(
        PrayerMethod(0, "Shia Ithna-Ashari (Jafari)", "Jafari", 16.0, maghribAngle = 4.0, isha = 14.0),
        PrayerMethod(1, "University of Islamic Sciences, Karachi", "Karachi", 18.0, isha = 18.0),
        PrayerMethod(2, "Islamic Society of North America", "ISNA", 15.0, isha = 15.0),
        PrayerMethod(3, "Muslim World League", "MWL", 18.0, isha = 17.0),
        PrayerMethod(4, "Umm al-Qura University, Makkah", "Umm al-Qura", 18.5, isha = 90.0, ishaMinutes = true),
        PrayerMethod(5, "Egyptian General Authority of Survey", "Egypt", 19.5, isha = 17.5),
        PrayerMethod(6, "Institute of Geophysics, Tehran", "Tehran", 17.7, maghribAngle = 4.5, isha = 14.0),
        PrayerMethod(7, "Majlis Ugama Islam Singapura", "MUIS", 20.0, isha = 18.0),
        PrayerMethod(8, "JAKIM, Malaysia", "JAKIM", 20.0, isha = 18.0),
        PrayerMethod(9, "KEMENAG, Indonesia", "KEMENAG", 20.0, isha = 18.0),
        PrayerMethod(10, "Diyanet, Turkey", "Diyanet", 18.0, isha = 17.0),
        PrayerMethod(11, "Spiritual Administration of Muslims of Russia (16°/15°)", "DSMR", 16.0, isha = 15.0),
        PrayerMethod(12, "Spiritual Administration of Muslims of Russia (18°/15°)", "DUMSR", 18.0, isha = 15.0),
        PrayerMethod(13, "General Authority of Islamic Affairs, UAE", "GAIAE", 19.5, isha = 90.0, ishaMinutes = true),
        PrayerMethod(14, "Gulf Region", "Gulf", 19.5, isha = 90.0, ishaMinutes = true),
        PrayerMethod(15, "Algeria", "Algeria", 18.0, isha = 17.0),
        PrayerMethod(16, "Union des Organisations Islamiques de France (12°)", "UOIF", 12.0, isha = 12.0),
        PrayerMethod(17, "France (15°)", "France 15°", 15.0, isha = 15.0),
        PrayerMethod(18, "France (18°)", "France 18°", 18.0, isha = 18.0),
        PrayerMethod(19, "Tunisia", "Tunisia", 18.0, isha = 18.0),
        PrayerMethod(20, "Moonsighting Committee, London", "London", 15.0, isha = 15.0),
    )

    /** Метод по умолчанию в iQIBLA Life. */
    const val DEFAULT = 3

    fun byIndex(i: Int) = all.getOrNull(i) ?: all[DEFAULT]
}

/** Названия пяти намазов (ресурсы строк). */
val PRAYER_NAMES = listOf(R.string.prayer_fajr, R.string.prayer_dhuhr, R.string.prayer_asr, R.string.prayer_maghrib, R.string.prayer_isha)

/** Время в минутах от полуночи (местное время). */
data class DayTimes(
    val fajr: Int, val sunrise: Int, val dhuhr: Int, val asr: Int, val maghrib: Int, val isha: Int,
) {
    /** Пять намазов, как их показывает кольцо. */
    val five: List<Int> get() = listOf(fajr, dhuhr, asr, maghrib, isha)
}

fun hhmm(minutes: Int): String {
    val m = ((minutes % 1440) + 1440) % 1440
    return "%02d:%02d".format(m / 60, m % 60)
}

/**
 * Офлайн-расчёт времён намазов (астрономические формулы, как в PrayTimes.org).
 * Высокие широты: если угол не достигается, берётся доля ночи (angle/60).
 */
object PrayerCalculator {
    private fun dsin(d: Double) = sin(Math.toRadians(d))
    private fun dcos(d: Double) = cos(Math.toRadians(d))
    private fun dtan(d: Double) = tan(Math.toRadians(d))
    private fun darcsin(x: Double) = Math.toDegrees(asin(x))
    private fun darccos(x: Double) = Math.toDegrees(acos(x))
    private fun darctan2(y: Double, x: Double) = Math.toDegrees(atan2(y, x))
    private fun darccot(x: Double) = Math.toDegrees(atan(1 / x))
    private fun fixAngle(a: Double) = a - 360.0 * floor(a / 360.0)
    private fun fixHour(a: Double) = a - 24.0 * floor(a / 24.0)

    private fun julian(date: LocalDate): Double {
        var y = date.year
        var m = date.monthValue
        val d = date.dayOfMonth
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    /** Склонение солнца и уравнение времени. */
    private fun sunPosition(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g))
        val e = 23.439 - 0.00000036 * d
        val ra = darctan2(dcos(e) * dsin(l), dcos(l)) / 15.0
        val eqt = q / 15.0 - fixHour(ra)
        val decl = darcsin(dsin(e) * dsin(l))
        return decl to eqt
    }

    fun compute(
        date: LocalDate, lat: Double, lon: Double, utcOffsetHours: Double,
        method: PrayerMethod, hanafiAsr: Boolean = false,
    ): DayTimes {
        val jDate = julian(date) - lon / (15.0 * 24.0)

        fun midDay(t: Double): Double {
            val eqt = sunPosition(jDate + t).second
            return fixHour(12 - eqt)
        }

        /** Время, когда солнце на [angle]° ниже горизонта; ccw — до полудня. NaN — не достигается. */
        fun sunAngleTime(angle: Double, t: Double, ccw: Boolean): Double {
            val decl = sunPosition(jDate + t).first
            val noon = midDay(t)
            val x = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat))
            if (x < -1 || x > 1) return Double.NaN
            val h = darccos(x) / 15.0
            return noon + if (ccw) -h else h
        }

        fun asrTime(factor: Int, t: Double): Double {
            val decl = sunPosition(jDate + t).first
            val angle = -darccot(factor + dtan(abs(lat - decl)))
            return sunAngleTime(angle, t, ccw = false)
        }

        // Первое приближение в «дневных долях», затем уточнение.
        var t = doubleArrayOf(5.0, 6.0, 12.0, 13.0, 18.0, 18.0, 18.0)
        repeat(2) {
            val p = t.map { it / 24.0 }
            t = doubleArrayOf(
                sunAngleTime(method.fajr, p[0], ccw = true),
                sunAngleTime(0.833, p[1], ccw = true),
                midDay(p[2]),
                asrTime(if (hanafiAsr) 2 else 1, p[3]),
                sunAngleTime(0.833, p[4], ccw = false),
                method.maghribAngle?.let { sunAngleTime(it, p[5], ccw = false) } ?: sunAngleTime(0.833, p[5], ccw = false),
                if (method.ishaMinutes) Double.NaN else sunAngleTime(method.isha, p[6], ccw = false),
            )
        }

        val tz = utcOffsetHours - lon / 15.0
        val sunrise = t[1]
        val sunset = t[4]
        val night = fixHour(sunrise - sunset)
        var fajr = t[0]
        var isha = t[6]
        var maghrib = t[5]

        // Высокие широты: время не позже/раньше доли ночи angle/60.
        val fajrLimit = sunrise - night * method.fajr / 60.0
        if (fajr.isNaN() || fixHour(sunrise - fajr) > night * method.fajr / 60.0) fajr = fajrLimit
        if (method.ishaMinutes) {
            isha = maghrib + method.isha / 60.0
        } else {
            val ishaLimit = sunset + night * method.isha / 60.0
            if (isha.isNaN() || fixHour(isha - sunset) > night * method.isha / 60.0) isha = ishaLimit
        }
        method.maghribAngle?.let { a ->
            val limit = sunset + night * a / 60.0
            if (maghrib.isNaN() || fixHour(maghrib - sunset) > night * a / 60.0) maghrib = limit
        }

        fun toMin(h: Double) = Math.round(fixHour(h + tz) * 60.0).toInt() % 1440
        return DayTimes(
            fajr = toMin(fajr), sunrise = toMin(sunrise), dhuhr = toMin(t[2]),
            asr = toMin(t[3]), maghrib = toMin(maghrib), isha = toMin(isha),
        )
    }
}
