package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tasbih.prayer.PRAYER_NAMES
import app.tasbih.prayer.PrayerCalculator
import app.tasbih.prayer.PrayerMethods
import app.tasbih.prayer.hhmm
import java.time.LocalDate
import java.time.ZoneId


/** Намазы: включение на кольце, метод, аср и сравнение «приложение / кольцо» на сегодня. */
@Composable
fun PrayerSection(
    ready: Boolean,
    hasLocation: Boolean,
    lat: Double?,
    lon: Double?,
    method: Int,
    methodChosen: Boolean,
    hanafi: Boolean,
    ringOn: Boolean?,
    ringTimes: List<String>,
    onEnabled: (Boolean) -> Unit,
    onMethod: () -> Unit,
    onAsr: () -> Unit,
) {
    val canSend = ready && hasLocation
    Text(stringResource(R.string.prayers), style = MaterialTheme.typography.titleLarge)
    OutlineCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.prayers_on_ring), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.prayers_on_ring_sub), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
            Switch(
                checked = ringOn == true,
                onCheckedChange = onEnabled,
                enabled = canSend && ringOn != null,
                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green),
            )
        }
        SettingRow(
            stringResource(R.string.prayer_method),
            PrayerMethods.byIndex(method).short + if (methodChosen) "" else stringResource(R.string.by_default_suffix),
            onClick = onMethod.takeIf { canSend },
        )
        SettingRow(stringResource(R.string.prayer_asr), stringResource(if (hanafi) R.string.asr_hanafi else R.string.asr_shafii), onClick = onAsr.takeIf { canSend })

        if (lat != null && lon != null) {
            val today = remember(lat, lon, method, hanafi) {
                val zone = ZoneId.systemDefault()
                val date = LocalDate.now(zone)
                val offset = zone.rules.getOffset(java.time.Instant.now()).totalSeconds / 3600.0
                PrayerCalculator.compute(date, lat, lon, offset, PrayerMethods.byIndex(method), hanafi)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Palette.Muted.copy(alpha = 0.2f))
            TimesRow(stringResource(R.string.today), stringResource(R.string.times_app), stringResource(R.string.ring), header = true)
            PRAYER_NAMES.forEachIndexed { i, name ->
                val app = hhmm(today.five[i])
                val ring = ringTimes.getOrNull(i)
                TimesRow(stringResource(name), app, ring ?: "—", mismatch = ring != null && ring != app)
                if (i == 0) TimesRow(stringResource(R.string.sunrise), hhmm(today.sunrise), "")
            }
        }
    }
    Text(
        when {
            !hasLocation -> stringResource(R.string.prayers_need_location)
            else -> stringResource(R.string.prayers_hint)
        },
        style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
    )
}

@Composable
private fun TimesRow(name: String, app: String, ring: String, header: Boolean = false, mismatch: Boolean = false) {
    val style = if (header) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    val color = if (header) Palette.Muted else Palette.Ink
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(name, style = style, color = color, modifier = Modifier.weight(1f))
        Text(app, style = style, color = color, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(
            ring, style = style, textAlign = TextAlign.End, modifier = Modifier.weight(1f),
            color = if (mismatch) Palette.Danger else color,
            fontWeight = if (mismatch) FontWeight.Bold else null,
        )
    }
}

@Composable
fun PrayerMethodDialog(current: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.prayer_method)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                PrayerMethods.all.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(m.ringIndex) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = m.ringIndex == current, onClick = { onSelect(m.ringIndex) },
                            colors = RadioButtonDefaults.colors(selectedColor = Palette.Green),
                        )
                        Column {
                            Text("${m.short} — ${m.title}", style = MaterialTheme.typography.bodyLarge)
                            Text(methodDetails(m), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = Palette.Surface,
    )
}

@Composable
private fun methodDetails(m: app.tasbih.prayer.PrayerMethod): String {
    fun deg(v: Double) = (if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()) + "°"
    val isha = if (m.ishaMinutes) stringResource(R.string.isha_minutes_after_maghrib, m.isha.toInt()) else deg(m.isha)
    return stringResource(R.string.method_angles, deg(m.fajr), isha) +
        (m.maghribAngle?.let { stringResource(R.string.method_maghrib, deg(it)) } ?: "")
}

@Composable
fun AsrDialog(hanafi: Boolean, onDismiss: () -> Unit, onSelect: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.asr_time)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(false to stringResource(R.string.asr_shafii_long), true to stringResource(R.string.asr_hanafi)).forEach { (h, title) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(h) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = h == hanafi, onClick = { onSelect(h) },
                            colors = RadioButtonDefaults.colors(selectedColor = Palette.Green),
                        )
                        Text(title, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = Palette.Surface,
    )
}
