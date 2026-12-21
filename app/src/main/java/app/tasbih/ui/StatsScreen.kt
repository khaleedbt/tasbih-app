package app.tasbih.ui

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

private enum class DayMetric(val title: String) { ZIKR("Зикры"), RING("Кольцо"), MEMORIZE("Заучивание") }

/** Недельная статистика: итоги, по дням, по заданиям, по зикрам, по заучиванию. Считает сервер. */
@Composable
fun StatsScreen(app: TasbihApp, nav: Navigator) {
    val account by app.cloud.account.collectAsStateWithLifecycle()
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
            error = "Непонятный ответ сервера"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Статистика", nav::back)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { weekStart = week.minusWeeks(1).toString(); stats = null }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Прошлая неделя", tint = Palette.Green)
            }
            Text(
                weekTitle(week, thisWeek),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { weekStart = week.plusWeeks(1).toString(); stats = null }, enabled = week < thisWeek) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Следующая неделя",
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
                        "Статистику считает сервер по вашим зикрам, заучиванию и нажатиям на кольце. " +
                            "Для этого нужен аккаунт — можно без регистрации.",
                        style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
                    )
                    error?.let { Text(it, color = Palette.Danger) }
                    PrimaryButton("Начать без регистрации", Modifier.fillMaxWidth(), enabled = !loading) {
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
                    Text(error ?: "Нет данных", color = if (error != null) Palette.Danger else Palette.Muted)
                    SecondaryButton("Повторить", Modifier.fillMaxWidth()) { reload++ }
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
        Text("За эту неделю занятий не было.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
        return
    }

    // Итоги.
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigNumber("зикров", t.zikrCount, change(t.zikrCount, s.previous.zikrCount), Modifier.weight(1f))
        BigNumber("на кольце", t.ringTaps, change(t.ringTaps, s.previous.ringTaps), Modifier.weight(1f))
    }
    OutlineCard {
        SettingRow("Занятий", "${t.sessions}" + if (t.completedSessions > 0) " · завершено ${t.completedSessions}" else "")
        SettingRow("Активных дней", "${t.activeDays} из 7")
        if (t.memorizeRepetitions > 0) SettingRow("Повторений заучивания", "${t.memorizeRepetitions}")
    }

    // По дням.
    Text("По дням", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayMetric.entries.forEach { m -> Pill(m.title, metric == m, Modifier.weight(1f), horizontalPadding = 0.dp) { onMetric(m) } }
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
        Text("По заданиям", style = MaterialTheme.typography.titleMedium)
        OutlineCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.tasks.forEach { r ->
                    StatRow(r.title, r.count, "${r.sessions} ${plural(r.sessions, "раз", "раза", "раз")}" +
                        if (r.completed in 1 until r.sessions) " · до конца ${r.completed}" else "")
                }
            }
        }
    }

    // По зикрам.
    if (s.zikrs.isNotEmpty()) {
        Text("По зикрам", style = MaterialTheme.typography.titleMedium)
        OutlineCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.zikrs.forEach { r -> StatRow(r.title, r.count, null) }
            }
        }
    }

    // По заучиванию.
    if (s.memorize.isNotEmpty()) {
        Text("По заучиванию", style = MaterialTheme.typography.titleMedium)
        OutlineCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.memorize.forEach { m ->
                    StatRow(
                        m.title, m.repetitions,
                        listOfNotNull(
                            m.reference,
                            "${m.sessions} ${plural(m.sessions, "занятие", "занятия", "занятий")}",
                            m.ayahs.takeIf { it > 0 }?.let { "$it ${plural(it, "аят", "аята", "аятов")}" },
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
                        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")[i],
                        style = MaterialTheme.typography.labelMedium,
                        color = if (i == today) Palette.Green else Palette.Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

private val RU = Locale.forLanguageTag("ru")

private fun weekTitle(start: LocalDate, thisWeek: LocalDate): String {
    val end = start.plusDays(6)
    val range = if (start.month == end.month) "${start.dayOfMonth}–${end.dayOfMonth} ${DateTimeFormatter.ofPattern("MMMM", RU).format(end)}"
    else "${DateTimeFormatter.ofPattern("d MMMM", RU).format(start)} – ${DateTimeFormatter.ofPattern("d MMMM", RU).format(end)}"
    return when (start) {
        thisWeek -> "Эта неделя · $range"
        thisWeek.minusWeeks(1) -> "Прошлая неделя · $range"
        else -> range
    }
}

/** «+12% к прошлой неделе»; null — сравнивать не с чем. */
private fun change(now: Int, before: Int): String? {
    if (before == 0) return null
    val pct = Math.round((now - before) * 100.0 / before).toInt()
    return when {
        pct > 0 -> "+$pct% к прошлой"
        pct < 0 -> "$pct% к прошлой"
        else -> "как на прошлой"
    }
}

private fun grouped(n: Int) = String.format(RU, "%,d", n).replace(',', ' ').replace(' ', ' ')

private fun short(n: Int) = when {
    n >= 10_000 -> "${n / 1000}к"
    n >= 1_000 -> String.format(RU, "%.1fк", n / 1000.0).replace(".0к", "к")
    else -> "$n"
}
