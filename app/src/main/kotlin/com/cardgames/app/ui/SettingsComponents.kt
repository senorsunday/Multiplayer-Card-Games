package com.cardgames.app.ui

import androidx.compose.runtime.Composable
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.core.catalog.AppLocaleOption
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.RegionalSuitSkin

// Settings the Android app and the web build share (:web compiles this file).

/** The app's language: the device's own, or one of the shipped ones. */
@Composable
fun LanguageSettings(languageTag: String, detectedSystemLocale: AppLocaleOption, onSelect: (String) -> Unit) {
    val strings = LocalAppStrings.current
    val locales = CatalogLocalizationRegistry.supportedLocales
    SettingsGroup(title = strings.language, icon = AppIcons.Language, description = strings.followSystemSubtitle) {
        ChoiceField(
            label = strings.language,
            options = listOf(CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG) + locales.map { it.code },
            selected = locales.firstOrNull { it.code.equals(languageTag, ignoreCase = true) }?.code
                ?: CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG,
            optionLabel = { tag ->
                locales.firstOrNull { it.code == tag }?.nativeLabel
                    ?: "${strings.systemDefault} (${detectedSystemLocale.nativeLabel})"
            },
            onSelect = onSelect,
            showLabel = false
        )
    }
}

/** Theme, card faces, felt and card backs. */
@Composable
fun AppearanceSettings(
    themeMode: AppThemeMode,
    skin: RegionalSuitSkin,
    felt: TableFeltTheme,
    cardBack: CardBackPattern,
    onThemeMode: (AppThemeMode) -> Unit,
    onSkin: (RegionalSuitSkin) -> Unit,
    onFelt: (TableFeltTheme) -> Unit,
    onCardBack: (CardBackPattern) -> Unit
) {
    val loc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    ChoiceField(
        label = strings.themeAppearance,
        options = AppThemeMode.entries,
        selected = themeMode,
        optionLabel = {
            GameplayLocalization.settings(
                when (it) {
                    AppThemeMode.SYSTEM -> "themeSystem"
                    AppThemeMode.DARK -> "themeDark"
                    AppThemeMode.LIGHT -> "themeLight"
                },
                loc
            )
        },
        onSelect = onThemeMode
    )
    AccessibleSwitchRow(
        title = strings.colorblindSuits,
        subtitle = GameplayLocalization.settings("colorblindSub", loc),
        checked = skin == RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST || skin == RegionalSuitSkin.FOUR_COLOR_TOURNAMENT,
        onCheckedChange = { onSkin(if (it) RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST else RegionalSuitSkin.FRENCH_CLASSIC) }
    )
    ChoiceField(
        label = GameplayLocalization.settings("regionalSuitSkin", loc),
        options = RegionalSuitSkin.entries,
        selected = skin,
        optionLabel = { option ->
            val fallback = option.name.lowercase().split("_").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            GameplayLocalization.skinName(option.name, loc, fallback)
        },
        onSelect = onSkin
    )
    ChoiceField(
        label = GameplayLocalization.settings("tableFeltTheme", loc),
        options = TableFeltTheme.entries,
        selected = felt,
        optionLabel = { GameplayLocalization.feltThemeName(it.name, loc, it.defaultLabel) },
        onSelect = onFelt
    )
    ChoiceField(
        label = GameplayLocalization.settings("cardBackPattern", loc),
        options = CardBackPattern.entries,
        selected = cardBack,
        optionLabel = { GameplayLocalization.cardBackName(it.name, loc, it.defaultLabel) },
        onSelect = onCardBack
    )
}

/** How long AI Players pause before they act. The table can set other speeds, so the nearest one shows. */
@Composable
fun AiPaceField(paceMs: Long, onSelect: (Long) -> Unit) {
    val loc = LocalAppLocale.current.code
    val choices = listOf(750L to "paceRelaxed", 380L to "paceNormal", 120L to "paceFast")
    ChoiceField(
        label = GameplayLocalization.settings("paceLabel", loc),
        options = choices.map { it.first },
        selected = choices.minBy { kotlin.math.abs(it.first - paceMs) }.first,
        optionLabel = { ms -> GameplayLocalization.settings(choices.first { it.first == ms }.second, loc) },
        onSelect = onSelect
    )
}
