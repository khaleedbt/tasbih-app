package app.tasbih.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.data.DEFAULT_TARGET
import app.tasbih.data.MAX_TARGET
import kotlinx.coroutines.launch

@Composable
fun ZikrListScreen(app: TasbihApp, nav: Navigator) {
    val zikrs by app.repository.zikrs.collectAsStateWithLifecycle(emptyList())
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Мои зикры", nav::back) {
            IconButton(onClick = { nav.go(Route.ZikrEdit(null)) }) { Icon(Icons.Rounded.Add, "Новый зикр", tint = Palette.Green) }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                DashedOption("Новый зикр", "Название, текст, транскрипция и цель", Icons.Rounded.Add) { nav.go(Route.ZikrEdit(null)) }
            }
            items(zikrs, key = { it.id }) { z ->
                OutlineCard(onClick = { nav.go(Route.ZikrEdit(z.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(z.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                z.text,
                                style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                            Text(
                                listOfNotNull(z.transliteration, "цель ${z.defaultTarget}").joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { app.sessions.startSingle(z); nav.go(Route.Session) }) {
                            IconTile(Icons.Rounded.PlayArrow, Palette.GreenSoft, Palette.Green, size = 44.dp)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZikrEditScreen(app: TasbihApp, nav: Navigator, id: String?) {
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var translit by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf(DEFAULT_TARGET.toString()) }
    var loaded by rememberSaveable { mutableStateOf(id == null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != null && !loaded) {
            app.repository.zikr(id)?.let {
                title = it.title; text = it.text; translit = it.transliteration.orEmpty(); target = it.defaultTarget.toString()
            }
            loaded = true
        }
    }

    val targetValue = target.toIntOrNull()
    val targetOk = targetValue != null && targetValue in 1..MAX_TARGET
    val canSave = title.isNotBlank() && text.isNotBlank() && targetOk

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(if (id == null) "Новый зикр" else "Зикр", nav::back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Field("Название", title, { title = it }, placeholder = "Например, Субханаллах")
            Field(
                "Текст", text, { text = it }, placeholder = "سُبْحَانَ ٱللَّٰهِ", minLines = 3,
                textStyle = TextStyle(fontSize = 26.sp, textDirection = TextDirection.Content, textAlign = TextAlign.Start, lineHeight = 40.sp),
            )
            Field("Транскрипция (необязательно)", translit, { translit = it }, placeholder = "Subhānallāh")
            Text("Сколько раз", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(33, 100, 300, 1000).forEach { n -> Pill("$n", target == "$n") { target = "$n" } }
            }
            Field(
                "Своё число", target, { v -> target = v.filter(Char::isDigit).take(6) },
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                error = if (target.isNotEmpty() && !targetOk) "От 1 до $MAX_TARGET" else null,
            )
            if (id != null) {
                TextButton(onClick = { confirmDelete = true }) { Text("Удалить зикр", color = Palette.Danger, style = MaterialTheme.typography.labelLarge) }
            }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryButton(
            "Сохранить", Modifier.fillMaxWidth().padding(24.dp), enabled = canSave && loaded,
        ) {
            scope.launch {
                app.repository.saveZikr(id, title, text, translit, targetValue ?: DEFAULT_TARGET)
                nav.back()
            }
        }
    }

    if (confirmDelete && id != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить «$title»?") },
            text = { Text("Зикр уберётся из всех последовательностей. Прошлые занятия в истории останутся.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { app.repository.deleteZikr(id); nav.back() }
                }) { Text("Удалить", color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String? = null,
    minLines: Int = 1,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    error: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = Palette.Muted.copy(alpha = 0.6f)) } },
        minLines = minLines,
        textStyle = textStyle,
        keyboardOptions = keyboard,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        shape = RoundedCornerShape(20.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Green,
            unfocusedBorderColor = Palette.Line,
            focusedContainerColor = Palette.Surface,
            unfocusedContainerColor = Palette.Surface,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
