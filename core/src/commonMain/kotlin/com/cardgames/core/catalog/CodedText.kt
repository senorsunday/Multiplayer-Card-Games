package com.cardgames.core.catalog

/**
 * Table text that isn't in any language yet: message keys and their arguments, which each device
 * turns into its own Player's language with [render].
 *
 * Asking [GameplayLocalization] for text in the pretend locale [LOCALE] returns the message's key and
 * arguments packed into a string instead of a sentence. Such strings can be joined with other text
 * and used as arguments like any other, so a table builds its coded and its readable texts with the
 * same code. A string without codes renders as itself.
 *
 * `SeatViewCodec` sends these as short numbers ([TextCodes]), so a Guest reads the table in their own
 * language and turn codes stay small.
 */
object CodedText {
    /** Pass this as a locale tag to get coded text instead of a language. */
    const val LOCALE = "x-coded"

    private const val OPEN = '\u0001'
    private const val NEXT = '\u0002'
    private const val CLOSE = '\u0003'

    /** Shown for a message this version doesn't know, from a Hub with a newer one. */
    const val UNKNOWN = "…"

    /** One piece of a coded text. */
    sealed class Part {
        data class Literal(val text: String) : Part()

        /** A message of [GameplayLocalization]; each of [args] is a [Long] or a `List<Part>`. */
        data class Message(val section: String, val key: String, val args: List<Any> = emptyList()) : Part()

        /** The name of the Player in a Seat. */
        data class Seat(val index: Int) : Part()

        /** A game's name. */
        data class Preset(val id: String) : Part()

        /** A word tables show as [english] to English readers, and as a message in other languages. */
        data class Alternate(val english: String, val section: String, val key: String) : Part()
    }

    fun message(section: String, key: String, args: Array<out Any?> = emptyArray()): String = buildString {
        append(OPEN).append('k').append(section).append('.').append(key)
        for (arg in args) {
            append(NEXT)
            when (arg) {
                is Int, is Long -> append('n').append(arg.toString())
                else -> append('t').append(arg.toString())
            }
        }
        append(CLOSE)
    }

    fun seat(index: Int): String = "${OPEN}s$index$CLOSE"
    fun preset(id: String): String = "${OPEN}p${clean(id)}$CLOSE"
    fun alternate(english: String, section: String, key: String): String =
        "${OPEN}e$section.$key$NEXT${clean(english)}$CLOSE"

    /** [text] without the characters coded text is marked with, for text from outside this app. */
    fun clean(text: String): String =
        if (text.any { it in OPEN..CLOSE }) text.filterNot { it in OPEN..CLOSE } else text

    fun isCoded(text: String): Boolean = OPEN in text

    /** The pieces of [text]. Damaged codes are read as far as they make sense, never refused. */
    fun parse(text: String): List<Part> = if (isCoded(text)) Parser(text).parts() else literal(text)

    private fun literal(text: String): List<Part> = if (text.isEmpty()) emptyList() else listOf(Part.Literal(text))

    /** The coded string [parse] reads back as [parts]. */
    fun join(parts: List<Part>): String = parts.joinToString("") { part ->
        when (part) {
            is Part.Literal -> clean(part.text)
            is Part.Seat -> seat(part.index)
            is Part.Preset -> preset(part.id)
            is Part.Alternate -> alternate(part.english, part.section, part.key)
            is Part.Message -> message(part.section, part.key, Array<Any>(part.args.size) { i ->
                val arg = part.args[i]
                @Suppress("UNCHECKED_CAST")
                if (arg is Long) arg else join(arg as List<Part>)
            })
        }
    }

    /** [text] in the language [localeTag], with Seats named by [seatName]. */
    fun render(text: String, localeTag: String, seatName: (Int) -> String): String =
        if (localeTag == LOCALE) text else render(parse(text), localeTag, seatName)

    private fun render(parts: List<Part>, loc: String, seatName: (Int) -> String): String =
        parts.joinToString("") { render(it, loc, seatName) }

    private fun render(part: Part, loc: String, seatName: (Int) -> String): String = when (part) {
        // Card names are written in English, whether a table sends them or reads its own.
        is Part.Literal -> CardNames.translate(part.text, loc) ?: part.text
        is Part.Seat -> seatName(part.index)
        is Part.Preset -> CatalogLocalizationRegistry.resolvePreset(part.id, loc)?.displayName ?: part.id
        is Part.Alternate -> when {
            CatalogLocalizationRegistry.resolveEffectiveLocale(loc).code == "en" -> part.english
            part.section == "suits" -> GameplayLocalization.suitName(part.key, loc)
            else -> GameplayLocalization.text(part.section, part.key, loc, part.english)
        }
        is Part.Message -> when {
            !GameplayLocalization.has(part.section, part.key) -> UNKNOWN
            part.args.isEmpty() -> GameplayLocalization.text(part.section, part.key, loc)
            else -> GameplayLocalization.format(part.section, part.key, loc, *Array<Any>(part.args.size) { i ->
                val arg = part.args[i]
                @Suppress("UNCHECKED_CAST")
                if (arg is Long) arg else render(arg as List<Part>, loc, seatName)
            })
        }
    }

    private class Parser(private val text: String) {
        private var pos = 0

        /** Reads up to the [NEXT] or [CLOSE] that ends this list, or the end of the text. */
        fun parts(): List<Part> {
            val out = ArrayList<Part>()
            while (pos < text.length && text[pos] != NEXT && text[pos] != CLOSE) {
                if (text[pos] == OPEN) { pos++; code()?.let(out::add) } else out += Part.Literal(plain())
            }
            return out
        }

        private fun plain(): String {
            val start = pos
            while (pos < text.length && text[pos] !in OPEN..CLOSE) pos++
            return text.substring(start, pos)
        }

        private fun code(): Part? {
            val head = plain()
            val value = head.drop(1)
            val args = ArrayList<Any>()
            while (pos < text.length && text[pos] == NEXT) {
                pos++
                args += when {
                    head.startsWith("e") -> parts()
                    pos >= text.length -> break
                    text[pos++] == 'n' -> plain().toLongOrNull() ?: 0L
                    else -> parts()
                }
            }
            if (pos < text.length) pos++
            val section = value.substringBefore('.')
            val key = value.substringAfter('.')
            return when (head.firstOrNull()) {
                'k' -> Part.Message(section, key, args)
                's' -> value.toIntOrNull()?.let { Part.Seat(it) }
                'p' -> Part.Preset(value)
                'e' -> Part.Alternate(((args.firstOrNull() as? List<*>)?.firstOrNull() as? Part.Literal)?.text.orEmpty(), section, key)
                else -> null
            }
        }
    }
}
