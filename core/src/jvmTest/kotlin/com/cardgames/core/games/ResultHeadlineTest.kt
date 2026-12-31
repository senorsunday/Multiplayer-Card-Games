package com.cardgames.core.games

import com.cardgames.core.engine.DealSummary
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The headline of a Deal's result says who won it, or who lost where everybody else came away alike. */
class ResultHeadlineTest {

    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    /** The results of [id]'s first Deals, leaving out those that ended the Match. */
    private fun results(id: String): List<DealSummary> = (1L..12L).mapNotNull { seed ->
        val preset = presets.getValue(id)
        val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map { Seat(it, "p$it", "P$it", isAi = it > 0, playChips = preset.defaultRuleset.startingPlayChips) }
        val hub = TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
        var moves = 0
        while (!hub.isDealComplete() && moves++ < 3000 && hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) Unit
        hub.snapshot(0).takeUnless { it.isMatchOver }?.lastDealSummary
    }

    @Test
    fun partnersWinADealTogether() {
        for (id in listOf("whist", "euchre", "spades", "scopa", "sueca")) for (result in results(id)) {
            val headline = result.headline
            assertTrue("$id: $headline", headline.startsWith("P0 & P2 won ") || headline.startsWith("P1 & P3 won ") || headline.startsWith("Deal #1 finished"))
        }
    }

    @Test
    fun oneLoserIsNamed() {
        for (id in listOf("old-maid-babanuki", "durak", "bhabhi-thulla", "stop-the-bus", "thirty-one")) {
            val results = results(id)
            val lost = results.filter { " lost Deal #1" in it.headline }
            assertTrue("$id: ${results.map { it.headline }}", lost.isNotEmpty())
            for (result in lost) {
                val loser = result.rows.single { !it.isWinner }
                assertEquals(id, "${loser.displayName} lost Deal #1", result.headline)
            }
        }
    }

    @Test
    fun aLoserIsNotNamedWhereTheOthersOnlyScoredMore() {
        for (id in listOf("canadian-salad", "scopa", "president", "go-fish")) {
            for (result in results(id)) if (" lost " in result.headline) assertTrue(result.headline, result.rows.any { it.dealDelta < 0 })
        }
    }

    @Test
    fun nobodyWinsADealThatLeftEveryoneLevel() {
        val level = listOf("sheng-ji", "sergeant-major-358", "schafkopf", "whist-solo").flatMap { results(it) }
            .filter { result -> result.rows.map { it.dealDelta }.distinct().size == 1 }
        assertTrue(level.isNotEmpty())
        for (result in level) assertFalse(result.headline, result.rows.any { it.isWinner })
    }

    /** The log of [id]'s first Deal after its last play. */
    private fun ending(id: String, seed: Long): Pair<DealSummary, List<String>> {
        val preset = presets.getValue(id)
        val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map { Seat(it, "p$it", "P$it", isAi = it > 0) }
        val hub = TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
        var moves = 0
        while (!hub.isDealComplete() && moves++ < 3000 && hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) Unit
        val end = hub.snapshot(0)
        return requireNotNull(end.lastDealSummary) to end.recentLog.takeLast(10)
    }

    @Test
    fun casinoCountsItsPointsOutLoud() {
        for (id in listOf("royal-casino", "casino", "casino-south-africa", "diloti")) for (seed in 1L..6L) {
            val (result, log) = ending(id, seed)
            for (seat in listOf(0, 1)) {
                val said = log.mapNotNull { Regex("^P$seat, P${seat + 2}: .*, (\\d+)$").find(it) }.sumOf { it.groupValues[1].toInt() }
                val sweeps = result.rows.single { it.seatIndex == seat }.dealDelta - said
                // Anything beyond what is said at the end was scored on the way, as sweeps are.
                assertTrue("$id, seed $seed: $log", sweeps >= 0)
                if (id == "casino-south-africa" || id == "royal-casino") assertTrue("$id, seed $seed: $log", sweeps <= 6)
            }
            assertTrue("$id, seed $seed: $log", log.any { "card points" in it })
        }
        // Spade Casino counts its cards as they are won.
        val preset = presets.getValue("cassino-build")
        val seats = (0..3).map { Seat(it, "p$it", "P$it", isAi = it > 0) }
        val hub = TableMatchController("m", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 1L)
        val lines = LinkedHashSet<String>()
        while (!hub.isDealComplete() && hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) lines += hub.snapshot(0).recentLog
        assertTrue("$lines", lines.any { Regex("^P0, P2: card points, \\d+$").matches(it) })
    }

    @Test
    fun aContractIsNamedWithItsResult() {
        for (id in listOf("barbu", "king", "trix", "rosbiratschka", "lorum", "canadian-salad", "custom-medley", "kein-stich")) {
            val (_, log) = ending(id, 3L)
            assertTrue("$id: $log", log.any { it.startsWith("This deal: ") })
        }
    }

    @Test
    fun theResultSaysWhatEachPlayerTook() {
        for ((id, said) in listOf("whist" to "tricks", "oh-hell" to " of ", "pinochle" to "Meld", "euchre" to "Declarer", "calypso" to "finished")) {
            val (result, _) = ending(id, 3L)
            assertTrue("$id: ${result.rows.map { it.handDescription }}", result.rows.any { said in it.handDescription.orEmpty() })
        }
        // Points taken that are the Deal's points already need no saying twice.
        assertTrue(ending("hearts", 3L).first.rows.all { it.handDescription == null })
    }
}
