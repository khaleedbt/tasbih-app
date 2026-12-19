package app.tasbih

import android.app.Application
import app.tasbih.ble.BleScanner
import app.tasbih.ble.GattRingTransport
import app.tasbih.ble.SimulatedRingTransport
import app.tasbih.data.AppDatabase
import app.tasbih.data.ZikrRepository
import app.tasbih.diag.DiagnosticLog
import app.tasbih.ring.RingController
import app.tasbih.session.SessionController
import app.tasbih.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import app.tasbih.notify.ZikrNotifier

/** Простейший контейнер зависимостей уровня приложения. */
class TasbihApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val log = DiagnosticLog()

    val controller: RingController by lazy {
        RingController(
            scope = appScope,
            log = log,
            settingsRepo = SettingsRepository(this),
            scanner = BleScanner(this, log, appScope),
            ble = GattRingTransport(this, log),
            simulator = SimulatedRingTransport(log, appScope),
            is24Hour = { android.text.format.DateFormat.is24HourFormat(this) },
        )
    }

    val repository: ZikrRepository by lazy { ZikrRepository(AppDatabase.create(this)) }

    val sessions: SessionController by lazy { SessionController(appScope, repository, controller, log) }

    override fun onCreate() {
        super.onCreate()
        // Уведомление на телефоне, когда цель зикра выполнена.
        val notifier = ZikrNotifier(this)
        appScope.launch { sessions.events.collect(notifier::onEvent) }
    }
}
