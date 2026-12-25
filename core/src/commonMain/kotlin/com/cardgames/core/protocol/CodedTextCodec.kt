package com.cardgames.core.protocol

import com.cardgames.core.catalog.CodedText
import com.cardgames.core.catalog.CodedText.Part
import com.cardgames.core.catalog.TextCodes
import com.cardgames.core.deck.Card
import com.cardgames.core.games.GameText

/**
 * Packs a [CodedText] into a few bytes for a Seat View: most lines of a table's log take four to
 * eight. [pack] is one standard pack of the view's deck, so cards in a text are named by position,
 * and [presetId] is the view's game. Both sides must use the same two.
 *
 * A text is a list of pieces. Each starts with a number whose low three bits say what it is:
 *  - 0 to 5: message number `n >> 3` ([TextCodes]) with that many arguments
 *  - 6: plain text of `n >> 3` bytes
 *  - 7: a special piece, `n >> 3` being one of the constants below, or [FIRST_SEAT] plus a Seat
 *
 * An argument is one piece; a [NUMBER] or [GROUP] of several pieces may appear only there.
 */
internal class CodedTextCodec(pack: List<Card>, private val presetId: String) {
    private val names = pack.map { it.displayName }
    private val labels = pack.map { GameText.cardLabel(it) }
    private val nameIndex = indexOf(names)
    private val labelIndex = indexOf(labels)

    private fun indexOf(texts: List<String>): Map<String, Int> =
        HashMap<String, Int>().apply { texts.forEachIndexed { i, text -> if (text.isNotEmpty()) getOrPut(text) { i } } }

    fun encode(text: String): ByteArray =
        ProtoWriter().apply { pieces(CodedText.parse(text)).forEach { writePiece(it) } }.toByteArray()

    fun decode(bytes: ByteArray): String {
        val reader = Reader(bytes)
        val parts = ArrayList<Part>()
        while (reader.hasMore()) parts += reader.piece(0)
        return CodedText.join(parts)
    }

    /** [parts] with separators split off, so each can be written as one piece. */
    private fun pieces(parts: List<Part>): List<Part> = parts.flatMap { part ->
        if (part !is Part.Literal || part.text == SEPARATOR_TEXT || SEPARATOR_TEXT !in part.text) listOf(part)
        else part.text.split(SEPARATOR_TEXT).flatMapIndexed { i, piece ->
            listOfNotNull(Part.Literal(SEPARATOR_TEXT).takeIf { i > 0 }, Part.Literal(piece).takeIf { piece.isNotEmpty() })
        }
    }

    private fun ProtoWriter.writeNumber(n: Int) = writeRawVarint64(n.toLong())
    private fun ProtoWriter.writeSpecial(kind: Int) = writeNumber((kind shl 3) or SPECIAL)

    private fun ProtoWriter.writeText(text: String) {
        val bytes = text.encodeToByteArray()
        writeNumber(bytes.size)
        writeRaw(bytes)
    }

    private fun ProtoWriter.writePiece(part: Part) {
        when (part) {
            is Part.Literal -> writeLiteral(part.text)
            is Part.Seat -> if (part.index in 0..MAX_SHORT_SEAT) writeSpecial(FIRST_SEAT + part.index) else {
                writeLiteral("Seat ${part.index}")
            }
            is Part.Preset -> if (part.id == presetId) writeSpecial(THIS_PRESET) else {
                writeSpecial(OTHER_PRESET)
                writeText(part.id)
            }
            is Part.Alternate -> {
                writeSpecial(ALTERNATE)
                writeText(part.english)
                writePiece(Part.Message(part.section, part.key))
            }
            is Part.Message -> {
                val code = TextCodes.codeOf(part.section, part.key)
                if (code != null && part.args.size <= MAX_SHORT_ARGS) writeNumber((code shl 3) or part.args.size) else {
                    writeSpecial(NAMED)
                    writeText("${part.section}.${part.key}")
                    writeNumber(part.args.size)
                }
                part.args.forEach { writeArgument(it) }
            }
        }
    }

    private fun ProtoWriter.writeArgument(arg: Any) {
        if (arg is Long) {
            writeSpecial(NUMBER)
            writeRawVarint64(ProtoWire.encodeZigZag64(arg))
            return
        }
        @Suppress("UNCHECKED_CAST")
        val pieces = pieces(arg as List<Part>)
        if (pieces.size != 1) {
            writeSpecial(GROUP)
            writeNumber(pieces.size)
        }
        pieces.forEach { writePiece(it) }
    }

    private fun ProtoWriter.writeLiteral(text: String) {
        val name = nameIndex[text]
        val cards = text.split(' ').map { labelIndex[it] ?: -1 }
        when {
            text == SEPARATOR_TEXT -> writeSpecial(SEPARATOR)
            cards.all { it >= 0 } -> {
                writeSpecial(CARD_LABELS)
                writeNumber(cards.size)
                cards.forEach { writeNumber(it) }
            }
            name != null -> {
                writeSpecial(CARD_NAME)
                writeNumber(name)
            }
            else -> {
                val bytes = text.encodeToByteArray()
                writeNumber((bytes.size shl 3) or LITERAL)
                writeRaw(bytes)
            }
        }
    }

    private inner class Reader(private val data: ByteArray) {
        private var pos = 0

        fun hasMore(): Boolean = pos < data.size

        private fun number(): Long {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                require(pos < data.size) { "Truncated text in a Seat View" }
                val b = data[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            throw IllegalArgumentException("Malformed text in a Seat View")
        }

        /** A count of things that take at least a byte each, so a short text can't claim many. */
        private fun count(): Int = checkedCount(number())

        private fun checkedCount(n: Long): Int {
            require(n in 0..(data.size - pos).toLong()) { "Truncated text in a Seat View" }
            return n.toInt()
        }

        private fun text(bytes: Int): String {
            pos += bytes
            return CodedText.clean(data.decodeToString(pos - bytes, pos))
        }

        fun piece(depth: Int): Part {
            require(depth <= MAX_DEPTH) { "Text in a Seat View is nested too deeply" }
            val head = number()
            val value = head ushr 3
            return when (val kind = (head and 7).toInt()) {
                LITERAL -> Part.Literal(text(checkedCount(value)))
                SPECIAL -> special(value, depth)
                else -> message(if (value <= Int.MAX_VALUE) TextCodes.messageOf(value.toInt()) else null, kind, depth)
            }
        }

        private fun message(name: Pair<String, String>?, argCount: Int, depth: Int): Part {
            val args = List(argCount) { argument(depth + 1) }
            // A message from a newer version: its arguments are read past, so the rest still shows.
            return if (name == null) Part.Literal(CodedText.UNKNOWN) else Part.Message(name.first, name.second, args)
        }

        private fun special(kind: Long, depth: Int): Part = when (kind) {
            SEPARATOR.toLong() -> Part.Literal(SEPARATOR_TEXT)
            CARD_LABELS.toLong() -> Part.Literal(List(count()) { card(labels) }.joinToString(" "))
            CARD_NAME.toLong() -> Part.Literal(card(names))
            THIS_PRESET.toLong() -> Part.Preset(presetId)
            OTHER_PRESET.toLong() -> Part.Preset(text(count()))
            ALTERNATE.toLong() -> {
                val english = text(count())
                when (val other = piece(depth + 1)) {
                    is Part.Message -> Part.Alternate(english, other.section, other.key)
                    else -> Part.Literal(english)
                }
            }
            NAMED.toLong() -> {
                val name = text(count())
                message(name.substringBefore('.') to name.substringAfter('.'), count(), depth)
            }
            in FIRST_SEAT.toLong()..(FIRST_SEAT + MAX_SHORT_SEAT).toLong() -> Part.Seat(kind.toInt() - FIRST_SEAT)
            else -> throw IllegalArgumentException("Unknown text in a Seat View")
        }

        private fun card(texts: List<String>): String {
            val at = number()
            require(at in texts.indices) { "Unknown card in a Seat View's text" }
            return CodedText.clean(texts[at.toInt()])
        }

        private fun argument(depth: Int): Any {
            val start = pos
            val head = number()
            return when (head) {
                NUMBER_HEAD -> ProtoWire.decodeZigZag64(number())
                GROUP_HEAD -> List(count()) { piece(depth + 1) }
                else -> {
                    pos = start
                    listOf(piece(depth))
                }
            }
        }
    }

    private companion object {
        const val SEPARATOR_TEXT = " • "
        const val MAX_SHORT_ARGS = 5
        const val LITERAL = 6
        const val SPECIAL = 7

        // Never renumber these. Those under 16, Seats 0 to 7 among them, take one byte.
        const val SEPARATOR = 0
        const val NUMBER = 1
        const val CARD_LABELS = 2
        const val CARD_NAME = 3
        const val GROUP = 4
        const val THIS_PRESET = 5
        const val OTHER_PRESET = 6
        const val ALTERNATE = 7
        const val FIRST_SEAT = 8
        const val MAX_SHORT_SEAT = 31
        const val NAMED = 48

        const val NUMBER_HEAD = ((NUMBER shl 3) or SPECIAL).toLong()
        const val GROUP_HEAD = ((GROUP shl 3) or SPECIAL).toLong()

        /** Log lines nest three or four deep; this only stops texts made to hang a reader. */
        const val MAX_DEPTH = 12
    }
}
