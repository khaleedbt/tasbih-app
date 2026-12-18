package app.tasbih

import android.app.Application
import app.tasbih.ble.BleScanner
import app.tasbih.ble.GattRingTransport
import app.tasbih.ble.SimulatedRingTransport
import app.tasbih.diag.DiagnosticLog
import app.tasbih.ring.RingController
import app.tasbih.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Простейший контейнер зависимостей уровня приложения. */
class TasbihApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val controller: RingController by lazy {
        val log = DiagnosticLog()
        RingController(
            scope = appScope,
            log = log,
            settingsRepo = SettingsRepository(this),
            scanner = BleScanner(this, log, appScope),
            ble = GattRingTransport(this, log),
            simulator = SimulatedRingTransport(log, appScope),
        )
    }
}
