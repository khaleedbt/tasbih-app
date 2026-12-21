package app.tasbih.ble

import app.tasbih.R
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ScannedDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val lastSeenMs: Long,
)

@SuppressLint("MissingPermission")
class BleScanner(
    private val context: Context,
    private val log: DiagnosticLog,
    private val scope: CoroutineScope,
) {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val found = LinkedHashMap<String, ScannedDevice>()

    private val _devices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val devices: StateFlow<List<ScannedDevice>> = _devices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var stopJob: Job? = null

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = onResult(result)

        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::onResult)

        override fun onScanFailed(errorCode: Int) {
            val msg = context.getString(R.string.scan_failed, errorCode)
            log.error(LogSource.BLE, msg)
            _error.value = msg
            _scanning.value = false
        }
    }

    private fun onResult(r: ScanResult) {
        val name = r.scanRecord?.deviceName ?: try {
            r.device.name
        } catch (_: SecurityException) {
            null
        }
        val device = ScannedDevice(r.device.address, name, r.rssi, System.currentTimeMillis())
        synchronized(found) {
            val known = found.containsKey(device.address)
            found[device.address] = device
            if (!known) log.info(LogSource.BLE, "Найдено: ${name ?: "(без имени)"} ${device.address} RSSI ${r.rssi}")
            _devices.value = found.values.sortedByDescending { it.rssi }
        }
    }

    fun start(durationMs: Long = 20_000) {
        _error.value = null
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _error.value = context.getString(R.string.bt_off_short)
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: run {
            _error.value = context.getString(R.string.scan_unavailable)
            return
        }
        if (_scanning.value) stop()
        synchronized(found) {
            found.clear()
            _devices.value = emptyList()
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(null, settings, callback)
        } catch (e: SecurityException) {
            _error.value = context.getString(R.string.scan_no_permission)
            return
        }
        _scanning.value = true
        log.info(LogSource.BLE, "Сканирование запущено на ${durationMs / 1000} с")
        stopJob = scope.launch {
            delay(durationMs)
            stop()
        }
    }

    fun stop() {
        stopJob?.cancel()
        stopJob = null
        if (!_scanning.value) return
        try {
            manager?.adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
            // адаптер выключили во время сканирования
        }
        _scanning.value = false
        log.info(LogSource.BLE, "Сканирование остановлено, найдено ${_devices.value.size}")
    }
}
