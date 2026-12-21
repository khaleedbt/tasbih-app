package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.cloud.CloudException
import app.tasbih.cloud.WeeklyStats
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class DayMetric(val title: Int) { ZIKR(R.string.metric_zikrs), RING(R.string.ring), MEMORIZE(R.string.home_memorize) }

/** Недельная статистика: итоги, по дням, по заданиям, по зикрам, по заучиванию. Считает сервер. */
@Composable
fun StatsScreen(app: TasbihApp, nav: Navigator) {
    val account by app.cloud.account.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val thisWeek = remember { LocalDate.now().with(DayOfWeek.MONDAY) }
    var weekStart by rememberSaveable { mutableStateOf(thisWeek.toString()) }
    val week = LocalDate.parse(weekStart)
    var stats by remember { mutableStateOf<WeeklyStats?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var metric by rememberSaveable { mutableStateOf(DayMetric.ZIKR) }

    LaunchedEffect(weekStart, account.loggedIn, reload) {
        if (!account.loggedIn) return@LaunchedEffect
        loading = true; error = null
        try {
            // Текущая неделя — сначала отправить последнее, чтобы оно попало в цифры.
            if (week == thisWeek) app.cloud.syncNow("статистика")
            stats = WeeklyStats.parse(app.cloud.weeklyStats(ZoneId.systemDefault().id, weekStart))
        } catch (e: CloudException) {
            error = e.message
        } catch (e: org.json.JSONException) {
            error = res.getString(R.string.server_bad_response)
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.home_stats), nav::back)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { weekStart = week.minusWeeks(1).toString(); stats = null }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.prev_week), tint = Palette.Green)
            }
            Text(
                weekTitle(week, thisWeek),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { weekStart = week.plusWeeks(1).toString(); stats = null }, enabled = week < thisWeek) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.next_week),
                    tint = if (week < thisWeek) Palette.Green else Palette.Line)
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val s = stats
            when {
                !account.loggedIn -> {
                    Text(
                        stringResource(R.string.stats_need_account),
                        style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
                    )
                    error?.let { Text(it, color = Palette.Danger) }
                    PrimaryButton(stringResource(R.string.start_without_signup), Modifier.fillMaxWidth(), enabled = !loading) {
                        loading = true
                        scope.launch {
                            try { app.cloud.loginGuest() } catch (e: CloudException) { error = e.message } finally { loading = false }
                        }
                    }
                }
                s == null && loading -> Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Palette.Green)
                }
                s == null -> {
                    Text(error ?: stringResource(R.string.no_data), color = if (error != null) Palette.Danger else Palette.Muted)
                    SecondaryButton(stringResource(R.string.retry), Modifier.fillMaxWidth()) { reload++ }
                }
                else -> StatsContent(s, metric) { metric = it }
            }
        }
    }
}

@Composable
private fun StatsContent(s: WeeklyStats, metric: DayMetric, onMetric: (DayMetric) -> Unit) {
    val t = s.totals
    if (s.isEmpty) {
        Text(stringResource(R.string.stats_empty_week), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
        return
    }

    // Итоги.
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigNumber(stringResource(R.string.stats_zikrs_label), t.zikrCount, change(t.zikrCount, s.previous.zikrCount), Modifier.weight(1f))
        BigNumber(stringResource(R.string.stats_ring_label), t.ringTaps, change(t.ringTaps, s.previous.ringTaps), Modifier.weight(1f))
    }
    OutlineCard {
        SettingRow(stringResource(R.string.stats_sessions), "${t.sessions}" + if (t.completedSessions > 0) stringResource(R.string.stats_completed, t.completedSessions) else "")
        SettingRow(stringResource(R.string.stats_active_days), stringResource(R.string.step_of, t.activeDays, 7))
        if (t.memorizeRepetitions > 0) SettingRow(stringResource(R.string.stats_memorize_reps), "${t.memorizeRepetitions}")
    }

    // По дням.
    Text(stringResource(R.string.stats_by_day), style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayMetric.entries.forEach { m -> Pill(stringResource(m.title), metric == m, Modifier.weight(1f), horizontalPadding = 0.dp) { onMetric(m) } }
    }
    val values = s.days.map {
        when (metric) {
            DayMetric.ZIKR -> it.zikrCount
            DayMetric.RING -> it.ringTaps
            DayMetric.MEMORIZE -> it.memorizeRepetitions
        }
    }
    DayBars(values)

    // По заданиям.
    if (s.tasks.isNotEmpty()) {
        Text(stringResource(R.string.stats_by_task), style = MaterialTheme.typography.titleMedium)
        OutlineCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.tasks.forEach { r ->
                    StatRow(r.title, r.count, pluralStringResource(R.plurals.n_times, r.sessions, r.sessions) +
                        if (r.completed in 1 until r.sessions) stringResource(R.string.stats_to_end, r.completed) else "")
                }
            }
        }
    }

    // По зикрам.
    if (s.zikrs.isNotEmpty()) {
        Text(stringResource(R.string.stats_by_zikr), style = MaterialTheme.typography.titleMedium)
        OutlineCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.zikrs.forEach { r -> StatRow(r.title, r.count, null) }
            }
        }
    }

    // По заучиванию.
    if (s.memorize.isNotEmpty()) {
        Text(stringResource(R.string.stats_by_memorize), style = MaterialTheme.typography.titleMedium)
        OutlineCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.memorize.forEach { m ->
                    StatRow(
                        m.title, m.repetitions,
                        listOfNotNull(
                            m.reference,
                            pluralStringResource(R.plurals.n_sessions, m.sessions, m.sessions),
                            m.ayahs.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.n_ayahs, it, it) },
                        ).joinToString(" · "),
                    )
                }
            }
        }
    }
}

@Composable
private fun BigNumber(label: String, value: Int, change: String?, modifier: Modifier) {
    OutlineCard(modifier = modifier) {
        Text(grouped(value), style = MaterialTheme.typography.headlineMedium, color = Palette.Green, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        change?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted) }
    }
}

@Composable
private fun StatRow(title: String, count: Int, subtitle: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            ScrollingLine(title, MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(12.dp))
        Text(grouped(count), style = MaterialTheme.typography.titleMedium)
    }
}

/** Столбики по дням недели с подписью значения. */
@Composable
private fun DayBars(values: List<Int>) {
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1
    val today = LocalDate.now().dayOfWeek.value - 1
    OutlineCard {
        Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEachIndexed { i, v ->
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (v > 0) short(v) else "", style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1)
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.fillMaxWidth()
                                .fillMaxHeight((v.toFloat() / max).coerceAtLeast(if (v > 0) 0.03f else 0f))
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(if (v > 0) Palette.Green else Palette.Line),
                        )
                    }
                    Text(
                        stringArrayResource(R.array.weekdays_short)[i],
                        style = MaterialTheme.typography.labelMedium,
                        color = if (i == today) Palette.Green else Palette.Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

@Composable
private fun weekTitle(start: LocalDate, thisWeek: LocalDate): String {
    val loc = locale()
    val end = start.plusDays(6)
    val range = if (start.month == end.month) "${start.dayOfMonth}–${end.dayOfMonth} ${DateTimeFormatter.ofPattern("MMMM", loc).format(end)}"
    else "${DateTimeFormatter.ofPattern("d MMMM", loc).format(start)} – ${DateTimeFormatter.ofPattern("d MMMM", loc).format(end)}"
    return when (start) {
        thisWeek -> stringResource(R.string.this_week, range)
        thisWeek.minusWeeks(1) -> stringResource(R.string.last_week, range)
        else -> range
    }
}

/** «+12% к прошлой неделе»; null — сравнивать не с чем. */
@Composable
private fun change(now: Int, before: Int): String? {
    if (before == 0) return null
    val pct = Math.round((now - before) * 100.0 / before).toInt()
    return when {
        pct > 0 -> stringResource(R.string.change_up, pct)
        pct < 0 -> stringResource(R.string.change_down, pct)
        else -> stringResource(R.string.change_same)
    }
}

@Composable
private fun grouped(n: Int) = String.format(locale(), "%,d", n)

@Composable
private fun short(n: Int) = when {
    n >= 10_000 -> stringResource(R.string.thousands_short, "${n / 1000}")
    n >= 1_000 -> stringResource(R.string.thousands_short, String.format(locale(), "%.1f", n / 1000.0).removeSuffix(".0").removeSuffix(",0"))
    else -> "$n"
}
