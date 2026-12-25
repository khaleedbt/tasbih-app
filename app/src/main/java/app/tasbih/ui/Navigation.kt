package app.tasbih.ui

import app.tasbih.ring.RingLanguage
import app.tasbih.ble.LinkPhase
import app.tasbih.R
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp

/** Экраны приложения. Маршрут — строка, чтобы стек переживал поворот экрана. */
sealed interface Route {
    val key: String

    data object Home : Route { override val key = "home" }
    data object Zikrs : Route { override val key = "zikrs" }
    data class ZikrEdit(val id: String?) : Route { override val key = "zikr/${id.orEmpty()}" }
    data object Sequences : Route { override val key = "sequences" }
    data class SequenceEdit(val id: String?) : Route { override val key = "sequence/${id.orEmpty()}" }
    data object Session : Route { override val key = "session" }
    data object History : Route { override val key = "history" }
    data object Ring : Route { override val key = "ring" }
    data object Memorize : Route { override val key = "memorize" }
    data object MemorizeNew : Route { override val key = "memorize/new" }
    data object Account : Route { override val key = "account" }
    data object Stats : Route { override val key = "stats" }
    /** Отладка: открывается семью нажатиями на строку «Прошивка» на экране кольца. */
    data object Debug : Route { override val key = "debug" }

    companion object {
        fun parse(key: String): Route = when {
            key == "zikrs" -> Zikrs
            key.startsWith("zikr/") -> ZikrEdit(key.removePrefix("zikr/").ifEmpty { null })
            key == "sequences" -> Sequences
            key.startsWith("sequence/") -> SequenceEdit(key.removePrefix("sequence/").ifEmpty { null })
            key == "session" -> Session
            key == "history" -> History
            key == "ring" -> Ring
            key == "memorize" -> Memorize
            key == "memorize/new" -> MemorizeNew
            key == "account" -> Account
            key == "stats" -> Stats
            key == "debug" -> Debug
            else -> Home
        }
    }
}

class Navigator(private val stack: SnapshotStateList<Route>) {
    val current: Route get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun go(route: Route) {
        if (stack.last() != route) stack.add(route)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Перейти, убрав из стека всё до главной. */
    fun replaceTop(route: Route) {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (route != Route.Home) stack.add(route)
    }
}

@Composable
fun TasbihRoot(app: TasbihApp) {
    val context = LocalContext.current
    val stack = rememberSaveable(
        saver = listSaver(save = { s -> s.map { it.key } }, restore = { keys -> mutableStateListOf(*keys.map(Route::parse).toTypedArray()) }),
    ) { mutableStateListOf<Route>(Route.Home) }
    val nav = Navigator(stack)

    // Автоподключение к ранее подключённому кольцу — при запуске и при возврате в приложение.
    LifecycleResumeEffect(Unit) {
        if (hasPermissions(context) && bluetoothEnabled(context)) app.controller.autoConnectIfRemembered()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { app.sessions } // поднять SessionController (загрузка текущего занятия)

    BackHandler(enabled = nav.canGoBack) { nav.back() }

    // «Не гасить экран телефона»: действует, пока приложение открыто.
    val view = androidx.compose.ui.platform.LocalView.current
    val keepOn = app.controller.settings.collectAsStateWithLifecycle().value.keepScreenOn
    androidx.compose.runtime.DisposableEffect(view, keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    RingLanguagePrompt(app)

    Box(Modifier.fillMaxSize().background(Palette.Background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        AnimatedContent(
            targetState = nav.current,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "route",
        ) { route ->
            when (route) {
                Route.Home -> HomeScreen(app, nav)
                Route.Zikrs -> ZikrListScreen(app, nav)
                is Route.ZikrEdit -> ZikrEditScreen(app, nav, route.id)
                Route.Sequences -> SequenceListScreen(app, nav)
                is Route.SequenceEdit -> SequenceEditScreen(app, nav, route.id)
                Route.Session -> SessionScreen(app, nav)
                Route.History -> HistoryScreen(app, nav)
                Route.Ring -> RingScreen(app, nav)
                Route.Memorize -> MemorizeScreen(app, nav)
                Route.MemorizeNew -> MemorizeNewScreen(app, nav)
                Route.Account -> AccountScreen(app, nav)
                Route.Stats -> StatsScreen(app, nav)
                Route.Debug -> RingDiagnostics(app.controller, onBack = nav::back)
            }
        }
    }
}

/**
 * Кольцо подключено и настройки прочитаны, а язык на нём не тот, что в приложении, — предложить
 * переключить. Ответ («Переключить» или «Оставить») запоминается для этого кольца и этого языка.
 */
@Composable
private fun RingLanguagePrompt(app: TasbihApp) {
    val controller = app.controller
    val link by controller.link.collectAsStateWithLifecycle()
    val latest by controller.latest.collectAsStateWithLifecycle()
    val settings by controller.settings.collectAsStateWithLifecycle()
    val appLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val ready = link.phase == LinkPhase.READY
    val want = if (ready) RingLanguage.suggestion(appLanguage, latest.capabilities?.language, settings.lastAddress, settings.ringLanguageAsked) else null
    if (want == null) return
    val names = androidx.compose.ui.res.stringArrayResource(R.array.ring_languages)
    val current = latest.capabilities?.language?.let { names.getOrNull(it) } ?: return
    val key = RingLanguage.askedKey(settings.lastAddress, want)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { controller.markRingLanguageAsked(key) },
        title = { Text(androidx.compose.ui.res.stringResource(R.string.ring_language)) },
        text = { Text(androidx.compose.ui.res.stringResource(R.string.ring_lang_prompt, current, names.getOrElse(want) { "" })) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { controller.setLanguage(want); controller.markRingLanguageAsked(key) }) {
                Text(androidx.compose.ui.res.stringResource(R.string.ring_lang_switch), color = Palette.Green)
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { controller.markRingLanguageAsked(key) }) {
                Text(androidx.compose.ui.res.stringResource(R.string.ring_lang_keep))
            }
        },
        containerColor = Palette.Surface,
    )
}
