@file:OptIn(ExperimentalMaterial3Api::class)

package app.tasbih.ui

import app.tasbih.R
import androidx.annotation.StringRes
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.rounded.Battery1Bar
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.Battery5Bar
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BatteryUnknown
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.ble.LinkPhase
import app.tasbih.ble.LinkState
import app.tasbih.data.SessionStatus
import app.tasbih.data.ZikrSequence

private enum class HomeSheet { QUICK }

@Composable
fun HomeScreen(app: TasbihApp, nav: Navigator) {
    val session by app.sessions.current.collectAsStateWithLifecycle()
    val sequences by app.repository.sequences.collectAsStateWithLifecycle(emptyList())
    val zikrs by app.repository.zikrs.collectAsStateWithLifecycle(emptyList())
    val history by app.repository.sessions.collectAsStateWithLifecycle(emptyList())
    val link by app.controller.link.collectAsStateWithLifecycle()
    val battery by app.controller.latest.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<HomeSheet?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            val account by app.cloud.account.collectAsStateWithLifecycle()
            androidx.compose.material3.IconButton(onClick = { nav.go(Route.Account) }) {
                androidx.compose.material3.Icon(
                    if (account.loggedIn) Icons.Rounded.AccountCircle
                    else Icons.Rounded.PersonOutline,
                    stringResource(R.string.account),
                    tint = if (account.lastError != null) Palette.Danger else Palette.Ink,
                )
            }
            RingChip(link) { nav.go(Route.Ring) }
        }

        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            UpdateBanner(app.updater, busy = session?.isOpen == true)
            val connected = link.phase == LinkPhase.READY
            val info = battery.deviceInfo?.takeIf { connected }
            val onRing = battery.ringCount?.takeIf { connected }
            GradientCard(
                stringResource(R.string.ring),
                stringResource(ringSubtitle(link)) + (info?.let { batteryText(it.batteryLevel, it.charging)?.let { t -> " · " + stringResource(t) } } ?: ""),
                Icons.Rounded.Bluetooth, Palette.CardForest,
                Modifier.fillMaxWidth(),
                iconTint = Color(0xFF163E30), iconBackground = Palette.AccentGold,
                height = 150.dp,
                badge = info?.let { { BatteryBadge(it.batteryLevel, it.charging) } },
                headline = onRing?.toString(),
            ) { nav.go(Route.Ring) }
            // Идущее занятие — сразу под кольцом.
            session?.takeIf { it.isOpen }?.let { open ->
                val item = open.current
                ContinueCard(
                    title = open.displayTitle(),
                    zikr = item?.displayLabel() ?: "",
                    counted = item?.counted ?: 0,
                    target = item?.target ?: 1,
                    step = stringResource(R.string.step_of, open.currentIndex + 1, open.items.size),
                    paused = open.status == SessionStatus.PAUSED,
                    modifier = Modifier,
                ) { nav.go(Route.Session) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GradientCard(
                    stringResource(R.string.home_sequences), pluralStringResource(R.plurals.n_sets_of_zikrs, sequences.size, sequences.size), Icons.Rounded.FormatListNumbered, Palette.CardGreen,
                    Modifier.weight(1f),
                ) { nav.go(Route.Sequences) }
                GradientCard(
                    stringResource(R.string.home_single), stringResource(R.string.home_single_sub), Icons.Rounded.TouchApp, Palette.CardOrange,
                    Modifier.weight(1f),
                ) { sheet = HomeSheet.QUICK }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GradientCard(
                    stringResource(R.string.home_my_zikrs), pluralStringResource(R.plurals.n_zikrs, zikrs.size, zikrs.size), Icons.Rounded.AutoAwesome, Palette.CardPurple,
                    Modifier.weight(1f),
                ) { nav.go(Route.Zikrs) }
                GradientCard(
                    stringResource(R.string.home_history), pluralStringResource(R.plurals.n_sessions, history.size, history.size), Icons.Rounded.History, Palette.CardAmber,
                    Modifier.weight(1f),
                ) { nav.go(Route.History) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GradientCard(
                    stringResource(R.string.home_memorize), stringResource(R.string.home_memorize_sub), Icons.Rounded.MenuBook, Palette.CardBlue,
                    Modifier.weight(1f),
                ) { nav.go(Route.Memorize) }
                GradientCard(
                    stringResource(R.string.home_stats), stringResource(R.string.home_stats_sub), Icons.Rounded.Insights, Palette.CardTeal,
                    Modifier.weight(1f),
                ) { nav.go(Route.Stats) }
            }
        }

    }

    when (sheet) {
        HomeSheet.QUICK -> PickerSheet(stringResource(R.string.home_single), onDismiss = { sheet = null }) { close ->
            zikrs.forEach { z ->
                DashedOption(z.label, pluralStringResource(R.plurals.n_repetitions, z.defaultTarget, z.defaultTarget) + (z.transliteration?.let { " · ${z.text}" } ?: ""), Icons.Rounded.AutoAwesome) {
                    app.sessions.startSingle(z)
                    close()
                    nav.go(Route.Session)
                }
            }
            DashedOption(stringResource(R.string.home_new_zikr), stringResource(R.string.home_new_zikr_sub), Icons.Rounded.AutoAwesome) {
                close()
                nav.go(Route.ZikrEdit(null))
            }
        }
        null -> Unit
    }
}

@Composable
fun PickerSheet(title: String, onDismiss: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        SheetHeader(title, onDismiss)
        LazyColumn(
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.navigationBarsPadding(),
        ) {
            item { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content(onDismiss) } }
        }
    }
}

@Composable
private fun ContinueCard(
    title: String, zikr: String, counted: Int, target: Int, step: String, paused: Boolean,
    modifier: Modifier, onClick: () -> Unit,
) {
    Box(
        modifier.fillMaxWidth().clip(CardShape).background(Palette.CardForest).clickable(onClick = onClick),
    ) {
        Box(
            Modifier.size(170.dp).align(Alignment.BottomEnd).padding(0.dp)
                .clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
        )
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (paused) R.string.continue_paused else R.string.continue_running, step), style = MaterialTheme.typography.bodyMedium, color = Palette.AccentGold)
            Text(zikr, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { (counted.toFloat() / target).coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f).height(8.dp).clip(CircleShape),
                    color = Palette.AccentGold,
                    trackColor = Color.White.copy(alpha = 0.18f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.width(14.dp))
                Text("$counted / $target", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
        }
    }
}

@Composable
fun RingChip(link: LinkState, onClick: () -> Unit) {
    val (text, icon, color) = when {
        link.phase == LinkPhase.READY -> Triple(
            stringResource(R.string.ring),
            Icons.Rounded.BluetoothConnected, Palette.Green,
        )
        link.isBusy -> Triple(stringResource(R.string.ring_connecting), Icons.Rounded.BluetoothSearching, Palette.Muted)
        else -> Triple(stringResource(R.string.ring_none), Icons.Rounded.Bluetooth, Palette.Muted)
    }
    Row(
        Modifier.clip(CircleShape).background(Palette.Surface).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@StringRes
fun ringSubtitle(link: LinkState): Int = when {
    link.phase == LinkPhase.READY -> R.string.link_connected
    link.isBusy -> R.string.link_connecting
    else -> R.string.link_disconnected
}

/** Кольцо сообщает заряд делениями 0–3 (Q02), зарядку — 0 нет, 1 идёт, 2 заряжено. */
@StringRes
fun batteryText(level: Int?, charging: Int?): Int? = when {
    charging == 1 -> R.string.battery_charging
    charging == 2 -> R.string.battery_charged
    level == null -> null
    level >= 3 -> R.string.battery_high
    level == 2 -> R.string.battery_medium
    level == 1 -> R.string.battery_low
    else -> R.string.battery_empty
}

@Composable
private fun BatteryBadge(level: Int?, charging: Int?) {
    // Деления кольца 0–3 → значок батареи: полная, неполная, половина, почти пустая.
    val icon = when {
        charging == 1 || charging == 2 -> Icons.Rounded.BatteryChargingFull
        level == null -> Icons.Rounded.BatteryUnknown
        level >= 3 -> Icons.Rounded.BatteryFull
        level == 2 -> Icons.Rounded.Battery5Bar
        level == 1 -> Icons.Rounded.Battery3Bar
        else -> Icons.Rounded.Battery1Bar
    }
    val low = charging != 1 && charging != 2 && level != null && level <= 0
    androidx.compose.material3.Icon(
        icon, contentDescription = batteryText(level, charging)?.let { stringResource(it) },
        tint = if (low) Color(0xFFFF9C7A) else Palette.AccentGold,
        modifier = Modifier.size(40.dp),
    )
}
