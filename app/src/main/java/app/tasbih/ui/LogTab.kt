package app.tasbih.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.diag.LogEntry
import app.tasbih.diag.LogExporter
import app.tasbih.diag.LogKind
import app.tasbih.ring.RingController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogTab(controller: RingController) {
    val context = LocalContext.current
    val entries by controller.log.entries.collectAsStateWithLifecycle()
    var showHex by rememberSaveable { mutableStateOf(false) }
    var follow by rememberSaveable { mutableStateOf(true) }
    val listState = rememberLazyListState()

    LaunchedEffect(entries.size, follow) {
        if (follow && entries.isNotEmpty()) listState.scrollToItem(entries.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = { LogExporter.share(context, controller.exportText()) }) { Text("Поделиться") }
            OutlinedButton(onClick = controller::clearLog) { Text("Очистить") }
        }
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = showHex, onCheckedChange = { showHex = it })
            Text("HEX")
            Checkbox(checked = follow, onCheckedChange = { follow = it })
            Text("Следить за концом")
            Text("  ${entries.size} записей", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(entries, key = { it.id }) { LogLine(it, showHex) }
        }
    }
}

@Composable
private fun LogLine(e: LogEntry, showHex: Boolean) {
    val color = when (e.kind) {
        LogKind.TX -> Color(0xFF1565C0)
        LogKind.RX -> Color(0xFF2E7D32)
        LogKind.PARSED -> MaterialTheme.colorScheme.onSurface
        LogKind.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
        LogKind.WARN -> Color(0xFFE65100)
        LogKind.ERROR -> MaterialTheme.colorScheme.error
    }
    val prefix = when (e.kind) {
        LogKind.TX -> "→"
        LogKind.RX -> "←"
        LogKind.PARSED -> "  ="
        LogKind.INFO -> "  ·"
        LogKind.WARN -> "  !"
        LogKind.ERROR -> "  ✕"
    }
    Column(Modifier.padding(vertical = 2.dp)) {
        Text(
            "${TIME.format(Date(e.timeMs))} ${e.source.label} $prefix ${e.text}",
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 14.sp,
        )
        if (showHex && e.hex != null) {
            Text("    ${e.hex}", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val TIME = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
