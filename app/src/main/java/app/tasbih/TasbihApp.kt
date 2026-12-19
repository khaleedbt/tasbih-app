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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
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

    private val database: AppDatabase by lazy { AppDatabase.create(this) }

    val repository: ZikrRepository by lazy { ZikrRepository(database) }

    /** Заучивание Корана. Сейчас — только на телефоне; бэкенд подключится через MemorizeSync. */
    val memorize: app.tasbih.memorize.MemorizeRepository by lazy {
        app.tasbih.memorize.LocalMemorizeRepository(database.memorize())
    }

    /** Все нажатия на кольце по дням, не только во время зикра. */
    val ringTaps: app.tasbih.session.RingTapLog by lazy {
        app.tasbih.session.RingTapLog(appScope, database.ringDays(), controller.countEvents)
    }

    val sessions: SessionController by lazy { SessionController(appScope, repository, controller, log) }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        ringTaps // начать запись нажатий сразу, до первого экрана
        // Уведомление на телефоне, когда цель зикра выполнена.
        val notifier = ZikrNotifier(this)
        appScope.launch { sessions.events.collect(notifier::onEvent) }
        // Заучивание доведено до конца — отметить у записи.
        appScope.launch {
            sessions.events.collect { e ->
                if (e is app.tasbih.session.SessionEvent.Finished && e.kind == app.tasbih.data.SessionKind.MEMORIZE) {
                    e.sourceId?.let { memorize.markCompleted(it) }
                }
            }
        }

        // Виджеты: обновлять при изменении счёта, связи, занятия или места — не чаще раза в 1,5 с.
        appScope.launch {
            combine(
                controller.link.map { it.phase },
                controller.latest.map { Triple(it.ringCount, it.deviceInfo?.batteryLevel, it.deviceInfo?.charging) },
                sessions.current.map { s -> s?.let { Triple(it.status, it.currentIndex, it.totalCounted) } },
                controller.settings.map { listOf(it.ringLat, it.ringLon, it.prayerMethod, it.hanafiAsr) },
            ) { a, b, c, d -> listOf(a, b, c, d) }
                .distinctUntilChanged()
                .sample(1_500)
                .collect { app.tasbih.widget.TasbihWidgets.updateAll(this@TasbihApp) }
        }
    }
}
