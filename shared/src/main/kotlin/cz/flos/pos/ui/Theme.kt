package cz.flos.pos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

// Flos palette, from the lotus logo: lapis blue, gold and turquoise on warm cream (calm, not shouty).
// The old names stay, so every screen picks up the new colours.
val FlosViolet = Color(0xFF1F4E86)
val FlosCoral = Color(0xFFE2674F)
val FlosMint = Color(0xFF2E9E62)

private val light = lightColorScheme(
    primary = Color(0xFF1F4E86),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7F5),
    onPrimaryContainer = Color(0xFF0C2848),
    secondary = Color(0xFFC98F2A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF8E9C8),
    onSecondaryContainer = Color(0xFF4A3205),
    tertiary = Color(0xFF2E9F97),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD2F0EC),
    onTertiaryContainer = Color(0xFF00332F),
    background = Color(0xFFFBF7EE),
    onBackground = Color(0xFF1D2430),
    surface = Color(0xFFFFFDF8),
    onSurface = Color(0xFF1D2430),
    surfaceVariant = Color(0xFFF2ECDF),
    onSurfaceVariant = Color(0xFF5E6371),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFDF9F1),
    surfaceContainer = Color(0xFFF8F2E6),
    surfaceContainerHigh = Color(0xFFF3ECDE),
    surfaceContainerHighest = Color(0xFFEDE5D5),
    outline = Color(0xFFD5CCB9),
    outlineVariant = Color(0xFFE7DFCE),
    error = Color(0xFFC8423A),
)

private val dark = darkColorScheme(
    primary = Color(0xFF9EC1EC),
    onPrimary = Color(0xFF0C2848),
    primaryContainer = Color(0xFF1F4E86),
    onPrimaryContainer = Color(0xFFDCE7F5),
    secondary = Color(0xFFE9B949),
    onSecondary = Color(0xFF3A2700),
    tertiary = Color(0xFF6FD3CA),
    onTertiary = Color(0xFF00332F),
    background = Color(0xFF12161D),
    onBackground = Color(0xFFE7E3DA),
    surface = Color(0xFF181D26),
    onSurface = Color(0xFFE7E3DA),
    surfaceVariant = Color(0xFF283040),
    onSurfaceVariant = Color(0xFFBCC2CF),
    surfaceContainer = Color(0xFF1E2430),
    surfaceContainerHigh = Color(0xFF252C39),
    outline = Color(0xFF4A5366),
    outlineVariant = Color(0xFF343C4C),
    error = Color(0xFFFF9C92),
)

/** Rounded everywhere: tiles, cards, dialogs and buttons. */
private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Friendly, easy to read type: a little larger and rounder in weight than the default. */
private val typography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
        bodyLarge = t.bodyLarge.copy(lineHeight = 24.sp),
        bodyMedium = t.bodyMedium.copy(lineHeight = 21.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    )
}

/** Category colours offered in the product editor. */
val TilePalette: List<Long> = listOf(
    0xFF1F4E86L, // lapis
    0xFF2E9F97L, // turquoise
    0xFFC98F2AL, // lotus gold
    0xFFE2674FL, // tomato
    0xFF4E9A5BL, // basil
    0xFF8B5FBFL, // plum
    0xFF4A90D9L, // sky
    0xFFD9822BL, // apricot
    0xFF3A4A5CL, // slate
)

/** Black or white text, whichever reads better on [background]. */
fun contentColorOn(background: Color): Color = if (background.luminance() > 0.55f) Color(0xFF1B1B1F) else Color.White

@Composable
fun FlosTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = typography, shapes = shapes, content = content)
}
