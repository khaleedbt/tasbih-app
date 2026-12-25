package app.tasbih.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasbih.ble.LinkPhase
import app.tasbih.ble.RingUuids
import app.tasbih.ble.TransportKind
import app.tasbih.ring.CounterTracker
import app.tasbih.ring.DiagCommand
import app.tasbih.ring.PauseReason
import app.tasbih.ring.RingController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RingTab(controller: RingController) {
    val link by controller.link.collectAsStateWithLifecycle()
    val mode by controller.mode.collectAsStateWithLifecycle()
    val mtu by controller.mtu.collectAsStateWithLifecycle()
    val services by controller.services.collectAsStateWithLifecycle()
    val latest by controller.latest.collectAsStateWithLifecycle()
    val tracker by controller.trackerState.collectAsStateWithLifecycle()
    val settings by controller.settings.collectAsStateWithLifecycle()
    val lastSent by controller.lastSent.collectAsStateWithLifecycle()
    var confirmP07Zero by remember { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf("") }
    var showServices by rememberSaveable { mutableStateOf(false) }

    val ready = link.phase == LinkPhase.READY

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---------------------------------------------------------- соединение
        item {
            SectionCard("Соединение") {
                KeyValue("Состояние", link.phase.title + (link.detail?.let { " · $it" } ?: ""))
                KeyValue("Устройство", link.name)
                KeyValue("Адрес", link.address, mono = true)
                KeyValue("MTU", if (ready) "$mtu (до ${mtu - 3} байт)" else null)
                KeyValue("d002 / d004", if (ready) "${yes(link.notifyFound)} / ${yes(link.commandFound)}" else null)
                if (link.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = controller::disconnect, enabled = ready || link.isBusy) { Text("Отключить") }
                    OutlinedButton(
                        onClick = controller::reconnect,
                        enabled = !link.isBusy && (link.address != null || settings.lastAddress != null),
                    ) { Text("Переподключить") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Переподключаться автоматически", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = settings.autoReconnect, onCheckedChange = controller::setAutoReconnect)
                }
            }
        }

        // ---------------------------------------------------------- подсчёт
        item { CounterCard(controller, tracker, latest.counter?.count, ready) }

        // ---------------------------------------------------------- команды
        item {
            SectionCard("Диагностические запросы") {
                FlowButtons {
                    DiagCommand.entries.forEach { c ->
                        Button(onClick = { controller.send(c) }, enabled = ready) { Text("${c.code}: ${c.title}") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Автоответ P07 на Q07", Modifier.weight(1f))
                    Switch(checked = settings.autoAck, onCheckedChange = controller::setAutoAck)
                }
                Text(
                    "Штатный обмен: на каждый новый Q07 отправляется P07 с его tick. Повтор того же сообщения не подтверждается.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { confirmP07Zero = true }, enabled = ready) { Text("Эксперимент: P07 с tick 0") }
                FlowButtons {
                    OutlinedButton(onClick = { controller.probeCharacteristic(RingUuids.UNKNOWN_D001) }, enabled = ready) { Text("Проба: P13 → d001") }
                    OutlinedButton(onClick = { controller.probeCharacteristic(RingUuids.UNKNOWN_D003) }, enabled = ready) { Text("Проба: P13 → d003") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = custom, onValueChange = { custom = it }, singleLine = true,
                        label = { Text("Своя команда, без метки времени") }, placeholder = { Text("P24,1#1#10") },
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = { controller.sendCustom(custom) }, enabled = ready && custom.isNotBlank()) { Text("Отправить") }
                }
                KeyValue("Последняя команда", lastSent, mono = true)
            }
        }

        // ---------------------------------------------------------- Q07
        item {
            SectionCard("Последний Q07") {
                val c = latest.counter
                KeyValue("Получено Q07", latest.q07Received.toString())
                KeyValue("Счётчик", c?.count?.toString())
                KeyValue("tick", c?.tick, mono = true)
                KeyValue("Канал", c?.channel)
                KeyValue("За день", c?.dailyTotal?.toString())
                KeyValue("Форма", c?.let { if (it.isShort) "короткая" else "полная" })
                KeyValue("Время", latest.counterAtMs?.let { TIME.format(Date(it)) })
                c?.let {
                    Text("Поля после метки времени:", style = MaterialTheme.typography.bodySmall)
                    IndexedFields(it.raw.payload)
                    Text(it.raw.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // ---------------------------------------------------------- раскладка Q07
        item {
            SectionCard("Раскладка полей Q07") {
                val l = settings.q07Layout
                val isDefault = l == app.tasbih.protocol.Q07Layout()
                Text(
                    if (isDefault) "По умолчанию: как в iQIBLA Life 2.10.1, подтверждено на Zikr Ring Lite 1.1.7."
                    else "Изменена вручную. Индексы считаются после кода и метки времени.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isDefault) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
                Stepper("tick", l.tickIndex, -1, 9) { controller.setLayout(l.copy(tickIndex = it)) }
                Stepper("счётчик", l.countIndex, 0, 9) { controller.setLayout(l.copy(countIndex = it)) }
                Stepper("канал", l.channelIndex, -1, 9) { controller.setLayout(l.copy(channelIndex = it)) }
                if (!isDefault) OutlinedButton(onClick = controller::resetLayout) { Text("По умолчанию") }
            }
        }

        // ---------------------------------------------------------- ответы
        item {
            SectionCard("Ответы кольца") {
                val info = latest.deviceInfo
                KeyValue("Батарея (Q02)", info?.batteryLevel?.let { "$it из 3" + (info.voltageMv?.let { mv -> ", $mv мВ" } ?: "") })
                KeyValue("Зарядка", info?.charging?.let { when (it) { 0 -> "нет"; 1 -> "идёт"; 2 -> "заряжено"; else -> it.toString() } })
                KeyValue("Версия (Q02)", info?.version)
                info?.let { IndexedFields(it.raw.payload) }
                latest.snapshot?.let { KeyValue("Счёт (Q12)", it.count?.toString()) }
                Text("Q12 — снимок счётчиков", fontWeight = FontWeight.SemiBold)
                latest.snapshot?.let { IndexedFields(it.raw.payload) } ?: Text("—")
                Text("Q13 — настройки и возможности", fontWeight = FontWeight.SemiBold)
                latest.capabilities?.let { IndexedFields(it.raw.payload) } ?: Text("—")
                latest.recordClosed?.let {
                    Text("Q06 — последняя закрытая запись", fontWeight = FontWeight.SemiBold)
                    KeyValue("Итог", it.count?.toString())
                    KeyValue("Время", "${it.start ?: "?"} → ${it.end ?: "?"}", mono = true)
                }
                if (latest.taskReply != null) {
                    Text("Q19 — ответ на настройку задания", fontWeight = FontWeight.SemiBold)
                    IndexedFields(latest.taskReply!!.raw.payload)
                }
                KeyValue("Неизвестных", latest.unknownCount.toString())
                KeyValue("Некорректных", latest.malformedCount.toString())
            }
        }

        // ---------------------------------------------------------- имитатор
        if (mode == TransportKind.SIMULATOR) {
            item {
                val sim = controller.simulator
                SectionCard("Действия на имитаторе") {
                    FlowButtons {
                        Button(onClick = { sim.press() }, enabled = ready) { Text("Нажатие") }
                        Button(onClick = { sim.press(10) }, enabled = ready) { Text("+10") }
                        OutlinedButton(onClick = sim::duplicate, enabled = ready) { Text("Дубликат") }
                        OutlinedButton(onClick = sim::pressSilently, enabled = ready) { Text("Пропуск уведомления") }
                        OutlinedButton(onClick = sim::resetCounter, enabled = ready) { Text("Сброс счётчика") }
                        OutlinedButton(onClick = sim::newSession, enabled = ready) { Text("Новая сессия") }
                        OutlinedButton(onClick = sim::shortForm, enabled = ready) { Text("Короткий Q07") }
                        OutlinedButton(onClick = sim::garbage, enabled = ready) { Text("Мусор") }
                        OutlinedButton(onClick = sim::dropLink, enabled = ready) { Text("Обрыв связи") }
                    }
                }
            }
        }

        // ---------------------------------------------------------- GATT
        item {
            SectionCard("GATT-сервисы (${services.size})") {
                TextButton(onClick = { showServices = !showServices }) { Text(if (showServices) "Скрыть" else "Показать") }
                if (showServices) {
                    services.forEach { s ->
                        Text(s.uuid.toString(), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        s.characteristics.forEach { c ->
                            val mark = when (c.uuid) {
                                RingUuids.NOTIFY -> "  ← уведомления"
                                RingUuids.COMMAND -> "  ← команды"
                                else -> ""
                            }
                            Text(
                                "  ${c.uuid} [${c.properties}]$mark",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmP07Zero) {
        AlertDialog(
            onDismissRequest = { confirmP07Zero = false },
            title = { Text("Экспериментальная команда") },
            text = {
                Text("P07 с tick 0 не входит в подтверждённый обмен. Реакция кольца неизвестна. Отправить?")
            },
            confirmButton = {
                TextButton(onClick = {
                    controller.sendExperimentalP07Zero()
                    confirmP07Zero = false
                }) { Text("Отправить") }
            },
            dismissButton = { TextButton(onClick = { confirmP07Zero = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun CounterCard(controller: RingController, s: CounterTracker.State, lastCount: Long?, ready: Boolean) {
    SectionCard("Нажато после подключения") {
        Text(
            s.progress.toString(),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
        )
        val status = when (s.status) {
            CounterTracker.Status.WAITING_BASELINE -> "ждём первое показание (точку отсчёта)"
            CounterTracker.Status.COUNTING -> "идёт подсчёт"
            CounterTracker.Status.PAUSED -> "пауза: " + when (s.pauseReason) {
                PauseReason.DECREASE -> "значение уменьшилось (сброс?)"
                PauseReason.CHANNEL_CHANGE -> "смена канала"
                PauseReason.RECONNECT -> "было переподключение"
                PauseReason.USER -> "по запросу"
                null -> "?"
            }
        }
        KeyValue("Статус", status)
        KeyValue("На кольце было при подключении", s.baseline?.toString())
        KeyValue("Последнее учтённое", s.last?.toString())
        KeyValue("Последнее от кольца", lastCount?.toString())
        KeyValue("Канал", s.channel)
        if (s.status == CounterTracker.Status.WAITING_BASELINE) {
            Text(
                "Точкой отсчёта станет текущий счёт из Q12 (запрашивается при подключении) или первый Q07.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (s.status == CounterTracker.Status.PAUSED) {
            Text(
                "Повторения на паузе не считаются. Продолжить с нового значения кольца?",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FlowButtons {
            if (s.status == CounterTracker.Status.PAUSED) {
                Button(onClick = controller::resumeCounting) { Text("Продолжить с новой точки") }
            } else {
                OutlinedButton(onClick = controller::pauseCounting, enabled = ready && s.baseline != null) { Text("Пауза") }
            }
            OutlinedButton(onClick = controller::resetCounting) { Text("Обнулить") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowButtons(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

private fun yes(b: Boolean) = if (b) "найдена" else "нет"

private val TIME = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
