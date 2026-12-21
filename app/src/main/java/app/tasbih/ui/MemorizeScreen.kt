@file:OptIn(ExperimentalLayoutApi::class)

package app.tasbih.ui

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
            ScreenHeader("Заучивание", nav::back)
            LazyColumn(
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 112.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (items.isEmpty()) {
                    item(key = "empty") {
                        Text("Пока ничего нет. Нажмите «+», чтобы выбрать суру и аяты.", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
                    }
                }
                items(items, key = { it.id }) { item ->
                    OutlineCard(onClick = { app.sessions.startMemorize(item); nav.go(Route.Session) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(item.reference, "×${item.repetitions}" + if (item.perAyah) " каждый аят" else "").joinToString(" · ") +
                                        if (item.completions > 0) " · пройдено ${item.completions} ${plural(item.completions, "раз", "раза", "раз")}" else "",
                                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                                )
                            }
                            IconButton(onClick = { deleting = item.id }) {
                                Icon(Icons.Rounded.DeleteOutline, "Удалить", tint = Palette.Muted)
                            }
                        }
                    }
                }
            }
        }
        AddFab("Новое заучивание") { nav.go(Route.MemorizeNew) }
    }

    deleting?.let { id ->
        val item = items.firstOrNull { it.id == id }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить?") },
            text = { Text("«${item?.label.orEmpty()}» уберётся из списка. Прошлые занятия в истории останутся.") },
            confirmButton = {
                TextButton(onClick = { deleting = null; scope.launch { app.memorize.delete(id) } }) {
                    Text("Удалить", color = Palette.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } },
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
        from == null || to == null -> "Укажите аяты"
        from !in 1..surah.ayahs || to !in 1..surah.ayahs -> "В суре ${surah.ayahs} ${plural(surah.ayahs, "аят", "аята", "аятов")}"
        from > to -> "«С» больше, чем «по»"
        else -> null
    }
    val repsValue = reps.toIntOrNull()
    val repsOk = repsValue != null && repsValue in 1..MAX_REPETITIONS
    val canStart = surah != null && rangeError == null && repsOk
    val ayahCount = if (from != null && to != null && to >= from) to - from + 1 else 0

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader("Новое заучивание", nav::back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp, top = 8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SurahButton(surah) { picking = true }
                if (surah != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Field("С аята", fromText, { v -> fromText = v.filter(Char::isDigit).take(3) },
                                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                        Column(Modifier.weight(1f)) {
                            Field("По аят", toText, { v -> toText = v.filter(Char::isDigit).take(3) },
                                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                    }
                    rangeError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Danger) }
                    if (ayahCount > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Каждый аят отдельно", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (perAyah) "аят $from ×$reps, затем аят ${from!! + 1} ×$reps…" else "весь отрывок ×$reps",
                                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                                )
                            }
                            androidx.compose.material3.Switch(checked = perAyah, onCheckedChange = { perAyah = it })
                        }
                    }
                }
                Text("Сколько повторений", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                // Все варианты в один ряд: делят ширину поровну.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10, 20, 25, 40, 100).forEach { n ->
                        Pill("$n", reps == "$n", Modifier.weight(1f), horizontalPadding = 0.dp) { reps = "$n" }
                    }
                }
                Field(
                    "Своё число", reps, { v -> reps = v.filter(Char::isDigit).take(5) },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                    error = if (reps.isNotEmpty() && !repsOk) "От 1 до $MAX_REPETITIONS" else null,
                )
                PrimaryButton("Начать · $reps → 0", Modifier.fillMaxWidth(), enabled = canStart) {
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
                Text("Сура", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                Text(
                    surah?.let { "${it.number}. ${it.name}" } ?: "Выбрать",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (surah == null) Palette.Green else Palette.Ink,
                )
            }
            surah?.let {
                Text("${it.ayahs} ${plural(it.ayahs, "аят", "аята", "аятов")}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
    }
}

/** Список 114 сур с поиском по номеру или названию. */
@Composable
private fun SurahPicker(onDismiss: () -> Unit, onPick: (Surah) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim().lowercase().replace("-", "").replace(" ", "")
    val list = if (q.isEmpty()) Quran.surahs else Quran.surahs.filter {
        it.number.toString() == q || it.name.lowercase().replace("-", "").replace(" ", "").contains(q)
    }
    PickerSheet("Сура", onDismiss) { _ ->
        Field("Номер или название", query, { query = it.take(30) })
        list.forEach { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(s) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${s.number}", style = MaterialTheme.typography.titleMedium, color = Palette.Muted, modifier = Modifier.width(44.dp))
                Text(s.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${s.ayahs}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
    }
}
