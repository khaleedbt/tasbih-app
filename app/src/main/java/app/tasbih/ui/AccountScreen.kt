package app.tasbih.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.cloud.CloudException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Аккаунт на сервере: вход, синхронизация, добавление по ссылке. */
@Composable
fun AccountScreen(app: TasbihApp, nav: Navigator) {
    val account by app.cloud.account.collectAsStateWithLifecycle()
    val syncing by app.cloud.syncing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try { block() } catch (e: CloudException) { error = e.message } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader("Аккаунт", nav::back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!account.loggedIn) {
                var server by rememberSaveable(account.server) { mutableStateOf(account.server.ifEmpty { "https://" }) }
                var username by rememberSaveable { mutableStateOf(account.username.orEmpty()) }
                var password by rememberSaveable { mutableStateOf("") }
                Text(
                    "Зикры, поминания, заучивание, история и настройки кольца будут храниться в аккаунте. " +
                        "Место для намазов остаётся только на телефоне.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                account.lastError?.let { Text(it, color = Palette.Danger) }
                Field("Сервер", server, { server = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Field("Имя", username, { username = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                androidx.compose.material3.OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text("Пароль") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = Palette.Danger) }
                val ready = !busy && server.length > 8 && username.length >= 3 && password.length >= 8
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton("Создать", Modifier.weight(1f)) {
                        if (ready) run { app.cloud.login(server, username, password, register = true) }
                    }
                    PrimaryButton("Войти", Modifier.weight(1f), enabled = ready) {
                        run { app.cloud.login(server, username, password, register = false) }
                    }
                }
                Text("Имя: латиница, цифры, _ . - (от 3 символов). Пароль — от 8 символов.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            } else {
                SettingRow("Вы вошли как", account.username)
                SettingRow("Сервер", account.server.removePrefix("https://").removePrefix("http://"))
                SettingRow(
                    "Синхронизация",
                    when {
                        syncing -> "идёт…"
                        account.lastError != null -> account.lastError
                        else -> account.lastSyncAt?.let(::syncedText) ?: "ещё не было"
                    },
                )
                PrimaryButton("Синхронизировать", Modifier.fillMaxWidth(), enabled = !syncing && !busy) {
                    run { app.cloud.syncNow("вручную") }
                }

                Text("Добавить по ссылке", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                var link by rememberSaveable { mutableStateOf("") }
                Field("Ссылка", link, { link = it.trim() }, placeholder = "…/shares/…",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                SecondaryButton("Добавить", Modifier.fillMaxWidth()) {
                    if (link.isNotBlank() && !busy) run {
                        val kind = app.cloud.importLink(link)
                        link = ""
                        Toast.makeText(context, if (kind == "sequence") "Поминание добавлено" else "Дуа добавлено", Toast.LENGTH_SHORT).show()
                    }
                }
                error?.let { Text(it, color = Palette.Danger) }

                SecondaryButton("Выйти", Modifier.fillMaxWidth().padding(top = 12.dp), color = Palette.Danger) {
                    run { app.cloud.logout() }
                }
                Text("После выхода всё остаётся на телефоне.", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
    }
}

private fun syncedText(ms: Long): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
    val today = day.format(Date()) == day.format(Date(ms))
    return if (today) "сегодня " + SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms))
    else SimpleDateFormat("dd.MM.yy HH:mm", Locale.ROOT).format(Date(ms))
}
