package app.tasbih.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.ble.TransportKind
import app.tasbih.ring.RingController

private data class Target(val address: String, val name: String?)

@Composable
fun ScanTab(controller: RingController, onConnected: () -> Unit) {
    val mode by controller.mode.collectAsStateWithLifecycle()
    val devices by controller.scanner.devices.collectAsStateWithLifecycle()
    val scanning by controller.scanner.scanning.collectAsStateWithLifecycle()
    val error by controller.scanner.error.collectAsStateWithLifecycle()
    val settings by controller.settings.collectAsStateWithLifecycle()
    var namedOnly by rememberSaveable { mutableStateOf(true) }
    var target by remember { mutableStateOf<Target?>(null) }

    val shown = if (namedOnly) devices.filter { !it.name.isNullOrBlank() } else devices

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == TransportKind.BLE,
                    onClick = { controller.setMode(TransportKind.BLE) },
                    label = { Text("Кольцо (BLE)") },
                )
                FilterChip(
                    selected = mode == TransportKind.SIMULATOR,
                    onClick = { controller.setMode(TransportKind.SIMULATOR) },
                    label = { Text("Имитатор") },
                )
            }
        }

        if (mode == TransportKind.SIMULATOR) {
            item {
                SectionCard("Имитатор кольца") {
                    Text("Виртуальное кольцо для проверки интерфейса и логики подсчёта. Его ответы — предположения о протоколе.")
                    Button(onClick = {
                        controller.connect("SIM:00:00:00:00:01", "iQibla (имитатор)")
                        onConnected()
                    }) { Text("Подключить имитатор") }
                }
            }
            return@LazyColumn
        }

        item {
            SectionCard("Перед подключением") {
                Text(
                    "Кольцо держит только одно соединение. Закройте приложение iQIBLA Life " +
                        "(Настройки → Приложения → iQIBLA Life → Остановить), чтобы освободить кольцо.",
                )
            }
        }

        val last = settings.lastAddress
        if (last != null) {
            item {
                SectionCard("Последнее устройство") {
                    Text("${settings.lastName ?: "(без имени)"}  $last", fontFamily = FontFamily.Monospace)
                    OutlinedButton(onClick = { target = Target(last, settings.lastName) }) { Text("Подключить") }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (scanning) {
                    Button(onClick = controller.scanner::stop) { Text("Остановить поиск") }
                } else {
                    Button(onClick = { controller.scanner.start() }) { Text("Искать устройства") }
                }
                Spacer(Modifier.width(12.dp))
                Checkbox(checked = namedOnly, onCheckedChange = { namedOnly = it })
                Text("только с именем")
            }
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }

        if (shown.isEmpty()) {
            item {
                Text(
                    if (scanning) "Ищем… Разбудите кольцо нажатием." else "Список пуст. Нажмите «Искать устройства».",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        items(shown, key = { it.address }) { d ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { target = Target(d.address, d.name) }
                    .padding(vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        d.name ?: "(без имени)",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text("${d.rssi} dBm", style = MaterialTheme.typography.bodySmall)
                }
                Text(d.address, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
    }

    target?.let { t ->
        AlertDialog(
            onDismissRequest = { target = null },
            title = { Text("Подключиться к ${t.name ?: t.address}?") },
            text = {
                Text(
                    "Убедитесь, что приложение iQIBLA Life остановлено: иначе кольцо может быть занято, " +
                        "и подключение не удастся.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    controller.connect(t.address, t.name)
                    target = null
                    onConnected()
                }) { Text("Подключить") }
            },
            dismissButton = { TextButton(onClick = { target = null }) { Text("Отмена") } },
        )
    }
}
