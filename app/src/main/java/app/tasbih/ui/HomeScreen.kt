@file:OptIn(ExperimentalMaterial3Api::class)

package app.tasbih.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Battery2Bar
import androidx.compose.material.icons.rounded.Battery4Bar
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
            Text("Зикр", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            RingChip(link, battery.deviceInfo?.batteryLevel) { nav.go(Route.Ring) }
        }

        val open = session?.takeIf { it.isOpen }
        if (open != null) {
            val item = open.current
            ContinueCard(
                title = open.title,
                zikr = item?.label ?: "",
                counted = item?.counted ?: 0,
                target = item?.target ?: 1,
                step = "${open.currentIndex + 1} из ${open.items.size}",
                paused = open.status == SessionStatus.PAUSED,
                modifier = Modifier.padding(horizontal = 24.dp),
            ) { nav.go(Route.Session) }
            Spacer(Modifier.height(16.dp))
        }

        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GradientCard(
                    "Поминания", "${sequences.size} ${plural(sequences.size, "набор", "набора", "наборов")} зикров", Icons.Rounded.FormatListNumbered, Palette.CardGreen,
                    Modifier.weight(1f),
                ) { nav.go(Route.Sequences) }
                GradientCard(
                    "Один зикр", "быстрый счёт", Icons.Rounded.TouchApp, Palette.CardOrange,
                    Modifier.weight(1f),
                ) { sheet = HomeSheet.QUICK }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GradientCard(
                    "Мои зикры", "${zikrs.size} ${plural(zikrs.size, "зикр", "зикра", "зикров")}", Icons.Rounded.AutoAwesome, Palette.CardPurple,
                    Modifier.weight(1f),
                ) { nav.go(Route.Zikrs) }
                GradientCard(
                    "История", "${history.size} ${plural(history.size, "занятие", "занятия", "занятий")}", Icons.Rounded.History, Palette.CardAmber,
                    Modifier.weight(1f),
                ) { nav.go(Route.History) }
            }
            val info = battery.deviceInfo?.takeIf { link.phase == LinkPhase.READY }
            GradientCard(
                "Кольцо",
                ringSubtitle(link) + (info?.let { batteryText(it.batteryLevel, it.charging)?.let { t -> " · $t" } } ?: ""),
                Icons.Rounded.Bluetooth, Palette.CardForest,
                Modifier.fillMaxWidth(),
                iconTint = Color(0xFF163E30), iconBackground = Palette.AccentGold,
                height = 150.dp,
                badge = info?.let { { BatteryBadge(it.batteryLevel, it.charging) } },
            ) { nav.go(Route.Ring) }
        }

        if (sequences.isNotEmpty()) {
            Spacer(Modifier.height(32.dp))
            SectionTitle("Мои поминания", "Все") { nav.go(Route.Sequences) }
            Spacer(Modifier.height(12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(sequences, key = { it.id }) { s ->
                    SequenceTile(s) { app.sessions.startSequence(s); nav.go(Route.Session) }
                }
            }
        }
    }

    when (sheet) {
        HomeSheet.QUICK -> PickerSheet("Один зикр", onDismiss = { sheet = null }) { close ->
            zikrs.forEach { z ->
                DashedOption(z.label, "${z.defaultTarget} повторений" + (z.transliteration?.let { " · ${z.text}" } ?: ""), Icons.Rounded.AutoAwesome) {
                    app.sessions.startSingle(z)
                    close()
                    nav.go(Route.Session)
                }
            }
            DashedOption("Новый зикр", "Текст, транскрипция, число повторений", Icons.Rounded.AutoAwesome) {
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
            Text(if (paused) "На паузе · $step" else "Продолжить · $step", style = MaterialTheme.typography.bodyMedium, color = Palette.AccentGold)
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
private fun SequenceTile(s: ZikrSequence, onClick: () -> Unit) {
    Column(Modifier.width(168.dp)) {
        Box(
            Modifier.fillMaxWidth().height(112.dp).clip(TileShape).background(Palette.CardGreen).clickable(onClick = onClick),
        ) {
            Text(
                s.steps.firstOrNull()?.zikr?.text ?: "",
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal, lineHeight = 24.sp),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 14.dp, end = 14.dp, top = 12.dp),
            )
            Box(
                Modifier.align(Alignment.BottomStart).padding(10.dp).clip(CircleShape).background(Color.White)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text("${s.total}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${s.steps.size} ${plural(s.steps.size, "зикр", "зикра", "зикров")}",
            style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 1,
        )
    }
}

@Composable
fun RingChip(link: LinkState, batteryLevel: Int?, onClick: () -> Unit) {
    val (text, icon, color) = when {
        link.phase == LinkPhase.READY -> Triple(
            "Кольцо" + (batteryLevel?.let { " · ${"▮".repeat(it)}${"▯".repeat((3 - it).coerceAtLeast(0))}" } ?: ""),
            Icons.Rounded.BluetoothConnected, Palette.Green,
        )
        link.isBusy -> Triple("Подключение…", Icons.Rounded.BluetoothSearching, Palette.Muted)
        else -> Triple("Нет кольца", Icons.Rounded.Bluetooth, Palette.Muted)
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

fun ringSubtitle(link: LinkState) = when {
    link.phase == LinkPhase.READY -> "подключено"
    link.isBusy -> "подключение…"
    else -> "не подключено"
}

fun plural(n: Int, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
}

/** Кольцо сообщает заряд делениями 0–3 (Q02), зарядку — 0 нет, 1 идёт, 2 заряжено. */
fun batteryText(level: Int?, charging: Int?): String? = when {
    charging == 1 -> "заряжается"
    charging == 2 -> "заряжено"
    level == null -> null
    level >= 3 -> "заряд высокий"
    level == 2 -> "заряд средний"
    level == 1 -> "заряд низкий"
    else -> "нужно зарядить"
}

@Composable
private fun BatteryBadge(level: Int?, charging: Int?) {
    val icon = when {
        charging == 1 || charging == 2 -> Icons.Rounded.BatteryChargingFull
        level == null -> Icons.Rounded.BatteryUnknown
        level >= 3 -> Icons.Rounded.BatteryFull
        level == 2 -> Icons.Rounded.Battery4Bar
        level == 1 -> Icons.Rounded.Battery2Bar
        else -> Icons.Rounded.BatteryAlert
    }
    val low = charging != 1 && charging != 2 && level != null && level <= 0
    Row(
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(
            icon, null,
            tint = if (low) Color(0xFFFF9C7A) else Palette.AccentGold,
            modifier = Modifier.size(24.dp),
        )
        if (level != null) {
            Spacer(Modifier.width(6.dp))
            Text("$level/3", style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
    }
}
