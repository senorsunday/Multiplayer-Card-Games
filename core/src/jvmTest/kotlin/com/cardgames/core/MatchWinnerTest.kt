package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.storage.LocalMatchOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Match's winner is who the statistics say won, on every device, and each Deal ends with a result. */
class MatchWinnerTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(id: String, players: Int, seed: Long, humans: Int = players): TableMatchController {
        val p = registry.getPreset(id)!!
        return TableMatchController(
            "m", p, p.defaultRuleset, PlayMode.LAN_TCP_P2P,
            (0 until players).map { Seat(it, "p$it", "P$it", isAi = it >= humans, playChips = p.defaultRuleset.startingPlayChips) },
            explicitInitialSeed = seed
        )
    }

    private fun TableMatchController.playOne() = stepAiTurnIfNeeded() || autoPlayForTimeout(snapshot().activeSeatIndex)

    @Test
    fun statisticsAgreeWithTheMatchesWinner() {
        // Games whose rules can end a Match for someone who doesn't have the most points, or for a partnership.
        for (id in listOf("buck-euchre", "sergeant-major-358", "leekha-levant", "forty-one", "hollywood-eights", "guan-dan", "hearts", "scopa", "irish-snap")) {
            var ended = 0
            var seed = 1L
            while (ended < 6 && seed < 40) {
                val t = table(id, registry.getPreset(id)!!.recommendedPlayers.first(), seed++)
                var steps = 0
                while (!t.snapshot().isMatchOver && steps++ < 6_000) {
                    if (t.isDealComplete()) t.triggerAction(0, "NEXT_DEAL:${seed * 1000 + steps}") else if (!t.playOne()) break
                }
                val end = t.snapshot()
                if (!end.isMatchOver) continue
                ended++
                assertTrue("$id names a winner", end.matchWinnerSeats.isNotEmpty())
                for (seat in t.seats) {
                    val screen = SeatViews.guestTable(null, SeatViews.forSeat(t, seat.seatIndex), PlayMode.WEBRTC_P2P)
                    val won = LocalMatchOutcome.of(screen, seat.peerId)!!.won
                    assertEquals("$id: ${end.matchWinnerHeadline}, Seat ${seat.seatIndex}", seat.seatIndex in end.matchWinnerSeats, won)
                }
            }
            assertTrue("$id: $ended Matches", ended > 0)
        }
    }

    /** Plays whole Matches of [id] between AIs until one ends the way [wanted] asks for. */
    private fun matchWhere(id: String, players: Int, wanted: (TableMatchController) -> Boolean): TableMatchController {
        for (seed in 1L..400L) {
            val t = table(id, players, seed * 104_729, humans = 0)
            var steps = 0
            while (!t.snapshot().isMatchOver && steps++ < 6_000) {
                if (t.isDealComplete()) t.triggerAction(0, "NEXT_DEAL:${seed * 1000 + t.dealNumber}") else if (!t.stepAiTurnIfNeeded()) break
            }
            if (t.snapshot().isMatchOver && wanted(t)) return t
        }
        throw AssertionError("$id never ended that way")
    }

    private fun TableMatchController.atTheTop(): Set<Int> {
        val best = if (isLowerScoreBetter) cumulativeScores.values.min() else cumulativeScores.values.max()
        return cumulativeScores.filterValues { it == best }.keys
    }

    @Test
    fun playersLevelAtTheTopShareTheWin() {
        // Ended by a target, by a set number of Deals, and by a Match rule of the game's own.
        for ((id, players) in listOf("irish-snap" to 4, "canadian-salad" to 6, "toepen" to 5)) {
            val t = matchWhere(id, players) { it.atTheTop().size > 1 }
            val end = t.snapshot()
            assertEquals(id, t.atTheTop(), end.matchWinnerSeats)
            for (locale in listOf("en", "de", "ja", "ar")) {
                val headline = t.snapshot(0, localeTag = locale).matchWinnerHeadline!!
                for (seat in t.seats) assertEquals("$id: $headline", seat.seatIndex in end.matchWinnerSeats, seat.displayName in headline)
            }
            for (seat in t.seats) {
                val screen = SeatViews.guestTable(null, SeatViews.forSeat(t, seat.seatIndex), PlayMode.WEBRTC_P2P)
                assertEquals("$id, Seat ${seat.seatIndex}", end.matchWinnerHeadline, screen.snapshot().matchWinnerHeadline)
                assertEquals("$id, Seat ${seat.seatIndex}", end.matchWinnerSeats, screen.snapshot().matchWinnerSeats)
            }
        }
    }

    @Test
    fun aGameThatCountsPointsInOrderSettlesATieItself() {
        // High, Low, Jack and Game count one after the other, so only one Player gets to ten first.
        val winners = mutableSetOf<Set<Int>>()
        repeat(2) { first ->
            val t = matchWhere("california-jack", 2) { it.atTheTop().size == 2 && it.snapshot().matchWinnerSeats == setOf(first) }
            winners += t.snapshot().matchWinnerSeats
        }
        assertEquals(setOf(setOf(0), setOf(1)), winners)
    }

    @Test
    fun partnersWithTotalsOfTheirOwnWinTogether() {
        for (id in listOf("leekha-levant", "forty-one")) {
            val end = matchWhere(id, 4) { true }.snapshot()
            assertTrue("$id: ${end.matchWinnerSeats}", end.matchWinnerSeats == setOf(0, 2) || end.matchWinnerSeats == setOf(1, 3))
            for (seat in end.matchWinnerSeats) assertTrue(end.matchWinnerHeadline!!, "P$seat" in end.matchWinnerHeadline!!)
        }
    }

    @Test
    fun allFoursScoresADealWithoutATrump() {
        var without = 0
        for (seed in 1L..1500L) {
            val t = table("all-fours", 2, seed * 7919, humans = 0)
            while (!t.isDealComplete()) assertTrue(t.stepAiTurnIfNeeded())
            assertNotNull("seed $seed", t.snapshot().lastDealSummary)
            if (t.snapshot().recentLog.none { "for high trump" in it }) without++
        }
        assertTrue("$without Deals without a trump", without in 1..100)
    }

    @Test
    fun ninetyNineAsksForACardsValueInThePlayersLanguage() {
        for (seed in 1L..60L) {
            val t = table("ninety-nine", 2, seed, humans = 1)
            t.localeTag = "pt"
            val ten = t.snapshot(0).handCards.firstOrNull { it.rank == 10 } ?: continue
            if (t.snapshot(0).activeSeatIndex != 0) continue
            assertTrue(t.playSelectedCards(0, listOf(ten)))
            val banner = t.snapshot(0, localeTag = "pt").statusBanner
            assertTrue(banner, ten.displayName !in banner)
            return
        }
        throw AssertionError("no ten was dealt")
    }

    @Test
    fun cheatCallsPictureCardsByTheirLetters() {
        val t = table("cheat", 3, 5, humans = 0)
        val banners = mutableSetOf<String>()
        while (!t.isDealComplete() && banners.size < 14) {
            val banner = t.snapshot().statusBanner
            if ("Claim: " in banner) banners += banner.substringAfter("Claim: ").substringBefore(" •")
            assertTrue(t.stepAiTurnIfNeeded())
        }
        assertEquals(setOf("J", "Q", "K", "A"), banners.filter { it.toIntOrNull() == null }.toSet())
        assertTrue(t.snapshot().recentLog.none { "rank 11" in it || "rank 14" in it })
        assertTrue(t.snapshot().recentLog.any { "claimed" in it })
    }
}
