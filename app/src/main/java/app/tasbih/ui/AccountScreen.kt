package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.res.stringResource
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalResources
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

/** Аккаунт на сервере: вход (в том числе без регистрации), синхронизация, добавление по ссылке. */
@Composable
fun AccountScreen(app: TasbihApp, nav: Navigator) {
    val account by app.cloud.account.collectAsStateWithLifecycle()
    val syncing by app.cloud.syncing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val res = LocalResources.current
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
        ScreenHeader(stringResource(R.string.account), nav::back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!account.loggedIn) {
                var username by rememberSaveable { mutableStateOf("") }
                var password by rememberSaveable { mutableStateOf("") }
                Text(
                    stringResource(R.string.acc_intro),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                )
                account.lastError?.let { Text(it, color = Palette.Danger) }
                PrimaryButton(stringResource(R.string.start_without_signup), Modifier.fillMaxWidth(), enabled = !busy) {
                    run { app.cloud.loginGuest() }
                }
                Text(
                    stringResource(R.string.acc_guest_hint),
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                )

                Text(stringResource(R.string.acc_have_account), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                Field(stringResource(R.string.acc_name), username, { username = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                PasswordField(stringResource(R.string.acc_password), password) { password = it }
                error?.let { Text(it, color = Palette.Danger) }
                val ready = !busy && username.length >= 3 && password.length >= 8
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton(stringResource(R.string.acc_create), Modifier.weight(1f)) {
                        if (ready) run { app.cloud.login(username, password, register = true) }
                    }
                    SecondaryButton(stringResource(R.string.acc_login), Modifier.weight(1f)) {
                        if (ready) run { app.cloud.login(username, password, register = false) }
                    }
                }
                Text(stringResource(R.string.acc_rules),
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            } else {
                SettingRow(stringResource(R.string.account), if (account.guest) stringResource(R.string.acc_guest) else account.username)
                SettingRow(
                    stringResource(R.string.acc_sync),
                    when {
                        syncing -> stringResource(R.string.acc_sync_running)
                        account.lastError != null -> account.lastError
                        else -> account.lastSyncAt?.let { syncedText(it) } ?: stringResource(R.string.acc_sync_never)
                    },
                )
                PrimaryButton(stringResource(R.string.acc_sync_now), Modifier.fillMaxWidth(), enabled = !syncing && !busy) {
                    run { app.cloud.syncNow("вручную") }
                }

                if (account.guest) {
                    var username by rememberSaveable { mutableStateOf("") }
                    var password by rememberSaveable { mutableStateOf("") }
                    Text(stringResource(R.string.acc_claim_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        stringResource(R.string.acc_claim_hint),
                        style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                    )
                    Field(stringResource(R.string.acc_name), username, { username = it.trim() }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                    PasswordField(stringResource(R.string.acc_password), password) { password = it }
                    SecondaryButton(stringResource(R.string.save), Modifier.fillMaxWidth()) {
                        if (username.length >= 3 && password.length >= 8) run {
                            app.cloud.claim(username, password)
                            password = ""
                            Toast.makeText(context, R.string.acc_claim_done, Toast.LENGTH_SHORT).show()
                        } else error = res.getString(R.string.acc_claim_invalid)
                    }
                }

                error?.let { Text(it, color = Palette.Danger) }

                SecondaryButton(stringResource(R.string.acc_logout), Modifier.fillMaxWidth().padding(top = 12.dp), color = Palette.Danger) {
                    if (account.guest) confirmLogout = true else run { app.cloud.logout() }
                }
                Text(stringResource(R.string.acc_logout_hint), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
            Spacer(Modifier.height(12.dp))
            UpdateSection(app.updater)
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(stringResource(R.string.acc_logout_q)) },
            text = { Text(stringResource(R.string.acc_logout_guest_warn)) },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; run { app.cloud.logout() } }) { Text(stringResource(R.string.acc_logout), color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.cancel)) } },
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

@Composable
private fun syncedText(ms: Long): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
    val today = day.format(Date()) == day.format(Date(ms))
    return if (today) stringResource(R.string.today_at, SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms)))
    else SimpleDateFormat("dd.MM.yy HH:mm", Locale.ROOT).format(Date(ms))
}
