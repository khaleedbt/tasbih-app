package app.tasbih.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.notify.ZikrNotifier
import app.tasbih.data.Session
import app.tasbih.data.SessionKind
import app.tasbih.data.SessionStatus
import app.tasbih.session.SessionEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SessionScreen(app: TasbihApp, nav: Navigator) {
    val session by app.sessions.current.collectAsStateWithLifecycle()
    val loaded by app.sessions.loaded.collectAsStateWithLifecycle()
    val ringCounting by app.sessions.ringCounting.collectAsStateWithLifecycle()
    val link by app.controller.link.collectAsStateWithLifecycle()
    val view = LocalView.current
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // Уведомление «цель выполнена» нужно разрешение (Android 13+): спрашиваем при первом занятии.
    val notifyPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) {}
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !ZikrNotifier(view.context).canNotify()) {
            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var confirmStop by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }


    LaunchedEffect(Unit) {
        app.sessions.events.collect { e ->
            when (e) {
                is SessionEvent.ItemCompleted -> {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    notice = if (e.nextTitle != null) "«${e.title}» готово. Дальше: ${e.nextTitle}" else "«${e.title}» готово"
                }
                is SessionEvent.Finished -> {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    delay(180)
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                is SessionEvent.RingReset -> {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    notice = "Сброс на кольце: «${e.title}» начато заново"
                }
            }
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) { delay(3500); notice = null }
    }

    val s = session
    when {
        s == null -> Column(Modifier.fillMaxSize()) {
            ScreenHeader("Занятие", nav::back)
            if (loaded) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Сейчас нет открытого занятия.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                    PrimaryButton("На главную", Modifier.fillMaxWidth()) { nav.replaceTop(Route.Home) }
                }
            }
        }
        s.status == SessionStatus.COMPLETED -> Summary(
            s,
            onAgain = if (s.kind == SessionKind.MEMORIZE && s.sequenceId != null) {
                { scope.launch { app.memorize.item(s.sequenceId)?.let(app.sessions::startMemorize) } }
            } else null,
        ) {
            app.sessions.dismissFinished()
            nav.replaceTop(Route.Home)
        }
        else -> Counter(
            s = s,
            ringCounting = ringCounting,
            ringBusy = link.isBusy,
            notice = notice,
            onBack = nav::back,
            onTap = {
                if (app.sessions.tap()) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            },
            onPause = app.sessions::pause,
            onResume = app.sessions::resume,
            onReset = { confirmReset = true },
            onStop = { confirmStop = true },
            onRing = { nav.go(Route.Ring) },
        )
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Завершить занятие?") },
            text = { Text("Оно сохранится в истории как незавершённое, его можно будет продолжить.") },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; app.sessions.stop(); nav.replaceTop(Route.Home) }) { Text("Завершить") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Отмена") } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(if (s?.kind == SessionKind.MEMORIZE) "Начать отсчёт заново?" else "Начать зикр заново?") },
            text = { Text("Счёт текущего пункта обнулится. Счётчик на кольце не изменится.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; app.sessions.resetCurrent() }) { Text("Сбросить") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun Counter(
    s: Session,
    ringCounting: Boolean,
    ringBusy: Boolean,
    notice: String?,
    onBack: () -> Unit,
    onTap: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onReset: () -> Unit,
    onStop: () -> Unit,
    onRing: () -> Unit,
) {
    val item = s.current ?: return
    val paused = s.status == SessionStatus.PAUSED
    val countdown = s.kind == SessionKind.MEMORIZE
    val done = (item.counted.toFloat() / item.target).coerceIn(0f, 1f)
    // Заучивание: кольцо прогресса убывает вместе с числом.
    val progress by animateFloatAsState(if (countdown) 1f - done else done, label = "progress")
    val tapEnabled = !paused && !ringCounting

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(s.title, onBack) {
            IconButton(onClick = onReset) { Icon(Icons.Rounded.Refresh, "Начать зикр заново", tint = Palette.Muted) }
        }
        if (s.items.size > 1) {
            Text(
                "Зикр ${s.currentIndex + 1} из ${s.items.size} · всего ${s.totalCounted} / ${s.totalTarget}",
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }

        // Вся середина экрана — кнопка счёта (если кольцо не считает).
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clickable(
                    enabled = tapEnabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onTap,
                )
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Palette.Surface)
                    .border(1.5.dp, Palette.Line, RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    item.text,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 24.sp, lineHeight = 38.sp, fontWeight = FontWeight.Normal,
                        textDirection = TextDirection.Content,
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
                item.transliteration?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(Modifier.height(28.dp))
            Box(Modifier.fillMaxWidth(0.72f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = 18.dp.toPx()
                    val arc = Size(size.width - w, size.height - w)
                    val o = Offset(w / 2, w / 2)
                    drawArc(Palette.GreenSoft, -90f, 360f, false, o, arc, style = Stroke(w))
                    drawArc(Palette.Green, -90f, 360f * progress, false, o, arc, style = Stroke(w, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (countdown) {
                        Text("${(item.target - item.counted).coerceAtLeast(0)}", style = MaterialTheme.typography.displayLarge.copy(fontSize = 76.sp), color = Palette.Ink)
                        Text("осталось из ${item.target}", style = MaterialTheme.typography.titleMedium, color = Palette.Muted)
                    } else {
                        Text("${item.counted}", style = MaterialTheme.typography.displayLarge.copy(fontSize = 76.sp), color = Palette.Ink)
                        Text("из ${item.target}", style = MaterialTheme.typography.titleMedium, color = Palette.Muted)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            val hint = when {
                paused -> "Пауза — нажатия кольца не считаются"
                ringCounting -> null
                ringBusy -> "Подключение к кольцу… Пока можно нажимать на экран"
                else -> "Нажимайте в любом месте экрана"
            }
            if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (paused) Palette.Danger else Palette.Muted,
                    textAlign = TextAlign.Center,
                )
            }
            s.next?.let {
                Text("Далее: ${it.label} ×${it.target}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(top = 6.dp))
            }
        }

        if (notice != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).clip(RoundedCornerShape(20.dp)).background(Palette.GreenSoft).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Green)
                Spacer(Modifier.width(10.dp))
                Text(notice, style = MaterialTheme.typography.bodyMedium, color = Palette.Green)
            }
        }

        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!ringCounting) {
                IconButton(onClick = onRing, modifier = Modifier.size(58.dp).clip(RoundedCornerShape(29.dp)).background(Palette.Surface)) {
                    Icon(Icons.Rounded.Watch, "Кольцо", tint = Palette.Muted)
                }
            }
            if (paused) {
                PrimaryButton("Продолжить", Modifier.weight(1f), onClick = onResume)
            } else {
                SecondaryButton("Пауза", Modifier.weight(1f), onClick = onPause)
            }
            SecondaryButton("Завершить", Modifier.weight(1f), color = Palette.Danger, onClick = onStop)
        }
    }
}

@Composable
private fun Summary(s: Session, onAgain: (() -> Unit)? = null, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            IconTile(Icons.Rounded.CheckCircle, Palette.GreenSoft, Palette.Green, size = 76.dp)
            Text("Готово", style = MaterialTheme.typography.headlineLarge)
            Text("${s.title} · ${s.totalCounted} повторений", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
            s.items.forEach { item ->
                OutlineCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${item.counted} / ${item.target}", style = MaterialTheme.typography.titleMedium, color = Palette.Green)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onAgain != null) SecondaryButton("Ещё раз", Modifier.weight(1f), onClick = onAgain)
            PrimaryButton("На главную", Modifier.weight(1f), onClick = onDone)
        }
    }
}
