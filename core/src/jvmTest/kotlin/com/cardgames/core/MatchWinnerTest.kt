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
        for (id in listOf("buck-euchre", "sergeant-major-358", "leekha-levant", "hollywood-eights", "guan-dan", "hearts", "scopa")) {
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
                    val level = end.matchWinnerSeats.any { t.cumulativeScores[it] == t.cumulativeScores[seat.seatIndex] }
                    if (seat.seatIndex in end.matchWinnerSeats) assertTrue("$id: ${end.matchWinnerHeadline}, Seat ${seat.seatIndex}", won)
                    else if (!level) assertEquals("$id: ${end.matchWinnerHeadline}, Seat ${seat.seatIndex}", false, won)
                }
            }
            assertTrue("$id: $ended Matches", ended > 0)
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
