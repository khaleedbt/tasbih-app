package app.tasbih

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.tasbih.ble.LinkPhase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** `adb shell am broadcast -a app.tasbih.DEBUG_RING_CMD -p app.tasbih.debug --es cmd "P25"` */
class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cmd = intent.getStringExtra("cmd") ?: return
        val app = context.applicationContext as TasbihApp
        val result = goAsync()
        app.appScope.launch {
            try {
                // Процесс мог быть только что запущен этим broadcast: сначала подключиться к кольцу.
                app.controller.autoConnectIfRemembered()
                withTimeoutOrNull(25_000) { app.controller.link.first { it.phase == LinkPhase.READY } }
                kotlinx.coroutines.delay(2_500)
                app.controller.debugSend(cmd)
            } finally {
                result.finish()
            }
        }
    }
}
