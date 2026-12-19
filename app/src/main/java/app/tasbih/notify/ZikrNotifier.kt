package app.tasbih.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.tasbih.MainActivity
import app.tasbih.R
import app.tasbih.session.SessionEvent

/**
 * Уведомление на телефоне, когда цель зикра выполнена (например, 1000 из 1000):
 * считаете кольцом — телефон в кармане даст знать.
 */
class ZikrNotifier(private val context: Context) {
    private companion object {
        const val CHANNEL = "zikr_done"
        const val ID = 200
    }

    fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun onEvent(e: SessionEvent) {
        val (title, text) = when (e) {
            // Последний зикр закрывает Finished — без двойного уведомления.
            is SessionEvent.ItemCompleted -> {
                val next = e.nextTitle ?: return
                "Готово: ${e.title}" to "Дальше: $next"
            }
            is SessionEvent.Finished ->
                if (e.kind == app.tasbih.data.SessionKind.MEMORIZE) "Заучивание: все повторения" to e.title
                else "Цель выполнена" to e.title
            else -> return
        }
        if (!canNotify()) return
        ensureChannel()
        val open = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_tasbih)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID, n)
    }

    private fun ensureChannel() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Цель зикра", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Когда набрано нужное число повторений"
            },
        )
    }
}
