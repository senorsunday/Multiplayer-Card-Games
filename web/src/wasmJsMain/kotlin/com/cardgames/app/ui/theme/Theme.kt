package com.cardgames.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.font.FontFamily
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme

/**
 * Browser counterpart of the Android `Theme.kt`: the same tokens (ThemeTokens.kt is shared), with
 * the bundled OFL fonts loaded from the site at start-up instead of Android resources.
 */
object WebFonts {
    var display: FontFamily = FontFamily.Serif
    var body: FontFamily = FontFamily.SansSerif
}

val DisplayFontFamily: FontFamily get() = WebFonts.display

val BodyFontFamily: FontFamily get() = WebFonts.body

@Composable
fun CardGamesTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    highContrast: Boolean = false,
    reduceMotion: Boolean = false,
    feltTheme: TableFeltTheme = TableFeltTheme.EMERALD_FELT,
    cardBackPattern: CardBackPattern = CardBackPattern.CLASSIC_LATTICE,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    CompositionLocalProvider(
        LocalReduceMotion provides (reduceMotion || prefersReducedMotion()),
        LocalHighContrast provides highContrast,
        LocalTableFeltTheme provides feltTheme,
        LocalCardBackPattern provides cardBackPattern
    ) {
        MaterialTheme(
            colorScheme = feltColorScheme(feltTheme, useDark, highContrast),
            typography = CardGamesTypography,
            shapes = CardGamesShapes,
            content = content
        )
    }
}

@JsFun("() => !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches)")
private external fun prefersReducedMotion(): Boolean
