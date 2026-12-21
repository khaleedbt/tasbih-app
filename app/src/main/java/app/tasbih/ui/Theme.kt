package app.tasbih.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Палитра по макету: тёплый светлый фон, насыщенные карточки с градиентом. */
object Palette {
    val Background = Color(0xFFF8F4EC)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF161616)
    val Muted = Color(0xFF8B8B86)
    val Line = Color(0xFFE9E3D6)
    val Dashed = Color(0xFFC9D3CD)
    val Green = Color(0xFF1F6B4E)
    val GreenSoft = Color(0xFFE2F0E8)
    val Danger = Color(0xFFD65A3A)

    val CardGreen = Brush.linearGradient(listOf(Color(0xFF1E6A4C), Color(0xFF4E9878)))
    val CardOrange = Brush.linearGradient(listOf(Color(0xFFEE6E4C), Color(0xFFF5A67A)))
    val CardPurple = Brush.linearGradient(listOf(Color(0xFF6A58DE), Color(0xFFA68CE8)))
    val CardBlue = Brush.linearGradient(listOf(Color(0xFF2E8BD8), Color(0xFF6CC4EE)))
    val CardAmber = Brush.linearGradient(listOf(Color(0xFFE8992A), Color(0xFFF3C760)))
    val CardTeal = Brush.linearGradient(listOf(Color(0xFF138A86), Color(0xFF4FC1B0)))
    val CardForest = Brush.linearGradient(listOf(Color(0xFF163E30), Color(0xFF2D5847)))

    val AccentGold = Color(0xFFE9CF8E)
}

private val Typo = Typography(
    displayLarge = TextStyle(fontSize = 64.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    bodyLarge = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun TasbihTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Palette.Green,
        onPrimary = Color.White,
        secondary = Color(0xFF7A6421),
        background = Palette.Background,
        surface = Palette.Surface,
        surfaceContainerLow = Palette.Surface,
        surfaceContainer = Palette.Surface,
        surfaceContainerHigh = Color(0xFFF3EEE3),
        onSurface = Palette.Ink,
        onSurfaceVariant = Palette.Muted,
        outline = Palette.Line,
        outlineVariant = Palette.Line,
        error = Palette.Danger,
        tertiaryContainer = Color(0xFFFCE3D9),
        onTertiaryContainer = Color(0xFF7A2C14),
    )
    MaterialTheme(colorScheme = colors, typography = Typo, content = content)
}
