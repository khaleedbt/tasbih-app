package app.tasbih.widget

import androidx.glance.LocalContext
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.tasbih.MainActivity
import app.tasbih.R
import app.tasbih.TasbihApp

private val Bg = Color(0xFF1E4A3A)
private val White = ColorProvider(Color.White)
private val Soft = ColorProvider(Color(0xCCFFFFFF))
private val Gold = ColorProvider(Color(0xFFE9CF8E))

private fun style(size: Int, bold: Boolean = false, color: ColorProvider = White) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)

@Composable
private fun Frame(content: @Composable () -> Unit) {
    Column(
        GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(Bg).padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun CountRow(d: WidgetData, countSize: Int) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(
            ImageProvider(R.drawable.ic_stat_tasbih), contentDescription = null,
            modifier = GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(Gold),
        )
        Spacer(GlanceModifier.width(10.dp))
        Text(d.ringCount?.toString() ?: "—", style = style(countSize, bold = true))
        Spacer(GlanceModifier.defaultWeight())
        val ctx = LocalContext.current
        Text(
            ctx.getString(if (d.connected) d.battery ?: R.string.widget_online else R.string.widget_offline),
            style = style(12, color = if (d.connected) Soft else Gold),
        )
    }
}

/** Маленький виджет: счёт на кольце и связь. */
class RingCountWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as TasbihApp
        provideContent {
            val d = rememberWidgetData(app)
            Frame { CountRow(d, countSize = 26) }
        }
    }
}

/** Средний виджет: счёт, текущее занятие и ближайший намаз. */
class SessionWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as TasbihApp
        provideContent {
            val d = rememberWidgetData(app)
            Frame {
                CountRow(d, countSize = 22)
                Spacer(GlanceModifier.height(10.dp))
                val s = d.session
                if (s != null) {
                    Text(s.title, style = style(15, bold = true), maxLines = 1)
                    Spacer(GlanceModifier.height(4.dp))
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(
                            progress = if (s.target > 0) s.counted.toFloat() / s.target else 0f,
                            modifier = GlanceModifier.defaultWeight().height(6.dp),
                            color = Gold, backgroundColor = ColorProvider(Color(0x33FFFFFF)),
                        )
                        Spacer(GlanceModifier.width(10.dp))
                        Text("${s.counted} / ${s.target}", style = style(13, bold = true))
                    }
                } else {
                    Text(LocalContext.current.getString(R.string.widget_no_session), style = style(14, color = Soft))
                }
                Spacer(GlanceModifier.height(10.dp))
                Text(
                    LocalContext.current.let { c -> d.nextPrayer?.let { "${c.getString(it.name)} · ${it.time}" } ?: c.getString(R.string.widget_no_geo) },
                    style = style(13, color = Gold),
                )
            }
        }
    }
}

class RingCountWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RingCountWidget()
}

class SessionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SessionWidget()
}

/** Подписка на состояние приложения: пока виджет «живой», он обновляется сам. */
@Composable
private fun rememberWidgetData(app: TasbihApp): WidgetData {
    val link by app.controller.link.collectAsState()
    val latest by app.controller.latest.collectAsState()
    val session by app.sessions.current.collectAsState()
    val settings by app.controller.settings.collectAsState()
    return WidgetData.from(link, latest, session, settings)
}

object TasbihWidgets {
    suspend fun updateAll(context: Context) {
        RingCountWidget().updateAll(context)
        SessionWidget().updateAll(context)
    }
}
