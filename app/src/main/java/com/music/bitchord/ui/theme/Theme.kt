package com.music.bitchord.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.music.bitchord.R
import com.music.bitchord.data.jukebox.JukeboxTheme
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppThemeColor

// Apple Music's signature red. Kept for spots (Replay's rank badge) that want
// that specific red regardless of theme.
val AccentRed = Color(0xFFFA2D48)

private val ClassicDarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF2A2A2E),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFD1D1D6),
    onSecondary = Color(0xFF141416),
    secondaryContainer = Color(0xFF242428),
    onSecondaryContainer = Color(0xFFE5E5EA),
    tertiary = AccentRed,
    onTertiary = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0D0D0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF111114),
    surfaceContainer = Color(0xFF18181B),
    surfaceContainerHigh = Color(0xFF202024),
    surfaceContainerHighest = Color(0xFF2A2A2F),
    outline = Color(0xFF2C2C2E),
    outlineVariant = Color(0xFF202024),
)

private val ClassicLightColors = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E5EA),
    onPrimaryContainer = Color.Black,
    secondary = Color(0xFF3A3A3C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECECF1),
    onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = AccentRed,
    onTertiary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color(0xFFF7F7F9),
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6E6E73),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F8FA),
    surfaceContainer = Color(0xFFF2F2F7),
    surfaceContainerHigh = Color(0xFFEBEBF0),
    surfaceContainerHighest = Color(0xFFE2E2E8),
    outline = Color(0xFFE5E5EA),
    outlineVariant = Color(0xFFDCDCE2),
)

private fun tintedDarkColorScheme(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    tertiary: Color,
    background: Color,
    surface: Color,
    surfaceVariant: Color,
    onSurfaceVariant: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    surfaceContainerHighest: Color,
    outline: Color,
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = onPrimary,
    secondaryContainer = primaryContainer,
    onSecondaryContainer = onPrimaryContainer,
    tertiary = tertiary,
    onTertiary = onPrimary,
    background = background,
    onBackground = Color(0xFFF7F7FA),
    surface = surface,
    onSurface = Color(0xFFF7F7FA),
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceContainerLowest = background,
    surfaceContainerLow = surface,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest,
    outline = outline,
    outlineVariant = surfaceContainerHigh,
)

private fun tintedLightColorScheme(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    tertiary: Color,
    background: Color,
    surface: Color,
    surfaceVariant: Color,
    onSurfaceVariant: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    surfaceContainerHighest: Color,
    outline: Color,
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = onPrimary,
    secondaryContainer = primaryContainer,
    onSecondaryContainer = onPrimaryContainer,
    tertiary = tertiary,
    onTertiary = onPrimary,
    background = background,
    onBackground = Color(0xFF111216),
    surface = surface,
    onSurface = Color(0xFF111216),
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = surface,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest,
    outline = outline,
    outlineVariant = surfaceContainerHighest,
)

private val DoomsdayDarkColors = tintedDarkColorScheme(
    primary = Color(0xFF2EE88A),
    onPrimary = Color(0xFF022614),
    primaryContainer = Color(0xFF0E3D27),
    onPrimaryContainer = Color(0xFFC2FBE0),
    secondary = Color(0xFFB0C2BC),
    tertiary = Color(0xFFF6C453),
    background = Color(0xFF090D0C),
    surface = Color(0xFF101715),
    surfaceVariant = Color(0xFF192421),
    onSurfaceVariant = Color(0xFF9AB2A9),
    surfaceContainer = Color(0xFF141E1B),
    surfaceContainerHigh = Color(0xFF1C2925),
    surfaceContainerHighest = Color(0xFF253530),
    outline = Color(0xFF334942),
)

private val DoomsdayLightColors = tintedLightColorScheme(
    primary = Color(0xFF0B7A45),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC6F5DC),
    onPrimaryContainer = Color(0xFF002412),
    secondary = Color(0xFF43544E),
    tertiary = Color(0xFFB57B0A),
    background = Color(0xFFF1F5F3),
    surface = Color(0xFFE5ECE8),
    surfaceVariant = Color(0xFFD5E0DA),
    onSurfaceVariant = Color(0xFF42544D),
    surfaceContainer = Color(0xFFDCE6E1),
    surfaceContainerHigh = Color(0xFFCFDBD5),
    surfaceContainerHighest = Color(0xFFC2D1CA),
    outline = Color(0xFF9EB3A9),
)

private val DunePart3DarkColors = tintedDarkColorScheme(
    primary = Color(0xFFF2B544),
    onPrimary = Color(0xFF281800),
    primaryContainer = Color(0xFF5A3709),
    onPrimaryContainer = Color(0xFFFFDF9E),
    secondary = Color(0xFFC98743),
    tertiary = Color(0xFF47C5FF),
    background = Color(0xFF0E0905),
    surface = Color(0xFF181009),
    surfaceVariant = Color(0xFF271A0E),
    onSurfaceVariant = Color(0xFFCBB194),
    surfaceContainer = Color(0xFF1F150C),
    surfaceContainerHigh = Color(0xFF2B1D11),
    surfaceContainerHighest = Color(0xFF382616),
    outline = Color(0xFF5A4028),
)

private val DunePart3LightColors = tintedLightColorScheme(
    primary = Color(0xFFB36B12),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0B2),
    onPrimaryContainer = Color(0xFF3A1E00),
    secondary = Color(0xFF8C5320),
    tertiary = Color(0xFF0277BD),
    background = Color(0xFFFBF3E6),
    surface = Color(0xFFF3E6D0),
    surfaceVariant = Color(0xFFE7D3B4),
    onSurfaceVariant = Color(0xFF5C4630),
    surfaceContainer = Color(0xFFECDBC0),
    surfaceContainerHigh = Color(0xFFE2CCA9),
    surfaceContainerHighest = Color(0xFFD7BC92),
    outline = Color(0xFFB99A70),
)

private val CrimsonDarkColors = tintedDarkColorScheme(
    primary = Color(0xFFFF3B5C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF7D1128),
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = Color(0xFFFF7A8A),
    tertiary = Color(0xFFFF9E80),
    background = Color(0xFF16070B),
    surface = Color(0xFF210B11),
    surfaceVariant = Color(0xFF30121B),
    onSurfaceVariant = Color(0xFFD6A8B2),
    surfaceContainer = Color(0xFF280F16),
    surfaceContainerHigh = Color(0xFF361620),
    surfaceContainerHighest = Color(0xFF451D29),
    outline = Color(0xFF592837),
)

private val CrimsonLightColors = tintedLightColorScheme(
    primary = Color(0xFFD61834),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD1DA),
    onPrimaryContainer = Color(0xFF45000D),
    secondary = Color(0xFFB43245),
    tertiary = Color(0xFFC2593F),
    background = Color(0xFFFFEFF2),
    surface = Color(0xFFFCE2E7),
    surfaceVariant = Color(0xFFF6CFD7),
    onSurfaceVariant = Color(0xFF6B3E47),
    surfaceContainer = Color(0xFFF9D9E0),
    surfaceContainerHigh = Color(0xFFF3C8D1),
    surfaceContainerHighest = Color(0xFFECB8C4),
    outline = Color(0xFFE09FAD),
)

private val OceanDarkColors = tintedDarkColorScheme(
    primary = Color(0xFF4DA6FF),
    onPrimary = Color(0xFF001A36),
    primaryContainer = Color(0xFF0F4580),
    onPrimaryContainer = Color(0xFFD4E8FF),
    secondary = Color(0xFF7BC0FF),
    tertiary = Color(0xFF5CE1E6),
    background = Color(0xFF07111E),
    surface = Color(0xFF0D1B2E),
    surfaceVariant = Color(0xFF162942),
    onSurfaceVariant = Color(0xFFA6C0DE),
    surfaceContainer = Color(0xFF122338),
    surfaceContainerHigh = Color(0xFF1B304D),
    surfaceContainerHighest = Color(0xFF253E61),
    outline = Color(0xFF314F7A),
)

private val OceanLightColors = tintedLightColorScheme(
    primary = Color(0xFF0064D2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCE2FF),
    onPrimaryContainer = Color(0xFF001C3F),
    secondary = Color(0xFF2B6CB0),
    tertiary = Color(0xFF007F91),
    background = Color(0xFFEDF4FF),
    surface = Color(0xFFE0ECFF),
    surfaceVariant = Color(0xFFCEE0FC),
    onSurfaceVariant = Color(0xFF3B5373),
    surfaceContainer = Color(0xFFD7E7FF),
    surfaceContainerHigh = Color(0xFFC6DCFC),
    surfaceContainerHighest = Color(0xFFB5D1FA),
    outline = Color(0xFF9BBFF0),
)

private val VioletDarkColors = tintedDarkColorScheme(
    primary = Color(0xFFB388FF),
    onPrimary = Color(0xFF1E084B),
    primaryContainer = Color(0xFF4C2594),
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCBB2FF),
    tertiary = Color(0xFFFF88D1),
    background = Color(0xFF10091E),
    surface = Color(0xFF19102E),
    surfaceVariant = Color(0xFF251942),
    onSurfaceVariant = Color(0xFFC1B2E6),
    surfaceContainer = Color(0xFF201538),
    surfaceContainerHigh = Color(0xFF2C1E4D),
    surfaceContainerHighest = Color(0xFF382761),
    outline = Color(0xFF49337A),
)

private val VioletLightColors = tintedLightColorScheme(
    primary = Color(0xFF6D28D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6D6FF),
    onPrimaryContainer = Color(0xFF23005C),
    secondary = Color(0xFF5B3FA8),
    tertiary = Color(0xFFAD287A),
    background = Color(0xFFF4EEFF),
    surface = Color(0xFFEAE0FF),
    surfaceVariant = Color(0xFFDDD0FC),
    onSurfaceVariant = Color(0xFF4D3E73),
    surfaceContainer = Color(0xFFE4D8FE),
    surfaceContainerHigh = Color(0xFFD8C6FC),
    surfaceContainerHighest = Color(0xFFCCB5FA),
    outline = Color(0xFFB79BE8),
)

private val EmeraldDarkColors = tintedDarkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF022619),
    primaryContainer = Color(0xFF0C5C41),
    onPrimaryContainer = Color(0xFFC7F9E5),
    secondary = Color(0xFF6EE7B7),
    tertiary = Color(0xFF5EEAD4),
    background = Color(0xFF06150F),
    surface = Color(0xFF0C2219),
    surfaceVariant = Color(0xFF153427),
    onSurfaceVariant = Color(0xFF9FD1BC),
    surfaceContainer = Color(0xFF112A20),
    surfaceContainerHigh = Color(0xFF193C2D),
    surfaceContainerHighest = Color(0xFF224D3A),
    outline = Color(0xFF2D634C),
)

private val EmeraldLightColors = tintedLightColorScheme(
    primary = Color(0xFF047857),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC3F4DF),
    onPrimaryContainer = Color(0xFF002116),
    secondary = Color(0xFF0F766E),
    tertiary = Color(0xFF0E7490),
    background = Color(0xFFECF9F2),
    surface = Color(0xFFDDF3E7),
    surfaceVariant = Color(0xFFCBEAD9),
    onSurfaceVariant = Color(0xFF335947),
    surfaceContainer = Color(0xFFD4EFE0),
    surfaceContainerHigh = Color(0xFFC2E5D2),
    surfaceContainerHighest = Color(0xFFB0DBC4),
    outline = Color(0xFF93CCA8),
)

private val AmberDarkColors = tintedDarkColorScheme(
    primary = Color(0xFFFBBF24),
    onPrimary = Color(0xFF281800),
    primaryContainer = Color(0xFF6E4806),
    onPrimaryContainer = Color(0xFFFFE7B0),
    secondary = Color(0xFFFCD34D),
    tertiary = Color(0xFFFB923C),
    background = Color(0xFF160F05),
    surface = Color(0xFF22180A),
    surfaceVariant = Color(0xFF332410),
    onSurfaceVariant = Color(0xFFD6BA90),
    surfaceContainer = Color(0xFF2B1E0D),
    surfaceContainerHigh = Color(0xFF3B2913),
    surfaceContainerHighest = Color(0xFF4A3519),
    outline = Color(0xFF614622),
)

private val AmberLightColors = tintedLightColorScheme(
    primary = Color(0xFFB45309),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB0),
    onPrimaryContainer = Color(0xFF331800),
    secondary = Color(0xFFA16207),
    tertiary = Color(0xFFC2410C),
    background = Color(0xFFFFF4E3),
    surface = Color(0xFFFCEAD0),
    surfaceVariant = Color(0xFFF7DCBA),
    onSurfaceVariant = Color(0xFF63482B),
    surfaceContainer = Color(0xFFFAE2C4),
    surfaceContainerHigh = Color(0xFFF5D5B0),
    surfaceContainerHighest = Color(0xFFEDC69B),
    outline = Color(0xFFDEB07C),
)

private val RoseDarkColors = tintedDarkColorScheme(
    primary = Color(0xFFFF6B9D),
    onPrimary = Color(0xFF2D0315),
    primaryContainer = Color(0xFF781941),
    onPrimaryContainer = Color(0xFFFFD8E6),
    secondary = Color(0xFFFF94B8),
    tertiary = Color(0xFFE879F9),
    background = Color(0xFF170810),
    surface = Color(0xFF240D19),
    surfaceVariant = Color(0xFF351526),
    onSurfaceVariant = Color(0xFFD9A6BF),
    surfaceContainer = Color(0xFF2C1120),
    surfaceContainerHigh = Color(0xFF3D192C),
    surfaceContainerHighest = Color(0xFF4D2138),
    outline = Color(0xFF632B49),
)

private val RoseLightColors = tintedLightColorScheme(
    primary = Color(0xFFBE185D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFCEE1),
    onPrimaryContainer = Color(0xFF3E001A),
    secondary = Color(0xFF9D174D),
    tertiary = Color(0xFF9333EA),
    background = Color(0xFFFFEEF5),
    surface = Color(0xFFFCE0EC),
    surfaceVariant = Color(0xFFF6CCE0),
    onSurfaceVariant = Color(0xFF6B3D54),
    surfaceContainer = Color(0xFFF9D6E6),
    surfaceContainerHigh = Color(0xFFF3C4D9),
    surfaceContainerHighest = Color(0xFFECB2CC),
    outline = Color(0xFFE097B9),
)

/**
 * True when the active [ColorScheme] has a chromatic accent rather than the
 * pure monochrome Classic dark/light palette.
 */
fun ColorScheme.isChromatic(): Boolean = primary != Color.White && primary != Color.Black

/**
 * Paints the app canvas with [ColorScheme.background] and, for chromatic
 * themes, an atmospheric top ambient glow tinted with the theme's accent so
 * every screen and Liquid Glass backdrop reflects the selected theme color.
 */
fun DrawScope.drawThemedCanvas(colorScheme: ColorScheme) {
    drawRect(colorScheme.background)
    if (!colorScheme.isChromatic()) return
    val dark = colorScheme.background.luminance() < 0.5f
    val topGlow = colorScheme.primaryContainer.copy(alpha = if (dark) 0.42f else 0.34f)
    val accentGlow = colorScheme.primary.copy(alpha = if (dark) 0.12f else 0.08f)
    drawRect(
        brush = Brush.verticalGradient(
            0f to topGlow,
            0.38f to colorScheme.primaryContainer.copy(alpha = if (dark) 0.14f else 0.10f),
            0.72f to Color.Transparent,
            endY = size.height * 0.72f,
        ),
    )
    val radius = maxOf(size.width, size.height) * 0.75f
    if (radius > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                0f to accentGlow,
                0.65f to Color.Transparent,
                center = Offset(size.width * 0.5f, size.height * 0.06f),
                radius = radius,
            ),
        )
    }
}

/**
 * Dual-tone preview swatch colors for [AppThemeColor] pickers in Settings,
 * kept alongside the palette definitions so no Composable hardcodes hex values.
 */
data class ThemeColorSwatch(
    val primary: Color,
    val surface: Color,
    val secondary: Color,
)

@Composable
fun AppThemeColor.swatchColors(darkTheme: Boolean): ThemeColorSwatch {
    val scheme = resolveColorScheme(darkTheme = darkTheme, themeColor = this)
    return when (this) {
        AppThemeColor.DEFAULT -> ThemeColorSwatch(
            primary = if (darkTheme) Color.White else Color.Black,
            surface = if (darkTheme) Color(0xFF1C1C1E) else Color(0xFFE5E5EA),
            secondary = if (darkTheme) Color(0xFF8E8E93) else Color(0xFF6E6E73),
        )
        AppThemeColor.DOOMSDAY -> ThemeColorSwatch(
            primary = scheme.primary,
            surface = scheme.surfaceVariant,
            secondary = scheme.secondary,
        )
        AppThemeColor.DUNE_PART_3 -> ThemeColorSwatch(
            primary = scheme.primary,
            surface = scheme.surfaceVariant,
            secondary = scheme.tertiary,
        )
        else -> ThemeColorSwatch(
            primary = scheme.primary,
            surface = scheme.surfaceVariant,
            secondary = scheme.tertiary,
        )
    }
}

/**
 * Resolves a local [ColorScheme] override for a specific [JukeboxTheme].
 * [JukeboxTheme.DOOMSDAY] adopts the forged Latverian emerald & dark steel palette
 * regardless of the app-wide theme so the Jukebox backdrop reads clearly in any mode.
 */
fun jukeboxColorScheme(theme: JukeboxTheme, fallback: ColorScheme): ColorScheme = when (theme) {
    JukeboxTheme.DOOMSDAY -> DoomsdayDarkColors
    else -> fallback
}

/** Preview swatch color for each [JukeboxTheme] tile inside the Jukebox Party Style picker. */
fun jukeboxThemeSwatch(theme: JukeboxTheme): Color = when (theme) {
    JukeboxTheme.MIDNIGHT -> Color(0xFF7C9CFF)
    JukeboxTheme.NEON -> Color(0xFFC084FC)
    JukeboxTheme.SUNSET -> Color(0xFFFB923C)
    JukeboxTheme.EMERALD -> Color(0xFF34D399)
    JukeboxTheme.DOOMSDAY -> DoomsdayDarkColors.primary
}

@Composable
private fun resolveColorScheme(darkTheme: Boolean, themeColor: AppThemeColor): ColorScheme {
    if (themeColor == AppThemeColor.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        return if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return when (themeColor) {
        AppThemeColor.DEFAULT, AppThemeColor.DYNAMIC -> if (darkTheme) ClassicDarkColors else ClassicLightColors
        AppThemeColor.DOOMSDAY -> if (darkTheme) DoomsdayDarkColors else DoomsdayLightColors
        AppThemeColor.DUNE_PART_3 -> if (darkTheme) DunePart3DarkColors else DunePart3LightColors
        AppThemeColor.CRIMSON -> if (darkTheme) CrimsonDarkColors else CrimsonLightColors
        AppThemeColor.OCEAN -> if (darkTheme) OceanDarkColors else OceanLightColors
        AppThemeColor.VIOLET -> if (darkTheme) VioletDarkColors else VioletLightColors
        AppThemeColor.EMERALD -> if (darkTheme) EmeraldDarkColors else EmeraldLightColors
        AppThemeColor.AMBER -> if (darkTheme) AmberDarkColors else AmberLightColors
        AppThemeColor.ROSE -> if (darkTheme) RoseDarkColors else RoseLightColors
        AppThemeColor.SUNSET -> if (darkTheme) SunsetDarkColors else SunsetLightColors
        AppThemeColor.CYBER -> if (darkTheme) CyberDarkColors else CyberLightColors
    }
}

private val SunsetDarkColors = tintedDarkColorScheme(
    primary = Color(0xFFFF7A59),
    onPrimary = Color(0xFF2B0802),
    primaryContainer = Color(0xFF7A2614),
    onPrimaryContainer = Color(0xFFFFDDD4),
    secondary = Color(0xFFFFA552),
    tertiary = Color(0xFFFF5C8A),
    background = Color(0xFF160B09),
    surface = Color(0xFF23110E),
    surfaceVariant = Color(0xFF341A15),
    onSurfaceVariant = Color(0xFFDAB1A6),
    surfaceContainer = Color(0xFF2A1410),
    surfaceContainerHigh = Color(0xFF3B1D17),
    surfaceContainerHighest = Color(0xFF4B251D),
    outline = Color(0xFF633228),
)

private val SunsetLightColors = tintedLightColorScheme(
    primary = Color(0xFFC2410C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDD2),
    onPrimaryContainer = Color(0xFF3A0E00),
    secondary = Color(0xFFEA580C),
    tertiary = Color(0xFFDB2777),
    background = Color(0xFFFFF7F4),
    surface = Color(0xFFFFEEE8),
    surfaceVariant = Color(0xFFFBDCD2),
    onSurfaceVariant = Color(0xFF6F3B2B),
    surfaceContainer = Color(0xFFFCE3DA),
    surfaceContainerHigh = Color(0xFFF6D0C3),
    surfaceContainerHighest = Color(0xFFEEBFB0),
    outline = Color(0xFFDEA896),
)

private val CyberDarkColors = tintedDarkColorScheme(
    primary = Color(0xFF22D3EE),
    onPrimary = Color(0xFF002026),
    primaryContainer = Color(0xFF0B4F5C),
    onPrimaryContainer = Color(0xFFCFFAFE),
    secondary = Color(0xFF38BDF8),
    tertiary = Color(0xFFA78BFA),
    background = Color(0xFF060E12),
    surface = Color(0xFF0B181F),
    surfaceVariant = Color(0xFF132630),
    onSurfaceVariant = Color(0xFF9AC5D1),
    surfaceContainer = Color(0xFF0F1F28),
    surfaceContainerHigh = Color(0xFF162C38),
    surfaceContainerHighest = Color(0xFF1E3947),
    outline = Color(0xFF284D60),
)

private val CyberLightColors = tintedLightColorScheme(
    primary = Color(0xFF0E7490),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFFAFE),
    onPrimaryContainer = Color(0xFF002028),
    secondary = Color(0xFF0284C7),
    tertiary = Color(0xFF7C3AED),
    background = Color(0xFFF2FCFE),
    surface = Color(0xFFE3F7FA),
    surfaceVariant = Color(0xFFCDEEF3),
    onSurfaceVariant = Color(0xFF24525D),
    surfaceContainer = Color(0xFFD5F1F6),
    surfaceContainerHigh = Color(0xFFBDE6EE),
    surfaceContainerHighest = Color(0xFFA5DCE6),
    outline = Color(0xFF83C6D4),
)

/**
 * SF Pro Display, the face Apple Music itself is set in, drawn one weight
 * lighter than it is asked for.
 *
 * Measured against Apple Music's own screens, every weight here came out a
 * cut heavier than the same text there: its titles are Semibold where these
 * asked for Bold, its metadata Medium where these asked for Semibold. The
 * shift is made once, in the family, so it reaches the type scale and every
 * weight set in place alike and keeps the steps between them: Heavy draws
 * Bold, Bold draws Semibold, Semibold draws Medium, Medium draws Regular.
 * Regular stays Regular — no lighter cut is bundled, and Apple's body text is
 * Regular too. A FontWeight in this app therefore names the step it sits at in
 * the scale, not the cut it draws.
 *
 * Compose synthesises nothing, so a weight outside these falls back to the
 * nearest one listed.
 */
val SFProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_regular, FontWeight.W500),
    Font(R.font.sf_pro_display_medium, FontWeight.W600),
    Font(R.font.sf_pro_display_semibold, FontWeight.W700),
    Font(R.font.sf_pro_display_bold, FontWeight.W800),
)

/*
 * Letter spacing measured off Apple Music's own screens: the spacing the
 * bundled Display cut needs, at the weight it draws, to set a line to the
 * width Apple sets it. Apple sets text under 20pt in SF Pro Text, which is
 * spaced looser than Display, so the small sizes open up — about +0.25 to
 * +0.4 at 12 to 14 — and the spacing closes as the size grows, to just under
 * nothing for semibold titles at 18 to 24. The large titles had nothing to
 * measure against and follow the same trend.
 */
private val BitChordTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = 0.05.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp, letterSpacing = 0.2.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp, letterSpacing = 0.25.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp, letterSpacing = 0.3.sp),
).withFamily(SFProDisplay)

/**
 * SF Pro Display as the app first shipped it, before [SFProDisplay] moved every
 * weight a cut lighter: each weight draws its own cut, Heavy included. Kept for
 * [AppFont.LEGACY].
 */
val SFProDisplayLegacy = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
    Font(R.font.sf_pro_display_heavy, FontWeight.W800),
)

// Heavy, tight typography — the original scale [AppFont.LEGACY] restores.
private val LegacyTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.8).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp),
).withFamily(SFProDisplayLegacy)

/**
 * Vazirmatn for Persian UI, where SF Pro Display lacks Arabic-script glyphs.
 * Letter spacing stays at 0 so cursive Persian letters stay joined cleanly.
 */
val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.W400),
    Font(R.font.vazirmatn_medium, FontWeight.W500),
    Font(R.font.vazirmatn_semibold, FontWeight.W600),
    Font(R.font.vazirmatn_bold, FontWeight.W700),
    Font(R.font.vazirmatn_extrabold, FontWeight.W800),
)

private val VazirmatnTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp),
).withFamily(Vazirmatn)

/** Applies [family] to every style in the scale, so nothing is left on Roboto. */
private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

@Composable
fun BitChordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeColor: AppThemeColor = AppThemeColor.DEFAULT,
    font: AppFont = AppFont.DEFAULT,
    content: @Composable () -> Unit,
) {
    val isPersian = LocalConfiguration.current.locales.get(0)?.language == "fa"
    MaterialTheme(
        colorScheme = resolveColorScheme(darkTheme = darkTheme, themeColor = themeColor),
        typography = when {
            isPersian -> VazirmatnTypography
            font == AppFont.LEGACY -> LegacyTypography
            else -> BitChordTypography
        },
        content = content,
    )
}

/**
 * Draws the status and navigation bar glyphs dark or light.
 *
 * `enableEdgeToEdge()` decides this from the *system* dark-mode setting, which
 * is the wrong input the moment the in-app theme disagrees with it: Light theme
 * on a phone in dark mode left white icons on a white bar, invisible. The bars
 * have to follow the content the app is actually painting. The player supplies
 * its own stable light-icon value and paints contrast behind it; every other
 * surface follows the theme. Hence a parameter rather than reading it here.
 */
@Composable
fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = findWindow(view) ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = dark
            isAppearanceLightNavigationBars = dark
        }
    }
}

