package app.tasbih

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tasbih.ui.AppRoot
import app.tasbih.ui.TasbihTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = (application as TasbihApp).controller
        setContent {
            TasbihTheme {
                AppRoot(controller)
            }
        }
    }
}
