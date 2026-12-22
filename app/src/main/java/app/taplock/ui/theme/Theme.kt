package app.taplock.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.taplock.data.ThemeMode

/*
 * A calm, low-glare palette: a muted indigo accent, sage and clay as supporting colours,
 * warm off-white surfaces in light mode and soft charcoal (not pure black) in dark mode.
 * Text/background pairs keep at least 4.5:1 contrast.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF4F5B93),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDFE2F4),
    onPrimaryContainer = Color(0xFF1B2350),
    inversePrimary = Color(0xFFB9C1EE),
    secondary = Color(0xFF55705F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD9E7DC),
    onSecondaryContainer = Color(0xFF14281C),
    tertiary = Color(0xFF8E5F4F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF4DED4),
    onTertiaryContainer = Color(0xFF3A1D13),
    error = Color(0xFFAE3F37),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF7DCD8),
    onErrorContainer = Color(0xFF410C08),
    background = Color(0xFFF6F5F1),
    onBackground = Color(0xFF1C1E23),
    surface = Color(0xFFF6F5F1),
    onSurface = Color(0xFF1C1E23),
    surfaceVariant = Color(0xFFE3E1DA),
    onSurfaceVariant = Color(0xFF52565F),
    surfaceTint = Color(0xFF4F5B93),
    inverseSurface = Color(0xFF2F3137),
    inverseOnSurface = Color(0xFFF1F0EC),
    outline = Color(0xFF7F838C),
    outlineVariant = Color(0xFFD3D1C9),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFBFAF7),
    surfaceDim = Color(0xFFDDDBD5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFEEE9),
    surfaceContainer = Color(0xFFEAE8E2),
    surfaceContainerHigh = Color(0xFFE4E2DB),
    surfaceContainerHighest = Color(0xFFDEDCD5),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB9C1EE),
    onPrimary = Color(0xFF232B5C),
    primaryContainer = Color(0xFF384276),
    onPrimaryContainer = Color(0xFFDFE2F4),
    inversePrimary = Color(0xFF4F5B93),
    secondary = Color(0xFFB4CCBA),
    onSecondary = Color(0xFF203528),
    secondaryContainer = Color(0xFF354A3C),
    onSecondaryContainer = Color(0xFFD9E7DC),
    tertiary = Color(0xFFE5BFAE),
    onTertiary = Color(0xFF452A1F),
    tertiaryContainer = Color(0xFF5E4134),
    onTertiaryContainer = Color(0xFFF4DED4),
    error = Color(0xFFF2A69D),
    onError = Color(0xFF5C1712),
    errorContainer = Color(0xFF6E2721),
    onErrorContainer = Color(0xFFF7DCD8),
    background = Color(0xFF111317),
    onBackground = Color(0xFFE3E4E9),
    surface = Color(0xFF111317),
    onSurface = Color(0xFFE3E4E9),
    surfaceVariant = Color(0xFF41454F),
    onSurfaceVariant = Color(0xFFB0B4BF),
    surfaceTint = Color(0xFFB9C1EE),
    inverseSurface = Color(0xFFE3E4E9),
    inverseOnSurface = Color(0xFF2E3036),
    outline = Color(0xFF7A7F8A),
    outlineVariant = Color(0xFF3A3E47),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF373A42),
    surfaceDim = Color(0xFF111317),
    surfaceContainerLowest = Color(0xFF0C0E11),
    surfaceContainerLow = Color(0xFF181B20),
    surfaceContainer = Color(0xFF1D2026),
    surfaceContainerHigh = Color(0xFF24272E),
    surfaceContainerHighest = Color(0xFF2B2F37),
)

private val baseType = Typography()

private val AppTypography = baseType.copy(
    displaySmall = baseType.displaySmall.copy(fontWeight = FontWeight.SemiBold),
    headlineLarge = baseType.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
    headlineMedium = baseType.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = baseType.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = baseType.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = baseType.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = baseType.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun TapLockTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    wallpaperColors: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        wallpaperColors && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    // Status / navigation bar icons follow the app's theme, not just the system's.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes, content = content)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
