package app.tasbih.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.R
import app.tasbih.update.AppUpdater
import app.tasbih.update.UpdateState

/** Плашка «Новая версия» на главном экране. Во время занятия не показывается: установка закрывает приложение. */
@Composable
fun UpdateBanner(updater: AppUpdater, busy: Boolean) {
    val state by updater.state.collectAsStateWithLifecycle()
    if (busy) return
    val release = when (val s = state) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Ready -> s.release
        is UpdateState.Installing -> s.release
        is UpdateState.Failed -> s.release ?: return
        else -> return
    }
    OutlineCard(selected = true) {
        Text(stringResource(R.string.upd_available, release.versionName), style = MaterialTheme.typography.titleMedium)
        if (release.notes.isNotBlank()) {
            Text(
                release.notes, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        (state as? UpdateState.Failed)?.let {
            Text(stringResource(R.string.upd_failed, it.message), style = MaterialTheme.typography.bodySmall, color = Palette.Danger)
        }
        UpdateButton(updater, state, Modifier.fillMaxWidth().padding(top = 8.dp))
        Text(stringResource(R.string.upd_hint), style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
    }
}

@Composable
private fun UpdateButton(updater: AppUpdater, state: UpdateState, modifier: Modifier) {
    when (state) {
        is UpdateState.Downloading -> PrimaryButton(
            stringResource(R.string.upd_downloading, (state.done * 100 / state.release.size.coerceAtLeast(1)).toInt()),
            modifier, enabled = false,
        ) {}
        is UpdateState.Installing -> PrimaryButton(stringResource(R.string.upd_installing), modifier, enabled = false) {}
        is UpdateState.Failed -> PrimaryButton(stringResource(R.string.upd_retry), modifier) { updater.update() }
        else -> PrimaryButton(stringResource(R.string.upd_install), modifier) { updater.update() }
    }
}

/** Версия приложения и «Проверить обновления» — на экране аккаунта. */
@Composable
fun UpdateSection(updater: AppUpdater) {
    val state by updater.state.collectAsStateWithLifecycle()
    SettingRow(
        stringResource(R.string.upd_version),
        when (val s = state) {
            UpdateState.Checking -> stringResource(R.string.upd_checking)
            is UpdateState.Failed -> if (s.release == null) stringResource(R.string.upd_failed, s.message) else updater.installedName
            else -> updater.installedName
        },
    )
    when (val s = state) {
        UpdateState.None, UpdateState.Checking -> SecondaryButton(stringResource(R.string.upd_check), Modifier.fillMaxWidth()) {
            updater.check(manual = true)
        }
        is UpdateState.Failed -> if (s.release == null) SecondaryButton(stringResource(R.string.upd_check), Modifier.fillMaxWidth()) {
            updater.check(manual = true)
        } else UpdateButton(updater, s, Modifier.fillMaxWidth())
        else -> UpdateButton(updater, s, Modifier.fillMaxWidth())
    }
}
