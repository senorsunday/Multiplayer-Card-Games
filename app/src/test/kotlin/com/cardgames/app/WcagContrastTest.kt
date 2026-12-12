package com.cardgames.app

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.app.ui.theme.DarkTabletopColors
import com.cardgames.app.ui.theme.HighContrastDarkColors
import com.cardgames.app.ui.theme.HighContrastLightColors
import com.cardgames.app.ui.theme.LightTabletopColors
import com.cardgames.app.ui.theme.feltColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class WcagContrastTest {

    private fun relativeLuminance(color: Color): Double {
        fun lin(c: Float): Double =
            if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * lin(color.red) + 0.7152 * lin(color.green) + 0.7152 * 0.0 + 0.0722 * lin(color.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    private fun assertSchemeContrast(name: String, scheme: ColorScheme, minRatio: Double) {
        val pairs = listOf(
            "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
            "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
            "onSecondary/secondary" to (scheme.onSecondary to scheme.secondary),
            "onSecondaryContainer/secondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
            "onTertiary/tertiary" to (scheme.onTertiary to scheme.tertiary),
            "onTertiaryContainer/tertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
            "onBackground/background" to (scheme.onBackground to scheme.background),
            "onSurface/surface" to (scheme.onSurface to scheme.surface),
            "onSurfaceVariant/surfaceVariant" to (scheme.onSurfaceVariant to scheme.surfaceVariant),
            "onError/error" to (scheme.onError to scheme.error),
            "onErrorContainer/errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
            "inverseOnSurface/inverseSurface" to (scheme.inverseOnSurface to scheme.inverseSurface)
        )
        for ((label, pair) in pairs) {
            val ratio = contrastRatio(pair.first, pair.second)
            assertTrue(
                "$name $label contrast ${"%.2f".format(ratio)}:1 < $minRatio:1",
                ratio >= minRatio
            )
        }
    }

    @Test
    fun standardSchemesMeetWcagAA() {
        assertSchemeContrast("LightTabletop", LightTabletopColors, 4.5)
        assertSchemeContrast("DarkTabletop", DarkTabletopColors, 4.5)
    }

    @Test
    fun allFeltThemesMeetWcagAAInLightAndDark() {
        for (felt in TableFeltTheme.entries) {
            assertSchemeContrast("${felt.name}-Light", feltColorScheme(felt, useDark = false, highContrast = false), 4.5)
            assertSchemeContrast("${felt.name}-Dark", feltColorScheme(felt, useDark = true, highContrast = false), 4.5)
        }
    }

    @Test
    fun highContrastSchemesMeetWcagAAA() {
        assertSchemeContrast("HighContrastLight", HighContrastLightColors, 7.0)
        assertSchemeContrast("HighContrastDark", HighContrastDarkColors, 7.0)
    }
}
