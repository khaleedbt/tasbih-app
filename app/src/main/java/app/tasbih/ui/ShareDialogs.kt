package app.tasbih.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tasbih.TasbihApp
import app.tasbih.cloud.CloudException
import app.tasbih.cloud.SharedKind
import app.tasbih.cloud.SharedPreview
import kotlinx.coroutines.launch

/** «Поделиться»: код из 7 знаков, кнопки «Скопировать» и «Отправить». */
@Composable
fun ShareCodeDialog(app: TasbihApp, kind: SharedKind, id: String, name: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        try { code = app.cloud.shareCode(kind, id) } catch (e: CloudException) { error = e.message }
    }
    val what = if (kind == SharedKind.SEQUENCE) "поминание" else "зикр"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Поделиться") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Код на $what «$name»:", style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.fillMaxWidth().heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
                    when {
                        code != null -> Text(
                            SharedPreview.pretty(code!!),
                            style = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 4.sp),
                            color = Palette.Green,
                        )
                        error != null -> Text(error!!, color = Palette.Danger, textAlign = TextAlign.Center)
                        else -> CircularProgressIndicator(color = Palette.Green)
                    }
                }
                Text(
                    "Друг открывает Tasbih → «Поминания» или «Мои зикры» → «Ввести код».",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                )
                code?.let { c ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SecondaryButton("Скопировать", Modifier.weight(1f)) { copy(context, c) }
                        PrimaryButton("Отправить", Modifier.weight(1f)) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(
                                Intent.EXTRA_TEXT,
                                "$what «$name» в Tasbih. Код: ${SharedPreview.pretty(c)}".replaceFirstChar { it.uppercase() },
                            )
                            context.startActivity(Intent.createChooser(send, "Отправить код"))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
    )
}

private fun copy(context: Context, code: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Код Tasbih", code))
    Toast.makeText(context, "Код скопирован", Toast.LENGTH_SHORT).show()
}

/** «Ввести код»: найти, показать, что это, и добавить. После добавления открывается добавленное. */
@Composable
fun EnterCodeDialog(app: TasbihApp, nav: Navigator, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<SharedPreview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun find() {
        if (busy || !SharedPreview.isComplete(input)) return
        busy = true; error = null
        scope.launch {
            try { preview = app.cloud.preview(input) } catch (e: CloudException) { error = e.message } finally { busy = false }
        }
    }

    // Код вставили целиком — сразу искать.
    LaunchedEffect(input) { if (preview == null && SharedPreview.isComplete(input)) find() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(preview?.let { if (it.kind == SharedKind.SEQUENCE) "Поминание" else "Зикр" } ?: "Ввести код") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val p = preview
                if (p == null) {
                    Field(
                        "Код из 7 знаков", input,
                        { v -> input = v.take(12); error = null },
                        placeholder = "K7M QX4P",
                        textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
                        keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                        error = error,
                    )
                    if (busy) CircularProgressIndicator(color = Palette.Green, modifier = Modifier.align(Alignment.CenterHorizontally))
                } else {
                    Text(p.title, style = MaterialTheme.typography.titleLarge)
                    if (!p.author.startsWith("guest-")) {
                        Text("от ${p.author}", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                    }
                    if (p.kind == SharedKind.SEQUENCE) {
                        Text("${p.items.size} ${plural(p.items.size, "зикр", "зикра", "зикров")}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                    }
                    p.items.forEachIndexed { i, item ->
                        OutlineCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (p.items.size > 1) Text("${i + 1}", color = Palette.Green, modifier = Modifier.padding(end = 12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.text, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content))
                                    item.transliteration?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted) }
                                }
                                Text("×${item.target}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    error?.let { Text(it, color = Palette.Danger) }
                }
            }
        },
        confirmButton = {
            val p = preview
            if (p == null) {
                TextButton(onClick = ::find, enabled = !busy && SharedPreview.isComplete(input)) { Text("Найти") }
            } else {
                TextButton(enabled = !busy, onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            val (kind, id) = app.cloud.importCode(input)
                            onDismiss()
                            nav.go(if (kind == SharedKind.SEQUENCE) Route.SequenceEdit(id) else Route.ZikrEdit(id))
                        } catch (e: CloudException) {
                            error = e.message
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Добавить") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** Кнопка в шапке списка: «Ввести код». */
@Composable
fun EnterCodeButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text("Ввести код", color = Palette.Green, style = MaterialTheme.typography.titleMedium) }
}
