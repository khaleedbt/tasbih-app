@file:OptIn(ExperimentalMaterial3Api::class)

package app.tasbih.ui

import app.tasbih.ring.RingLanguage
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import app.tasbih.R
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.prayer.PrayerMethods
import app.tasbih.ble.LinkPhase
import app.tasbih.protocol.RingMessage
import app.tasbih.ring.DiagCommand
import kotlin.math.roundToInt

/** Сколько раз нажать на строку «Прошивка», чтобы открыть отладку. */
private const val DEBUG_TAPS = 7

/** Экран кольца для обычного пользователя: подключение, заряд, настройки (просмотр). */
@Composable
fun RingScreen(app: TasbihApp, nav: Navigator) {
    val controller = app.controller
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.ring), nav::back)
        BluetoothGate {
            RingContent(app, onDebug = { nav.go(Route.Debug) })
        }
    }
}

@Composable
private fun RingContent(app: TasbihApp, onDebug: () -> Unit) {
    val controller = app.controller
    val link by controller.link.collectAsStateWithLifecycle()
    val settings by controller.settings.collectAsStateWithLifecycle()
    val appLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val latest by controller.latest.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = LocalResources.current
    var searching by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Edit?>(null) }

    val ready = link.phase == LinkPhase.READY
    val info = latest.deviceInfo
    val ring = latest.capabilities

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ------------------------------------------------------------ подключение
        OutlineCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Watch, Palette.GreenSoft, Palette.Green, size = 52.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        link.name ?: settings.lastName ?: stringResource(R.string.ring_not_chosen),
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            ready -> stringResource(R.string.link_connected) + (info?.let { batteryText(it.batteryLevel, it.charging) }?.let { " · " + stringResource(it) } ?: "")
                            link.isBusy -> stringResource(R.string.link_connecting)
                            else -> stringResource(R.string.link_disconnected)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ready) Palette.Green else Palette.Muted,
                    )
                }
            }
            if (link.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Palette.Green)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val last = settings.lastAddress
                when {
                    ready || link.isBusy -> SecondaryButton(stringResource(R.string.disconnect), Modifier.weight(1f), onClick = controller::disconnect)
                    last != null -> PrimaryButton(stringResource(R.string.connect), Modifier.weight(1f)) { controller.connect(last, settings.lastName) }
                }
                SecondaryButton(stringResource(if (settings.lastAddress == null) R.string.ring_find else R.string.ring_other), Modifier.weight(1f)) {
                    searching = true
                }
            }
            if (ready) {
                val locating by controller.locating.collectAsStateWithLifecycle()
                if (locating) {
                    PrimaryButton(stringResource(R.string.ring_locate_stop), Modifier.fillMaxWidth(), onClick = controller::stopLocating)
                    Text(
                        stringResource(R.string.ring_locate_hint),
                        style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    SecondaryButton(stringResource(R.string.ring_locate), Modifier.fillMaxWidth(), onClick = controller::locateRing)
                }
            }
        }

        if (settings.lastAddress == null) {
            Text(
                stringResource(R.string.ring_one_connection),
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        }

        OutlineCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ring_auto_reconnect), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.ring_auto_reconnect_sub), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                }
                Switch(
                    checked = settings.autoReconnect,
                    onCheckedChange = controller::setAutoReconnect,
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green),
                )
            }
        }

        // ------------------------------------------------------------ настройки на кольце
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ring_settings), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { controller.send(DiagCommand.CAPABILITIES) }, enabled = ready) {
                Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh), tint = if (ready) Palette.Green else Palette.Muted)
            }
        }
        if (ring == null) {
            Text(
                stringResource(if (ready) R.string.ring_reading else R.string.ring_connect_to_see),
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        } else {
            OutlineCard {
                SettingRow(stringResource(R.string.ring_reminder), reminderText(ring), onClick = { editing = Edit.REMINDER }.takeIf { ready })
                SettingRow(stringResource(R.string.ring_goal), ring.goal?.let { "$it" })
                SettingRow(stringResource(R.string.ring_rotation), ring.screenFlipped?.let { stringResource(if (it) R.string.ring_flipped else R.string.ring_normal) }, onClick = { editing = Edit.FLIP }.takeIf { ready })
                latest.screen?.screenOffTime?.let { SettingRow(stringResource(R.string.ring_screen), stringResource(R.string.seconds_short, it), onClick = { editing = Edit.SCREEN_OFF }.takeIf { ready }) }
                SettingRow(stringResource(R.string.ring_tasks), ring.supportsTasks?.let { stringResource(if (it) R.string.ring_tasks_yes else R.string.no) })
                SettingRow(
                    stringResource(R.string.ring_language),
                    ring.language?.let { stringArrayResource(R.array.ring_languages).getOrNull(it) ?: stringResource(R.string.number_sign, it) },
                    onClick = { editing = Edit.LANGUAGE }.takeIf { ready },
                )
                SettingRow(
                    stringResource(R.string.ring_brightness),
                    ring.brightness?.let { b -> stringArrayResource(R.array.ring_brightness_levels).getOrNull(b) ?: stringResource(R.string.ring_level, b) },
                    // В энергосбережении кольцо держит самую низкую яркость и менять её не даёт.
                    onClick = { editing = Edit.BRIGHTNESS }.takeIf { ready && ring.powerSave != true },
                )
                SettingRow(
                    stringResource(R.string.ring_count_vibe),
                    if (settings.countVibration > 0) stringResource(R.string.ring_count_vibe_every, settings.countVibration) else stringResource(R.string.off),
                    onClick = { editing = Edit.COUNT_VIBE }.takeIf { ready },
                )
                ring.powerSave?.let { SettingRow(stringResource(R.string.ring_power_save), stringResource(if (it) R.string.on else R.string.off)) }
            }
            Text(
                stringResource(R.string.ring_tap_to_change),
                style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
            )
        }

        // ------------------------------------------------------------ часы и место
        Text(stringResource(R.string.ring_clock_place), style = MaterialTheme.typography.titleLarge)
        OutlineCard {
            val lat = settings.ringLat
            val lon = settings.ringLon
            SettingRow(
                stringResource(R.string.geo),
                if (lat != null && lon != null) coordText(lat, lon) else stringResource(R.string.not_set),
                onClick = { editing = Edit.LOCATION },
            )
            SettingRow(stringResource(R.string.ring_clock), settings.lastTimeSyncMs?.let { syncedText(it) } ?: stringResource(R.string.ring_clock_not_synced))
            Spacer(Modifier.height(8.dp))
            PrimaryButton(stringResource(R.string.ring_sync_clock), Modifier.fillMaxWidth(), enabled = ready && settings.hasRingLocation) {
                controller.syncTime()
            }
        }
        Text(
            if (settings.hasRingLocation) {
                stringResource(R.string.ring_clock_hint)
            } else {
                stringResource(R.string.ring_clock_need_geo)
            },
            style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
        )

        // ------------------------------------------------------------ намазы
        PrayerSection(
            ready = ready,
            hasLocation = settings.hasRingLocation,
            lat = settings.ringLat, lon = settings.ringLon,
            method = settings.prayerMethod ?: PrayerMethods.DEFAULT,
            methodChosen = settings.prayerMethod != null,
            hanafi = settings.hanafiAsr,
            ringOn = ring?.prayerReminderOn,
            ringTimes = ring?.prayerTimes.orEmpty(),
            onEnabled = { on -> controller.setPrayer(on, settings.prayerMethod ?: PrayerMethods.DEFAULT, settings.hanafiAsr) },
            onMethod = { editing = Edit.PRAYER_METHOD },
            onAsr = { editing = Edit.ASR },
        )

        // ------------------------------------------------------------ приложение
        Text(stringResource(R.string.app_section), style = MaterialTheme.typography.titleLarge)
        OutlineCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.keep_screen_on), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.keep_screen_on_sub), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                }
                Switch(
                    checked = settings.keepScreenOn,
                    onCheckedChange = controller::setKeepScreenOn,
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green),
                )
            }
            LanguageRow()
        }

        // Строка «Прошивка»: семь нажатий открывают отладку.
        Text(
            stringResource(R.string.firmware, info?.version ?: "—") + (ring?.protocolVersion?.let { stringResource(R.string.protocol, it.toString()) } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = Palette.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
            ) {
                taps++
                val left = DEBUG_TAPS - taps
                when {
                    left <= 0 -> { taps = 0; onDebug() }
                    left <= 3 -> Toast.makeText(context, res.getString(R.string.debug_in, left), Toast.LENGTH_SHORT).show()
                }
            }.padding(vertical = 12.dp),
        )
    }

    if (searching) SearchSheet(app) { searching = false }

    when (editing) {
        Edit.REMINDER -> ring?.let { r ->
            ReminderDialog(r, onDismiss = { editing = null }) { minutes, from, to ->
                controller.setZikrReminder(minutes, from, to); editing = null
            }
        }
        Edit.SCREEN_OFF -> ScreenOffDialog(latest.screen?.screenOffTime, onDismiss = { editing = null }) { v ->
            controller.setScreenOffTime(v); editing = null
        }
        Edit.GOAL -> GoalDialog(ring?.goal?.toInt(), onDismiss = { editing = null }) { goal ->
            controller.setGoal(goal); editing = null
        }
        Edit.LANGUAGE -> RingLanguageDialog(ring?.language, onDismiss = { editing = null }) { index ->
            controller.setLanguage(index); editing = null
            // Выбрал сам — не предлагать потом язык приложения для этого кольца.
            RingLanguage.indexFor(appLanguage)?.let { controller.markRingLanguageAsked(RingLanguage.askedKey(settings.lastAddress, it)) }
        }
        Edit.BRIGHTNESS -> BrightnessDialog(ring?.brightness, onDismiss = { editing = null }) { level ->
            controller.setBrightness(level)
        }
        Edit.COUNT_VIBE -> CountVibrationDialog(settings.countVibration, onDismiss = { editing = null }) { n ->
            controller.setCountVibration(n); editing = null
        }
        Edit.FLIP -> AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.flip_q)) },
            text = { Text(stringResource(R.string.flip_hint)) },
            confirmButton = { TextButton(onClick = { controller.flipScreen(); editing = null }) { Text(stringResource(R.string.flip), color = Palette.Green) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } },
        )
        Edit.PRAYER_METHOD -> PrayerMethodDialog(
            settings.prayerMethod ?: PrayerMethods.DEFAULT,
            onDismiss = { editing = null },
        ) { m -> controller.setPrayer(true, m, settings.hanafiAsr); editing = null }
        Edit.ASR -> AsrDialog(settings.hanafiAsr, onDismiss = { editing = null }) { h ->
            controller.setPrayer(true, settings.prayerMethod ?: PrayerMethods.DEFAULT, h); editing = null
        }
        Edit.LOCATION -> RingLocationDialog(
            settings.ringLat, settings.ringLon,
            onDismiss = { editing = null },
            onSave = { la, lo -> controller.setRingLocation(la, lo); editing = null },
            onForget = { controller.setRingLocation(null, null); editing = null },
        )
        null -> Unit
    }
}

private enum class Edit { REMINDER, GOAL, FLIP, SCREEN_OFF, BRIGHTNESS, LANGUAGE, LOCATION, PRAYER_METHOD, ASR, COUNT_VIBE }

/** «сегодня в 14:02» / «18.12 в 09:30». */
@Composable
private fun syncedText(ms: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val t = java.time.Instant.ofEpochMilli(ms).atZone(zone)
    val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(t)
    return if (t.toLocalDate() == java.time.LocalDate.now(zone)) stringResource(R.string.today_at, time)
    else java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy HH:mm").format(t)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReminderDialog(r: RingMessage.Capabilities, onDismiss: () -> Unit, onSave: (Int, String, String) -> Unit) {
    var on by remember { mutableStateOf((r.zikrReminderMinutes ?: 0) > 0) }
    var minutes by remember { mutableIntStateOf((r.zikrReminderMinutes ?: 0).takeIf { it > 0 } ?: 60) }
    var from by remember { mutableStateOf(r.zikrReminderFrom ?: "08:00") }
    var to by remember { mutableStateOf(r.zikrReminderTo ?: "22:00") }
    val hhmm = Regex("([01]\\d|2[0-3]):[0-5]\\d")
    val ok = !on || (hhmm.matches(from) && hhmm.matches(to))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminder_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reminder_on), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = on, onCheckedChange = { on = it }, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green))
                }
                if (on) {
                    Text(stringResource(R.string.reminder_how_often), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(30, 60, 90, 120, 180, 240).forEach { m ->
                            Pill(if (m % 60 == 0) stringResource(R.string.hours_short, m / 60) else stringResource(R.string.minutes_short, m), minutes == m) { minutes = m }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { Field(stringResource(R.string.from), from, { from = it.take(5) }, placeholder = "08:00") }
                        Box(Modifier.weight(1f)) { Field(stringResource(R.string.to), to, { to = it.take(5) }, placeholder = "22:00") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(if (on) minutes else 0, from, to) }, enabled = ok) { Text(stringResource(R.string.save), color = Palette.Green) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = Palette.Surface,
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ScreenOffDialog(current: Int?, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var value by remember { mutableIntStateOf(current ?: 10) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.screen_off_title)) },
        text = {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf(5, 10, 15, 20, 30) + listOfNotNull(current)).distinct().sorted().forEach { s ->
                    Pill(stringResource(R.string.seconds_short, s), value == s) { value = s }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }) { Text(stringResource(R.string.save), color = Palette.Green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = Palette.Surface,
    )
}

/**
 * Языки кольца — каждый на нём самом (как в iQIBLA Life), чтобы свой нашёл и тот, кто не читает язык приложения.
 * Китайский (5), хинди (7) и тайский (10) iQIBLA Life показывает только кольцам с признаком 118/215
 * (шрифты), а наш его не сообщает — не показываем, кроме уже выбранного на кольце.
 */
@Composable
private fun RingLanguageDialog(current: Int?, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    val native = stringArrayResource(R.array.ring_language_native)
    val local = stringArrayResource(R.array.ring_languages)
    val shown = native.indices.filter { it !in setOf(5, 7, 10) || it == current }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ring_language)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                shown.forEach { i ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(i) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(
                            selected = i == current, onClick = { onSelect(i) },
                            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = Palette.Green),
                        )
                        Column {
                            Text(native[i], style = MaterialTheme.typography.bodyLarge, color = Palette.Ink)
                            local.getOrNull(i)?.takeIf { !it.equals(native[i], ignoreCase = true) }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                            }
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

/**
 * Толстая дорожка с точками-ступенями и круглый бегунок (как яркость фонарика в шторке).
 * Положение меняется касанием или перетаскиванием; [onRelease] — когда палец отпущен.
 */
@Composable
private fun StepSlider(steps: Int, value: Int, onChange: (Int) -> Unit, onRelease: (Int) -> Unit) {
    val trackH = 36.dp
    val current by androidx.compose.runtime.rememberUpdatedState(value)
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(trackH),
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { trackH.toPx() }
        // Центры ступеней: от радиуса бегунка до края минус радиус.
        fun centerOf(i: Int) = hPx / 2 + (wPx - hPx) * i / (steps - 1)
        fun stepAt(x: Float) = (((x - hPx / 2) / (wPx - hPx)) * (steps - 1)).roundToInt().coerceIn(0, steps - 1)
        androidx.compose.foundation.Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(steps) {
                    detectTapGestures { o -> val v = stepAt(o.x); onChange(v); onRelease(v) }
                }
                .pointerInput(steps) {
                    detectHorizontalDragGestures(
                        onDragEnd = { onRelease(current) },
                        onDragCancel = { onRelease(current) },
                    ) { change, _ -> onChange(stepAt(change.position.x)) }
                },
        ) {
            val r = size.height / 2
            drawRoundRect(Palette.GreenSoft, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
            val cx = centerOf(current)
            drawRoundRect(
                Palette.Green.copy(alpha = 0.35f),
                size = androidx.compose.ui.geometry.Size(cx + r, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
            )
            for (i in 0 until steps) if (i != current) drawCircle(Palette.Green, radius = r * 0.22f, center = androidx.compose.ui.geometry.Offset(centerOf(i), r))
            drawCircle(Palette.Surface, radius = r * 0.92f, center = androidx.compose.ui.geometry.Offset(cx, r))
            drawCircle(Palette.Green, radius = r * 0.92f, center = androidx.compose.ui.geometry.Offset(cx, r), style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.22f))
        }
    }
}

/**
 * Ползунок на три положения, как яркость фонарика: кольцо меняет яркость, как только ползунок отпущен,
 * — результат виден на кольце сразу.
 */
@Composable
private fun BrightnessDialog(current: Int?, onDismiss: () -> Unit, onApply: (Int) -> Unit) {
    var value by remember { mutableFloatStateOf((current?.coerceIn(0, 2) ?: 1).toFloat()) }
    var sent by remember { mutableIntStateOf(current ?: -1) }
    val names = stringArrayResource(R.array.ring_brightness_levels)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.brightness_title)) },
        text = {
            Column {
                StepSlider(
                    steps = names.size,
                    value = value.roundToInt(),
                    onChange = { value = it.toFloat() },
                    onRelease = { level -> if (level != sent) { sent = level; onApply(level) } },
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth()) {
                    names.forEachIndexed { i, name ->
                        Text(
                            name,
                            modifier = Modifier.weight(1f),
                            textAlign = when (i) {
                                0 -> androidx.compose.ui.text.style.TextAlign.Start
                                names.lastIndex -> androidx.compose.ui.text.style.TextAlign.End
                                else -> androidx.compose.ui.text.style.TextAlign.Center
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (value.roundToInt() == i) Palette.Green else Palette.Muted,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done), color = Palette.Green) } },
        containerColor = Palette.Surface,
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GoalDialog(current: Int?, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf((current ?: 100).toString()) }
    val value = text.toIntOrNull()
    val ok = value != null && value in 1..99_999
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ring_goal_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(33, 100, 1000, 10000).forEach { n -> Pill("$n", text == "$n") { text = "$n" } }
                }
                Field(
                    stringResource(R.string.mem_own_number), text, { v -> text = v.filter(Char::isDigit).take(5) },
                    keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    error = if (text.isNotEmpty() && !ok) stringResource(R.string.range_goal) else null,
                )
            }
        },
        confirmButton = { TextButton(onClick = { value?.let(onSave) }, enabled = ok) { Text(stringResource(R.string.save), color = Palette.Green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = Palette.Surface,
    )
}

/** Вибрация каждые N нажатий: переключатель, готовые шаги в одну строку и «своё». 0 — выключить. */
@Composable
private fun CountVibrationDialog(current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val presets = listOf(33, 66, 99, 100)
    val range = app.tasbih.protocol.RingCommands.COUNT_VIBRATION_RANGE
    var on by remember { mutableStateOf(current > 0) }
    var own by remember { mutableStateOf(current > 0 && current !in presets) }
    var text by remember { mutableStateOf((if (current > 0) current else 33).toString()) }
    val value = text.toIntOrNull()
    val ok = !on || (value != null && value in range)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ring_count_vibe_title), Modifier.weight(1f))
                Switch(checked = on, onCheckedChange = { on = it }, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    presets.forEach { n ->
                        Pill("$n", on && !own && text == "$n", Modifier.weight(1f), horizontalPadding = 0.dp) {
                            on = true; own = false; text = "$n"
                        }
                    }
                    Pill(stringResource(R.string.ring_count_vibe_own), on && own, Modifier.weight(1.3f), horizontalPadding = 0.dp) {
                        on = true; own = true
                    }
                }
                if (on && own) {
                    Field(
                        stringResource(R.string.mem_own_number), text, { v -> text = v.filter(Char::isDigit).take(4) },
                        keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        error = if (!ok) stringResource(R.string.ring_count_vibe_range, range.first, range.last) else null,
                    )
                }
                Text(
                    if (on && value != null && value in range) stringResource(R.string.ring_count_vibe_hint, value, value * 2, value * 3)
                    else stringResource(R.string.ring_count_vibe_off_hint),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(if (!on) 0 else value ?: return@TextButton) }, enabled = ok) {
                Text(stringResource(R.string.save), color = Palette.Green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = Palette.Surface,
    )
}

@Composable
internal fun SettingRow(title: String, value: String?, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(0.5f))
        Spacer(Modifier.width(12.dp))
        Text(
            value ?: "—", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End,
            color = if (onClick != null) Palette.Green else Palette.Muted,
            modifier = Modifier.weight(0.5f),
        )
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.Green)
        }
    }
}

@Composable
private fun reminderText(r: RingMessage.Capabilities): String? {
    val m = r.zikrReminderMinutes ?: return null
    if (m == 0) return stringResource(R.string.off)
    val every = if (m % 60 == 0) stringResource(R.string.hours_short, m / 60) else stringResource(R.string.minutes_short, m)
    val window = if (r.zikrReminderFrom != null && r.zikrReminderTo != null) ", ${r.zikrReminderFrom}–${r.zikrReminderTo}" else ""
    return every + window
}


@Composable
private fun SearchSheet(app: TasbihApp, onClose: () -> Unit) {
    val scanner = app.controller.scanner
    val devices by scanner.devices.collectAsStateWithLifecycle()
    val scanning by scanner.scanning.collectAsStateWithLifecycle()
    val error by scanner.error.collectAsStateWithLifecycle()
    val shown = devices.filter { !it.name.isNullOrBlank() }.sortedByDescending { it.rssi }

    DisposableEffect(Unit) {
        scanner.start()
        onDispose { scanner.stop() }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Surface,
    ) {
        SheetHeader(stringResource(R.string.ring_find), onClose)
        LazyColumn(
            Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(if (scanning) R.string.scan_searching else R.string.scan_stopped),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Palette.Green)
                error?.let { Text(it, color = Palette.Danger) }
            }
            items(shown, key = { it.address }) { d ->
                DashedOption(d.name ?: "", stringResource(R.string.scan_signal, d.rssi), Icons.Rounded.Bluetooth) {
                    app.controller.connect(d.address, d.name)
                    onClose()
                }
            }
            if (!scanning) {
                item {
                    DashedOption(stringResource(R.string.scan_again), null, Icons.Rounded.BluetoothSearching) { scanner.start() }
                }
            }
            item { HorizontalDivider(color = Palette.Line) }
        }
    }
}
