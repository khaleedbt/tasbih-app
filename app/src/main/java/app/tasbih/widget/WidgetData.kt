package app.tasbih.widget

import app.tasbih.ble.LinkPhase
import app.tasbih.ble.LinkState
import app.tasbih.data.Session
import app.tasbih.ring.LatestMessages
import app.tasbih.prayer.PRAYER_NAMES
import app.tasbih.prayer.PrayerCalculator
import app.tasbih.prayer.PrayerMethods
import app.tasbih.prayer.hhmm
import app.tasbih.settings.DiagSettings
import app.tasbih.ui.batteryText
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Снимок данных для виджетов. Берётся из живого состояния приложения, без сети и без кольца. */
data class WidgetData(
    val connected: Boolean,
    val ringCount: Long?,
    /** Ресурс строки заряда или null. */
    val battery: Int?,
    val session: SessionLine?,
    val nextPrayer: PrayerLine?,
) {
    data class SessionLine(val title: String, val counted: Int, val target: Int)
    data class PrayerLine(val name: Int, val time: String)

    companion object {
        fun from(link: LinkState, latest: LatestMessages, session: Session?, settings: DiagSettings): WidgetData {
            val connected = link.phase == LinkPhase.READY
            val info = latest.deviceInfo?.takeIf { connected }
            val item = session?.takeIf { it.isOpen }?.current
            return WidgetData(
                connected = connected,
                ringCount = latest.ringCount,
                battery = info?.let { batteryText(it.batteryLevel, it.charging) },
                session = item?.let { SessionLine(it.label, it.counted, it.target) },
                nextPrayer = nextPrayer(settings, ZonedDateTime.now()),
            )
        }

        /** Ближайший намаз от [now]: сегодня или завтрашний фаджр. */
        fun nextPrayer(s: DiagSettings, now: ZonedDateTime): PrayerLine? {
            val lat = s.ringLat ?: return null
            val lon = s.ringLon ?: return null
            val method = PrayerMethods.byIndex(s.prayerMethod ?: PrayerMethods.DEFAULT)
            val zone: ZoneId = now.zone
            for (d in 0..1) {
                val date: LocalDate = now.toLocalDate().plusDays(d.toLong())
                val offset = zone.rules.getOffset(date.atTime(12, 0)).totalSeconds / 3600.0
                val five = PrayerCalculator.compute(date, lat, lon, offset, method, s.hanafiAsr).five
                five.forEachIndexed { i, m ->
                    if (date.atStartOfDay(zone).plusMinutes(m.toLong()).isAfter(now)) return PrayerLine(PRAYER_NAMES[i], hhmm(m))
                }
            }
            return null
        }
    }
}
