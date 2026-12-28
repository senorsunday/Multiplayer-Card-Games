package com.cardgames.core.tutorial

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.FairPlayMode
import com.cardgames.core.platform.Synchronized

/** The texts of a game's lesson that only the lesson shows. The rest of it comes from the catalog's translations. */
internal data class LessonTexts(
    val turnExample: String,
    val signatureRuleDetail: String,
    val signatureExample: String,
    val scoringExample: String,
    val strategyTip: String,
    val commonMistakes: List<String>
)

/**
 * The lessons in the 13 languages other than English, from `catalog/i18n/lessons/<lang>.json`. The English
 * ones are the blueprints in this package, and stand in for a text that isn't there.
 */
object LessonLocalization {
    private val cache = HashMap<String, Map<String, LessonTexts>>()

    /** Where the lessons in [languageCode] are, or null for English, which is built in. */
    fun resourcePath(languageCode: String): String? =
        if (languageCode == "en") null else "catalog/i18n/lessons/$languageCode.json"

    /** A sentence that every lesson shares. These are in the gameplay bundles, in English too. */
    internal fun text(key: String, localeTag: String, vararg args: Any?): String =
        GameplayLocalization.ui("lesson.$key", localeTag, *args)

    internal fun practiceButton(localeTag: String): String = GameplayLocalization.ui("tutorialStartPractice", localeTag)

    internal fun fairPlayBadge(mode: FairPlayMode, localeTag: String): String =
        GameplayLocalization.fairPlayBadge(mode.name, localeTag, mode.shortBadge)

    /** How the devices at a table with [seats] Seats share a Deal. */
    internal fun fairPlay(mode: FairPlayMode, seats: Int, localeTag: String): String = text(
        "fairPlayFormat", localeTag, "$seats", GameplayLocalization.fairPlayTitle(mode.name, localeTag, mode.title),
        GameplayLocalization.fairPlayExplanation(mode.name, localeTag, mode.plainEnglishExplanation)
    )

    // Cards (Q♠), what is worked out with them or numbers (A=11, J(20)-9(14), 10 + 2) and signed numbers (+26).
    private const val TOKEN = "[A-Z0-9♠♥♦♣]+(?:[.,][0-9]+)*(?:\\([0-9]+\\))?"
    private val leftToRight = Regex("[-+−]?$TOKEN(?:\\s?[-–+×=<>/]\\s?$TOKEN)*")

    /**
     * Keeps cards, sums and signed numbers in the order they are written when [text] reads from right to left:
     * without this, "3 > 2 > A > K" or "+26" comes apart there. Ranges such as 2–10 follow the sentence.
     */
    internal fun isolateLtr(text: String, localeTag: String): String {
        if (!CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).isRtl) return text
        return leftToRight.replace(text) { match ->
            val token = match.value
            val signed = token.first() in "+-−"
            val calculated = token.any { it in "+×=" } || token.any { it in 'A'..'Z' } && token.any { it in "-–<>/(" }
            if (signed || calculated || token.any { it in "♠♥♦♣" }) GameplayLocalization.bidiIsolateLtr(token, localeTag) else token
        }
    }

    internal fun forGame(presetId: String, localeTag: String): LessonTexts? =
        lessons(CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code)[presetId]

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    internal fun lessons(languageCode: String): Map<String, LessonTexts> {
        cache[languageCode]?.let { return it }
        val path = resourcePath(languageCode) ?: return emptyMap()
        // The browser fetches the lessons after the game has started: until then the answer isn't kept.
        val root = CatalogLocalizationRegistry.loadJsonObjectResource(path) ?: return emptyMap()
        val games = root["games"] as? Map<String, Any?> ?: emptyMap()
        val parsed = games.mapNotNull { (id, value) ->
            val game = value as? Map<String, Any?> ?: return@mapNotNull null
            fun of(field: String) = game[field]?.toString().orEmpty()
            id to LessonTexts(
                turnExample = of("turnExample"),
                signatureRuleDetail = of("signatureRuleDetail"),
                signatureExample = of("signatureExample"),
                scoringExample = of("scoringExample"),
                strategyTip = of("strategyTip"),
                commonMistakes = (game["commonMistakes"] as? List<Any?>).orEmpty().map { it?.toString().orEmpty() }
            )
        }.toMap()
        cache[languageCode] = parsed
        return parsed
    }
}

/** This lesson with [texts] in place of the English ones. A blank text keeps the English one. */
internal fun PresetTutorialBlueprint.translated(texts: LessonTexts?): PresetTutorialBlueprint = if (texts == null) this else copy(
    turnExample = texts.turnExample.ifBlank { turnExample },
    signatureRuleDetail = texts.signatureRuleDetail.ifBlank { signatureRuleDetail },
    signatureExample = texts.signatureExample.ifBlank { signatureExample },
    scoringExample = texts.scoringExample.ifBlank { scoringExample },
    strategyTip = texts.strategyTip.ifBlank { strategyTip },
    commonMistakes = texts.commonMistakes.takeIf { it.size == commonMistakes.size && it.none(String::isBlank) } ?: commonMistakes
)
