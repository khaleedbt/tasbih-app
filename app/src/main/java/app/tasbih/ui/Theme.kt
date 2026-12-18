package app.tasbih.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Green = Color(0xFF1B6B4F)
private val GreenLight = Color(0xFF8FD6B5)

@Composable
fun TasbihTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = GreenLight, secondary = Color(0xFFD9C27A))
    } else {
        lightColorScheme(primary = Green, secondary = Color(0xFF7A6421))
    }
    MaterialTheme(colorScheme = colors, content = content)
}
