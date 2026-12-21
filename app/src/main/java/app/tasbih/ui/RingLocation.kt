package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.res.stringResource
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
    var status by remember { mutableStateOf<Int?>(null) }

    val latV = latText.replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    val lonV = lonText.replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    fun fill() {
        status = R.string.geo_locating
        phoneLocation(context) { loc ->
            if (loc == null) {
                status = R.string.geo_failed
            } else {
                latText = String.format(Locale.US, "%.2f", roundCoord(loc.latitude))
                lonText = String.format(Locale.US, "%.2f", roundCoord(loc.longitude))
                status = R.string.geo_done
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) fill() else status = R.string.geo_no_permission
    }

    val number = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.geo)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.geo_hint),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                SecondaryButton(stringResource(R.string.geo_from_phone), Modifier.fillMaxWidth()) {
                    if (hasCoarse(context)) fill() else permLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                status?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = Palette.Muted) }
                Field(
                    stringResource(R.string.latitude), latText, { latText = it.take(10) }, placeholder = "55.75", keyboard = number,
                    error = if (latText.isNotEmpty() && latV == null) stringResource(R.string.latitude_range) else null,
                )
                Field(
                    stringResource(R.string.longitude), lonText, { lonText = it.take(11) }, placeholder = "37.62", keyboard = number,
                    error = if (lonText.isNotEmpty() && lonV == null) stringResource(R.string.longitude_range) else null,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (latV != null && lonV != null) onSave(latV, lonV) }, enabled = latV != null && lonV != null) {
                Text(stringResource(R.string.save), color = Palette.Green)
            }
        },
        dismissButton = {
            if (lat != null) {
                TextButton(onClick = onForget) { Text(stringResource(R.string.forget), color = Palette.Muted) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
        containerColor = Palette.Surface,
    )
}
