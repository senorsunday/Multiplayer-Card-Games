package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TablePhase
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.RemoteMoveGate
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.protocol.SeatViewCodec
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class SeatViewTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun hubFor(presetId: String, seed: Int, guestSeat: Int = 1): TableMatchController? {
        val preset = registry.getPreset(presetId) ?: return null
        val n = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers).coerceAtLeast(2).coerceAtMost(preset.maxPlayers)
        if (guestSeat >= n) return null
        val seats = (0 until n).map { Seat(it, "p$it", "P$it", isAi = it != 0 && it != guestSeat) }
        return TableMatchController("m-$presetId", preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, seats, Random(seed))
    }

    private fun TableUiSnapshot.allCards(): List<Card> =
        tableCards + handCards + lastCompletedTrickCards.map { it.second } +
            (lastDealSummary?.let { s -> s.boardCards + s.extraCards + s.rows.flatMap { it.revealedCards } } ?: emptyList())

    @Test
    fun aSeatViewSurvivesTheWireForEveryGame() {
        var checked = 0
        for (preset in registry.allPresets()) {
            val hub = hubFor(preset.id, 7) ?: continue
            hub.stepAllPendingAiTurns(8)
            val message = SeatViews.forSeat(hub, 1)
            val wire = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(message)) as TableMessage.SeatView
            assertEquals(message, wire)
            val expected = hub.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
            val decoded = SeatViewCodec.decode(wire.view)
            assertEquals(preset.id, expected.copy(ruleset = decoded.ruleset), decoded)
            assertEquals(preset.id, expected.ruleset.presetId, decoded.ruleset.presetId)
            checked++
        }
        assertTrue("checked $checked games", checked > 50)
    }

    private val uniqueNamesCache = ConcurrentHashMap<String, Set<String>>()

    /** Card names that only one card of a single [deck] pack has. */
    private fun uniqueNames(deck: String): Set<String> = uniqueNamesCache.getOrPut(deck) {
        com.cardgames.core.deck.DeckSystems.get(deck).buildSinglePack(0, 0)
            .groupBy { it.displayName }.filterValues { it.size == 1 }.keys.filter { it.length > 3 }.toSet()
    }

    /** Every text a view shows: status, hints, buttons, log, popups, summaries. */
    private fun TableUiSnapshot.allText(): String = buildList {
        add(statusBanner); add(playActionLabel); cardPlayDisabledHint?.let(::add)
        // A menu of cards to call as partner or to signal, or of contracts about a card, names it whoever holds it.
        actionButtons.filterNot { b -> listOf("FRIEND:", "SIGNAL:", "PICK:").any { b.id.startsWith(it) } }.forEach { add(it.label) }
        // Cards a Player shows to everybody, and the card a declarer calls as partner, are public by the rules.
        val openAct = Regex(" (shakes with|shows|names trumps with|declares|calls .* as partner)")
        addAll(recentLog.filterNot { openAct.containsMatchIn(it) })
        latestPopup?.let { add(it.title); add(it.detail) }
        lastCompletedTrickLabel?.let(::add)
        matchWinnerHeadline?.let(::add)
        visibleSeatCards.forEach { v -> v.statusNote?.let(::add) }
        lastDealSummary?.let { s -> add(s.headline); s.rows.forEach { r -> r.handDescription?.let(::add) } }
    }.joinToString("\n")

    /**
     * Checks the views of Seat 1 and of a Spectator at [hub]'s current position, as they come off
     * the wire: no card another Seat holds hidden may appear in them, as a card or in their text.
     */
    private fun assertPrivate(hub: TableMatchController, where: String, everPublic: Set<String> = emptySet()) {
        val guest = SeatViewCodec.decode(SeatViews.forSeat(hub, 1).view)
        val spectator = SeatViewCodec.decode(SeatViews.forSeat(hub, SeatViews.SPECTATOR).view)
        assertTrue(where, spectator.handCards.isEmpty())
        assertTrue(where, spectator.isSpectatorView)
        // A snapshot leaves its own viewing Seat out of the shown cards, so ask from another Seat.
        val references = hub.seats.indices.map {
            hub.snapshot(defaultViewerSeat = (it + 1) % hub.seats.size, isSpectator = true, forceViewerSeat = true)
        }
        val ownViews = hub.seats.indices.map { hub.snapshot(defaultViewerSeat = it, forceViewerSeat = true) }
        // A Spectator sees every card any Seat has shown, Seat 0's included.
        for (seat in hub.seats.indices) {
            // What most other Seats see: a Bridge declarer holds the dummy as a second hand instead of seeing it beside the table.
            val shownBySeat = hub.seats.indices.filter { (it + 1) % hub.seats.size != seat }.map { i ->
                references[i].visibleSeatCards.filter { it.seatIndex == seat }.flatMap { it.cards }
            }.groupBy { it }.values.maxWith(compareBy({ it.size }, { -it[0].size })).first()
            assertEquals("$where: Seat $seat's shown cards for a Spectator", shownBySeat,
                spectator.visibleSeatCards.filter { it.seatIndex == seat }.flatMap { it.cards })
        }
        val guestText = guest.allText()
        val spectatorText = spectator.allText()
        // With two packs a hidden card's twin may have been played and named; then names prove nothing.
        val twinPacks = ownViews.any { v -> v.handCards.any { it.copyIndex > 0 } }
        for (other in hub.seats.indices) {
            val otherView = ownViews[other]
            val reference = references[other]
            // Cards any Seat has shown are public: face up in its hand, on the table, or a Bridge dummy its partner plays.
            // So are hands the rules show when a Deal ends (a showdown; folded hands stay hidden).
            val shown = (reference.visibleSeatCards.flatMap { it.cards } +
                (reference.lastDealSummary?.takeIf { reference.dealComplete }?.rows?.filter { it.seatIndex == other }
                    ?.flatMap { it.revealedCards }.orEmpty())).toSet()
            val public = reference.allCards().toSet() + reference.visibleSeatCards.flatMap { it.cards }
            val hidden = (otherView.handCards.toSet() - shown - otherView.tableCards.toSet())
                .filterNot { it.attributes["hidden"] == "true" }.toSet() // A face-down stand-in names no card.
            for (viewer in listOf(1, SeatViews.SPECTATOR)) {
                if (viewer == other) continue
                val view = if (viewer == 1) guest else spectator
                // Every card the view shows, the other Seat's shown cards included.
                val cards = view.allCards() + view.visibleSeatCards.flatMap { it.cards }
                // A card of another Seat's hidden hand is a leak even in the Guest's own hand.
                val leaked = cards.filter { it in hidden }
                assertTrue("$where: Seat $other's ${leaked.map { it.code }} shown to viewer $viewer", leaked.isEmpty())
                // A hidden card's name in the text, unless a public card or the viewer's own has that name too.
                val publicNames = (public + (if (viewer == 1) guest.handCards else emptyList())).map { it.displayName }.toSet() + everPublic
                // Only public card history and the Guest's own hand may name a hidden card: the Hub's
                // Spectator text is not proof, since the views are built from it. Both views' text is checked.
                val viewText = if (viewer == 1) guestText else spectatorText
                fun names(text: String, name: String) =
                    name in text && Regex("(?<!\\w)${Regex.escape(name)}(?!\\w)").containsMatchIn(text)
                // Decks with twin cards (Pinochle, two packs) can name a played twin; only unique names count.
                val named = if (twinPacks) emptyList() else hidden.filter {
                    it.copyIndex == 0 && it.displayName in uniqueNames(it.deckSystemId) &&
                        it.displayName !in publicNames && names(viewText, it.displayName)
                }
                assertTrue("$where: text names Seat $other's ${named.map { it.displayName }} to viewer $viewer", named.isEmpty())
            }
        }
    }

    @Test
    fun aGuestsViewHoldsNoOtherSeatsHiddenCardsThroughoutADeal() {
        val checked = AtomicInteger()
        // Games without a private hand: the whole layout lies on the table, and Cabo lets a Player peek at a rival's card.
        // In the square games everybody lays the same called cards, so no card in a grid is a secret.
        val openLayouts = setOf("russian-bank-crapette", "concentration-pairs", "cabo-cambio", "poker-squares", "cribbage-squares")
        val presets = registry.allPresets().filter { it.id !in openLayouts }
        // Every game's Deals stand alone, so the games are shared out over the machine's cores.
        presets.parallelStream().forEach { preset ->
            for (seed in 1..3) {
                val hub = requireNotNull(hubFor(preset.id, seed)) { preset.id }
                assertPrivate(hub, "${preset.id} seed $seed start")
                // Cards that were ever face up (a Durak pick-up, say) may be named later on.
                val everPublic = HashSet<String>()
                // Rentz has a contract named after this card.
                if (preset.id == "rentz-romanian") everPublic += "10 of Clubs"
                // Aluette's signals name one of these eight on purpose, truly or not, to whoever notices.
                if (preset.id == "aluette-signals") everPublic += (0..7).map { com.cardgames.core.games.Msg("luette$it") }
                    .map { com.cardgames.core.games.GameText("en") { "" }.render(it).substringAfter('(').substringBefore(')') }
                // Taken from the Hub's own state, never from a view under test: cards it shows face up,
                // and cards played out of every hand outside a private pass (played and captured in one
                // move, say, so they never sit on the table).
                fun remember() = (0..1).forEach { from ->
                    val v = hub.snapshot(defaultViewerSeat = from, isSpectator = true, forceViewerSeat = true)
                    everPublic += (v.allCards() + v.visibleSeatCards.flatMap { it.cards }).map { it.displayName }
                }
                fun allHands() = hub.seats.indices.flatMap { hub.snapshot(defaultViewerSeat = it, forceViewerSeat = true).handCards }
                remember()
                var hands = allHands()
                // Play the Deal on: Bots move themselves, the human Seats play the Turn Timer's move.
                var moves = 0
                while (!hub.isDealComplete() && moves < 80) {
                    val before = hub.currentActionCount()
                    val privatePass = hub.snapshot().phase == TablePhase.PASSING
                    if (!hub.stepAiTurnIfNeeded()) hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex)
                    if (hub.currentActionCount() == before) break
                    moves++
                    // A card that left the hands without landing in another hand was played out.
                    val handsBefore = hands
                    hands = allHands()
                    if (!privatePass) {
                        val stillHeld = hands.map { it.id }.toSet()
                        everPublic += handsBefore.filter { it.id !in stillHeld }.map { it.displayName }
                        // Tarot's dog is turned up for everybody before the taker picks it up.
                        if (preset.id == "french-tarot") {
                            val heldBefore = handsBefore.map { it.id }.toSet()
                            everPublic += hands.filter { it.id !in heldBefore }.map { it.displayName }
                        }
                    }
                    if (moves % 5 == 0) assertPrivate(hub, "${preset.id} seed $seed move $moves", everPublic)
                    remember()
                }
                assertPrivate(hub, "${preset.id} seed $seed after $moves moves", everPublic)
                checked.incrementAndGet()
            }
        }
        assertEquals("every game, three deals each", presets.size * 3, checked.get())
    }

    @Test
    fun aGuestPlaysAWholeHeartsDealFromSeatViewsAlone() {
        val hub = requireNotNull(hubFor("hearts", 11))
        hub.stepAllPendingAiTurns()
        var guest: TableMatchController? = null
        var guestMoves = 0
        var steps = 0
        while (!hub.isDealComplete() && steps++ < 2_000) {
            if (hub.stepAiTurnIfNeeded()) continue
            val view = SeatViews.forSeat(hub, 1)
            guest = SeatViews.guestTable(guest, view, PlayMode.LAN_TCP_P2P)
            assertTrue(guest.isSeatViewMirror)
            assertEquals(0L, guest.currentDealSeed())
            val snap = guest.snapshot()
            val active = hub.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).activeSeatIndex
            if (active != 1) {
                // Seat 0 is the Hub's own Local Seat here.
                assertTrue(hub.autoPlayForTimeout(active))
                continue
            }
            val before = guest.currentActionHistory().size
            val played = when {
                snap.phase == TablePhase.PASSING -> guest.playSelectedCards(1, snap.handCards.take(3))
                snap.legalCardIds.isNotEmpty() -> guest.playSelectedCards(1, snap.handCards.filter { it.id in snap.legalCardIds }.take(1))
                snap.actionButtons.isNotEmpty() -> guest.triggerAction(1, snap.actionButtons.first().id)
                else -> false
            }
            assertTrue("the Guest could move at step $steps", played)
            // Nothing more can be played until the Hub answers.
            assertTrue(guest.snapshot().legalCardIds.isEmpty())
            assertFalse(guest.playSelectedCards(1, snap.handCards.take(1)))
            val intent = guest.currentActionHistory().drop(before).single()
            val sequence = RemoteMoveGate.sequenceOf(view.dealNumber, view.position)
            assertEquals(RemoteMoveGate.Verdict.APPLY, RemoteMoveGate.check(hub, 1, intent, sequence))
            assertTrue("the Hub must accept the Guest's move $intent at step $steps", hub.applySerializedAction(intent))
            guestMoves++
        }
        assertTrue(hub.isDealComplete())
        assertTrue("guest moves $guestMoves", guestMoves >= 10)
        val last = SeatViews.guestTable(guest, SeatViews.forSeat(hub, 1), PlayMode.LAN_TCP_P2P)
        assertTrue(last.isDealComplete())
        assertEquals(hub.cumulativeScores, last.cumulativeScores)
        // A Guest's table runs nothing itself.
        assertFalse(last.applySerializedAction("ACT:1:NEXT_DEAL"))
        assertFalse(last.stepAiTurnIfNeeded())
    }

    @Test
    fun aGuestLearnsThatTheHubDidNotTakeItsCards() {
        val hub = hubFor("president", 3)!!
        var steps = 0
        while (hub.snapshot().activeSeatIndex != 1 || hub.snapshot(1, forceViewerSeat = true).legalCardIds.size < 3) {
            check(steps++ < 200 && !hub.isDealComplete())
            if (hub.snapshot().activeSeatIndex > 1) hub.stepAiTurnIfNeeded() else hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex)
        }
        fun answer() = SeatViews.forSeat(hub, 1)
        val guest = SeatViews.guestTable(null, answer(), PlayMode.LAN_TCP_P2P)
        val hand = guest.snapshot(1).handCards
        val odd = hand.first { a -> hand.any { it.rank != a.rank } }.let { a -> listOf(a, hand.first { it.rank != a.rank }) }
        assertTrue(guest.playSelectedCards(1, odd))
        assertFalse(hub.applySerializedAction(guest.pendingMirrorMoves().single()))
        SeatViews.guestTable(guest, answer(), PlayMode.LAN_TCP_P2P)
        assertTrue("the same table came back", guest.moveRefused)
        // The next answer that isn't one to a move says nothing about it.
        SeatViews.guestTable(guest, answer(), PlayMode.LAN_TCP_P2P)
        assertFalse(guest.moveRefused)
        val good = hand.first { c -> c.id in guest.snapshot(1).legalCardIds }
        assertFalse(guest.snapshot(1).moveMade)
        assertTrue(guest.playSelectedCards(1, listOf(good)))
        assertTrue("nothing to do but wait for the answer", guest.snapshot(1).moveMade)
        assertTrue(hub.applySerializedAction(guest.pendingMirrorMoves().single()))
        SeatViews.guestTable(guest, answer(), PlayMode.LAN_TCP_P2P)
        assertFalse(guest.moveRefused)
        assertFalse(guest.snapshot(1).moveMade)
    }

    @Test
    fun aPlayersMoveIsRefusedWhileAnAiHoldsTheirSeat() {
        val hub = hubFor("crazy-eights", 3)!!
        var guard = 0
        while (hub.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).activeSeatIndex != 1 && guard++ < 60) {
            val active = hub.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).activeSeatIndex
            if (!hub.stepAiTurnIfNeeded()) assertTrue(hub.autoPlayForTimeout(active))
        }
        val view = SeatViews.forSeat(hub, 1)
        val guest = SeatViews.guestTable(null, view, PlayMode.LAN_TCP_P2P)
        val snap = guest.snapshot()
        val before = guest.currentActionHistory().size
        assertTrue(
            if (snap.legalCardIds.isNotEmpty()) guest.playSelectedCards(1, snap.handCards.filter { it.id in snap.legalCardIds }.take(1))
            else guest.triggerAction(1, snap.actionButtons.first().id)
        )
        val intent = guest.currentActionHistory().drop(before).single()
        val sequence = RemoteMoveGate.sequenceOf(view.dealNumber, view.position)
        hub.setSeatBotTakeover(1, true)
        assertEquals(RemoteMoveGate.Verdict.IGNORE, RemoteMoveGate.check(hub, 1, intent, sequence))
        hub.setSeatBotTakeover(1, false)
        assertEquals(RemoteMoveGate.Verdict.APPLY, RemoteMoveGate.check(hub, 1, intent, sequence))
    }
}
