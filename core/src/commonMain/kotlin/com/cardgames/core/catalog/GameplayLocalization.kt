package com.cardgames.core.catalog

import com.cardgames.core.platform.Synchronized
import com.cardgames.core.platform.formatLocalized
import kotlin.concurrent.Volatile

/**
 * Pure-Kotlin localization registry for live gameplay table UI, domain enums (families, suits,
 * deck swaps, play modes), dynamic time estimates, lobby setup, settings, discovery statuses,
 * and deal replay viewer across all 14 supported locales.
 *
 * Reads `catalog/i18n/gameplay/<lang>.json` lazily from classpath resources with deterministic
 * English (`en.json`) fallback and locale-aware `String.format(...)`.
 */
object GameplayLocalization {

    private data class Bundle(
        val locale: String,
        val sections: Map<String, Map<String, String>>
    )

    // Replaced, never changed in place: every line of a table view looks text up here, so reads take no lock.
    @Volatile
    private var cache: Map<String, Bundle> = emptyMap()

    private fun bundleFor(localeTag: String): Bundle =
        cache[CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code] ?: loadBundle(localeTag)

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    private fun loadBundle(localeTag: String): Bundle {
        val lang = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code
        cache[lang]?.let { return it }
        // A missing resource may still be loading in the browser: answer with the fallback but never cache it.
        val root = CatalogLocalizationRegistry.loadJsonObjectResource("catalog/i18n/gameplay/$lang.json")
            ?: return if (lang != "en") loadBundle("en") else Bundle(locale = "en", sections = emptyMap())
        val sections = linkedMapOf<String, Map<String, String>>()
        for ((k, v) in root) {
            if (k == "locale") continue
            val map = v as? Map<String, Any?> ?: continue
            sections[k] = map.mapValues { it.value?.toString().orEmpty() }
        }
        val parsed = Bundle(locale = lang, sections = sections)
        cache = cache + (lang to parsed)
        return parsed
    }

    /** Resolves a key in [section] for [localeTag] with automatic English fallback. */
    fun text(section: String, key: String, localeTag: String = "en", fallback: String = key): String {
        if (localeTag == CodedText.LOCALE) return if (isMessage(section, key)) CodedText.message(section, key) else fallback
        val lang = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code
        if (lang != "en") {
            bundleFor(lang).sections[section]?.get(key)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return bundleFor("en").sections[section]?.get(key)?.takeIf { it.isNotBlank() } ?: fallback
    }

    /** Whether [section] has a message [key]. English has every message, so it decides. */
    internal fun has(section: String, key: String): Boolean =
        !bundleFor("en").sections[section]?.get(key).isNullOrBlank()

    // A Hub whose own text didn't load can still send the numbers of messages its Guests know.
    private fun isMessage(section: String, key: String): Boolean = TextCodes.codeOf(section, key) != null || has(section, key)

    /** Formats a localized pattern in [section] using the active locale safely. */
    fun format(section: String, key: String, localeTag: String = "en", vararg args: Any?): String {
        if (localeTag == CodedText.LOCALE) return if (isMessage(section, key)) CodedText.message(section, key, args) else key
        val pattern = text(section, key, localeTag, fallback = key)
        val option = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag)
        val english = option.code == "en"
        val counted = if (english) singular(pattern, args) else pattern
        return runCatching { formatLocalized(option.bcp47Tag, counted, if (english) singularUnits(args) else args) }.getOrElse { pattern }
    }

    private val COUNTED = Regex("%(?:(\\d+)\\$)?[ds](?: (card|trick|point|pt|win|token|level|marriage|pair|player|round|sweep|ten|third|King|Play-Chip|chip|seat|book)s\\b)?")

    /** English [pattern] with "%d cards" as "%d card" wherever the number is one. */
    private fun singular(pattern: String, args: Array<out Any?>): String {
        if (args.none { it.isOne() || it.isOneGained() }) return pattern
        var next = 0
        return COUNTED.replace(pattern) { found ->
            val index = found.groupValues[1].toIntOrNull()?.minus(1) ?: next++
            val word = found.groupValues[2]
            val arg = args.getOrNull(index)
            val one = arg.isOne() || (word == "pt" || word == "point") && arg.isOneGained()
            if (word.isNotEmpty() && one) found.value.dropLast(1) else found.value
        }
    }

    /** A unit that follows its number, as the "pts" of "+1 pts", is one as well. */
    private fun singularUnits(args: Array<out Any?>): Array<out Any?> =
        if (args.none { it.isOne() || it.isOneGained() }) args
        else Array(args.size) { i ->
            val before = args.getOrNull(i - 1)
            args[i].let { if (it in UNITS && (before.isOne() || before.isOneGained())) (it as String).dropLast(1) else it }
        }

    private val UNITS = setOf("pts", "wins", "Play-Chips", "Points", "Tricks", "Cards")

    private fun Any?.isOne(): Boolean = (this is Int || this is Long) && (this as Number).toLong() in setOf(1L, -1L)

    private fun Any?.isOneGained(): Boolean = this == "+1" || this == "-1"

    /** Formats any localized pattern string using the effective app locale rather than device default. */
    fun formatPattern(pattern: String, localeTag: String = "en", vararg args: Any?): String {
        val option = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag)
        return runCatching { formatLocalized(option.bcp47Tag, pattern, args) }.getOrElse { pattern }
    }

    /**
     * Wraps embedded LTR tokens (e.g., card codes like `Q♠`, numeric scores like `-26`, URLs)
     * in Unicode Left-to-Right Isolate characters when rendering inside an RTL locale so signs
     * and glyphs never visually invert.
     */
    fun bidiIsolateLtr(token: String, localeTag: String = "en"): String =
        if (CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).isRtl) {
            "\u2066$token\u2069"
        } else {
            token
        }

    fun familyName(familyId: String, localeTag: String = "en", fallback: String = familyId): String =
        text("families", familyId, localeTag, fallback)

    fun suitName(suitId: String, localeTag: String = "en"): String {
        val key = suitId.trim().uppercase()
        val fallback = suitId.lowercase().replaceFirstChar { it.uppercase() }
        return text("suits", key, localeTag, fallback)
    }

    fun deckSwapLabel(deckSystemId: String, localeTag: String = "en", fallback: String = deckSystemId): String =
        text("deckSwaps", deckSystemId, localeTag, fallback)

    fun playModeLabel(modeName: String, localeTag: String = "en", fallback: String = modeName): String =
        text("playModes", modeName, localeTag, fallback)

    fun action(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("actions", key, localeTag) else format("actions", key, localeTag, *args)

    fun hint(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("hints", key, localeTag) else format("hints", key, localeTag, *args)

    fun banner(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("banners", key, localeTag) else format("banners", key, localeTag, *args)

    fun log(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("logs", key, localeTag) else format("logs", key, localeTag, *args)

    /** Popups, notes beside a Seat and Deal summary labels. */
    fun event(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("events", key, localeTag) else format("events", key, localeTag, *args)

    fun tableUi(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("tableUi", key, localeTag) else format("tableUi", key, localeTag, *args)

    fun ui(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("ui", key, localeTag) else format("ui", key, localeTag, *args)

    fun app(key: String, localeTag: String = "en", vararg args: Any?): String =
        format("app", key, localeTag, *args)

    /** Labels of the browser version's own screens. */
    fun web(key: String, localeTag: String = "en", vararg args: Any?): String =
        format("web", key, localeTag, *args)

    /**
     * Shows a status or error line that the code keeps in English in the app's language. The values in it
     * (another status, a connection, "Seat 2") are translated too. Text that isn't in the catalog, such as
     * the system's own error messages or a line that is already translated, is returned as it is.
     */
    fun status(line: String, localeTag: String = "en"): String {
        if (CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code == "en") return line
        CardNames.translate(line, localeTag)?.let { return it }
        val english = bundleFor("en").sections
        StatusText.find(line, english["status"].orEmpty())?.let { found ->
            val args = found.args.map { if (it is String) status(it, localeTag) else it }
            return format("status", found.key, localeTag, *args.toTypedArray())
        }
        if (line in english["suits"].orEmpty()) return suitName(line, localeTag)
        for ((section, isName) in STATUS_NAMES) {
            val key = english[section]?.entries?.firstOrNull { isName(it.key) && it.value == line }?.key
            if (key != null) return text(section, key, localeTag, fallback = line)
        }
        // "What failed: why", where the reason may be the system's own words.
        val colon = line.indexOf(": ")
        if (colon <= 0) return line
        val action = line.substring(0, colon)
        val translated = status(action, localeTag)
        return if (translated == action) line else "$translated: ${status(line.substring(colon + 2), localeTag)}"
    }

    /** Names that status lines are filled in with, by the section and keys that translate them. */
    private val STATUS_NAMES: List<Pair<String, (String) -> Boolean>> = listOf(
        "app" to { it.startsWith("connection_") },
        "fairPlay" to { it.endsWith("_badge") },
        "suits" to { true },
        "tableUi" to { it.startsWith("passDirection") }
    )

    fun settings(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("settings", key, localeTag) else format("settings", key, localeTag, *args)

    fun time(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("timeEstimate", key, localeTag) else format("timeEstimate", key, localeTag, *args)

    /** Game Balance chart: axis names, rule names and screen-reader sentences. */
    fun balance(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("balance", key, localeTag) else format("balance", key, localeTag, *args)

    /** TV party mode, on the TV and on the phones. */
    fun party(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("party", key, localeTag) else format("party", key, localeTag, *args)

    fun suitGroup(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) text("suitGroups", key, localeTag) else format("suitGroups", key, localeTag, *args)

    fun shortDuration(duration: EstimatedDuration, localeTag: String = "en"): String = when (duration) {
        EstimatedDuration.QUICK -> time("underTenMin", localeTag)
        EstimatedDuration.SHORT -> time("rangeMinFormat", localeTag, duration.minMinutes, duration.maxMinutes)
        EstimatedDuration.MEDIUM -> time("rangeMinFormat", localeTag, duration.minMinutes, duration.maxMinutes)
        EstimatedDuration.LONG -> time("rangeMinFormat", localeTag, duration.minMinutes, duration.maxMinutes)
        EstimatedDuration.EXTENDED -> time("plusMinFormat", localeTag, duration.minMinutes)
    }

    /** Translates known raw discovery status messages produced by network transports. */
    fun discoveryStatus(rawStatus: String?, isScanning: Boolean, scanningFallback: String, localeTag: String = "en"): String {
        if (rawStatus.isNullOrBlank()) {
            return if (isScanning) scanningFallback else ui("statusReady", localeTag)
        }
        return when {
            rawStatus == "Scanning Wi-Fi..." -> ui("statusScanningWifi", localeTag)
            rawStatus == "Scanning Nearby..." -> ui("statusScanningNearby", localeTag)
            rawStatus == "Connected • No public rooms" -> ui("statusNoPublicRooms", localeTag)
            rawStatus == "Ready" -> ui("statusReady", localeTag)
            rawStatus.endsWith(" open") -> {
                val count = rawStatus.removeSuffix(" open").trim().toIntOrNull()
                if (count != null) ui("statusOpenRoomsFormat", localeTag, count) else status(rawStatus, localeTag)
            }
            else -> status(rawStatus, localeTag)
        }
    }

    fun fairPlayTitle(modeName: String, localeTag: String = "en", fallback: String = modeName): String =
        text("fairPlay", "${modeName}_title", localeTag, fallback)

    fun fairPlayBadge(modeName: String, localeTag: String = "en", fallback: String = modeName): String =
        text("fairPlay", "${modeName}_badge", localeTag, fallback)

    fun fairPlayExplanation(modeName: String, localeTag: String = "en", fallback: String = modeName): String =
        text("fairPlay", "${modeName}_explanation", localeTag, fallback)

    fun vibeTitle(vibeName: String, localeTag: String = "en", fallback: String = vibeName): String =
        text("vibes", "${vibeName}_title", localeTag, fallback)

    fun vibeSubtitle(vibeName: String, localeTag: String = "en", fallback: String = vibeName): String =
        text("vibes", "${vibeName}_subtitle", localeTag, fallback)

    fun skinName(skinName: String, localeTag: String = "en", fallback: String = skinName): String =
        text("skins", skinName, localeTag, fallback)

    fun feltThemeName(themeName: String, localeTag: String = "en", fallback: String = themeName): String =
        text("feltThemes", themeName, localeTag, fallback)

    fun cardBackName(patternName: String, localeTag: String = "en", fallback: String = patternName): String =
        text("cardBacks", patternName, localeTag, fallback)

    fun transformationReason(ruleKey: String, localeTag: String = "en", fallback: String = ""): String =
        text("transformations", ruleKey, localeTag, fallback)

    /** Formats a comma-separated list of custom suit IDs into localized glyph+name labels. */
    fun formatCustomSuitsValue(rawCsv: String, localeTag: String = "en"): String {
        val ids = rawCsv.split(",").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return rawCsv
        return ids.joinToString(", ") { suitName(it, localeTag) }
    }

    /** Exposes section keys for verification tests. */
    fun loadedSections(localeTag: String = "en"): Map<String, Map<String, String>> =
        bundleFor(localeTag).sections
}
