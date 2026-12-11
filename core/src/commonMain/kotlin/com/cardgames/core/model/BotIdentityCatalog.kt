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
    private val RESERVED_PREFIX_REGEX = Regex("""^\s*(\[\s*bot\s*\]\s*[:\-–—]?\s*|bot\b\s*[:\-–—]?\s*)""", RegexOption.IGNORE_CASE)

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
        while (true) {
            val next = cleaned.replace(RESERVED_PREFIX_REGEX, "")
            if (next == cleaned) break
            cleaned = next
        }
        return cleaned.trim().take(28).ifBlank { fallback }
    }
}
