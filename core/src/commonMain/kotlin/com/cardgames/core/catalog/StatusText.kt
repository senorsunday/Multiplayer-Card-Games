package com.cardgames.core.catalog

import kotlin.concurrent.Volatile

/**
 * Finds which catalog message an English status or error line is, so it can be shown in another language.
 *
 * The transports, the session coordinator and the browser sessions write these lines in English, compare
 * them, and send some of them to other devices. They are translated only where they are shown.
 */
internal object StatusText {
    /** Catalog message [key] and the values its line was filled in with. */
    data class Match(val key: String, val args: List<Any>)

    private class Pattern(val key: String, text: String) {
        /** The fixed text around the values: one more than there are [types]. */
        val literals: List<String> = text.split("%s", "%d")
        val types: List<Char> = PLACEHOLDER.findAll(text).map { it.value[1] }.toList()
        val fixedLength: Int = literals.sumOf { it.length }

        fun match(line: String): List<Any>? {
            if (!line.startsWith(literals.first()) || !line.endsWith(literals.last())) return null
            val end = line.length - literals.last().length
            var at = literals.first().length
            return types.mapIndexed { i, type ->
                val stop = if (i == types.lastIndex) end else line.indexOf(literals[i + 1], at + 1)
                if (stop <= at || stop > end) return null
                val value = line.substring(at, stop)
                at = stop + literals[i + 1].length
                if (type == 'd') value.toIntOrNull() ?: return null else value
            }
        }
    }

    private class Index(val source: Map<String, String>) {
        val exact: Map<String, String> = source.entries.filter { !PLACEHOLDER.containsMatchIn(it.value) }.associate { it.value to it.key }

        /** The most specific first, so "Room %s: %s" never takes a line that a longer message describes. */
        val patterns: List<Pattern> = source.entries.filter { PLACEHOLDER.containsMatchIn(it.value) }
            .map { Pattern(it.key, it.value) }.sortedByDescending { it.fixedLength }
    }

    private val PLACEHOLDER = Regex("%[sd]")

    @Volatile
    private var index: Index? = null

    /** The message in [english], the catalog's own English lines by key, that [line] was made from. */
    fun find(line: String, english: Map<String, String>): Match? {
        val current = index?.takeIf { it.source === english } ?: Index(english).also { index = it }
        current.exact[line]?.let { return Match(it, emptyList()) }
        return current.patterns.firstNotNullOfOrNull { pattern -> pattern.match(line)?.let { Match(pattern.key, it) } }
    }
}
