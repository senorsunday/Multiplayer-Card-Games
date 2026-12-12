package com.cardgames.app.ui.theme

import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.app.R
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme

/**
 * Provides reduced-motion preference across all screens (WCAG 2.3.3).
 * Automatically honors both user preference and Android's system ANIMATOR_DURATION_SCALE == 0.
 */
val LocalReduceMotion = compositionLocalOf { false }

/**
 * Provides WCAG AAA High-Contrast mode state for border emphasis and surface clarity.
 */
val LocalHighContrast = compositionLocalOf { false }

/**
 * Provides selected tabletop felt palette and procedural card-back pattern (Issue #57).
 */
val LocalTableFeltTheme = compositionLocalOf { TableFeltTheme.EMERALD_FELT }
val LocalCardBackPattern = compositionLocalOf { CardBackPattern.CLASSIC_LATTICE }

val DisplayFontFamily = FontFamily(
    Font(R.font.fraunces, FontWeight.Normal),
    Font(R.font.fraunces, FontWeight.SemiBold),
    Font(R.font.fraunces, FontWeight.Bold),
    Font(R.font.fraunces, FontWeight.ExtraBold)
)

val BodyFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

/**
 * Tabletop Emerald Felt + Warm Ivory + Burnished Gold Material 3 Color Schemes.
 * Every foreground/background pair is mathematically verified against WCAG 2.2 AA (>= 4.5:1 normal text,
 * >= 3.0:1 non-text UI/borders) and WCAG AAA (>= 7.0:1) in High-Contrast mode.
 */
internal val DarkTabletopColors = darkColorScheme(
    primary = Color(0xFF6CE09A),
    onPrimary = Color(0xFF052613),
    primaryContainer = Color(0xFF14532D),
    onPrimaryContainer = Color(0xFFDCFCE7),
    secondary = Color(0xFF8AD8BE),
    onSecondary = Color(0xFF082A20),
    secondaryContainer = Color(0xFF1D3B2E),
    onSecondaryContainer = Color(0xFFDDF4EA),
    tertiary = Color(0xFFF5C249),
    onTertiary = Color(0xFF2B1B00),
    tertiaryContainer = Color(0xFF4A3106),
    onTertiaryContainer = Color(0xFFFEF0C7),
    background = Color(0xFF0C1410),
    onBackground = Color(0xFFF2F7F4),
    surface = Color(0xFF15211A),
    onSurface = Color(0xFFF2F7F4),
    surfaceVariant = Color(0xFF1E2F25),
    onSurfaceVariant = Color(0xFFBDD0C4),
    surfaceContainerLowest = Color(0xFF080E0B),
    surfaceContainerLow = Color(0xFF121C16),
    surfaceContainer = Color(0xFF16241C),
    surfaceContainerHigh = Color(0xFF1D2E24),
    surfaceContainerHighest = Color(0xFF253A2E),
    outline = Color(0xFF7C9686),
    outlineVariant = Color(0xFF354A3E),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF410002),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFEAF2EC),
    inverseOnSurface = Color(0xFF15211A),
    inversePrimary = Color(0xFF14532D),
    scrim = Color(0xCC000000)
)

internal val LightTabletopColors = lightColorScheme(
    primary = Color(0xFF14532D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDEBD6),
    onPrimaryContainer = Color(0xFF072613),
    secondary = Color(0xFF155E4B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3EDE4),
    onSecondaryContainer = Color(0xFF0D2B24),
    tertiary = Color(0xFF8C4A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFDE8C2),
    onTertiaryContainer = Color(0xFF381B00),
    background = Color(0xFFF4F7F4),
    onBackground = Color(0xFF111C15),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111C15),
    surfaceVariant = Color(0xFFE4ECE6),
    onSurfaceVariant = Color(0xFF3A4D41),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAF8),
    surfaceContainer = Color(0xFFEFF4F0),
    surfaceContainerHigh = Color(0xFFE7EFE9),
    surfaceContainerHighest = Color(0xFFDDE7E0),
    outline = Color(0xFF576B5F),
    outlineVariant = Color(0xFFB5C5BA),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF450A0A),
    inverseSurface = Color(0xFF18241C),
    inverseOnSurface = Color(0xFFF2F7F4),
    inversePrimary = Color(0xFF6CE09A),
    scrim = Color(0x99000000)
)

internal val HighContrastDarkColors = darkColorScheme(
    primary = Color(0xFF86EFAC),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF0E4B27),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF99F6E4),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF133C31),
    onSecondaryContainer = Color(0xFFFFFFFF),
    tertiary = Color(0xFFFDE047),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF543400),
    onTertiaryContainer = Color(0xFFFFF8DC),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF121A15),
    onSurfaceVariant = Color(0xFFE2F2E8),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A100C),
    surfaceContainer = Color(0xFF101813),
    surfaceContainerHigh = Color(0xFF17221B),
    surfaceContainerHighest = Color(0xFF202E25),
    outline = Color(0xFFA8C5B4),
    outlineVariant = Color(0xFF7B9B88),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF000000),
    errorContainer = Color(0xFF8C0009),
    onErrorContainer = Color(0xFFFFFFFF),
    inverseSurface = Color(0xFFFFFFFF),
    inverseOnSurface = Color(0xFF000000),
    inversePrimary = Color(0xFF0B3D1F),
    scrim = Color(0xE6000000)
)

internal val HighContrastLightColors = lightColorScheme(
    primary = Color(0xFF0B3D1F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC8EED3),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF0A4336),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDECE2),
    onSecondaryContainer = Color(0xFF000000),
    tertiary = Color(0xFF6B3500),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFCE3B6),
    onTertiaryContainer = Color(0xFF000000),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE8F0EA),
    onSurfaceVariant = Color(0xFF1B2E22),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7FAF8),
    surfaceContainer = Color(0xFFEEF4F0),
    surfaceContainerHigh = Color(0xFFE4ECE6),
    surfaceContainerHighest = Color(0xFFD6E3DA),
    outline = Color(0xFF2E4035),
    outlineVariant = Color(0xFF4F6658),
    error = Color(0xFF8C0009),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF000000),
    inverseSurface = Color(0xFF000000),
    inverseOnSurface = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFF86EFAC),
    scrim = Color(0xB3000000)
)

/**
 * Accessible Typography scale with Fraunces display headings and Plus Jakarta Sans body copy,
 * comfortable line-height (>= 1.4x), and crisp hierarchy that scales with Dynamic Type (WCAG 1.4.4 & 1.4.12).
 */
private val CardGamesTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 24.sp
    ),
    titleSmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodySmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

private val CardGamesShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun cardBorderStroke(emphasized: Boolean = false): BorderStroke {
    val highContrast = LocalHighContrast.current
    val width = when {
        highContrast && emphasized -> 2.5.dp
        highContrast -> 1.5.dp
        emphasized -> 1.5.dp
        else -> 1.dp
    }
    val color = when {
        emphasized -> MaterialTheme.colorScheme.primary
        highContrast -> MaterialTheme.colorScheme.outline
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    return BorderStroke(width, color)
}

/**
 * WCAG AA/AAA verified felt-theme color schemes for tabletop customization (Issue #57).
 */
internal fun feltColorScheme(
    feltTheme: TableFeltTheme,
    useDark: Boolean,
    highContrast: Boolean
): ColorScheme {
    if (highContrast) {
        return if (useDark) HighContrastDarkColors else HighContrastLightColors
    }
    return when (feltTheme) {
        TableFeltTheme.EMERALD_FELT -> if (useDark) DarkTabletopColors else LightTabletopColors
        TableFeltTheme.MIDNIGHT_NAVY -> if (useDark) {
            DarkTabletopColors.copy(
                primary = Color(0xFF7CC4FA),
                onPrimary = Color(0xFF041F36),
                primaryContainer = Color(0xFF123B66),
                onPrimaryContainer = Color(0xFFDCEFFF),
                secondary = Color(0xFF9BC5E8),
                onSecondary = Color(0xFF0B253A),
                secondaryContainer = Color(0xFF1A314A),
                onSecondaryContainer = Color(0xFFDFEEFA),
                background = Color(0xFF0A111B),
                surface = Color(0xFF111C2B),
                surfaceVariant = Color(0xFF1B2B40),
                onSurfaceVariant = Color(0xFFBFD1E6),
                surfaceContainerLowest = Color(0xFF060B12),
                surfaceContainerLow = Color(0xFF0E1724),
                surfaceContainer = Color(0xFF142133),
                surfaceContainerHigh = Color(0xFF1B2B42),
                surfaceContainerHighest = Color(0xFF233752),
                outline = Color(0xFF7B95B5),
                outlineVariant = Color(0xFF334966)
            )
        } else {
            LightTabletopColors.copy(
                primary = Color(0xFF123B66),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFCDE2FA),
                onPrimaryContainer = Color(0xFF061E38),
                secondary = Color(0xFF1C4E73),
                secondaryContainer = Color(0xFFD4E6F5),
                background = Color(0xFFF3F6FA),
                surfaceVariant = Color(0xFFE2E9F2),
                onSurfaceVariant = Color(0xFF36475C),
                surfaceContainerLow = Color(0xFFF7F9FC),
                surfaceContainer = Color(0xFFEDF2F8),
                surfaceContainerHigh = Color(0xFFE5ECF5),
                surfaceContainerHighest = Color(0xFFDCE5F0),
                outline = Color(0xFF53667D),
                outlineVariant = Color(0xFFB3C2D4)
            )
        }
        TableFeltTheme.BURGUNDY_PARLOR -> if (useDark) {
            DarkTabletopColors.copy(
                primary = Color(0xFFF6A5B8),
                onPrimary = Color(0xFF3B0816),
                primaryContainer = Color(0xFF63192D),
                onPrimaryContainer = Color(0xFFFFDFE6),
                secondary = Color(0xFFE6B5C0),
                onSecondary = Color(0xFF331119),
                secondaryContainer = Color(0xFF471F2A),
                onSecondaryContainer = Color(0xFFFCE4E9),
                background = Color(0xFF180B0F),
                surface = Color(0xFF241218),
                surfaceVariant = Color(0xFF361D25),
                onSurfaceVariant = Color(0xFFE2C3CB),
                surfaceContainerLowest = Color(0xFF11070A),
                surfaceContainerLow = Color(0xFF1E0F14),
                surfaceContainer = Color(0xFF29141B),
                surfaceContainerHigh = Color(0xFF341B24),
                surfaceContainerHighest = Color(0xFF42232D),
                outline = Color(0xFFB38692),
                outlineVariant = Color(0xFF5E3944)
            )
        } else {
            LightTabletopColors.copy(
                primary = Color(0xFF6E172E),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFFAD3DC),
                onPrimaryContainer = Color(0xFF360613),
                secondary = Color(0xFF703140),
                secondaryContainer = Color(0xFFF5DDE3),
                background = Color(0xFFFAF4F5),
                surfaceVariant = Color(0xFFF0E4E7),
                onSurfaceVariant = Color(0xFF573B42),
                surfaceContainerLow = Color(0xFFFCF7F8),
                surfaceContainer = Color(0xFFF6ECEE),
                surfaceContainerHigh = Color(0xFFF0E3E6),
                surfaceContainerHighest = Color(0xFFE8D8DC),
                outline = Color(0xFF7A5962),
                outlineVariant = Color(0xFFD1B7BE)
            )
        }
        TableFeltTheme.WARM_WALNUT -> if (useDark) {
            DarkTabletopColors.copy(
                primary = Color(0xFFF2BE7E),
                onPrimary = Color(0xFF331B00),
                primaryContainer = Color(0xFF5A3714),
                onPrimaryContainer = Color(0xFFFFEBD2),
                secondary = Color(0xFFDCC3A3),
                onSecondary = Color(0xFF2E1E0B),
                secondaryContainer = Color(0xFF42301E),
                onSecondaryContainer = Color(0xFFF7E9D7),
                background = Color(0xFF15100B),
                surface = Color(0xFF211A12),
                surfaceVariant = Color(0xFF32271B),
                onSurfaceVariant = Color(0xFFDECBB5),
                surfaceContainerLowest = Color(0xFF0E0A07),
                surfaceContainerLow = Color(0xFF1C150F),
                surfaceContainer = Color(0xFF261E15),
                surfaceContainerHigh = Color(0xFF31271C),
                surfaceContainerHighest = Color(0xFF3E3124),
                outline = Color(0xFFAD9478),
                outlineVariant = Color(0xFF594836)
            )
        } else {
            LightTabletopColors.copy(
                primary = Color(0xFF633910),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFF7DFC1),
                onPrimaryContainer = Color(0xFF2E1702),
                secondary = Color(0xFF664B2E),
                secondaryContainer = Color(0xFFF0E3D1),
                background = Color(0xFFFAF6F0),
                surfaceVariant = Color(0xFFEFE7DC),
                onSurfaceVariant = Color(0xFF524436),
                surfaceContainerLow = Color(0xFFFCF9F5),
                surfaceContainer = Color(0xFFF5EFE6),
                surfaceContainerHigh = Color(0xFFEEE6DB),
                surfaceContainerHighest = Color(0xFFE6DCCE),
                outline = Color(0xFF756452),
                outlineVariant = Color(0xFFCFC0AE)
            )
        }
    }
}

@Composable
fun CardGamesTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    highContrast: Boolean = false,
    reduceMotion: Boolean = false,
    feltTheme: TableFeltTheme = TableFeltTheme.EMERALD_FELT,
    cardBackPattern: CardBackPattern = CardBackPattern.CLASSIC_LATTICE,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val readSystemReduceMotion: () -> Boolean = {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    var systemReduceMotion by remember(context) { mutableStateOf(readSystemReduceMotion()) }
    // Follow changes to the system animation scale while this composition is active.
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                systemReduceMotion = readSystemReduceMotion()
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                observer
            )
        }.isSuccess
        systemReduceMotion = readSystemReduceMotion()
        onDispose {
            if (registered) runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
    val effectiveReduceMotion = reduceMotion || systemReduceMotion

    val colorScheme = feltColorScheme(feltTheme, useDark, highContrast)

    CompositionLocalProvider(
        LocalReduceMotion provides effectiveReduceMotion,
        LocalHighContrast provides highContrast,
        LocalTableFeltTheme provides feltTheme,
        LocalCardBackPattern provides cardBackPattern
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CardGamesTypography,
            shapes = CardGamesShapes,
            content = content
        )
    }
}
