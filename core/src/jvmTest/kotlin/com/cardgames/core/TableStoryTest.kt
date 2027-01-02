package com.cardgames.core

import com.cardgames.core.catalog.CardNames
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TablePile
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.TableStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the table screen says about whose cards lie in the middle and how a Deal came to its result. */
class TableStoryTest {

    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    /** Every view of one Deal, as the first Player sees it. */
    private fun views(id: String, seed: Long, humans: Int = 1, mode: PlayMode = PlayMode.SOLO_AI): List<TableUiSnapshot> {
        val preset = presets.getValue(id)
        val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map { Seat(it, "p$it", "P$it", isAi = it >= humans) }
        val hub = TableMatchController("m$seed", preset, preset.defaultRuleset, mode, seats, explicitInitialSeed = seed)
        val views = arrayListOf(hub.snapshot(0))
        var moves = 0
        while (!hub.isDealComplete() && moves++ < 2000 && hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) views += hub.snapshot(0)
        assertTrue("$id ends", hub.isDealComplete())
        return views
    }

    @Test
    fun twoPlayersKeepTheirHandsOpenOnlyInARace() {
        fun view(id: String, players: Int): TableUiSnapshot {
            val preset = presets.getValue(id)
            return TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, (0 until players).map { Seat(it, "p$it", "P$it") }, explicitInitialSeed = 5L).snapshot(0)
        }
        for (id in listOf("speed", "spit", "nertz", "snap", "spy-swap-quartets")) assertTrue(id, TableStory.playsOpenFaceToFace(view(id, 2)))
        for (id in listOf("gin-rummy", "crazy-eights", "cribbage", "durak", "texas-holdem", "president")) assertFalse(id, TableStory.playsOpenFaceToFace(view(id, 2)))
        assertFalse(TableStory.playsOpenFaceToFace(view("nertz", 4)))
    }

    @Test
    fun theNeighbourDoesNotReadHowManyPointsAreLeftInAHand() {
        val preset = presets.getValue("gin-rummy")
        for (loc in listOf("en", "ja", "ar")) {
            val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, listOf(Seat(0, "a", "Ann"), Seat(1, "b", "Bob")), explicitInitialSeed = 5L)
            val (ann, bob) = (0..1).map { hub.snapshot(it, loc, forceViewerSeat = true) }
            val own = TableStory.ownStatus(ann).orEmpty()
            val open = TableStory.openStatus(ann, listOf(bob), loc).orEmpty()
            assertEquals(loc, own.substringBefore(" · "), open.substringBefore(" • "))
            assertTrue("$loc: $own", own.contains(" · "))
            assertFalse("$loc: $open", open.contains(" · "))
        }
    }

    /** About one Deal in sixty starts with as many points in one hand as in the other. */
    @Test
    fun theNeighbourDoesNotReadThePointsOfAHandThatCountsTheSame() {
        for (id in listOf("gin-rummy", "oklahoma-gin", "ochko-twenty-one")) {
            val preset = presets.getValue(id)
            var equal = 0
            for (seed in 1L..400L) {
                val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, listOf(Seat(0, "a", "Ann"), Seat(1, "b", "Bob")), explicitInitialSeed = seed)
                // At Ochko the cards come once the stakes are in.
                if (id == "ochko-twenty-one") repeat(2) { hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex) }
                if (hub.isDealComplete() || (0..1).map { hub.snapshot(it).statusBanner }.distinct().size > 1) continue
                for (loc in listOf("en", "de", "ja", "ar")) {
                    val (ann, bob) = (0..1).map { hub.snapshot(it, loc, forceViewerSeat = true) }
                    if (!TableStory.ownStatus(ann).orEmpty().contains(" · ")) continue
                    equal++
                    val open = TableStory.openStatus(ann, listOf(bob), loc).orEmpty()
                    assertTrue("$id, $loc: $open", open.isNotEmpty())
                    val points = Regex("\\d+").find(TableStory.ownStatus(ann).orEmpty().split(" · ")[1])!!.value
                    assertFalse("$id, $loc: $open", open.split(" · ", " • ").any { it.endsWith(points) })
                }
            }
            assertTrue("$id: $equal", equal > 0)
        }
    }

    /** Everything a split table shows while both hands lie face down, against what the other Player's own view tells. */
    @Test
    fun aSplitTableKeepsWhatOnlyOnePlayerMaySee() {
        for (id in listOf("cabo-cambio", "four-card-peek-swap", "six-card-golf", "spades", "hokm", "bura-thirty-one", "kozel-ukrainian", "schnapsen")) {
            val preset = presets.getValue(id)
            var drawn = 0
            for (seed in 1L..3L) {
                val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, listOf(Seat(0, "a", "Ann"), Seat(1, "b", "Bob")), explicitInitialSeed = seed)
                var moves = 0
                while (!hub.isDealComplete() && moves++ < 150) {
                    val views = (0..1).map { hub.snapshot(it) }
                    val middle = TableStory.sharedMiddle(views[0], views)
                    for ((view, other) in listOf(views[0] to views[1], views[1] to views[0])) {
                        assertEquals(id, emptyList<Int>(), middle.tableCards.filterNot { TableGame.isFaceDown(it) }.map { it.id } - other.tableCards.map { it.id }.toSet())
                        val own = TableStory.ownMiddleCards(view, middle)
                        if (own.isNotEmpty()) drawn++
                        for (card in own) {
                            val buttons = view.actionButtons.filterNot { TableStory.givesAwayHand(it.id, it.label, view, "en", own) }
                            assertFalse("$id: $buttons", buttons.any { CardNames.shortName(card, "en") in it.label })
                        }
                        val note = other.visibleSeatCards.firstOrNull { it.seatIndex == view.viewingSeatIndex }?.statusNote.orEmpty()
                        val open = TableStory.openStatus(view, listOf(other), "en").orEmpty()
                        val points = open.substringAfter(" • ", "")
                        assertTrue("$id: $open, but the other reads $note", points.isEmpty() || points == note)
                        assertFalse("$id: $open", "Your points" in open)
                    }
                    if (!hub.autoPlayForTimeout(views[0].activeSeatIndex)) break
                }
            }
            if (id !in setOf("bura-thirty-one", "kozel-ukrainian", "schnapsen")) assertTrue("$id: a card is drawn in secret", drawn > 0)
        }
    }

    @Test
    fun onlyWhatEverybodySeesOfAHandLiesOpen() {
        for (id in listOf("six-card-golf", "gin-rummy")) {
            val preset = presets.getValue(id)
            val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, listOf(Seat(0, "a", "Ann"), Seat(1, "b", "Bob")), explicitInitialSeed = 5L)
            repeat(8) { assertTrue(hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) }
            val views = (0..1).map { hub.snapshot(it) }
            val open = TableStory.openHandCards(views[0], listOf(views[1]))
            assertEquals(id, id == "six-card-golf", open.isNotEmpty())
            // At Golf both see the same cards of a row, and the rest nobody sees.
            if (id == "six-card-golf") assertEquals(views[0].handCards.filterNot { TableGame.isFaceDown(it) }.map { it.id }.toSet(), open)
        }
    }

    /** At Kemps the Player across is the partner, who knows the sign, and the two beside are the ones it is kept from. */
    @Test
    fun aSecretSignStaysSecretAmongFour() {
        val preset = presets.getValue("kemps")
        val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, (0 until 4).map { Seat(it, "p$it", "P$it") }, explicitInitialSeed = 5L)
        val views = (0 until 4).map { hub.snapshot(it) }
        for (view in views) {
            assertTrue(TableStory.ownStatus(view).orEmpty(), "secret sign" in TableStory.ownStatus(view).orEmpty())
            assertFalse("secret sign" in TableStory.openStatus(view, views - view, "en").orEmpty())
        }
    }

    @Test
    fun aButtonThatNamesACardOfTheHandIsToldFromOneThatDoesNot() {
        for (loc in listOf("en", "de", "ja", "ar")) {
            fun start(id: String): TableUiSnapshot {
                val preset = presets.getValue(id)
                val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.PASS_AND_PLAY, (0 until 4).map { Seat(it, "p$it", "P$it") }, explicitInitialSeed = 5L)
                return hub.snapshot(hub.snapshot().activeSeatIndex, loc, forceViewerSeat = true)
            }
            val hearts = start("hearts")
            assertTrue(loc, hearts.actionButtons.isNotEmpty())
            for (button in hearts.actionButtons) assertTrue("$loc: ${button.label}", TableStory.namesOwnCard(button.label, hearts, loc))
            val spades = start("spades")
            assertTrue(loc, spades.actionButtons.isNotEmpty())
            for (button in spades.actionButtons) assertFalse("$loc: ${button.label}", TableStory.namesOwnCard(button.label, spades, loc))
            val rummy = start("contract-rummy")
            for (button in rummy.actionButtons) assertFalse("$loc: ${button.label}", TableStory.namesOwnCard(button.label, rummy, loc))
        }
    }

    @Test
    fun askingForARankGivesAwayAHandAndPassingDoesNot() {
        fun start(id: String, players: Int): TableUiSnapshot {
            val preset = presets.getValue(id)
            val hub = TableMatchController("b", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, (0 until players).map { Seat(it, "p$it", "P$it") }, explicitInitialSeed = 5L)
            return hub.snapshot(hub.snapshot().activeSeatIndex, "en", forceViewerSeat = true)
        }
        for ((id, players) in listOf("go-fish" to 2, "quartets" to 4, "authors-literature" to 4)) {
            val view = start(id, players)
            assertTrue(id, view.actionButtons.isNotEmpty())
            assertTrue("$id: ${view.actionButtons}", view.actionButtons.any { TableStory.givesAwayHand(it.id, it.label, view, "en") })
        }
        val fish = start("go-fish", 2)
        for (button in fish.actionButtons) assertTrue(button.label, TableStory.givesAwayHand(button.id, button.label, fish, "en"))
        val gin = start("gin-rummy", 2)
        for (button in gin.actionButtons) assertFalse(button.label, TableStory.givesAwayHand(button.id, button.label, gin, "en"))
    }

    @Test
    fun theCardsOfATrickShowOnceWithTheNameOfWhoPlayedThem() {
        for (id in listOf("hearts", "whist", "euchre", "briscola", "sheng-ji", "skat")) for (view in views(id, 3L)) {
            val played = TableStory.played(view)
            assertEquals("$id shows each card once", view.tableCards.map { it.id }, played.flatMap { it.cards }.map { it.id })
            for (row in view.visibleSeatCards) if (row.cards.isNotEmpty() && row.cards.all { it in view.tableCards }) {
                assertTrue(id, TableStory.showsInTheMiddle(row, view))
                val named = played.filter { it.seatIndex == row.seatIndex }
                assertEquals("$id names ${row.displayName}", row.cards.map { it.id }.sorted(), named.flatMap { it.cards }.map { it.id }.sorted())
                assertTrue(named.all { it.displayName == row.displayName })
            }
        }
    }

    @Test
    fun aTurnedUpTrumpBelongsToNobody() {
        val opening = views("briscola", 3L).first()
        assertEquals(listOf(null), TableStory.played(opening).map { it.displayName })
    }

    @Test
    fun meldsStayBesideTheirPlayer() {
        val melds = views("classic-rummy-500", 3L).dropLast(1).flatMap { view -> view.visibleSeatCards.filter { it.cards.size >= 3 }.map { it to view } }
        assertTrue(melds.isNotEmpty())
        for ((row, view) in melds) assertFalse(TableStory.showsInTheMiddle(row, view))
    }

    @Test
    fun theResultSaysHowThePointsCameAbout() {
        fun closing(id: String) = (1L..4L).map { TableStory.closingLines(views(id, it).last()) }
        for (lines in closing("pitch-setback")) assertTrue("$lines", lines.any { "for game" in it || "passed" in it })
        for (lines in closing("scopa")) assertTrue("$lines", lines.size >= 2 && lines.any { "Coins" in it })
        for (id in listOf("pitch-setback", "scopa", "whist", "gin-rummy", "texas-holdem")) for (seed in 1L..4L) {
            val end = views(id, seed).last()
            val lines = TableStory.closingLines(end)
            assertFalse("$id says its result twice", end.lastDealSummary!!.headline in lines)
            assertFalse("$id shows the last play twice", end.lastDealSummary!!.boardLabel in lines)
        }
        assertEquals(emptyList<String>(), TableStory.closingLines(views("scopa", 1L).first()))
    }

    @Test
    fun itIsYourTurnOnlyInGamesWithTurns() {
        for (view in views("whist", 1L)) {
            assertEquals(!view.dealComplete && view.activeSeatIndex == 0, TableStory.isViewersTurn(view))
        }
        val race = presets.getValue("speed")
        val seats = (0..1).map { Seat(it, "p$it", "P$it", isAi = it > 0) }
        val speed = TableMatchController("s", race, race.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 1L)
        assertFalse(TableStory.isViewersTurn(speed.snapshot(0)))
    }

    @Test
    fun computerPlayersDoNotHearCallouts() {
        assertFalse(TableStory.hasListeners(views("whist", 1L).first()))
        assertTrue(TableStory.hasListeners(views("whist", 1L, humans = 2, mode = PlayMode.PASS_AND_PLAY).first()))
    }

    /** A view comes from another device, so its piles may be anything. */
    @Test
    fun aPileThatDoesNotFitTheTableIsLeftOut() {
        val view = views("whist", 1L).first { it.tableCards.size >= 2 }
        for (pile in listOf(TablePile(1, Int.MAX_VALUE), TablePile(0, 0), TablePile(0, -1), TablePile(-1, 2), TablePile(99, 1))) {
            val played = TableStory.played(view.copy(tablePiles = listOf(pile)))
            assertEquals("$pile", view.tableCards, played.flatMap { it.cards })
            assertFalse("$pile", played.any { it.pile })
        }
    }

    @Test
    fun noPlayerIsMarkedWhenTheTableWaitsForNobody() {
        for (view in views("whist", 1L)) assertEquals(if (view.dealComplete) null else view.activeSeatIndex, TableStory.seatToPlay(view))
        // Whoever moved last in a race is not whose turn it is, but somebody turns the next card in Snap.
        assertEquals(null, TableStory.seatToPlay(views("nertz", 1L).first()))
        val snap = views("snap", 1L).first()
        assertEquals(snap.activeSeatIndex, TableStory.seatToPlay(snap))
    }
}
