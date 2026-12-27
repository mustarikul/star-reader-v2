package app.starreader.ui

import android.app.Activity
import android.graphics.Color as AndroidColor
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
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.R

private val PreviewPlatformStyle = PlatformTextStyle(includeFontPadding = false)
private val PreviewLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

// Bundled fonts matching the design preview verbatim.
val BricolageFamily: FontFamily = FontFamily(
    Font(R.font.bricolage_regular, FontWeight.Normal),
    Font(R.font.bricolage_medium, FontWeight.Medium),
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_bold, FontWeight.Bold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold),
)

val FrauncesFamily: FontFamily = FontFamily(
    Font(R.font.fraunces_regular, FontWeight.Normal),
    Font(R.font.fraunces_medium, FontWeight.Medium),
    Font(R.font.fraunces_medium_italic, FontWeight.Medium, FontStyle.Italic),
    Font(R.font.fraunces_semibold, FontWeight.SemiBold),
    Font(R.font.fraunces_bold, FontWeight.Bold),
    Font(R.font.fraunces_extrabold, FontWeight.ExtraBold),
)

// Default Editorial Crimson palette matching src/index.css token-for-token.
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
    outlineVariant = Color(0xFFE5CECE),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF0EF),
    surfaceContainer = Color(0xFFFCEAEA),
    surfaceContainerHigh = Color(0xFFF6E3E3),
    surfaceContainerHighest = Color(0xFFF0DCDC),
    error = Color(0xFFBA1A1A),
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
    background = Color(0xFF171010),
    onBackground = Color(0xFFF2DEDD),
    surface = Color(0xFF171010),
    onSurface = Color(0xFFF2DEDD),
    surfaceVariant = Color(0xFF544343),
    onSurfaceVariant = Color(0xFFD8C1C1),
    outline = Color(0xFFA08C8C),
    outlineVariant = Color(0xFF413232),
    surfaceContainerLowest = Color(0xFF110A0A),
    surfaceContainerLow = Color(0xFF201717),
    surfaceContainer = Color(0xFF251C1C),
    surfaceContainerHigh = Color(0xFF302626),
    surfaceContainerHighest = Color(0xFF3B3131),
    error = Color(0xFFFFB4AB),
)

// Expressive editorial typography scale matched token-for-token to src/index.css.
private val StarTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        lineHeight = 36.sp,
        letterSpacing = (-1.01).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    headlineLarge = TextStyle(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.90).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    headlineMedium = TextStyle(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 25.sp,
        lineHeight = 28.5.sp,
        letterSpacing = (-0.70).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    headlineSmall = TextStyle(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 26.8.sp,
        letterSpacing = (-0.62).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    titleLarge = TextStyle(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 24.5.sp,
        letterSpacing = (-0.56).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    titleMedium = TextStyle(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 20.15.sp,
        letterSpacing = (-0.15).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    titleSmall = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.12).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    bodyLarge = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.5.sp,
        letterSpacing = (-0.05).sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    bodyMedium = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    bodySmall = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.5.sp,
        letterSpacing = 0.sp,
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    labelLarge = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        letterSpacing = (-0.05).sp,
        fontFeatureSettings = "tnum",
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    labelMedium = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.5.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
    labelSmall = TextStyle(
        fontFamily = BricolageFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
        platformStyle = PreviewPlatformStyle,
        lineHeightStyle = PreviewLineHeightStyle,
    ),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** Connected-list geometry matching preview: outer corners 28.dp, inner corners 10.dp. */
fun groupedCardShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 28.dp
    val inner = 10.dp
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
    useWallpaperColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val base = when {
        useWallpaperColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val scheme = if (darkTheme && amoled) {
        base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0C0909),
            surfaceContainer = Color(0xFF141010),
            surfaceContainerHigh = Color(0xFF1D1717),
            surfaceContainerHighest = Color(0xFF272020),
        )
    } else {
        base
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = scheme.background.copy(alpha = 0f).toArgb()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = StarTypography,
        shapes = AppShapes,
        content = content,
    )
}
