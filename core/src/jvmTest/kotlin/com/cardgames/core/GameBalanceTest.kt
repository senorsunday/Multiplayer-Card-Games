package com.cardgames.core

import com.cardgames.core.catalog.BalanceAxis
import com.cardgames.core.catalog.BalanceHouseRules
import com.cardgames.core.catalog.BalanceProfile
import com.cardgames.core.catalog.*
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBalanceCatalog
import com.cardgames.core.catalog.GameBalanceEstimator
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.Seat
import com.cardgames.core.model.TurnTimerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GameBalanceTest {

    private val registry = DefaultFamilyRegistry.create()
    private fun preset(id: String) = registry.getPreset(id)!!

    @Test
    fun everyGameHasABalanceWithinZeroToTen() {
        val presets = registry.allPresets()
        assertTrue(presets.size >= 300)
        for (p in presets) {
            val b = GameBalanceCatalog.baseProfile(p)
            for (axis in BalanceAxis.entries) {
                assertTrue("${p.id} $axis = ${b[axis]}", b[axis] in BalanceProfile.MIN..BalanceProfile.MAX)
            }
            // Standard rules leave the chart exactly where the catalog puts it.
            val standard = GameBalanceEstimator.estimate(p)
            assertFalse("${p.id} standard rules should not count as a change: ${standard.changes}", standard.isAdjusted)
        }
    }

    @Test
    fun turnBasedGamesHaveNoSpeedUnlessTimed() {
        for (p in registry.allPresets().filter { it.playTempo == PlayTempo.TURN_BASED }) {
            assertEquals("${p.id} is turn-based", 0, GameBalanceCatalog.baseProfile(p).speed)
        }
        for (p in registry.allPresets().filter { it.playTempo == PlayTempo.REAL_TIME_REFLEX && it.id != "war-battle" && it.id != "beggar-my-neighbor" && it.id != "pianytsia-ukrainian" }) {
            assertTrue("${p.id} is a reflex game", GameBalanceCatalog.baseProfile(p).speed >= 6)
        }
    }

    @Test
    fun ratingsMatchTheGamesCharacter() {
        val war = GameBalanceCatalog.baseProfile(preset("war-battle"))
        assertEquals(10, war.luck)
        assertEquals(0, war.strategy)
        val holdem = GameBalanceCatalog.baseProfile(preset("texas-holdem"))
        val bridge = GameBalanceCatalog.baseProfile(preset("contract-bridge"))
        assertTrue(holdem.luck > bridge.luck)
        assertTrue(holdem.bluffing > bridge.bluffing)
        assertTrue(bridge.strategy > holdem.strategy)
        assertTrue(GameBalanceCatalog.baseProfile(preset("cheat")).bluffing >= 8)
        assertTrue(GameBalanceCatalog.baseProfile(preset("speed")).speed >= 9)
    }

    @Test
    fun shorterTurnTimerAddsMoreSpeed() {
        val spades = preset("spades")
        fun speedWith(seconds: Int) = GameBalanceEstimator.estimate(
            spades, spades.defaultRuleset.copy(turnTimer = TurnTimerConfig(enabled = true, secondsPerTurn = seconds))
        ).adjusted.speed
        assertEquals(0, GameBalanceEstimator.estimate(spades).adjusted.speed)
        assertTrue(speedWith(60) > 0)
        assertTrue(speedWith(10) > speedWith(30))
        assertTrue(speedWith(30) > speedWith(60))
        val timed = GameBalanceEstimator.estimate(spades, spades.defaultRuleset.copy(turnTimer = TurnTimerConfig(true, 10)))
        assertTrue(timed.isAdjusted)
        assertEquals(listOf("turnTimer"), timed.changes.map { it.id })
    }

    @Test
    fun houseRulesMoveTheChartRelativeToStandardRules() {
        val holdem = preset("texas-holdem")
        val wild = GameBalanceEstimator.estimate(holdem, holdem.defaultRuleset.withHouseRule("deucesWild", "true"))
        assertTrue(wild.adjusted.luck > wild.base.luck)
        val fixed = GameBalanceEstimator.estimate(holdem, holdem.defaultRuleset.withHouseRule("bettingLimit", "FIXED_LIMIT"))
        assertTrue(fixed.adjusted.bluffing < fixed.base.bluffing)

        val crazy8 = preset("crazy-eights")
        val swap = GameBalanceEstimator.estimate(crazy8, crazy8.defaultRuleset.withHouseRule("sevenSwapHands", "true"))
        assertTrue(swap.adjusted.luck > swap.base.luck)
    }

    @Test
    fun trickTakingAndOtherFamilyRulesMoveTheChart() {
        val hearts = preset("hearts")
        val turnedUp = GameBalanceEstimator.estimate(hearts, hearts.defaultRuleset.withHouseRule("trumpMode", "TURNED_UP"))
        assertTrue(turnedUp.adjusted.luck > turnedUp.base.luck)
        // Hearts has no trump, so bowers can't apply there.
        assertFalse(GameBalanceEstimator.estimate(hearts, hearts.defaultRuleset.withHouseRule("bowersEnabled", "true")).isAdjusted)
        val whist = preset("whist")
        val bowers = GameBalanceEstimator.estimate(whist, whist.defaultRuleset.withHouseRule("bowersEnabled", "true"))
        assertTrue(bowers.adjusted.luck > bowers.base.luck)
        // Whist leaves mustBreakTrump out, which the engine reads as off: turning it on is the change.
        assertFalse(GameBalanceEstimator.estimate(whist, whist.defaultRuleset.withHouseRule("mustBreakTrump", "false")).isAdjusted)
        val mustBreak = GameBalanceEstimator.estimate(whist, whist.defaultRuleset.withHouseRule("mustBreakTrump", "true"))
        assertTrue(mustBreak.adjusted.strategy > mustBreak.base.strategy)

        // Elimination only counts when chips carry over between deals.
        val holdem = preset("texas-holdem")
        val noChips = holdem.defaultRuleset.copy(startingPlayChips = 0L).withHouseRule("bankruptcyMode", "ELIMINATE")
        assertTrue(GameBalanceEstimator.estimate(holdem, noChips).changes.none { it.id == "bankruptcyMode" })

        // Go-Stop scores without Koi-Koi's doubling.
        val goStop = preset("go-stop-hwatu")
        assertTrue(GameBalanceEstimator.estimate(goStop, goStop.defaultRuleset.withHouseRule("doubleAtSevenPoints", "false"))
            .changes.none { it.id == "doubleAtSevenPoints" })

        val goFish = preset("go-fish")
        val lies = GameBalanceEstimator.estimate(goFish, goFish.defaultRuleset.withHouseRule("goFishNoBluff", "false"))
        assertTrue(lies.adjusted.bluffing > lies.base.bluffing)

        // falseSlapBurn is a card count, not a switch: only a harsher burn than standard counts.
        val ratscrew = preset("egyptian-ratscrew")
        assertFalse(GameBalanceEstimator.estimate(ratscrew, ratscrew.defaultRuleset.withHouseRule("falseSlapBurn", "1")).isAdjusted)
        val harsh = GameBalanceEstimator.estimate(ratscrew, ratscrew.defaultRuleset.withHouseRule("falseSlapBurn", "2"))
        assertTrue(harsh.adjusted.strategy > harsh.base.strategy)
    }

    @Test
    fun browseBalanceRangesFilterOnEachAxisAndStayOutOfSearch() {
        val browser = CatalogBrowser(registry)
        val luckAndBluff = browser.browseWithCounts(
            filter = CatalogFilter(
                requiredFacets = mapOf(
                    BalanceAxis.LUCK.facet to (0..4).map { it.toString() }.toSet(),
                    BalanceAxis.BLUFFING.facet to (6..10).map { it.toString() }.toSet()
                )
            )
        )
        assertTrue(luckAndBluff.cards.isNotEmpty())
        assertTrue(luckAndBluff.cards.all {
            val p = GameBalanceCatalog.baseProfile(it.preset)
            p.luck <= 4 && p.bluffing >= 6
        })
        // Facet values like "7" must not turn every game into a search hit.
        val all = browser.browseWithCounts().cards.size
        assertTrue(browser.browseWithCounts(filter = CatalogFilter(query = "balance.luck")).cards.size < all)
        for (loc in listOf("en", "ja", "ar")) {
            assertFalse(GameplayLocalization.balance("rangeFormat", loc, "Luck", 2, 7).startsWith("rangeFormat"))
        }
    }

    @Test
    fun openHandsRemovesBluffingAndCutsLuck() {
        val spades = preset("spades")
        assertTrue(BalanceHouseRules.supportsOpenHands(spades))
        // Offered everywhere there's a hand to show, as a teaching aid, even where it breaks the game.
        assertTrue(BalanceHouseRules.supportsOpenHands(preset("texas-holdem")))
        assertTrue(BalanceHouseRules.supportsOpenHands(preset("cheat")))
        assertFalse(BalanceHouseRules.supportsOpenHands(preset("war-battle")))
        val open = GameBalanceEstimator.estimate(spades, spades.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true"))
        assertEquals(0, open.adjusted.bluffing)
        assertTrue(open.adjusted.luck < open.base.luck)
        assertTrue(open.adjusted.strategy > open.base.strategy)
        // Bluffing stays at 0 even when another rule would add some.
        val king = preset("king")
        val kingOpen = GameBalanceEstimator.estimate(
            king, king.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true").withHouseRule("doublingEnabled", "true")
        )
        assertEquals(0, kingOpen.adjusted.bluffing)
        // Poker allows it too, and it wipes out the bluffing that defines the game.
        val holdem = preset("texas-holdem")
        assertEquals(0, GameBalanceEstimator.estimate(holdem, holdem.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true")).adjusted.bluffing)
        // Games with no hand to show ignore the rule.
        val war = preset("war-battle")
        assertFalse(GameBalanceEstimator.estimate(war, war.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true")).isAdjusted)
    }

    @Test
    fun openHandsDescriptionFollowsHowMuchItChangesTheGame() {
        assertEquals(OpenHandsImpact.BREAKS, BalanceHouseRules.openHandsImpact(preset("texas-holdem")))
        assertEquals(OpenHandsImpact.BREAKS, BalanceHouseRules.openHandsImpact(preset("cheat")))
        assertEquals(OpenHandsImpact.BREAKS, BalanceHouseRules.openHandsImpact(preset("go-fish")))
        assertEquals(OpenHandsImpact.BREAKS, BalanceHouseRules.openHandsImpact(preset("cabo-cambio")))
        assertEquals(OpenHandsImpact.MAJOR, BalanceHouseRules.openHandsImpact(preset("spades")))
        assertEquals(OpenHandsImpact.MINOR, BalanceHouseRules.openHandsImpact(preset("speed")))
        for (loc in listOf("en", "ja", "ar")) {
            val texts = OpenHandsImpact.entries.map { it.description(loc) }
            assertEquals(3, texts.toSet().size)
            assertTrue(texts.none { it.startsWith("openHandsSubtitle") })
        }
        // A game it breaks loses its strategy too; one it barely touches moves only a little.
        val holdem = preset("texas-holdem")
        val broken = GameBalanceEstimator.estimate(holdem, holdem.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true"))
        assertTrue(broken.adjusted.strategy < broken.base.strategy)
        val speed = preset("speed")
        val minor = GameBalanceEstimator.estimate(speed, speed.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true"))
        assertEquals(speed.let { GameBalanceCatalog.baseProfile(it).luck } - 1, minor.adjusted.luck)
    }

    @Test
    fun openHandsShowsEveryOtherHandAtTheTable() {
        val whist = preset("whist")
        val seats = (0..3).map { Seat(it, "p$it", "P${it + 1}", isAi = it > 0) }
        val ctrl = TableMatchController(
            "open", whist, whist.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true"),
            PlayMode.SOLO_AI, seats, Random(5)
        )
        val snap = ctrl.snapshot(defaultViewerSeat = 0)
        val shown = snap.visibleSeatCards.map { it.seatIndex }.toSet()
        assertEquals(setOf(1, 2, 3), shown)
        assertTrue(snap.visibleSeatCards.all { it.isOpenHand })
        for (vis in snap.visibleSeatCards) {
            assertEquals(ctrl.snapshot(defaultViewerSeat = vis.seatIndex, forceViewerSeat = true).handCards, vis.cards)
        }
        // A spectator has no hand of its own, so every hand shows.
        assertEquals(setOf(0, 1, 2, 3), ctrl.snapshot(defaultViewerSeat = 0, isSpectator = true).visibleSeatCards.map { it.seatIndex }.toSet())
        val closed = TableMatchController("closed", whist, whist.defaultRuleset, PlayMode.SOLO_AI, seats, Random(5))
        assertTrue(closed.snapshot(defaultViewerSeat = 0).visibleSeatCards.isEmpty())
    }

    @Test
    fun privatePeeksInCambioStayHiddenFromOtherSeats() {
        val seats = (0..3).map { Seat(it, "p$it", "P${it + 1}", isAi = it > 0) }
        val cambio = preset("cabo-cambio")
        val ctrl = TableMatchController("cambio", cambio, cambio.defaultRuleset, PlayMode.SOLO_AI, seats, Random(3))
        assertTrue(ctrl.snapshot(defaultViewerSeat = 0).visibleSeatCards.isEmpty())
        // Six-Card Golf flips its two cards face up, so those still show.
        val golf = preset("six-card-golf")
        val golfCtrl = TableMatchController("golf", golf, golf.defaultRuleset, PlayMode.SOLO_AI, seats, Random(3))
        assertTrue(golfCtrl.snapshot(defaultViewerSeat = 0).visibleSeatCards.isNotEmpty())
    }

    @Test
    fun openHandsInCambioShowsOnlyPeekedSlotsAndPlainGolfHasNoSwitch() {
        val seats = (0..3).map { Seat(it, "p$it", "P${it + 1}", isAi = it > 0) }
        val cambio = preset("cabo-cambio")
        val ctrl = TableMatchController(
            "cambio-open", cambio, cambio.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true"),
            PlayMode.SOLO_AI, seats, Random(3)
        )
        val rows = ctrl.snapshot(defaultViewerSeat = 0).visibleSeatCards.filter { it.isOpenHand }
        assertEquals(3, rows.size)
        // Only the two cards each player peeked at, never the whole grid.
        assertTrue(rows.all { it.cards.size == 2 })
        assertFalse(BalanceHouseRules.supportsOpenHands(preset("six-card-golf")))
        assertTrue(BalanceHouseRules.supportsOpenHands(cambio))
    }

    @Test
    fun mustBreakTrumpNeedsATrumpOrHeartsAndBlackjackCanEliminate() {
        val whist = preset("whist")
        val noTrump = whist.defaultRuleset.withHouseRule("trumpMode", "NO_TRUMP").withHouseRule("mustBreakTrump", "true")
        assertTrue(GameBalanceEstimator.estimate(whist, noTrump).changes.none { it.id == "mustBreakTrump" })
        val fixed = whist.defaultRuleset.withHouseRule("trumpMode", "FIXED").withHouseRule("mustBreakTrump", "true")
        assertTrue(GameBalanceEstimator.estimate(whist, fixed).changes.any { it.id == "mustBreakTrump" })
        val bj = preset("blackjack")
        val elim = GameBalanceEstimator.estimate(bj, bj.defaultRuleset.withHouseRule("bankruptcyMode", "ELIMINATE"))
        assertEquals(bj.defaultRuleset.startingPlayChips > 0L, elim.changes.any { it.id == "bankruptcyMode" })
    }

    @Test
    fun changeListAgreesWithOpenHandsAndRunItTwiceNeedsABoard() {
        val king = preset("king")
        val both = GameBalanceEstimator.estimate(
            king, king.defaultRuleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, "true").withHouseRule("doublingEnabled", "true")
        )
        val doubling = both.changes.firstOrNull { it.id == "doublingEnabled" }
        if (doubling != null) assertEquals(0, doubling.delta.bluffing)
        assertEquals(both.adjusted.bluffing, both.base.bluffing + both.changes.sumOf { it.delta.bluffing }.coerceAtLeast(-both.base.bluffing))

        val draw = preset("five-card-draw")
        assertFalse(GameBalanceEstimator.estimate(draw, draw.defaultRuleset.withHouseRule("runItTwice", "true")).isAdjusted)
        val holdem = preset("texas-holdem")
        val twice = GameBalanceEstimator.estimate(holdem, holdem.defaultRuleset.withHouseRule("runItTwice", "true"))
        assertTrue(twice.adjusted.luck < twice.base.luck)
    }

    @Test
    fun weakHandRedealNeverLeavesAHandWithoutHighCards() {
        // Six-card hands from a 52-card pack are often all small cards, so the rule has work to do.
        val crazy8 = preset("crazy-eights")
        assertTrue(BalanceHouseRules.supportsWeakHandRedeal(crazy8))
        val seats = (0..3).map { Seat(it, "p$it", "P${it + 1}", isAi = it > 0) }
        fun hands(ctrl: TableMatchController) = seats.map { ctrl.snapshot(defaultViewerSeat = it.seatIndex, forceViewerSeat = true).handCards }
        var weakWithoutRule = 0
        for (seed in 1L..60L) {
            val plain = TableMatchController("w$seed", crazy8, crazy8.defaultRuleset, PlayMode.SOLO_AI, seats, Random(seed), explicitInitialSeed = seed)
            if (hands(plain).any { h -> BalanceHouseRules.isWeakHand(h) }) weakWithoutRule++
            val ruled = crazy8.defaultRuleset.withHouseRule(BalanceHouseRules.WEAK_HAND_REDEAL, "true")
            val a = TableMatchController("r$seed", crazy8, ruled, PlayMode.SOLO_AI, seats, Random(seed), explicitInitialSeed = seed)
            val b = TableMatchController("r$seed", crazy8, ruled, PlayMode.SOLO_AI, seats, Random(seed), explicitInitialSeed = seed)
            val ha = hands(a)
            assertTrue("seed $seed", ha.none { h -> BalanceHouseRules.isWeakHand(h) })
            // Same seed, same redeal: every device and replay agrees on the cards.
            assertEquals(ha.map { h -> h.map { it.id } }, hands(b).map { h -> h.map { it.id } })
        }
        assertTrue("the test deals should include some hopeless hands", weakWithoutRule > 0)
        assertFalse(BalanceHouseRules.supportsWeakHandRedeal(preset("barbu")))
        assertFalse(BalanceHouseRules.supportsWeakHandRedeal(preset("color-shift")))
        assertFalse(BalanceHouseRules.supportsWeakHandRedeal(preset("hanafuda-koi-koi")))
    }

    @Test
    fun hopelessHandsAreJudgedByTheCardsOwnDeck() {
        fun card(deck: String, rank: Int) = com.cardgames.core.deck.Card(rank, deck, 0, "COINS", rank, "c$rank", "c$rank")
        val latin40 = com.cardgames.core.deck.DeckSystemIds.LATIN_40
        val french = com.cardgames.core.deck.DeckSystemIds.FRENCH_52
        // Latin 40: 1 is the Ace and 8-10 are the Knave, Knight and King.
        assertTrue(BalanceHouseRules.isHighCard(card(latin40, 10)))
        assertTrue(BalanceHouseRules.isHighCard(card(latin40, 1)))
        assertFalse(BalanceHouseRules.isHighCard(card(latin40, 7)))
        assertFalse(BalanceHouseRules.isWeakHand(listOf(card(latin40, 2), card(latin40, 10))))
        // French: Aces are 14; there is no rank 1.
        assertTrue(BalanceHouseRules.isHighCard(card(french, 14)))
        assertFalse(BalanceHouseRules.isHighCard(card(french, 10)))
        assertTrue(BalanceHouseRules.isWeakHand(listOf(card(french, 2), card(french, 10))))
    }

    @Test
    fun redealKeepsTheLogOfTheDealActuallyPlayedInTheTablesLanguage() {
        val whist = preset("whist")
        val seats = (0..3).map { Seat(it, "p$it", "P${it + 1}", isAi = it > 0) }
        val ruled = whist.defaultRuleset.withHouseRule(BalanceHouseRules.WEAK_HAND_REDEAL, "true")
        // Find a seed whose first shuffle is rejected.
        val seed = (1L..400L).first { s ->
            val plain = TableMatchController("p$s", whist, whist.defaultRuleset, PlayMode.SOLO_AI, seats, Random(s), explicitInitialSeed = s)
            seats.any { BalanceHouseRules.isWeakHand(plain.snapshot(defaultViewerSeat = it.seatIndex, forceViewerSeat = true).handCards) }
        }
        val ctrl = TableMatchController("r$seed", whist, ruled, PlayMode.SOLO_AI, seats, Random(seed), explicitInitialSeed = seed)
        ctrl.localeTag = "fr"
        val frSnap = ctrl.snapshot(defaultViewerSeat = 0)
        val log = frSnap.recentLog
        val enLog = ctrl.snapshot(defaultViewerSeat = 0, localeTag = "en").recentLog
        val enStarts = enLog.filter { it.startsWith("Deal #1 started") }
        assertEquals(1, enStarts.size)
        val trump = frSnap.activeTrumpSuit ?: "None"
        val frTrump = GameplayLocalization.suitName(trump, "fr")
        val frStart = log.first()
        assertNotEquals("Deal start log must localize to French", enStarts.single(), frStart)
        assertTrue("$frStart should name French trump $frTrump", frStart.contains(frTrump))
        val redealLine = log.last { it.contains("×") }
        assertTrue(redealLine, redealLine.startsWith("Main sans espoir"))
        assertFalse(log.any { it.contains('\u0000') })
    }

    @Test
    fun everyLanguageHasTheBalanceStrings() {
        val holdem = preset("texas-holdem")
        val adjusted = GameBalanceEstimator.estimate(holdem, holdem.defaultRuleset.withHouseRule("deucesWild", "true"))
        val englishAxis = BalanceAxis.LUCK.label("en")
        for (locale in CatalogLocalizationRegistry.supportedLocales) {
            val code = locale.code
            val text = adjusted.describe(code)
            assertFalse("$code: $text", text.contains("%"))
            for (axis in BalanceAxis.entries) assertTrue("$code: $text", text.contains(axis.label(code)))
            for (c in adjusted.changes) assertFalse(c.delta.describe(code).contains("%"))
            for (key in listOf("chartTitle", "openHandsTitle", "weakHandRedealTitle", "tiltHeading", "legendStandard")) {
                assertNotEquals("$code $key", key, GameplayLocalization.balance(key, code))
            }
            if (code != "en") assertNotEquals("$code should translate the axes", englishAxis, BalanceAxis.LUCK.label(code))
        }
        assertEquals("Luck 7 of 10, Strategy 6 of 10, Speed 0 of 10, Bluffing 9 of 10", BalanceProfile(7, 6, 0, 9).describe("en"))
    }
}
