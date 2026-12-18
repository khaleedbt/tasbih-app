package app.tasbih

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tasbih.ui.TasbihRoot
import app.tasbih.ui.TasbihTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TasbihApp
        setContent {
            TasbihTheme {
                TasbihRoot(app)
            }
        }
    }
}
