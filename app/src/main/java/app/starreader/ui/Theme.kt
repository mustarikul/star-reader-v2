package app.starreader.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Editorial Crimson palette tuned for Material 3 Expressive tonal contrast.
private val LightColors = lightColorScheme(
    primary = Color(0xFF9E1B32),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DA),
    onPrimaryContainer = Color(0xFF40000C),
    secondary = Color(0xFF775658),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6DEDE),
    onSecondaryContainer = Color(0xFF2D1517),
    tertiary = Color(0xFF7A5920),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDDB0),
    onTertiaryContainer = Color(0xFF291800),
    background = Color(0xFFFFF8F7),
    onBackground = Color(0xFF231919),
    surface = Color(0xFFFFF8F7),
    onSurface = Color(0xFF231919),
    surfaceVariant = Color(0xFFF4DDDD),
    onSurfaceVariant = Color(0xFF544343),
    outline = Color(0xFF867373),
    outlineVariant = Color(0xFFD8C1C1),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF0EF),
    surfaceContainer = Color(0xFFFCEAEA),
    surfaceContainerHigh = Color(0xFFF6E3E3),
    surfaceContainerHighest = Color(0xFFF0DCDC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB3B5),
    onPrimary = Color(0xFF600C1E),
    primaryContainer = Color(0xFF820F28),
    onPrimaryContainer = Color(0xFFFFD9DA),
    secondary = Color(0xFFE7BDBE),
    onSecondary = Color(0xFF45292B),
    secondaryContainer = Color(0xFF5D3F41),
    onSecondaryContainer = Color(0xFFFFD9DA),
    tertiary = Color(0xFFEAC17E),
    onTertiary = Color(0xFF432C00),
    tertiaryContainer = Color(0xFF5F4109),
    onTertiaryContainer = Color(0xFFFFDDB0),
    background = Color(0xFF191111),
    onBackground = Color(0xFFF2DEDD),
    surface = Color(0xFF191111),
    onSurface = Color(0xFFF2DEDD),
    surfaceVariant = Color(0xFF544343),
    onSurfaceVariant = Color(0xFFD8C1C1),
    outline = Color(0xFFA08C8C),
    outlineVariant = Color(0xFF544343),
    surfaceContainerLowest = Color(0xFF130B0B),
    surfaceContainerLow = Color(0xFF221919),
    surfaceContainer = Color(0xFF261D1D),
    surfaceContainerHigh = Color(0xFF312727),
    surfaceContainerHighest = Color(0xFF3C3232),
)

// Expressive editorial typography scale: high-contrast serif display & headlines with tight tracking.
private val StarTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Black,
        fontSize = 38.sp,
        lineHeight = 41.sp,
        letterSpacing = (-1.1).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 31.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.7).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 25.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.45).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 21.5.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.5.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.5.sp,
        lineHeight = 21.5.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.35.sp,
        fontFeatureSettings = "tnum",
    ),
)

// Expressive shape hierarchy: larger generous curves balanced by tight inner grouping corners.
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** M3 Expressive connected-list geometry: outer corners large (26.dp), inner corners tight (8.dp). */
fun groupedCardShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 26.dp
    val inner = 8.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

@Composable
fun StarReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val base = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val scheme = if (darkTheme && amoled) {
        base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0E0B0B),
            surfaceContainer = Color(0xFF161111),
            surfaceContainerHigh = Color(0xFF1F1919),
            surfaceContainerHighest = Color(0xFF282121),
        )
    } else {
        base
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = StarTypography,
        shapes = AppShapes,
        content = content,
    )
}
