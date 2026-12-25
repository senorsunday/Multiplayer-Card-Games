package com.cardgames.core.protocol

import com.cardgames.core.catalog.CodedText
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.platform.Base64Url
import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.engine.DealSeatSummary
import com.cardgames.core.engine.DealSummary
import com.cardgames.core.engine.PokerRaiseBounds
import com.cardgames.core.engine.RevealedSeatCards
import com.cardgames.core.engine.TableActionButton
import com.cardgames.core.engine.TableEventPopup
import com.cardgames.core.engine.TablePhase
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.engine.inLanguage
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.games.HandOrder
import com.cardgames.core.model.FairPlayMode
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.RulesetCodec
import com.cardgames.core.model.Seat
import com.cardgames.core.table.CardPick

/**
 * Wire format of a Seat View: the table exactly as one Seat (or a Spectator) may see it, which is
 * what the Hub sends Guests instead of the deal itself. It carries that Seat's own hand and the
 * cards face up on the table, never the deal seed or another Seat's hidden cards, so a Guest's
 * device can't work out the other hands.
 *
 * Each card is written once in a table at the front and referred to by its position after that.
 *
 * Texts travel as message numbers and arguments ([CodedText], packed by [CodedTextCodec]), and each
 * Guest's device writes them out in its own language. Views from before that carried the Hub's
 * finished sentences, in fields 11, 19, 22, 23, 28 and 39 and in parts of 16, 24, 25, 26, 27 and 37;
 * those are still read, and never written.
 */
object SeatViewCodec {
    private val registry by lazy { DefaultFamilyRegistry.create() }

    private const val MAX_CARDS = 4096
    private const val MAX_ITEMS = 1024

    /** [view]'s texts should be [CodedText] (`localeTag = CodedText.LOCALE`); others are sent as they are. */
    fun encode(view: TableUiSnapshot): ByteArray {
        val cards = LinkedHashMap<Card, Int>()
        fun ref(card: Card): Int = cards.getOrPut(card) { cards.size }
        // The texts name cards by their place in this deck's pack.
        val deck = cardsIn(view).groupingBy { it.deckSystemId }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        // Collect every card first so the table can be written before anything refers to it.
        val body = ProtoWriter().apply { writeBody(view, textCodec(deck, view.preset.id), ::ref) }.toByteArray()
        // A card from the standard pack of the usual deck is three numbers: pack position + 1, id
        // and copy. A 0 stands for the next card written out in full.
        val table = ArrayList<Int>()
        val full = ArrayList<Card>()
        for (card in cards.keys) {
            val at = if (card.deckSystemId == deck) templateIndex(card) else -1
            if (at >= 0) {
                table += at + 1
                table += card.id
                table += card.copyIndex
            } else {
                table += 0
                full += card
            }
        }
        return ProtoWriter().apply {
            writeString(3, deck)
            writePackedInt32(4, table)
            for (card in full) writeMessage(1) { writeCard(card) }
            writeBytes(2, body, writeDefault = true)
        }.toByteArray()
    }

    /** The view in [bytes], with its texts in the language [localeTag]. */
    fun decode(bytes: ByteArray, localeTag: String = "en"): TableUiSnapshot = decodeCoded(bytes).inLanguage(localeTag)

    /** Every card [view] shows, for choosing its deck. */
    private fun cardsIn(view: TableUiSnapshot): Set<Card> = LinkedHashSet<Card>().apply {
        addAll(view.tableCards)
        addAll(view.handCards)
        view.lastDealSummary?.let { s -> s.rows.forEach { addAll(it.revealedCards) }; addAll(s.boardCards); addAll(s.extraCards) }
        view.visibleSeatCards.forEach { addAll(it.cards) }
        view.lastCompletedTrickCards.forEach { add(it.second) }
    }

    private fun textCodec(deck: String, presetId: String) = CodedTextCodec(packOf(deck), presetId)

    /** The view in [bytes] with its texts still [CodedText], for a table that shows them in any language. */
    fun decodeCoded(bytes: ByteArray): TableUiSnapshot {
        val r = ProtoReader(bytes)
        val full = mutableListOf<Card>()
        val table = mutableListOf<Int>()
        var deck = ""
        var body: ByteArray? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> {
                    require(full.size < MAX_CARDS) { "Too many cards in a Seat View" }
                    full += readCard(r.readSubReader())
                }
                2 -> body = r.readBytes()
                3 -> deck = r.readString()
                4 -> r.readPackedInt32(table, MAX_CARDS * 3)
                else -> r.skipField(tag and 0x07)
            }
        }
        val pack = if (table.any { it > 0 }) packOf(deck) else emptyList()
        val cards = ArrayList<Card>()
        var i = 0
        var nextFull = 0
        while (i < table.size) {
            val at = table[i++]
            cards += if (at == 0) {
                full.getOrNull(nextFull++) ?: throw IllegalArgumentException("Missing card in a Seat View")
            } else {
                require(i + 1 < table.size) { "Truncated card table in a Seat View" }
                val template = pack.getOrNull(at - 1) ?: throw IllegalArgumentException("Unknown card in a Seat View")
                template.copy(id = table[i++], copyIndex = table[i++])
            }
        }
        val card = { n: Int -> cards.getOrNull(n) ?: throw IllegalArgumentException("Unknown card $n in a Seat View") }
        return readBody(ProtoReader(body ?: throw IllegalArgumentException("Seat View has no table")), deck, card)
    }

    /**
     * One standard pack of every registered deck, built once and never changed afterwards, so
     * threads encoding views at the same time only ever read it, and a deck name from a view that
     * isn't registered adds nothing.
     */
    private val packs: Map<String, List<Card>> by lazy {
        DeckSystems.all().associate { it.id to runCatching { it.buildSinglePack(0, 0) }.getOrDefault(emptyList()) }
    }

    /** One standard pack of [deck], which both sides can build; empty for a deck that isn't registered. */
    private fun packOf(deck: String): List<Card> = packs[deck] ?: emptyList()

    /** Where [card] sits in its standard pack, if it's that card under another id or copy; else -1. */
    private fun templateIndex(card: Card): Int {
        val pack = packOf(card.deckSystemId)
        val at = pack.indexOfFirst { it.suit == card.suit && it.rank == card.rank }
        if (at < 0) return -1
        val t = pack[at]
        val unique = pack.count { it.suit == card.suit && it.rank == card.rank } == 1
        return if (unique && t.code == card.code && t.displayName == card.displayName && t.attributes == card.attributes) at else -1
    }

    private fun ProtoWriter.writeCard(card: Card) {
        writeInt32(1, card.id, writeDefault = true)
        writeString(2, card.deckSystemId)
        writeInt32(3, card.copyIndex)
        writeString(4, card.suit)
        writeSInt32(5, card.rank)
        writeString(6, card.code)
        writeString(7, card.displayName)
        for ((k, v) in card.attributes) writeMessage(8) { writeString(1, k); writeString(2, v) }
    }

    private fun readCard(r: ProtoReader): Card {
        var id = 0
        var deck = ""
        var copy = 0
        var suit = ""
        var rank = 0
        var code = ""
        var name = ""
        val attrs = LinkedHashMap<String, String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> id = r.readInt32()
                2 -> deck = r.readString()
                3 -> copy = r.readInt32()
                4 -> suit = r.readString()
                5 -> rank = r.readSInt32()
                6 -> code = r.readString()
                7 -> name = r.readString()
                8 -> readPair(r.readSubReader()).let { (k, v) -> if (attrs.size < 64) attrs[k] = v }
                else -> r.skipField(tag and 0x07)
            }
        }
        return Card(id, deck, copy, suit, rank, code, name, attrs)
    }

    private fun readPair(r: ProtoReader): Pair<String, String> {
        var k = ""
        var v = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> k = r.readString()
                2 -> v = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return k to v
    }

    private fun isKeyHex(s: String) = s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' }

    /** A Seat, with a Player's 32-byte key as raw bytes rather than hex; Bot runners aren't shared. */
    private fun ProtoWriter.writeViewSeat(seat: Seat) {
        val key = seat.peerId.takeIf(::isKeyHex)
        val plain = seat.copy(peerId = if (key != null) "" else seat.peerId, aiRunnerPeerId = null)
        writeBytes(1, ProtoWriter().apply { with(TableMessageProtobufCodec) { writeSeat(plain) } }.toByteArray(), writeDefault = true)
        if (key != null) writeBytes(2, key.hexToBytes(), writeDefault = true)
    }

    private fun readViewSeat(r: ProtoReader): Seat {
        var seat: Seat? = null
        var key: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> seat = TableMessageProtobufCodec.readSeat(ProtoReader(r.readBytes()))
                2 -> key = r.readBytes().also { require(it.size == 32) { "Bad key in a Seat View" } }.toHex()
                else -> r.skipField(tag and 0x07)
            }
        }
        val s = seat ?: throw IllegalArgumentException("Empty Seat in a Seat View")
        return if (key != null) s.copy(peerId = key) else s
    }

    private fun ProtoWriter.writeIntMap(field: Int, map: Map<Int, Int>) {
        for ((k, v) in map) writeMessage(field) { writeSInt32(1, k, writeDefault = true); writeSInt32(2, v, writeDefault = true) }
    }

    private fun ProtoWriter.writeLongMap(field: Int, map: Map<Int, Long>) {
        for ((k, v) in map) writeMessage(field) { writeSInt32(1, k, writeDefault = true); writeSInt64(2, v, writeDefault = true) }
    }

    private fun readIntEntry(r: ProtoReader): Pair<Int, Int> {
        var k = 0
        var v = 0
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> k = r.readSInt32()
                2 -> v = r.readSInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        return k to v
    }

    private fun readLongEntry(r: ProtoReader): Pair<Int, Long> {
        var k = 0
        var v = 0L
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> k = r.readSInt32()
                2 -> v = r.readSInt64()
                else -> r.skipField(tag and 0x07)
            }
        }
        return k to v
    }

    private fun ProtoWriter.writeText(field: Int, text: String, texts: CodedTextCodec) =
        writeBytes(field, texts.encode(text), writeDefault = true)

    private fun ProtoReader.readText(texts: CodedTextCodec): String = texts.decode(readBytes())

    /** A finished sentence from an older Hub, as text without codes. */
    private fun ProtoReader.readOldText(): String = CodedText.clean(readString())

    private fun ProtoWriter.writeCards(field: Int, cards: List<Card>, ref: (Card) -> Int) =
        writePackedInt32(field, cards.map(ref))

    private fun ProtoWriter.writeBody(v: TableUiSnapshot, texts: CodedTextCodec, ref: (Card) -> Int) {
        writeString(1, v.matchId)
        writeInt32(2, v.dealNumber)
        writeString(3, v.preset.id)
        // The ruleset's plain text compresses well against a turn code's dictionary.
        writeString(4, RulesetCodec.encodeCanonical(v.ruleset))
        writeInt32(5, v.playMode.ordinal, writeDefault = true)
        writeInt32(6, v.fairPlayMode.ordinal, writeDefault = true)
        for (seat in v.seats) writeMessage(7) { writeViewSeat(seat) }
        writeSInt32(8, v.viewingSeatIndex, writeDefault = true)
        writeSInt32(9, v.activeSeatIndex, writeDefault = true)
        v.awaitingPrivacyHandoffForSeat?.let { writeSInt32(10, it, writeDefault = true) }
        writeText(50, v.statusBanner, texts)
        writeCards(12, v.tableCards, ref)
        writeCards(13, v.handCards, ref)
        writePackedInt32(14, v.legalCardIds.sorted())
        writePackedInt32(15, v.faceDownHandIndices.sorted())
        for (b in v.actionButtons) writeMessage(16) { writeString(1, b.id); writeText(4, b.label, texts); writeBool(3, b.emphasized) }
        writeIntMap(17, v.cumulativeScores)
        writeBool(18, v.dealComplete)
        for (line in v.recentLog) writeText(51, line, texts)
        writeInt32(20, v.phase.ordinal, writeDefault = true)
        writeBool(21, v.canPlayCardsNow, writeDefault = true)
        writeText(52, v.playActionLabel, texts)
        v.cardPlayDisabledHint?.let { writeText(53, it, texts) }
        v.lastDealSummary?.let { s -> writeMessage(24) { writeSummary(s, texts, ref) } }
        v.latestPopup?.let { p -> writeMessage(25) { writeInt64(1, p.id); writeText(4, p.title, texts); writeText(5, p.detail, texts) } }
        for (seat in v.visibleSeatCards) writeMessage(26) {
            writeSInt32(1, seat.seatIndex, writeDefault = true)
            writeText(7, seat.displayName, texts)
            writeCards(3, seat.cards, ref)
            seat.statusNote?.let { writeText(8, it, texts) }
            writeBool(5, seat.isViewer)
            writeBool(6, seat.isOpenHand)
        }
        for ((label, card) in v.lastCompletedTrickCards) writeMessage(27) { writeText(3, label, texts); writeInt32(2, ref(card), writeDefault = true) }
        v.lastCompletedTrickLabel?.let { writeText(54, it, texts) }
        writeLongMap(29, v.seatChipStacks)
        writePackedInt32(30, v.eliminatedSeats.sorted())
        writeLongMap(31, v.totalDebtBySeat)
        v.matchChampionSeat?.let { writeSInt32(32, it, writeDefault = true) }
        v.pokerRaiseBounds?.let { b ->
            writeMessage(33) {
                writeSInt64(1, b.minRaiseTo); writeSInt64(2, b.maxRaiseTo); writeSInt64(3, b.toCall)
                writeSInt64(4, b.currentBet); writeSInt64(5, b.potSize); writeSInt64(6, b.stack); writeBool(7, b.isFixedLimit)
            }
        }
        writeSInt32(34, v.dealerSeatIndex)
        writeLongMap(35, v.seatStreetBets)
        v.currentPotChips?.let { writeSInt64(36, it, writeDefault = true) }
        for ((name, score) in v.partnershipScores) writeMessage(37) { writeText(3, name, texts); writeSInt32(2, score, writeDefault = true) }
        v.matchTargetScore?.let { writeSInt32(38, it, writeDefault = true) }
        v.matchWinnerHeadline?.let { writeText(55, it, texts) }
        v.cribbageTargetScore?.let { writeSInt32(40, it, writeDefault = true) }
        // The reader keeps 256 entries, so send the latest 256, as the resync format does.
        for (e in v.dealScoreLedger.takeLast(256)) writeMessage(41) {
            writeInt32(1, e.dealNumber, writeDefault = true)
            writeIntMap(2, e.deltasBySeat)
            writeIntMap(3, e.totalsBySeat)
        }
        v.activeTrumpSuit?.let { writeString(42, it, writeDefault = true) }
        v.heartsPassDirection?.let { writeString(43, it, writeDefault = true) }
        writePackedInt32(44, v.botHeldSeats.sorted())
        writeInt32(45, v.blindLevel)
        v.currentStartingBet?.let { writeSInt64(46, it, writeDefault = true) }
        writeBool(47, v.isSpectatorView)
        writeIntMap(48, v.seatHandCounts)
        writeIntMap(49, v.liveDealScores)
        writePackedInt32(56, v.cardPick.sizes.sorted())
        writeBool(57, v.cardPick.oneRank)
        writeInt32(58, v.handOrder.ordinal)
    }

    private fun ProtoWriter.writeSummary(s: DealSummary, texts: CodedTextCodec, ref: (Card) -> Int) {
        writeInt32(1, s.dealNumber)
        writeText(9, s.headline, texts)
        writeText(10, s.unitLabel, texts)
        for (row in s.rows) writeMessage(4) {
            writeSInt32(1, row.seatIndex, writeDefault = true)
            writeText(10, row.displayName, texts)
            writeBool(3, row.isAi)
            writeSInt32(4, row.dealDelta)
            writeSInt32(5, row.newTotal)
            writeBool(6, row.isWinner)
            writeCards(7, row.revealedCards, ref)
            row.handDescription?.let { writeText(11, it, texts) }
            row.netProfit?.let { writeSInt64(9, it, writeDefault = true) }
        }
        writeCards(5, s.boardCards, ref)
        s.boardLabel?.let { writeText(11, it, texts) }
        writeCards(7, s.extraCards, ref)
        s.extraCardsLabel?.let { writeText(12, it, texts) }
    }

    private fun readCards(r: ProtoReader, card: (Int) -> Card): List<Card> {
        val refs = mutableListOf<Int>()
        r.readPackedInt32(refs, MAX_CARDS)
        return refs.map(card)
    }

    private fun readInts(r: ProtoReader): List<Int> = mutableListOf<Int>().also { r.readPackedInt32(it, MAX_CARDS) }

    private fun readSummary(r: ProtoReader, texts: CodedTextCodec, card: (Int) -> Card): DealSummary {
        var deal = 0
        var headline = ""
        var unit = ""
        val rows = mutableListOf<DealSeatSummary>()
        var board = emptyList<Card>()
        var boardLabel: String? = null
        var extra = emptyList<Card>()
        var extraLabel: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> deal = r.readInt32()
                2 -> headline = r.readOldText()
                9 -> headline = r.readText(texts)
                3 -> unit = r.readOldText()
                10 -> unit = r.readText(texts)
                4 -> {
                    val s = r.readSubReader()
                    var seat = 0
                    var name = ""
                    var ai = false
                    var delta = 0
                    var total = 0
                    var winner = false
                    var revealed = emptyList<Card>()
                    var desc: String? = null
                    var net: Long? = null
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> seat = s.readSInt32()
                            2 -> name = s.readOldText()
                            10 -> name = s.readText(texts)
                            3 -> ai = s.readBool()
                            4 -> delta = s.readSInt32()
                            5 -> total = s.readSInt32()
                            6 -> winner = s.readBool()
                            7 -> revealed = readCards(s, card)
                            8 -> desc = s.readOldText()
                            11 -> desc = s.readText(texts)
                            9 -> net = s.readSInt64()
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    if (rows.size < MAX_ITEMS) rows += DealSeatSummary(seat, name, ai, delta, total, winner, revealed, desc, net)
                }
                5 -> board = readCards(r, card)
                6 -> boardLabel = r.readOldText()
                11 -> boardLabel = r.readText(texts)
                7 -> extra = readCards(r, card)
                8 -> extraLabel = r.readOldText()
                12 -> extraLabel = r.readText(texts)
                else -> r.skipField(tag and 0x07)
            }
        }
        return DealSummary(deal, headline, unit, rows, board, boardLabel, extra, extraLabel)
    }

    private fun readBody(r: ProtoReader, deck: String, card: (Int) -> Card): TableUiSnapshot {
        var matchId = ""
        var deal = 0
        var presetId = ""
        // The preset comes before every text, so this is made with the right one.
        val texts by lazy(LazyThreadSafetyMode.NONE) { textCodec(deck, presetId) }
        var rulesetCode = ""
        var playMode = 0
        var fairPlay = 0
        val seats = mutableListOf<Seat>()
        var viewing = 0
        var active = 0
        var handoff: Int? = null
        var banner = ""
        var table = emptyList<Card>()
        var hand = emptyList<Card>()
        var legal = emptyList<Int>()
        var faceDown = emptyList<Int>()
        val buttons = mutableListOf<TableActionButton>()
        val scores = LinkedHashMap<Int, Int>()
        var complete = false
        val log = mutableListOf<String>()
        var phase = TablePhase.PLAYING.ordinal
        var canPlay = true
        var playLabel = "Play"
        var disabledHint: String? = null
        var summary: DealSummary? = null
        var popup: TableEventPopup? = null
        val visible = mutableListOf<RevealedSeatCards>()
        val trick = mutableListOf<Pair<String, Card>>()
        var trickLabel: String? = null
        var pickSizes = emptyList<Int>()
        var pickOneRank = false
        var handOrder = 0
        val chips = LinkedHashMap<Int, Long>()
        var eliminated = emptyList<Int>()
        val debt = LinkedHashMap<Int, Long>()
        var champion: Int? = null
        var bounds: PokerRaiseBounds? = null
        var dealer = 0
        val street = LinkedHashMap<Int, Long>()
        var pot: Long? = null
        val partnerships = mutableListOf<Pair<String, Int>>()
        var target: Int? = null
        var winnerHeadline: String? = null
        var cribTarget: Int? = null
        val ledger = mutableListOf<DealScoreEntry>()
        var trump: String? = null
        var passDir: String? = null
        var botHeld = emptyList<Int>()
        var blind = 1
        var startingBet: Long? = null
        var spectator = false
        val handCounts = LinkedHashMap<Int, Int>()
        val live = LinkedHashMap<Int, Int>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> deal = r.readInt32()
                3 -> presetId = r.readString()
                4 -> rulesetCode = r.readString()
                5 -> playMode = r.readInt32()
                6 -> fairPlay = r.readInt32()
                7 -> if (seats.size < 32) seats += readViewSeat(r.readSubReader()) else r.skipField(2)
                8 -> viewing = r.readSInt32()
                9 -> active = r.readSInt32()
                10 -> handoff = r.readSInt32()
                11 -> banner = r.readOldText()
                50 -> banner = r.readText(texts)
                12 -> table = readCards(r, card)
                13 -> hand = readCards(r, card)
                14 -> legal = readInts(r)
                15 -> faceDown = readInts(r)
                16 -> {
                    val s = r.readSubReader()
                    var id = ""
                    var label = ""
                    var emph = false
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> id = s.readString()
                            2 -> label = s.readOldText()
                            4 -> label = s.readText(texts)
                            3 -> emph = s.readBool()
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    if (buttons.size < MAX_ITEMS) buttons += TableActionButton(id, label, emph)
                }
                17 -> readIntEntry(r.readSubReader()).let { (k, v) -> scores[k] = v }
                18 -> complete = r.readBool()
                19 -> r.readOldText().let { if (log.size < MAX_ITEMS) log += it }
                51 -> r.readText(texts).let { if (log.size < MAX_ITEMS) log += it }
                20 -> phase = r.readInt32()
                21 -> canPlay = r.readBool()
                22 -> playLabel = r.readOldText()
                52 -> playLabel = r.readText(texts)
                23 -> disabledHint = r.readOldText()
                53 -> disabledHint = r.readText(texts)
                24 -> summary = readSummary(r.readSubReader(), texts, card)
                25 -> {
                    val s = r.readSubReader()
                    var id = 0L
                    var title = ""
                    var detail = ""
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> id = s.readInt64()
                            2 -> title = s.readOldText()
                            4 -> title = s.readText(texts)
                            3 -> detail = s.readOldText()
                            5 -> detail = s.readText(texts)
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    popup = TableEventPopup(id, title, detail)
                }
                26 -> {
                    val s = r.readSubReader()
                    var seat = 0
                    var name = ""
                    var cards = emptyList<Card>()
                    var note: String? = null
                    var isViewer = false
                    var isOpenHand = false
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> seat = s.readSInt32()
                            2 -> name = s.readOldText()
                            7 -> name = s.readText(texts)
                            3 -> cards = readCards(s, card)
                            4 -> note = s.readOldText()
                            8 -> note = s.readText(texts)
                            5 -> isViewer = s.readBool()
                            6 -> isOpenHand = s.readBool()
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    if (visible.size < MAX_ITEMS) visible += RevealedSeatCards(seat, name, cards, note, isViewer, isOpenHand = isOpenHand)
                }
                27 -> {
                    val s = r.readSubReader()
                    var label = ""
                    var ref = 0
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> label = s.readOldText()
                            3 -> label = s.readText(texts)
                            2 -> ref = s.readInt32()
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    if (trick.size < MAX_ITEMS) trick += label to card(ref)
                }
                28 -> trickLabel = r.readOldText()
                54 -> trickLabel = r.readText(texts)
                29 -> readLongEntry(r.readSubReader()).let { (k, v) -> chips[k] = v }
                30 -> eliminated = readInts(r)
                31 -> readLongEntry(r.readSubReader()).let { (k, v) -> debt[k] = v }
                32 -> champion = r.readSInt32()
                33 -> {
                    val s = r.readSubReader()
                    val vals = LongArray(6)
                    var fixed = false
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (val f = t ushr 3) {
                            in 1..6 -> vals[f - 1] = s.readSInt64()
                            7 -> fixed = s.readBool()
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    bounds = PokerRaiseBounds(vals[0], vals[1], vals[2], vals[3], vals[4], vals[5], fixed)
                }
                34 -> dealer = r.readSInt32()
                35 -> readLongEntry(r.readSubReader()).let { (k, v) -> street[k] = v }
                36 -> pot = r.readSInt64()
                37 -> {
                    val s = r.readSubReader()
                    var name = ""
                    var score = 0
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> name = s.readOldText()
                            3 -> name = s.readText(texts)
                            2 -> score = s.readSInt32()
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    if (partnerships.size < MAX_ITEMS) partnerships += name to score
                }
                38 -> target = r.readSInt32()
                39 -> winnerHeadline = r.readOldText()
                55 -> winnerHeadline = r.readText(texts)
                40 -> cribTarget = r.readSInt32()
                41 -> {
                    val s = r.readSubReader()
                    var n = 0
                    val deltas = LinkedHashMap<Int, Int>()
                    val totals = LinkedHashMap<Int, Int>()
                    while (s.hasMore()) {
                        val t = s.readTag()
                        when (t ushr 3) {
                            1 -> n = s.readInt32()
                            2 -> readIntEntry(s.readSubReader()).let { (k, v) -> deltas[k] = v }
                            3 -> readIntEntry(s.readSubReader()).let { (k, v) -> totals[k] = v }
                            else -> s.skipField(t and 0x07)
                        }
                    }
                    if (ledger.size < 256) ledger += DealScoreEntry(n, deltas, totals)
                }
                42 -> trump = r.readString()
                43 -> passDir = r.readString()
                44 -> botHeld = readInts(r)
                45 -> blind = r.readInt32()
                46 -> startingBet = r.readSInt64()
                47 -> spectator = r.readBool()
                48 -> readIntEntry(r.readSubReader()).let { (k, v) -> handCounts[k] = v }
                49 -> readIntEntry(r.readSubReader()).let { (k, v) -> live[k] = v }
                56 -> pickSizes = readInts(r)
                57 -> pickOneRank = r.readBool()
                58 -> handOrder = r.readInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        val preset = registry.getPreset(presetId) ?: throw IllegalArgumentException("Unknown game '$presetId' in a Seat View")
        val ruleset = runCatching { RulesetCodec.fromShareCode("MCG1:" + Base64Url.encode(rulesetCode.encodeToByteArray())) }
            .getOrElse { preset.defaultRuleset }
        return TableUiSnapshot(
            matchId = matchId,
            dealNumber = deal,
            preset = preset,
            ruleset = ruleset,
            playMode = PlayMode.entries.getOrElse(playMode) { PlayMode.entries.first() },
            fairPlayMode = FairPlayMode.entries.getOrElse(fairPlay) { FairPlayMode.entries.first() },
            seats = seats,
            viewingSeatIndex = viewing,
            activeSeatIndex = active,
            awaitingPrivacyHandoffForSeat = handoff,
            statusBanner = banner,
            tableCards = table,
            handCards = hand,
            legalCardIds = legal.toSet(),
            faceDownHandIndices = faceDown.toSet(),
            actionButtons = buttons,
            cumulativeScores = scores,
            dealComplete = complete,
            recentLog = log,
            phase = TablePhase.entries.getOrElse(phase) { TablePhase.PLAYING },
            canPlayCardsNow = canPlay,
            playActionLabel = playLabel,
            cardPlayDisabledHint = disabledHint,
            lastDealSummary = summary,
            latestPopup = popup,
            visibleSeatCards = visible,
            lastCompletedTrickCards = trick,
            lastCompletedTrickLabel = trickLabel,
            seatChipStacks = chips,
            eliminatedSeats = eliminated.toSet(),
            totalDebtBySeat = debt,
            matchChampionSeat = champion,
            pokerRaiseBounds = bounds,
            dealerSeatIndex = dealer,
            seatStreetBets = street,
            currentPotChips = pot,
            partnershipScores = partnerships,
            matchTargetScore = target,
            matchWinnerHeadline = winnerHeadline,
            cribbageTargetScore = cribTarget,
            dealScoreLedger = ledger,
            activeTrumpSuit = trump,
            heartsPassDirection = passDir,
            botHeldSeats = botHeld.toSet(),
            blindLevel = blind,
            currentStartingBet = startingBet,
            isSpectatorView = spectator,
            seatHandCounts = handCounts,
            liveDealScores = live,
            cardPick = CardPick(pickSizes.toSet(), pickOneRank),
            handOrder = HandOrder.entries.getOrElse(handOrder) { HandOrder.SUIT_OR_RANK }
        )
    }
}
