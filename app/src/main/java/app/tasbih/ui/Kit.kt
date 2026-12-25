package app.tasbih.ui

import app.tasbih.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.rounded.Add
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val CardShape = RoundedCornerShape(28.dp)
val TileShape = RoundedCornerShape(20.dp)

/** Большая карточка с градиентом, иконкой в полупрозрачной плашке и декоративным кругом. */
@Composable
fun GradientCard(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    brush: Brush,
    modifier: Modifier = Modifier,
    iconTint: Color = Color.White,
    iconBackground: Color = Color.White.copy(alpha = 0.22f),
    height: Dp = 168.dp,
    badge: (@Composable () -> Unit)? = null,
    /** Крупное значение между значком и [badge] (например, счёт на кольце). */
    headline: String? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(height)
            .shadow(10.dp, CardShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .clip(CardShape)
            .background(brush)
            .clickable(onClick = onClick),
    ) {
        // Декоративный круг в правом нижнем углу, как на макете.
        Box(
            Modifier
                .size(150.dp)
                .align(Alignment.BottomEnd)
                .offset(x = 40.dp, y = 50.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.13f)),
        )
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon, iconBackground, iconTint, size = 54.dp)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (headline != null) {
                        Text(
                            headline, color = Color.White, maxLines = 1,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
                badge?.invoke()
            }
            Spacer(Modifier.weight(1f))
            Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun IconTile(icon: ImageVector, background: Color, tint: Color, size: Dp = 56.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

/** Вариант выбора в нижней панели: пунктирная рамка, мягкая зелёная плашка с иконкой. */
@Composable
fun DashedOption(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .drawBehind {
                drawRoundRect(
                    color = Palette.Dashed,
                    cornerRadius = CornerRadius(24.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))),
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, Palette.GreenSoft, Palette.Green, size = 56.dp)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

/** Белая карточка с тонкой рамкой — вариант «Мой текст» на макете. */
@Composable
fun OutlineCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Palette.Surface)
            .border(BorderStroke(if (selected) 2.dp else 1.5.dp, if (selected) Palette.Green else Palette.Line), CardShape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
fun Pill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 20.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) Palette.Green else Palette.Surface)
            .border(1.5.dp, if (selected) Palette.Green else Palette.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = if (selected) Color.White else Palette.Ink)
    }
}

@Composable
fun SheetHeader(title: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = Palette.Ink) }
    }
}

@Composable
/** [longTitle] — название может быть длинным: мельче и до двух строк, а не обрезка на первой. */
fun ScreenHeader(title: String, onBack: (() -> Unit)?, longTitle: Boolean = false, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Palette.Ink) }
        }
        Text(
            title,
            style = if (longTitle) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge,
            modifier = Modifier.weight(1f),
            maxLines = if (longTitle) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        action?.invoke()
    }
}

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(
                action,
                style = MaterialTheme.typography.titleMedium,
                color = Palette.Green,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(8.dp),
            )
        }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(58.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Green),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, color: Color = Palette.Ink, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(58.dp),
        shape = CircleShape,
        border = BorderStroke(1.5.dp, Palette.Line),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}

/** Круглая кнопка «+» в правом нижнем углу. Вызывать внутри Box на весь экран. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.AddFab(description: String, onClick: () -> Unit) {
    androidx.compose.material3.FloatingActionButton(
        onClick = onClick,
        containerColor = Palette.Green,
        contentColor = Color.White,
        shape = CircleShape,
        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(24.dp).size(64.dp),
    ) { Icon(Icons.Rounded.Add, description, modifier = Modifier.size(30.dp)) }
}

/**
 * Строка, которая не переносится и прокручивается пальцем, если не помещается.
 * Арабский текст показывается с начала — с правого края.
 */
@Composable
fun ScrollingLine(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val rtl = remember(text) { isRtl(text) }
    Text(
        text,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = modifier.fillMaxWidth()
            .horizontalScroll(androidx.compose.foundation.rememberScrollState(), reverseScrolling = rtl),
    )
}

/** Первая буква текста пишется справа налево (арабский, иврит). */
fun isRtl(text: String): Boolean {
    val c = text.firstOrNull { Character.isLetter(it) } ?: return false
    val d = Character.getDirectionality(c)
    return d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
}
