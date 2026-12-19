package app.tasbih.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

fun hasPermissions(context: Context) = requiredPermissions().all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

fun bluetoothEnabled(context: Context) =
    context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

/** До Android 12 BLE-сканирование требует включённой геолокации. */
fun locationOk(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return true
    val lm = context.getSystemService(LocationManager::class.java) ?: return false
    return LocationManagerCompat.isLocationEnabled(lm)
}

/**
 * Показывает [content], когда есть разрешения и включён Bluetooth.
 * Иначе объясняет, что нужно сделать. Режим имитатора доступен всегда через [onSimulator].
 */
@Composable
fun BluetoothGate(onSimulator: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val enableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }

    val granted = remember(refresh) { hasPermissions(context) }
    val enabled = remember(refresh, granted) { granted && bluetoothEnabled(context) }
    val location = remember(refresh) { locationOk(context) }

    if (granted && enabled && location) {
        content()
        return
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Доступ к Bluetooth", style = MaterialTheme.typography.headlineSmall)
        when {
            !granted -> {
                Text(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                        "Чтобы найти кольцо и подключиться к нему, разрешите приложению «Устройства поблизости»."
                    else
                        "До Android 12 поиск Bluetooth-устройств требует разрешения на геолокацию. Местоположение не используется и не сохраняется."
                )
                Button(onClick = { permLauncher.launch(requiredPermissions()) }) { Text("Дать разрешение") }
                Text(
                    "Если запрос не появляется, разрешение запрещено навсегда: откройте настройки приложения.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(android.net.Uri.fromParts("package", context.packageName, null))
                    )
                }) { Text("Настройки приложения") }
            }
            !enabled -> {
                Text("Bluetooth выключен.")
                Button(onClick = { enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) {
                    Text("Включить Bluetooth")
                }
            }
            else -> {
                Text("На этой версии Android для поиска BLE-устройств нужна включённая геолокация.")
                Button(onClick = {
                    context.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }) { Text("Открыть настройки геолокации") }
            }
        }
        if (onSimulator != null) {
            Text("Без кольца можно проверить интерфейс в режиме имитатора.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = onSimulator) { Text("Режим имитатора") }
        }
    }
}
