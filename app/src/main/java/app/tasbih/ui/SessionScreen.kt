package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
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
    val context = LocalContext.current
    val res = LocalResources.current
    var confirmStop by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }


    LaunchedEffect(Unit) {
        app.sessions.events.collect { e ->
            when (e) {
                is SessionEvent.ItemCompleted -> {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    notice = if (e.nextTitle != null) res.getString(R.string.sess_item_done_next, e.title, e.nextTitle) else res.getString(R.string.sess_item_done, e.title)
                }
                is SessionEvent.Finished -> {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    delay(180)
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                is SessionEvent.RingReset -> {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    notice = res.getString(R.string.sess_ring_reset, e.title)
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
            ScreenHeader(stringResource(R.string.session), nav::back)
            if (loaded) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.sess_none), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                    PrimaryButton(stringResource(R.string.to_home), Modifier.fillMaxWidth()) { nav.replaceTop(Route.Home) }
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
            title = { Text(stringResource(R.string.sess_stop_q)) },
            text = { Text(stringResource(R.string.sess_stop_hint)) },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; app.sessions.stop(); nav.replaceTop(Route.Home) }) { Text(stringResource(R.string.finish)) }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(if (s?.kind == SessionKind.MEMORIZE) R.string.sess_reset_memorize_q else R.string.sess_reset_zikr_q)) },
            text = { Text(stringResource(R.string.sess_reset_hint)) },
            confirmButton = { TextButton(onClick = { confirmReset = false; app.sessions.resetCurrent() }) { Text(stringResource(R.string.reset)) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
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
        ScreenHeader(s.displayTitle(), onBack, longTitle = true) {
            IconButton(onClick = onReset) { Icon(Icons.Rounded.Refresh, stringResource(R.string.sess_restart_zikr), tint = Palette.Muted) }
        }
        if (s.items.size > 1) SequenceProgress(s)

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
                    item.displayText(),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 24.sp, lineHeight = 38.sp, fontWeight = FontWeight.Normal,
                        textDirection = TextDirection.Content,
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
                item.subtitle()?.let {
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
                        Text(stringResource(R.string.sess_left_of, item.target), style = MaterialTheme.typography.titleMedium, color = Palette.Muted)
                    } else {
                        Text("${item.counted}", style = MaterialTheme.typography.displayLarge.copy(fontSize = 76.sp), color = Palette.Ink)
                        Text(stringResource(R.string.sess_of, item.target), style = MaterialTheme.typography.titleMedium, color = Palette.Muted)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            val hint = when {
                paused -> stringResource(R.string.sess_hint_paused)
                ringCounting -> null
                ringBusy -> stringResource(R.string.sess_hint_connecting)
                else -> stringResource(R.string.sess_hint_tap)
            }
            if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (paused) Palette.Danger else Palette.Muted,
                    textAlign = TextAlign.Center,
                )
            }
            s.next?.let { NextCard(it.displayLabel(), it.target) }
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
                    Icon(Icons.Rounded.Watch, stringResource(R.string.ring), tint = Palette.Muted)
                }
            }
            if (paused) {
                PrimaryButton(stringResource(R.string.continue_), Modifier.weight(1f), onClick = onResume)
            } else {
                SecondaryButton(stringResource(R.string.pause), Modifier.weight(1f), onClick = onPause)
            }
            SecondaryButton(stringResource(R.string.finish), Modifier.weight(1f), color = Palette.Danger, onClick = onStop)
        }
    }
}

/** Полоска из отрезков — по одному на зикр, заполнение = набрано; под ней «Зикр 2 из 11» и «всего 150 / 1100». */
@Composable
private fun SequenceProgress(s: Session) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            s.items.forEach { item ->
                val f = (item.counted.toFloat() / item.target).coerceIn(0f, 1f)
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Palette.GreenSoft)) {
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Palette.Green))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                stringResource(R.string.sess_step, s.currentIndex + 1, s.items.size),
                style = MaterialTheme.typography.bodyMedium, color = Palette.Ink, modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.sess_total, s.totalCounted, s.totalTarget),
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        }
    }
}

/** Следующий зикр: подпись, текст (направление по содержимому — арабский справа налево) и отдельная плашка «×150». */
@Composable
private fun NextCard(label: String, target: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, Palette.Line, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.sess_next_label), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        Spacer(Modifier.width(12.dp))
        // Текст прижат к плашке: Box выравнивает по направлению экрана, сам текст — по своему содержимому.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                color = Palette.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            "×$target",
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Green,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Palette.GreenSoft).padding(horizontal = 10.dp, vertical = 4.dp),
        )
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
            Text(stringResource(R.string.done), style = MaterialTheme.typography.headlineLarge)
            Text(stringResource(R.string.sess_done_summary, s.displayTitle(), pluralStringResource(R.plurals.n_repetitions, s.totalCounted, s.totalCounted)), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
            s.items.forEach { item ->
                OutlineCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.displayLabel(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${item.counted} / ${item.target}", style = MaterialTheme.typography.titleMedium, color = Palette.Green)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onAgain != null) SecondaryButton(stringResource(R.string.again), Modifier.weight(1f), onClick = onAgain)
            PrimaryButton(stringResource(R.string.to_home), Modifier.weight(1f), onClick = onDone)
        }
    }
}
