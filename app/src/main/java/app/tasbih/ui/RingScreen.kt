@file:OptIn(ExperimentalMaterial3Api::class)

package app.tasbih.ui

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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.prayer.PrayerMethods
import app.tasbih.ble.LinkPhase
import app.tasbih.protocol.RingMessage
import app.tasbih.ring.DiagCommand

/** Сколько раз нажать на строку «Прошивка», чтобы открыть отладку. */
private const val DEBUG_TAPS = 7

/** Экран кольца для обычного пользователя: подключение, заряд, настройки (просмотр). */
@Composable
fun RingScreen(app: TasbihApp, nav: Navigator) {
    val controller = app.controller
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Кольцо", nav::back)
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
    val latest by controller.latest.collectAsStateWithLifecycle()
    val context = LocalContext.current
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
                        link.name ?: settings.lastName ?: "Кольцо не выбрано",
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            ready -> "подключено" + (info?.let { batteryText(it.batteryLevel, it.charging) }?.let { " · $it" } ?: "")
                            link.isBusy -> "подключение…"
                            else -> "не подключено"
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
                    ready || link.isBusy -> SecondaryButton("Отключить", Modifier.weight(1f), onClick = controller::disconnect)
                    last != null -> PrimaryButton("Подключить", Modifier.weight(1f)) { controller.connect(last, settings.lastName) }
                }
                SecondaryButton(if (settings.lastAddress == null) "Найти кольцо" else "Другое кольцо", Modifier.weight(1f)) {
                    searching = true
                }
            }
        }

        if (settings.lastAddress == null) {
            Text(
                "Кольцо держит только одно соединение. Если оно подключено к iQIBLA Life, остановите это приложение: " +
                    "Настройки → Приложения → iQIBLA Life → Остановить.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        }

        OutlineCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Переподключаться автоматически", style = MaterialTheme.typography.titleMedium)
                    Text("при запуске и после потери связи", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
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
            Text("Настройки на кольце", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { controller.send(DiagCommand.CAPABILITIES) }, enabled = ready) {
                Icon(Icons.Rounded.Refresh, "Обновить", tint = if (ready) Palette.Green else Palette.Muted)
            }
        }
        if (ring == null) {
            Text(
                if (ready) "Читаем настройки…" else "Подключите кольцо, чтобы увидеть его настройки.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        } else {
            OutlineCard {
                SettingRow("Напоминание о зикре", reminderText(ring), onClick = { editing = Edit.REMINDER }.takeIf { ready })
                SettingRow("Цель", ring.goal?.let { "$it" })
                SettingRow("Экран", ring.screenFlipped?.let { if (it) "перевёрнут" else "обычный" }, onClick = { editing = Edit.FLIP }.takeIf { ready })
                latest.screen?.screenOffTime?.let { SettingRow("Экран гаснет через", "$it с", onClick = { editing = Edit.SCREEN_OFF }.takeIf { ready }) }
                SettingRow("Задания", ring.supportsTasks?.let { if (it) "поддерживаются" else "нет" })
                SettingRow("Язык кольца", ring.language?.let { RING_LANGUAGES.getOrNull(it) ?: "№$it" })
                SettingRow("Яркость", ring.brightness?.let { "уровень $it" })
                ring.powerSave?.let { SettingRow("Энергосбережение", if (it) "включено" else "выключено") }
            }
            Text(
                "Нажмите на зелёное значение, чтобы изменить. После изменения настройки перечитываются с кольца.",
                style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
            )
        }

        // ------------------------------------------------------------ часы и место
        Text("Часы и место", style = MaterialTheme.typography.titleLarge)
        OutlineCard {
            val lat = settings.ringLat
            val lon = settings.ringLon
            SettingRow(
                "Место для намазов",
                if (lat != null && lon != null) coordText(lat, lon) else "не задано",
                onClick = { editing = Edit.LOCATION },
            )
            SettingRow("Часы кольца", settings.lastTimeSyncMs?.let { "сверены " + syncedText(it) } ?: "не сверены")
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Сверить часы", Modifier.fillMaxWidth(), enabled = ready && settings.hasRingLocation) {
                controller.syncTime()
            }
        }
        Text(
            if (settings.hasRingLocation) {
                "Часы сверяются при каждом подключении и по запросу кольца: время, часовой пояс и место."
            } else {
                "Пока место не задано, часы кольца не сверяются: вместе со временем кольцу нужны координаты."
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
        Text("Приложение", style = MaterialTheme.typography.titleLarge)
        OutlineCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Не гасить экран телефона", style = MaterialTheme.typography.titleMedium)
                    Text("пока приложение открыто", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                }
                Switch(
                    checked = settings.keepScreenOn,
                    onCheckedChange = controller::setKeepScreenOn,
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green),
                )
            }
        }

        // Строка «Прошивка»: семь нажатий открывают отладку.
        Text(
            "Прошивка " + (info?.version ?: "—") + (ring?.protocolVersion?.let { " · протокол $it" } ?: ""),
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
                    left <= 3 -> Toast.makeText(context, "До отладки: $left", Toast.LENGTH_SHORT).show()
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
        Edit.FLIP -> AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Перевернуть экран кольца?") },
            text = { Text("Удобно, если носите кольцо на другой руке. Повторное нажатие вернёт как было.") },
            confirmButton = { TextButton(onClick = { controller.flipScreen(); editing = null }) { Text("Перевернуть", color = Palette.Green) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Отмена") } },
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

private enum class Edit { REMINDER, GOAL, FLIP, SCREEN_OFF, LOCATION, PRAYER_METHOD, ASR }

/** «сегодня в 14:02» / «18.12 в 09:30». */
private fun syncedText(ms: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val t = java.time.Instant.ofEpochMilli(ms).atZone(zone)
    val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(t)
    return if (t.toLocalDate() == java.time.LocalDate.now(zone)) "сегодня в $time"
    else java.time.format.DateTimeFormatter.ofPattern("dd.MM").format(t) + " в $time"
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
        title = { Text("Напоминание о зикре") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Напоминать", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = on, onCheckedChange = { on = it }, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green))
                }
                if (on) {
                    Text("Как часто", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(30, 60, 90, 120, 180, 240).forEach { m ->
                            Pill(if (m % 60 == 0) "${m / 60} ч" else "$m мин", minutes == m) { minutes = m }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { Field("С", from, { from = it.take(5) }, placeholder = "08:00") }
                        Box(Modifier.weight(1f)) { Field("До", to, { to = it.take(5) }, placeholder = "22:00") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(if (on) minutes else 0, from, to) }, enabled = ok) { Text("Сохранить", color = Palette.Green) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        containerColor = Palette.Surface,
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ScreenOffDialog(current: Int?, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var value by remember { mutableIntStateOf(current ?: 10) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Экран кольца гаснет через") },
        text = {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf(5, 10, 15, 20, 30) + listOfNotNull(current)).distinct().sorted().forEach { s ->
                    Pill("$s с", value == s) { value = s }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }) { Text("Сохранить", color = Palette.Green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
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
        title = { Text("Цель на кольце") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(33, 100, 1000, 10000).forEach { n -> Pill("$n", text == "$n") { text = "$n" } }
                }
                Field(
                    "Своё число", text, { v -> text = v.filter(Char::isDigit).take(5) },
                    keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    error = if (text.isNotEmpty() && !ok) "От 1 до 99999" else null,
                )
            }
        },
        confirmButton = { TextButton(onClick = { value?.let(onSave) }, enabled = ok) { Text("Сохранить", color = Palette.Green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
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

private fun reminderText(r: RingMessage.Capabilities): String? {
    val m = r.zikrReminderMinutes ?: return null
    if (m == 0) return "выключено"
    val every = if (m % 60 == 0) "каждые ${m / 60} ч" else "каждые $m мин"
    val window = if (r.zikrReminderFrom != null && r.zikrReminderTo != null) ", ${r.zikrReminderFrom}–${r.zikrReminderTo}" else ""
    return every + window
}

/** Языки кольца по индексу (из iQIBLA Life). */
private val RING_LANGUAGES = listOf(
    "арабский", "английский", "французский", "урду", "турецкий", "китайский", "индонезийский",
    "хинди", "персидский", "немецкий", "тайский", "русский", "малайский",
)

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
        SheetHeader("Найти кольцо", onClose)
        LazyColumn(
            Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    if (scanning) "Ищем… Нажмите на кольцо, чтобы оно проснулось." else "Поиск остановлен.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Palette.Green)
                error?.let { Text(it, color = Palette.Danger) }
            }
            items(shown, key = { it.address }) { d ->
                DashedOption(d.name ?: "", "сигнал ${d.rssi} dBm", Icons.Rounded.Bluetooth) {
                    app.controller.connect(d.address, d.name)
                    onClose()
                }
            }
            if (!scanning) {
                item {
                    DashedOption("Искать снова", null, Icons.Rounded.BluetoothSearching) { scanner.start() }
                }
            }
            item { HorizontalDivider(color = Palette.Line) }
        }
    }
}
