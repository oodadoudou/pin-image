package app.pinimage.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pinimage.R

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val PinTypography = Typography(
    headlineSmall = text(20, 26, FontWeight.SemiBold),
    titleLarge = text(18, 24, FontWeight.SemiBold),
    titleMedium = text(16, 22, FontWeight.SemiBold),
    titleSmall = text(14, 20, FontWeight.Medium),
    bodyLarge = text(16, 22),
    bodyMedium = text(15, 21),
    bodySmall = text(13, 18),
    labelLarge = text(15, 20, FontWeight.Medium),
    labelMedium = text(13, 18, FontWeight.Medium),
    labelSmall = text(12, 16, FontWeight.Medium),
)

private val PinShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

/** The colours come from colors.xml, so the floating Views and these screens cannot drift apart. */
@Composable
fun PinImageTheme(content: @Composable () -> Unit) {
    val background = colorResource(R.color.background)
    val surface = colorResource(R.color.surface)
    val selected = colorResource(R.color.selected)
    val body = colorResource(R.color.text)
    val accent = colorResource(R.color.accent)
    val onAccent = colorResource(R.color.on_accent)
    val danger = colorResource(R.color.danger)
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = accent, onPrimary = onAccent, primaryContainer = selected, onPrimaryContainer = body,
            secondary = accent, onSecondary = onAccent, secondaryContainer = selected, onSecondaryContainer = body,
            tertiary = accent, onTertiary = onAccent, tertiaryContainer = selected, onTertiaryContainer = body,
            background = background, onBackground = body, surface = surface, onSurface = body,
            surfaceVariant = selected, onSurfaceVariant = colorResource(R.color.muted), surfaceTint = Color.Transparent,
            inverseSurface = body, inverseOnSurface = background,
            error = danger, onError = Color.White, errorContainer = selected, onErrorContainer = danger,
            outline = colorResource(R.color.field), outlineVariant = colorResource(R.color.border), scrim = Color.Black,
            surfaceBright = surface, surfaceDim = background, surfaceContainer = surface, surfaceContainerHigh = surface,
            surfaceContainerHighest = selected, surfaceContainerLow = surface, surfaceContainerLowest = background,
        ),
        typography = PinTypography,
        shapes = PinShapes,
        content = content,
    )
}
