package app.tasbih.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.tasbih.settings.roundCoord
import java.util.Locale

/** Координаты как текст: «55.75, 37.62». */
fun coordText(lat: Double, lon: Double) = String.format(Locale.US, "%.2f, %.2f", lat, lon)

private fun hasCoarse(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * Примерное местоположение телефона: сначала последнее известное, иначе один свежий запрос.
 * Ничего не сохраняет и никуда не отправляет — результат уходит в [onResult].
 */
@SuppressLint("MissingPermission")
private fun phoneLocation(context: Context, onResult: (Location?) -> Unit) {
    if (!hasCoarse(context)) return onResult(null)
    val lm = context.getSystemService(LocationManager::class.java) ?: return onResult(null)
    val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    val last = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
    if (last != null) return onResult(last)
    val provider = providers.firstOrNull { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
        ?: return onResult(null)
    LocationManagerCompat.getCurrentLocation(
        lm, provider, null as androidx.core.os.CancellationSignal?, ContextCompat.getMainExecutor(context),
        androidx.core.util.Consumer<Location?> { onResult(it) },
    )
}

/** Ввод координат для кольца: вручную или «с телефона» (разрешение на примерное местоположение). */
@Composable
fun RingLocationDialog(
    lat: Double?,
    lon: Double?,
    onDismiss: () -> Unit,
    onSave: (Double, Double) -> Unit,
    onForget: () -> Unit,
) {
    val context = LocalContext.current
    var latText by remember { mutableStateOf(lat?.let { String.format(Locale.US, "%.2f", it) } ?: "") }
    var lonText by remember { mutableStateOf(lon?.let { String.format(Locale.US, "%.2f", it) } ?: "") }
    var status by remember { mutableStateOf<String?>(null) }

    val latV = latText.replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    val lonV = lonText.replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    fun fill() {
        status = "Определяем…"
        phoneLocation(context) { loc ->
            if (loc == null) {
                status = "Не удалось определить. Включите геолокацию или введите вручную."
            } else {
                latText = String.format(Locale.US, "%.2f", roundCoord(loc.latitude))
                lonText = String.format(Locale.US, "%.2f", roundCoord(loc.longitude))
                status = "Готово. Проверьте и сохраните."
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) fill() else status = "Без разрешения — введите координаты вручную."
    }

    val number = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Место для кольца") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "По нему кольцо считает времена намазов и киблу. Округляется до ~1 км, хранится только на телефоне " +
                        "и передаётся только кольцу.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                SecondaryButton("Взять с телефона", Modifier.fillMaxWidth()) {
                    if (hasCoarse(context)) fill() else permLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted) }
                Field(
                    "Широта", latText, { latText = it.take(10) }, placeholder = "55.75", keyboard = number,
                    error = if (latText.isNotEmpty() && latV == null) "От -90 до 90" else null,
                )
                Field(
                    "Долгота", lonText, { lonText = it.take(11) }, placeholder = "37.62", keyboard = number,
                    error = if (lonText.isNotEmpty() && lonV == null) "От -180 до 180" else null,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (latV != null && lonV != null) onSave(latV, lonV) }, enabled = latV != null && lonV != null) {
                Text("Сохранить", color = Palette.Green)
            }
        },
        dismissButton = {
            if (lat != null) {
                TextButton(onClick = onForget) { Text("Забыть", color = Palette.Muted) }
            } else {
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
        containerColor = Palette.Surface,
    )
}
