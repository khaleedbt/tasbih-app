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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.tasbih.BuildConfig
import app.tasbih.TasbihApp
import app.tasbih.cloud.CloudException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Аккаунт на сервере: вход (в том числе без регистрации), синхронизация, добавление по ссылке. */
@Composable
fun AccountScreen(app: TasbihApp, nav: Navigator) {
    val account by app.cloud.account.collectAsStateWithLifecycle()
    val syncing by app.cloud.syncing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }

    fun run(block: suspend () -> Unit) {
        if (busy) return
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
                var server by rememberSaveable(account.server) { mutableStateOf(account.server.ifEmpty { BuildConfig.DEFAULT_SERVER }) }
                var username by rememberSaveable { mutableStateOf("") }
                var password by rememberSaveable { mutableStateOf("") }
                val serverOk = server.length > 8
                Text(
                    "Зикры, поминания, заучивание, история и настройки кольца будут храниться на сервере. " +
                        "Место для намазов остаётся только на телефоне.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                account.lastError?.let { Text(it, color = Palette.Danger) }
                Field("Сервер", server, { server = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                PrimaryButton("Начать без регистрации", Modifier.fillMaxWidth(), enabled = !busy && serverOk) {
                    run { app.cloud.loginGuest(server) }
                }
                Text(
                    "Аккаунт создастся сам. Имя и пароль можно задать позже — тогда в него можно войти с другого телефона.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                )

                Text("Есть аккаунт", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                Field("Имя", username, { username = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                PasswordField("Пароль", password) { password = it }
                error?.let { Text(it, color = Palette.Danger) }
                val ready = !busy && serverOk && username.length >= 3 && password.length >= 8
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton("Создать", Modifier.weight(1f)) {
                        if (ready) run { app.cloud.login(server, username, password, register = true) }
                    }
                    SecondaryButton("Войти", Modifier.weight(1f)) {
                        if (ready) run { app.cloud.login(server, username, password, register = false) }
                    }
                }
                Text("Имя: латиница, цифры, _ . - (от 3 символов). Пароль — от 8 символов.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            } else {
                SettingRow("Аккаунт", if (account.guest) "без регистрации" else account.username)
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

                if (account.guest) {
                    var username by rememberSaveable { mutableStateOf("") }
                    var password by rememberSaveable { mutableStateOf("") }
                    Text("Задать имя и пароль", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Чтобы войти с другого телефона и не потерять данные, если приложение удалить.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                    )
                    Field("Имя", username, { username = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                    PasswordField("Пароль", password) { password = it }
                    SecondaryButton("Сохранить", Modifier.fillMaxWidth()) {
                        if (username.length >= 3 && password.length >= 8) run {
                            app.cloud.claim(username, password)
                            password = ""
                            Toast.makeText(context, "Теперь можно входить по имени и паролю", Toast.LENGTH_SHORT).show()
                        } else error = "Имя от 3 символов, пароль от 8"
                    }
                }

                Text("Добавить по ссылке", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                var link by rememberSaveable { mutableStateOf("") }
                Field("Ссылка", link, { link = it.trim() }, placeholder = "…/shares/…",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                SecondaryButton("Добавить", Modifier.fillMaxWidth()) {
                    if (link.isNotBlank()) run {
                        val kind = app.cloud.importLink(link)
                        link = ""
                        Toast.makeText(context, if (kind == "sequence") "Поминание добавлено" else "Дуа добавлено", Toast.LENGTH_SHORT).show()
                    }
                }
                error?.let { Text(it, color = Palette.Danger) }

                SecondaryButton("Выйти", Modifier.fillMaxWidth().padding(top = 12.dp), color = Palette.Danger) {
                    if (account.guest) confirmLogout = true else run { app.cloud.logout() }
                }
                Text("После выхода всё остаётся на телефоне.", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Выйти из аккаунта?") },
            text = { Text("У аккаунта нет имени и пароля — войти в него снова не получится. На телефоне всё останется.") },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; run { app.cloud.logout() } }) { Text("Выйти", color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true, shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun syncedText(ms: Long): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
    val today = day.format(Date()) == day.format(Date(ms))
    return if (today) "сегодня " + SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms))
    else SimpleDateFormat("dd.MM.yy HH:mm", Locale.ROOT).format(Date(ms))
}
