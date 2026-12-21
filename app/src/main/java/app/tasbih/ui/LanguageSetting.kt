package app.tasbih.ui

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.tasbih.R

/** Языки приложения: тег и название на самом языке (не переводится). Пустой тег — как в системе. */
private val LANGUAGES = listOf("ru" to "Русский", "en" to "English", "ar" to "العربية")

/** Язык приложения отдельно от системного — штатно с Android 13 (LocaleManager). */
object AppLanguage {
    val supported get() = Build.VERSION.SDK_INT >= 33

    fun current(context: Context): String =
        if (supported) context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags().substringBefore(',')
        else ""

    fun set(context: Context, tag: String) {
        if (!supported) return
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }
}

/** Строка «Язык» в настройках приложения. На Android до 13 язык берётся из системы — строки нет. */
@Composable
fun LanguageRow() {
    if (!AppLanguage.supported) return
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    val tag = remember(choosing) { AppLanguage.current(context) }
    SettingRow(
        stringResource(R.string.language),
        LANGUAGES.firstOrNull { tag.startsWith(it.first) }?.second ?: stringResource(R.string.language_system),
        onClick = { choosing = true },
    )
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    (listOf("" to stringResource(R.string.language_system)) + LANGUAGES).forEach { (t, name) ->
                        val selected = if (t.isEmpty()) tag.isEmpty() else tag.startsWith(t)
                        Row(
                            Modifier.fillMaxWidth().clickable { choosing = false; AppLanguage.set(context, t) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Palette.Green))
                            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
            containerColor = Palette.Surface,
        )
    }
}
