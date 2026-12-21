@file:OptIn(ExperimentalMaterial3Api::class)

package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.tasbih.cloud.SharedKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.FloatingActionButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.TasbihApp
import app.tasbih.data.MAX_TARGET
import app.tasbih.data.Zikr
import kotlinx.coroutines.launch

@Composable
fun SequenceListScreen(app: TasbihApp, nav: Navigator) {
    val sequences by app.repository.sequences.collectAsStateWithLifecycle(emptyList())
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        var entering by remember { mutableStateOf(false) }
        ScreenHeader(stringResource(R.string.home_sequences), nav::back, action = { EnterCodeButton { entering = true } })
        if (entering) EnterCodeDialog(app, nav) { entering = false }
        LazyColumn(
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 112.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (sequences.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.seq_empty_list),
                        style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
                    )
                }
            }
            items(sequences, key = { it.id }) { s ->
                OutlineCard(onClick = { nav.go(Route.SequenceEdit(s.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (s.steps.isEmpty()) stringResource(R.string.empty) else stringResource(R.string.seq_summary, pluralStringResource(R.plurals.n_zikrs, s.steps.size, s.steps.size), pluralStringResource(R.plurals.n_repetitions, s.total, s.total)),
                                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (s.steps.isNotEmpty()) {
                            IconButton(onClick = { app.sessions.startSequence(s); nav.go(Route.Session) }) {
                                IconTile(Icons.Rounded.PlayArrow, Palette.GreenSoft, Palette.Green, size = 44.dp)
                            }
                        }
                    }
                }
            }
        }
    }
        AddFab(stringResource(R.string.seq_new)) { nav.go(Route.SequenceEdit(null)) }
    }
}

/** Шаг в редакторе: зикр и своё число (пустая строка — число зикра по умолчанию). */
private data class DraftStep(val zikrId: String, val target: String)

@Composable
fun SequenceEditScreen(app: TasbihApp, nav: Navigator, id: String?) {
    val scope = rememberCoroutineScope()
    val zikrs by app.repository.zikrs.collectAsStateWithLifecycle(emptyList())
    val byId = remember(zikrs) { zikrs.associateBy { it.id } }

    var name by rememberSaveable { mutableStateOf("") }
    // Шаги храним как строки "zikrId|target", чтобы пережить поворот экрана.
    val saved = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { it.toMutableStateList() },
    )) { mutableStateListOf<String>() }
    val steps = saved.map { s -> s.split('|', limit = 2).let { DraftStep(it[0], it.getOrElse(1) { "" }) } }
    fun setSteps(list: List<DraftStep>) {
        saved.clear(); saved.addAll(list.map { "${it.zikrId}|${it.target}" })
    }

    var loaded by rememberSaveable { mutableStateOf(id == null) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != null && !loaded) {
            app.repository.sequence(id)?.let { s ->
                name = s.name
                setSteps(s.steps.map { DraftStep(it.zikr.id, it.targetOverride?.toString().orEmpty()) })
            }
            loaded = true
        }
    }

    val visible = steps.filter { byId.containsKey(it.zikrId) }
    val stepsOk = visible.isNotEmpty() && visible.all { it.target.isEmpty() || it.target.toIntOrNull()?.let { n -> n in 1..MAX_TARGET } == true }
    val total = visible.sumOf { it.target.toIntOrNull() ?: byId[it.zikrId]?.defaultTarget ?: 0 }

    Column(Modifier.fillMaxSize().imePadding()) {
        var sharing by remember { mutableStateOf(false) }
        ScreenHeader(
            stringResource(if (id == null) R.string.seq_new else R.string.sequence), nav::back,
            action = if (id != null) ({
                IconButton(onClick = { sharing = true }) { Icon(Icons.Rounded.Share, stringResource(R.string.share), tint = Palette.Ink) }
            }) else null,
        )
        if (sharing && id != null) {
            ShareCodeDialog(app, SharedKind.SEQUENCE, id, name) { sharing = false }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Field(stringResource(R.string.title), name, { name = it }, placeholder = stringResource(R.string.seq_name_hint)) }
            item {
                Text(
                    if (visible.isEmpty()) stringResource(R.string.seq_add_zikrs) else pluralStringResource(R.plurals.n_steps, visible.size, visible.size) + stringResource(R.string.seq_total, total),
                    style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.padding(top = 8.dp),
                )
            }
            itemsIndexed(steps) { index, step ->
                val zikr = byId[step.zikrId] ?: return@itemsIndexed
                StepRow(
                    number = index + 1,
                    zikr = zikr,
                    target = step.target,
                    onTarget = { v -> setSteps(steps.toMutableList().also { it[index] = step.copy(target = v.filter(Char::isDigit).take(6)) }) },
                    canUp = index > 0,
                    canDown = index < steps.lastIndex,
                    onUp = { setSteps(steps.toMutableList().also { java.util.Collections.swap(it, index, index - 1) }) },
                    onDown = { setSteps(steps.toMutableList().also { java.util.Collections.swap(it, index, index + 1) }) },
                    onRemove = { setSteps(steps.toMutableList().also { it.removeAt(index) }) },
                )
            }
            item {
                DashedOption(stringResource(R.string.seq_add_zikr), null, Icons.Rounded.Add) { picking = true }
            }
            if (id != null) {
                item {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text(stringResource(R.string.seq_delete), color = Palette.Danger, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        PrimaryButton(
            stringResource(R.string.save), Modifier.fillMaxWidth().padding(24.dp), enabled = loaded && name.isNotBlank() && stepsOk,
        ) {
            scope.launch {
                app.repository.saveSequence(id, name.trim(), visible.map { it.zikrId to it.target.toIntOrNull() })
                nav.back()
            }
        }
    }

    if (picking) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { picking = false }, sheetState = sheet, containerColor = Palette.Surface) {
            SheetHeader(stringResource(R.string.seq_add_zikr)) { picking = false }
            LazyColumn(
                Modifier.navigationBarsPadding(),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (zikrs.isEmpty()) item { Text(stringResource(R.string.seq_need_zikr_first), color = Palette.Muted) }
                items(zikrs, key = { it.id }) { z ->
                    DashedOption(z.label, listOfNotNull(z.text.takeIf { z.transliteration != null }, "×${z.defaultTarget}").joinToString(" · "), Icons.AutoMirrored.Rounded.MenuBook) {
                        setSteps(steps + DraftStep(z.id, ""))
                        picking = false
                    }
                }
            }
        }
    }

    if (confirmDelete && id != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_named_q, name)) },
            text = { Text(stringResource(R.string.seq_delete_hint)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { app.repository.deleteSequence(id); nav.back() }
                }) { Text(stringResource(R.string.delete), color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun StepRow(
    number: Int,
    zikr: Zikr,
    target: String,
    onTarget: (String) -> Unit,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    OutlineCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$number", style = MaterialTheme.typography.titleLarge, color = Palette.Green, modifier = Modifier.width(32.dp))
            Column(Modifier.weight(1f)) {
                ScrollingLine(zikr.text, MaterialTheme.typography.titleMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content))
                zikr.transliteration?.let { ScrollingLine(it, MaterialTheme.typography.bodyMedium, color = Palette.Muted) }
            }
            IconButton(onClick = onUp, enabled = canUp) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.move_up)) }
            IconButton(onClick = onDown, enabled = canDown) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down)) }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, stringResource(R.string.remove), tint = Palette.Muted) }
        }
        Spacer(Modifier.height(6.dp))
        Field(
            stringResource(R.string.how_many_times_default, zikr.defaultTarget), target, onTarget,
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
            error = target.takeIf { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it !in 1..MAX_TARGET }?.let { stringResource(R.string.range_1_to, MAX_TARGET) },
        )
    }
}
