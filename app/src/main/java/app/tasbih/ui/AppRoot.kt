@file:OptIn(ExperimentalMaterial3Api::class)

package app.tasbih.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.ble.TransportKind
import app.tasbih.ring.RingController

private val TABS = listOf("Поиск", "Кольцо", "Журнал")

@Composable
fun AppRoot(controller: RingController) {
    val mode by controller.mode.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("Tasbih · диагностика кольца") })
                if (mode == TransportKind.SIMULATOR) {
                    Text(
                        "РЕЖИМ ИМИТАТОРА — данные не от кольца",
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PrimaryTabRow(selectedTabIndex = tab) {
                    TABS.forEachIndexed { i, title ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val body: @Composable () -> Unit = {
                when (tab) {
                    0 -> ScanTab(controller, onConnected = { tab = 1 })
                    1 -> RingTab(controller)
                    else -> LogTab(controller)
                }
            }
            if (mode == TransportKind.SIMULATOR || tab == 2) {
                body()
            } else {
                BluetoothGate(onSimulator = {
                    controller.setMode(TransportKind.SIMULATOR)
                }, content = body)
            }
        }
    }
}
