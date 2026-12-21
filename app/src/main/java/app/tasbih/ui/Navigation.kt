package app.tasbih.ui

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
