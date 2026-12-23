package app.tasbih

import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tasbih.ui.TasbihRoot
import app.tasbih.ui.TasbihTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Фон приложения всегда светлый: значки строки состояния — тёмные, даже в тёмной теме системы.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val app = application as TasbihApp
        setContent {
            TasbihTheme {
                TasbihRoot(app)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Открыли приложение — догнать синхронизацию, если прошлая не удалась или была давно.
        (application as TasbihApp).cloud.requestSync("приложение открыто")
    }
}
