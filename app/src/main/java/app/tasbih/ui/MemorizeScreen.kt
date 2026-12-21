@file:OptIn(ExperimentalLayoutApi::class)

package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.memorize.DEFAULT_REPETITIONS
import app.tasbih.memorize.MAX_REPETITIONS
import app.tasbih.memorize.MemorizeItem
import app.tasbih.memorize.Quran
import app.tasbih.memorize.Surah
import kotlinx.coroutines.launch

/** Заучивание Корана: подпись, число повторений, обратный отсчёт на экране занятия. */
@Composable
fun MemorizeScreen(app: TasbihApp, nav: Navigator) {
    val items by app.memorize.items.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.home_memorize), nav::back)
            LazyColumn(
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 112.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (items.isEmpty()) {
                    item(key = "empty") {
                        Text(stringResource(R.string.mem_empty), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                    }
                }
                items(items, key = { it.id }) { item ->
                    OutlineCard(onClick = { app.sessions.startMemorize(item); nav.go(Route.Session) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.displayLabel(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(item.reference, "×${item.repetitions}" + if (item.perAyah) stringResource(R.string.mem_each_ayah_suffix) else "").joinToString(" · ") +
                                        if (item.completions > 0) stringResource(R.string.mem_done_times, pluralStringResource(R.plurals.n_times, item.completions, item.completions)) else "",
                                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                                )
                            }
                            IconButton(onClick = { deleting = item.id }) {
                                Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete), tint = Palette.Muted)
                            }
                        }
                    }
                }
            }
        }
        AddFab(stringResource(R.string.mem_new)) { nav.go(Route.MemorizeNew) }
    }

    deleting?.let { id ->
        val item = items.firstOrNull { it.id == id }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_q)) },
            text = { Text(stringResource(R.string.mem_delete_hint, item?.displayLabel().orEmpty())) },
            confirmButton = {
                TextButton(onClick = { deleting = null; scope.launch { app.memorize.delete(id) } }) {
                    Text(stringResource(R.string.delete), color = Palette.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Новое заучивание: сура, аяты, повторения — и сразу начать. */
@Composable
fun MemorizeNewScreen(app: TasbihApp, nav: Navigator) {
    val scope = rememberCoroutineScope()
    var surahNo by rememberSaveable { mutableStateOf<Int?>(null) }
    var fromText by rememberSaveable { mutableStateOf("") }
    var toText by rememberSaveable { mutableStateOf("") }
    var perAyah by rememberSaveable { mutableStateOf(true) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var reps by rememberSaveable { mutableStateOf(DEFAULT_REPETITIONS.toString()) }

    val surah = surahNo?.let(Quran::surah)
    val from = fromText.toIntOrNull()
    val to = toText.toIntOrNull()
    val rangeError = when {
        surah == null -> null
        from == null || to == null -> stringResource(R.string.mem_enter_ayahs)
        from !in 1..surah.ayahs || to !in 1..surah.ayahs -> stringResource(R.string.mem_surah_has, pluralStringResource(R.plurals.n_ayahs, surah.ayahs, surah.ayahs))
        from > to -> stringResource(R.string.mem_from_gt_to)
        else -> null
    }
    val repsValue = reps.toIntOrNull()
    val repsOk = repsValue != null && repsValue in 1..MAX_REPETITIONS
    val canStart = surah != null && rangeError == null && repsOk
    val ayahCount = if (from != null && to != null && to >= from) to - from + 1 else 0

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(stringResource(R.string.mem_new), nav::back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp, top = 8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SurahButton(surah) { picking = true }
                if (surah != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Field(stringResource(R.string.mem_from_ayah), fromText, { v -> fromText = v.filter(Char::isDigit).take(3) },
                                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                        Column(Modifier.weight(1f)) {
                            Field(stringResource(R.string.mem_to_ayah), toText, { v -> toText = v.filter(Char::isDigit).take(3) },
                                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                    }
                    rangeError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Danger) }
                    if (ayahCount > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.mem_each_ayah), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (perAyah) stringResource(R.string.mem_per_ayah_hint, from!!, reps, from + 1) else stringResource(R.string.mem_whole_hint, reps),
                                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                                )
                            }
                            androidx.compose.material3.Switch(checked = perAyah, onCheckedChange = { perAyah = it })
                        }
                    }
                }
                Text(stringResource(R.string.mem_how_many), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                // Все варианты в один ряд: делят ширину поровну.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10, 20, 25, 40, 100).forEach { n ->
                        Pill("$n", reps == "$n", Modifier.weight(1f), horizontalPadding = 0.dp) { reps = "$n" }
                    }
                }
                Field(
                    stringResource(R.string.mem_own_number), reps, { v -> reps = v.filter(Char::isDigit).take(5) },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                    error = if (reps.isNotEmpty() && !repsOk) stringResource(R.string.range_1_to, MAX_REPETITIONS) else null,
                )
                PrimaryButton(stringResource(R.string.mem_start, reps), Modifier.fillMaxWidth(), enabled = canStart) {
                    scope.launch {
                        val item = app.memorize.save(
                            null, surah!!.number, from!!, to!!, repsValue ?: DEFAULT_REPETITIONS, perAyah && ayahCount > 1,
                        )
                        app.sessions.startMemorize(item)
                        // «Назад» с занятия — к списку, а не к этой форме.
                        nav.back()
                        nav.go(Route.Session)
                    }
                }
            }
        }
    }

    if (picking) {
        SurahPicker(onDismiss = { picking = false }) { s ->
            picking = false
            surahNo = s.number
            fromText = "1"
            toText = (if (s.ayahs <= 10) s.ayahs else 5).toString()
        }
    }

}

@Composable
private fun SurahButton(surah: Surah?, onClick: () -> Unit) {
    OutlineCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.surah), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                Text(
                    surah?.let { "${it.number}. ${surahName(it.number, it.name)}" } ?: stringResource(R.string.choose),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (surah == null) Palette.Green else Palette.Ink,
                )
            }
            surah?.let {
                Text(pluralStringResource(R.plurals.n_ayahs, it.ayahs, it.ayahs), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
    }
}

/** Для поиска: без регистра, дефисов, пробелов, апострофов и арабских огласовок; «ال» в начале не обязательно. */
private fun searchKey(s: String): String =
    s.lowercase().replace(Regex("[\\s\\-'ʼ‘’`\\u064B-\\u0652\\u0670]"), "").removePrefix("ال")

/** Список 114 сур с поиском по номеру или названию на любом из языков. */
@Composable
private fun SurahPicker(onDismiss: () -> Unit, onPick: (Surah) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = searchKey(query)
    val list = if (q.isEmpty()) Quran.surahs else Quran.surahs.filter { s ->
        s.number.toString() == q || Quran.names(s.number).any { searchKey(it).contains(q) }
    }
    PickerSheet(stringResource(R.string.surah), onDismiss) { _ ->
        Field(stringResource(R.string.surah_search), query, { query = it.take(30) })
        list.forEach { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(s) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${s.number}", style = MaterialTheme.typography.titleMedium, color = Palette.Muted, modifier = Modifier.width(44.dp))
                Text(surahName(s.number, s.name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${s.ayahs}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
    }
}
