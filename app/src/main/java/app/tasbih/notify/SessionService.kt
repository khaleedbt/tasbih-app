package app.tasbih.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.tasbih.MainActivity
import app.tasbih.R

/**
 * Пока идёт зикр, приложение работает «на переднем плане» с постоянным уведомлением.
 * Иначе Android замораживает его в фоне: кольцо считает, а следующее задание на кольцо
 * не уходит, пока приложение не открыть.
 */
class SessionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = notification(this, intent?.getStringExtra(EXTRA_TITLE).orEmpty(), intent?.getStringExtra(EXTRA_TEXT).orEmpty())
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        runCatching { ServiceCompat.startForeground(this, ID, n, type) }
            .onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "zikr_running"
        private const val ID = 300
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        @Volatile private var running = false

        /** Показать или обновить: при первом вызове запускает службу, дальше только меняет текст. */
        fun show(context: Context, title: String, text: String) {
            if (running) {
                if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                    Build.VERSION.SDK_INT < 33
                ) {
                    NotificationManagerCompat.from(context).notify(ID, notification(context, title, text))
                }
                return
            }
            val intent = Intent(context, SessionService::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_TEXT, text)
            // Запуск из фона Android может запретить — тогда просто работаем как раньше.
            running = runCatching { ContextCompat.startForegroundService(context, intent) }.isSuccess
        }

        fun hide(context: Context) {
            if (!running) return
            running = false
            context.stopService(Intent(context, SessionService::class.java))
        }

        private fun notification(context: Context, title: String, text: String): Notification {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, context.getString(R.string.notif_session_channel), NotificationManager.IMPORTANCE_LOW).apply {
                        description = context.getString(R.string.notif_session_channel_desc)
                        setShowBadge(false)
                    },
                )
            }
            val open = PendingIntent.getActivity(
                context, 3,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_tasbih)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setContentIntent(open)
                .build()
        }
    }
}
