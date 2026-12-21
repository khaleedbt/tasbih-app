package app.tasbih.cloud

import app.tasbih.ring.RingController
import org.json.JSONObject

/** Настройки кольца для сервера. Координат здесь нет: место остаётся только на телефоне. */
object RingSettingsSnapshot {
    fun of(controller: RingController): JSONObject? {
        val latest = controller.latest.value
        val caps = latest.capabilities ?: return null
        val s = controller.settings.value
        return build(
            goal = caps.goal?.toInt(),
            screenOffTime = latest.screen?.screenOffTime,
            screenFlipped = caps.screenFlipped,
            keepScreenOn = s.keepScreenOn,
            autoReconnect = s.autoReconnect,
            reminderMinutes = caps.zikrReminderMinutes,
            reminderFrom = caps.zikrReminderFrom,
            reminderTo = caps.zikrReminderTo,
            prayerOn = caps.prayerReminderOn,
            prayerMethod = s.prayerMethod,
            hanafiAsr = s.hanafiAsr,
        )
    }

    fun build(
        goal: Int?, screenOffTime: Int?, screenFlipped: Boolean?, keepScreenOn: Boolean, autoReconnect: Boolean,
        reminderMinutes: Int?, reminderFrom: String?, reminderTo: String?,
        prayerOn: Boolean?, prayerMethod: Int?, hanafiAsr: Boolean,
    ): JSONObject {
        val o = JSONObject()
            .putOpt("goal", goal?.takeIf { it in 1..1_000_000 })
            .putOpt("screenOffTime", screenOffTime?.takeIf { it in 1..600 })
            .putOpt("screenFlipped", screenFlipped)
            .put("keepScreenOn", keepScreenOn)
            .put("autoReconnect", autoReconnect)
        if (reminderMinutes != null && reminderMinutes in 0..1440) {
            val hhmm = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
            o.put(
                "zikrReminder",
                JSONObject().put("minutes", reminderMinutes)
                    .put("from", reminderFrom?.takeIf { hhmm.matches(it) } ?: "00:00")
                    .put("to", reminderTo?.takeIf { hhmm.matches(it) } ?: "00:00"),
            )
        }
        if (prayerMethod != null) {
            o.put("prayer", JSONObject().put("enabled", prayerOn ?: false).put("method", prayerMethod).put("hanafiAsr", hanafiAsr))
        }
        return o
    }
}
