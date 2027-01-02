package com.cardgames.core.model

import kotlin.random.Random

/**
 * Generates distinct randomized bot names with a robot emoji prefix (`🤖`) and sanitizes
 * human display names so human players cannot impersonate bots (and UI renders bot names
 * in a distinct monospace font).
 */
object BotIdentityCatalog {
    const val BOT_EMOJI: String = "🤖"

    private val RESERVED_BOT_MARKERS = listOf("🤖", "👾", "🦾", "⚙\uFE0F", "⚙️", "⚙")

    val NAME_POOL: List<String> = listOf(
        "Nova", "Pixel", "Echo", "Gizmo", "Byte", "Flux",
        "Orion", "Vega", "Cobalt", "Nimbus", "Pip", "Vector",
        "Quasar", "Spark", "Atlas", "Juno", "Cipher", "Kestrel",
        "Mochi", "Ziggy", "Prism", "Clover", "Comet", "Circuit",
        "Lumen", "Tango", "Sprocket", "Bramble"
    )

    /**
     * Generates [count] unique randomized bot display names formatted as `"🤖 <Name>"`.
     */
    fun generateBotNames(count: Int, rng: Random = Random.Default, excludeNames: Set<String> = emptySet()): List<String> {
        if (count <= 0) return emptyList()
        val normalizedExcludes = excludeNames.map { it.trim().lowercase() }.toSet()
        val shuffled = NAME_POOL.shuffled(rng).filter { name ->
            val candidate = "$BOT_EMOJI $name".lowercase()
            candidate !in normalizedExcludes && name.lowercase() !in normalizedExcludes
        }
        val chosen = mutableListOf<String>()
        val taken = normalizedExcludes.toMutableSet()
        var fallbackIdx = 0
        for (idx in 0 until count) {
            val name = shuffled.getOrNull(idx)?.let { "$BOT_EMOJI $it" } ?: run {
                // Numbered fallbacks must also avoid excluded and already-chosen names.
                var candidate: String
                do {
                    candidate = "$BOT_EMOJI ${NAME_POOL[fallbackIdx % NAME_POOL.size]} ${fallbackIdx / NAME_POOL.size + idx + 1}"
                    fallbackIdx++
                } while (candidate.lowercase() in taken)
                candidate
            }
            taken += name.lowercase()
            chosen += name
        }
        return chosen
    }

    /**
     * Picks one random bot display name not currently present in [excludeNames].
     */
    fun nextRandomBotName(excludeNames: Set<String> = emptySet(), rng: Random = Random.Default): String =
        generateBotNames(1, rng, excludeNames).first()

    /**
     * Returns true when [name] carries the reserved bot emoji prefix.
     */
    fun isBotDisplayName(name: String): Boolean =
        name.trimStart().startsWith(BOT_EMOJI)

    /**
     * Strips bot-reserved emojis and `[BOT]`/`BOT:` prefixes from human-entered display names
     * so human players cannot spoof being a bot.
     */
    fun sanitizeHumanName(raw: String, fallback: String = "Player"): String {
        var cleaned = raw
        for (marker in RESERVED_BOT_MARKERS) {
            cleaned = cleaned.replace(marker, "")
        }
        cleaned = cleaned.substring(reservedPrefixEnd(cleaned))
        return cleaned.trim().takeWhole(28).ifBlank { fallback }
    }

    private fun isRegexSpace(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r'
    private fun isSeparator(c: Char) = c == ':' || c == '-' || c == '–' || c == '—'

    /**
     * End of every leading reserved prefix ("[BOT]", "bot:", "bot -", repeated, any case), found in one
     * linear scan so a peer-supplied name full of prefixes can't make sanitizing quadratic.
     */
    private fun reservedPrefixEnd(text: String): Int {
        fun skipSpaces(from: Int): Int { var i = from; while (i < text.length && isRegexSpace(text[i])) i++; return i }
        fun afterSeparator(from: Int): Int {
            var i = skipSpaces(from)
            if (i < text.length && isSeparator(text[i])) i++
            return skipSpaces(i)
        }
        var end = 0
        while (true) {
            val start = skipSpaces(end)
            if (start < text.length && text[start] == '[') {
                val b = skipSpaces(start + 1)
                if (text.regionMatches(b, "bot", 0, 3, ignoreCase = true)) {
                    val close = skipSpaces(b + 3)
                    if (close < text.length && text[close] == ']') { end = afterSeparator(close + 1); continue }
                }
            }
            if (text.regionMatches(start, "bot", 0, 3, ignoreCase = true)) {
                val next = start + 3
                // Like the JVM's \b, a combining mark after "bot" (e.g. "bot\u0301Name") keeps it part of the word.
                val boundary = next >= text.length || !(text[next].isLetterOrDigit() || text[next] == '_' ||
                    text[next].category == CharCategory.NON_SPACING_MARK)
                if (boundary) { end = afterSeparator(next); continue }
            }
            return end
        }
    }
}

/** The first [n] characters, without the half of an emoji that a cut can leave at the end. */
fun String.takeWhole(n: Int): String = take(n).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
