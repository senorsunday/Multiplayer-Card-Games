package com.cardgames.core.catalog

import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.tutorial.GameTutorialCatalog
import java.io.InputStream
import java.util.Locale

/**
 * Metadata for an in-app / system-detected language supported by the app (Issue #10).
 */
data class AppLocaleOption(
    val code: String,
    val bcp47Tag: String,
    val nativeLabel: String,
    val englishName: String,
    val isRtl: Boolean = false
)

/**
 * Localized player-facing text bundle for a single Curated Preset (Issues #10 & #20).
 */
data class LocalizedPresetText(
    val displayName: String,
    val summary: String,
    val objective: String,
    val turnFlow: String,
    val scoringSummary: String,
    val history: String,
    val funFact: String,
    val tutorialStepTitles: List<String> = emptyList()
)

data class CatalogLocalizationBundle(
    val locale: String,
    val presetCount: Int,
    val facets: Map<String, Map<String, String>>,
    val presets: Map<String, LocalizedPresetText>
)

/**
 * Pure-Kotlin, zero-dependency structured JSON catalog & localization loader (Issues #10 & #20).
 * Reads `catalog/i18n/<lang>.json` lazily from classpath resources with deterministic English
 * (`en.json`) fallback for missing locales, missing presets, or partially translated fields.
 */
object CatalogLocalizationRegistry {
    const val SYSTEM_LOCALE_TAG = "system"

    val supportedLocales: List<AppLocaleOption> = listOf(
        AppLocaleOption("en", "en", "English", "English"),
        AppLocaleOption("es", "es", "Español", "Spanish"),
        AppLocaleOption("fr", "fr", "Français", "French"),
        AppLocaleOption("de", "de", "Deutsch", "German"),
        AppLocaleOption("pt", "pt", "Português", "Portuguese"),
        AppLocaleOption("it", "it", "Italiano", "Italian"),
        AppLocaleOption("uk", "uk", "Українська", "Ukrainian"),
        AppLocaleOption("ar", "ar", "العربية", "Arabic", isRtl = true),
        AppLocaleOption("hi", "hi", "हिन्दी", "Hindi"),
        AppLocaleOption("tl", "tl", "Tagalog", "Tagalog (Filipino)"),
        AppLocaleOption("ja", "ja", "日本語", "Japanese"),
        AppLocaleOption("ko", "ko", "한국어", "Korean"),
        AppLocaleOption("zh", "zh-Hans", "简体中文", "Chinese (Simplified)"),
        AppLocaleOption("yue", "yue", "粵語 (廣東話)", "Cantonese")
    )

    private val localesByCode: Map<String, AppLocaleOption> = supportedLocales.associateBy { it.code }
    private val bundleCache = HashMap<String, CatalogLocalizationBundle>()

    /**
     * Resolves an explicit user preference (e.g. `"es"`, `"ar"`) or `"system"` against the active
     * device locale tag (e.g. `"es-MX"`, `"zh-Hans-CN"`, `"ar-EG"`), falling back cleanly to English.
     */
    fun resolveEffectiveLocale(
        preferredTag: String = SYSTEM_LOCALE_TAG,
        systemLocaleTag: String = Locale.getDefault().toLanguageTag()
    ): AppLocaleOption {
        val raw = if (preferredTag.equals(SYSTEM_LOCALE_TAG, ignoreCase = true) || preferredTag.isBlank()) {
            systemLocaleTag
        } else {
            preferredTag
        }
        val code = normalizeLocale(raw)
        return localesByCode[code] ?: localesByCode.getValue("en")
    }

    @Synchronized
    fun loadBundle(localeTag: String = "en"): CatalogLocalizationBundle {
        val lang = normalizeLocale(localeTag)
        bundleCache[lang]?.let { return it }
        val stream = openResource("catalog/i18n/$lang.json")
            ?: if (lang != "en") return loadBundle("en") else null
        val parsed = if (stream != null) {
            stream.bufferedReader(Charsets.UTF_8).use { parseBundleJson(it.readText(), lang) }
        } else {
            // Fallback synthesis directly from DefaultFamilyRegistry if resources are absent
            buildEnglishBundle(DefaultFamilyRegistry.create())
        }
        bundleCache[lang] = parsed
        return parsed
    }

    fun resolvePreset(presetId: String, localeTag: String = "en"): LocalizedPresetText? {
        val base = loadBundle("en").presets[presetId]
        val lang = normalizeLocale(localeTag)
        if (lang == "en") return base
        val overlay = loadBundle(lang).presets[presetId] ?: return base
        if (base == null) return overlay
        return LocalizedPresetText(
            displayName = overlay.displayName.ifBlank { base.displayName },
            summary = overlay.summary.ifBlank { base.summary },
            objective = overlay.objective.ifBlank { base.objective },
            turnFlow = overlay.turnFlow.ifBlank { base.turnFlow },
            scoringSummary = overlay.scoringSummary.ifBlank { base.scoringSummary },
            history = overlay.history.ifBlank { base.history },
            funFact = overlay.funFact.ifBlank { base.funFact },
            tutorialStepTitles = overlay.tutorialStepTitles.ifEmpty { base.tutorialStepTitles }
        )
    }

    fun resolveFacetValue(facetKey: String, rawValue: String, localeTag: String = "en"): String {
        val lang = normalizeLocale(localeTag)
        if (lang != "en") {
            loadBundle(lang).facets[facetKey]?.get(rawValue)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return loadBundle("en").facets[facetKey]?.get(rawValue)?.takeIf { it.isNotBlank() } ?: rawValue
    }

    fun buildEnglishBundle(registry: FamilyRegistry): CatalogLocalizationBundle {
        val allRegions = registry.allPresets()
            .flatMap { it.effectiveTags[CatalogFacets.REGION].orEmpty() }
            .distinct()
            .sorted()
        val facets = linkedMapOf(
            CatalogFacets.DIFFICULTY to DifficultyLevel.entries.associate { it.label to it.label },
            CatalogFacets.SESSION_LENGTH to EstimatedDuration.entries.associate { it.label to it.label },
            CatalogFacets.PLAYER_COUNT to PlayerCountOption.entries.associate { it.label to it.label },
            CatalogFacets.MIN_AGE to SuggestedMinAge.entries.associate { it.label to it.label },
            CatalogFacets.REGION to allRegions.associateWith { it }
        )
        val presets = linkedMapOf<String, LocalizedPresetText>()
        for (preset in registry.allPresets().sortedBy { it.id }) {
            val walkthrough = GameTutorialCatalog.forPreset(preset)
            presets[preset.id] = LocalizedPresetText(
                displayName = preset.displayName,
                summary = preset.summary,
                objective = preset.quickRules.objective,
                turnFlow = preset.quickRules.turnFlow,
                scoringSummary = preset.quickRules.scoringSummary,
                history = preset.historyAndLore.history,
                funFact = preset.historyAndLore.funFacts.firstOrNull().orEmpty(),
                tutorialStepTitles = walkthrough.steps.map { it.title }
            )
        }
        return CatalogLocalizationBundle(
            locale = "en",
            presetCount = presets.size,
            facets = facets,
            presets = presets
        )
    }

    fun exportBundleToJson(bundle: CatalogLocalizationBundle): String = buildString(128 * 1024) {
        append("{\n")
        append("  \"locale\": ").append(jsonString(bundle.locale)).append(",\n")
        append("  \"presetCount\": ").append(bundle.presets.size).append(",\n")
        append("  \"facets\": {\n")
        val facetEntries = bundle.facets.entries.toList()
        facetEntries.forEachIndexed { fi, (fk, map) ->
            append("    ").append(jsonString(fk)).append(": {")
            val pairs = map.entries.toList()
            pairs.forEachIndexed { pi, (k, v) ->
                if (pi > 0) append(", ")
                append(jsonString(k)).append(": ").append(jsonString(v))
            }
            append("}")
            if (fi < facetEntries.lastIndex) append(",")
            append("\n")
        }
        append("  },\n")
        append("  \"presets\": {\n")
        val presetEntries = bundle.presets.entries.toList()
        presetEntries.forEachIndexed { idx, (id, txt) ->
            append("    ").append(jsonString(id)).append(": {\n")
            append("      \"displayName\": ").append(jsonString(txt.displayName)).append(",\n")
            append("      \"summary\": ").append(jsonString(txt.summary)).append(",\n")
            append("      \"objective\": ").append(jsonString(txt.objective)).append(",\n")
            append("      \"turnFlow\": ").append(jsonString(txt.turnFlow)).append(",\n")
            append("      \"scoringSummary\": ").append(jsonString(txt.scoringSummary)).append(",\n")
            append("      \"history\": ").append(jsonString(txt.history)).append(",\n")
            append("      \"funFact\": ").append(jsonString(txt.funFact)).append(",\n")
            append("      \"tutorialStepTitles\": [")
            txt.tutorialStepTitles.forEachIndexed { ti, title ->
                if (ti > 0) append(", ")
                append(jsonString(title))
            }
            append("]\n")
            append("    }")
            if (idx < presetEntries.lastIndex) append(",")
            append("\n")
        }
        append("  }\n")
        append("}\n")
    }

    @Suppress("UNCHECKED_CAST")
    internal fun parseBundleJson(jsonText: String, fallbackLocale: String): CatalogLocalizationBundle {
        val root = MinimalJsonParser(jsonText).parseObject()
        val locale = (root["locale"] as? String)?.ifBlank { fallbackLocale } ?: fallbackLocale
        val facetsRaw = root["facets"] as? Map<String, Any?> ?: emptyMap()
        val facets = linkedMapOf<String, Map<String, String>>()
        for ((fk, fv) in facetsRaw) {
            val inner = fv as? Map<String, Any?> ?: continue
            facets[fk] = inner.mapValues { it.value?.toString().orEmpty() }
        }
        val presetsRaw = root["presets"] as? Map<String, Any?> ?: emptyMap()
        val presets = linkedMapOf<String, LocalizedPresetText>()
        for ((pid, pv) in presetsRaw) {
            val m = pv as? Map<String, Any?> ?: continue
            val titles = (m["tutorialStepTitles"] as? List<Any?>)?.map { it?.toString().orEmpty() } ?: emptyList()
            presets[pid] = LocalizedPresetText(
                displayName = m["displayName"]?.toString().orEmpty(),
                summary = m["summary"]?.toString().orEmpty(),
                objective = m["objective"]?.toString().orEmpty(),
                turnFlow = m["turnFlow"]?.toString().orEmpty(),
                scoringSummary = m["scoringSummary"]?.toString().orEmpty(),
                history = m["history"]?.toString().orEmpty(),
                funFact = m["funFact"]?.toString().orEmpty(),
                tutorialStepTitles = titles
            )
        }
        return CatalogLocalizationBundle(
            locale = locale,
            presetCount = presets.size,
            facets = facets,
            presets = presets
        )
    }

    fun normalizeLocale(localeTag: String): String {
        val cleaned = localeTag.trim().lowercase().replace('_', '-')
        if (cleaned.isBlank()) return "en"
        val parts = cleaned.split('-').filter { it.isNotBlank() }
        val primary = parts.firstOrNull() ?: return "en"
        return when {
            primary == "yue" -> "yue"
            primary == "zh" && (parts.contains("hk") || parts.contains("mo")) -> "yue"
            primary == "fil" || primary == "tl" -> "tl"
            else -> primary
        }
    }

    private fun openResource(path: String): InputStream? =
        CatalogLocalizationRegistry::class.java.classLoader?.getResourceAsStream(path)
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(path)

    internal fun loadJsonObjectResource(path: String): Map<String, Any?>? {
        val stream = openResource(path) ?: return null
        return stream.bufferedReader(Charsets.UTF_8).use { MinimalJsonParser(it.readText()).parseObject() }
    }

    private fun jsonString(value: String): String = buildString(value.length + 4) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    /** Tiny zero-dependency recursive-descent JSON parser for `:core` JVM/Android portability. */
    private class MinimalJsonParser(private val src: String) {
        private var pos = 0

        fun parseObject(): Map<String, Any?> {
            skipWs()
            expect('{')
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = parseString()
                skipWs()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWs()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list += parseValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
            return list
        }

        private fun parseValue(): Any? {
            skipWs()
            return when (peek()) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> parseNumber()
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\' && pos < src.length) {
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            val hex = src.substring(pos, (pos + 4).coerceAtMost(src.length))
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < src.length && src[pos] in "0123456789-+.eE") pos++
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDouble()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        private fun expect(ch: Char) {
            if (pos >= src.length || src[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at $pos")
            }
            pos++
        }
    }
}

/**
 * CLI entrypoint used to regenerate `core/src/main/resources/catalog/i18n/en.json`
 * directly from [DefaultFamilyRegistry] so JSON catalog assets stay in lockstep with Kotlin presets.
 */
object CatalogJsonExporterMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val outPath = args.firstOrNull() ?: "core/src/main/resources/catalog/i18n/en.json"
        val bundle = CatalogLocalizationRegistry.buildEnglishBundle(DefaultFamilyRegistry.create())
        val json = CatalogLocalizationRegistry.exportBundleToJson(bundle)
        val file = java.io.File(outPath)
        file.parentFile?.mkdirs()
        file.writeText(json, Charsets.UTF_8)
        println("Exported ${bundle.presetCount} curated presets to ${file.path} (${json.length} bytes)")
    }
}
