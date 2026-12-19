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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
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
                SettingRow("Напоминание о зикре", reminderText(ring))
                SettingRow("Дневная цель", ring.goal?.let { "$it" })
                SettingRow("Задания", ring.supportsTasks?.let { if (it) "поддерживаются" else "нет" })
                SettingRow("Экран", ring.screenFlipped?.let { if (it) "перевёрнут" else "обычный" })
                SettingRow("Язык кольца", ring.language?.let { RING_LANGUAGES.getOrNull(it) ?: "№$it" })
                SettingRow("Яркость", ring.brightness?.let { "уровень $it" })
                SettingRow("Напоминание о намазе", ring.prayerReminderOn?.let { if (it) "включено" else "выключено" })
                if (ring.prayerTimes.isNotEmpty()) SettingRow("Времена намазов", ring.prayerTimes.joinToString("  "))
                ring.powerSave?.let { SettingRow("Энергосбережение", if (it) "включено" else "выключено") }
            }
            Text(
                "Пока только просмотр. Менять настройки можно в iQIBLA Life.",
                style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
            )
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
}

@Composable
private fun SettingRow(title: String, value: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value ?: "—", style = MaterialTheme.typography.bodyLarge, color = Palette.Green, textAlign = TextAlign.End)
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
