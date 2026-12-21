package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.data.RingDayEntity
import app.tasbih.data.Session
import app.tasbih.session.RingTapLog
import app.tasbih.data.SessionKind
import app.tasbih.data.SessionStatus
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryScreen(app: TasbihApp, nav: Navigator) {
    val sessions by app.repository.sessions.collectAsStateWithLifecycle(emptyList())
    val ringDays by app.ringTaps.days.collectAsStateWithLifecycle(emptyList())
    var ringExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Session?>(null) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.home_history), nav::back)
        LazyColumn(
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "ring") {
                RingTapsCard(ringDays, ringExpanded) { ringExpanded = !ringExpanded }
            }
            if (sessions.isEmpty()) {
                item { Text(stringResource(R.string.hist_empty), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted) }
            }
            items(sessions.sortedByDescending { it.updatedAt }, key = { it.id }) { s ->
                val open = expanded == s.id
                OutlineCard(selected = s.isOpen, onClick = { expanded = if (open) null else s.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (s.kind == SessionKind.MEMORIZE) stringResource(R.string.hist_memorize_prefix, s.displayTitle()) else s.title,
                                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(fmt.format(Date(s.startedAt)), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${s.totalCounted} / ${s.totalTarget}", style = MaterialTheme.typography.titleMedium, color = Palette.Green)
                            Text(statusText(s.status), style = MaterialTheme.typography.bodySmall, color = statusColor(s.status))
                        }
                    }
                    if (open) {
                        Spacer(Modifier.height(8.dp))
                        s.items.forEach { item ->
                            Row {
                                Text(item.displayLabel(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.counted} / ${item.target}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (item.counted >= item.target) Palette.Green else Palette.Muted,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                s.isOpen -> TextButton(onClick = { nav.go(Route.Session) }) { Text(stringResource(R.string.open), color = Palette.Green) }
                                s.status == SessionStatus.STOPPED && s.currentIndex < s.items.size ->
                                    TextButton(onClick = { app.sessions.resumeFromHistory(s.id); nav.go(Route.Session) }) {
                                        Text(stringResource(R.string.continue_), color = Palette.Green)
                                    }
                            }
                            if (!s.isOpen) {
                                TextButton(onClick = { deleting = s }) { Text(stringResource(R.string.delete), color = Palette.Danger) }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.hist_delete_q)) },
            text = { Text(stringResource(R.string.hist_delete_hint, s.displayTitle(), fmt.format(Date(s.startedAt)))) },
            confirmButton = {
                TextButton(onClick = { deleting = null; scope.launch { app.repository.deleteSession(s.id) } }) {
                    Text(stringResource(R.string.delete), color = Palette.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Все нажатия на кольце по дням — и во время зикра, и без него. */
@Composable
private fun RingTapsCard(days: List<RingDayEntity>, expanded: Boolean, onClick: () -> Unit) {
    val today = RingTapLog.today()
    val todayTaps = days.firstOrNull { it.day == today }?.taps ?: 0
    val counted = days.filter { it.taps > 0 }
    OutlineCard(selected = false, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.hist_ring_taps), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(if (days.isEmpty()) R.string.hist_ring_wait else R.string.hist_ring_all),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$todayTaps", style = MaterialTheme.typography.titleMedium, color = Palette.Green)
                Text(stringResource(R.string.today_lower), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
        if (expanded && counted.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            counted.take(60).forEach { d ->
                Row {
                    Text(dayText(d.day), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        "${d.taps}" + if (d.offlineTaps > 0) stringResource(R.string.hist_offline, d.offlineTaps) else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (counted.size > 1) {
                Spacer(Modifier.height(4.dp))
                Row {
                    Text(stringResource(R.string.total), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.weight(1f))
                    Text("${counted.sumOf { it.taps.toLong() }}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                }
            }
        }
    }
}

@Composable
private fun dayText(day: String): String {
    val d = runCatching { java.time.LocalDate.parse(day) }.getOrNull() ?: return day
    val today = java.time.LocalDate.now()
    val locale = LocalConfiguration.current.locales[0]
    return when (d) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> d.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", locale))
    }
}

@Composable
private fun statusText(s: SessionStatus) = stringResource(
    when (s) {
        SessionStatus.ACTIVE -> R.string.status_active
        SessionStatus.PAUSED -> R.string.status_paused
        SessionStatus.COMPLETED -> R.string.status_completed
        SessionStatus.STOPPED -> R.string.status_stopped
    },
)

private fun statusColor(s: SessionStatus) = when (s) {
    SessionStatus.COMPLETED -> Palette.Green
    SessionStatus.STOPPED -> Palette.Danger
    else -> Palette.Muted
}
