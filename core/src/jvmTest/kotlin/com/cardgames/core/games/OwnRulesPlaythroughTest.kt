package com.cardgames.core.games

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.catalog.GameplayLocalization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/** Every preset with its own rules can be played out at every table size, and replays to the same result. */
class OwnRulesPlaythroughTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(id: String, seats: Int, seed: Long, deals: Boolean = true): TableMatchController {
        val p = requireNotNull(registry.getPreset(id)) { "no preset $id" }
        return TableMatchController("t", p, p.defaultRuleset, PlayMode.SOLO_AI,
            (0 until seats).map { Seat(it, "p$it", "P${it + 1}", isAi = true, aiDifficultyTier = 1 + ((seed + it) % 10).toInt()) },
            Random(seed), autoStartFirstDeal = deals, explicitInitialSeed = seed)
    }

    private fun finish(t: TableMatchController, what: String) {
        var steps = 0
        while (!t.isDealComplete()) {
            // The messages are only put together on failure: a snapshot after every move would be most of the work.
            if (!t.stepAiTurnIfNeeded()) fail("$what stuck at ${t.snapshot().statusBanner} after $steps moves: ${t.currentActionHistory().takeLast(5)}")
            if (++steps >= MAX_STEPS) fail("$what never ends: ${t.currentActionHistory().takeLast(8)}")
        }
    }

    @Test
    fun everyTableSizePlaysThroughSeveralDeals() {
        val only = System.getenv("GAMES")?.split(",")
        val problems = GameRegistry.presetIds.filter { only == null || it in only }.toList().parallelStream().map { id ->
            val p = registry.getPreset(id) ?: return@map "no preset $id"
            for (n in p.minPlayers.coerceAtLeast(2)..p.maxPlayers) for (seed in 1L..SEEDS) {
                runCatching {
                    val t = table(id, n, seed * 7919 + n)
                    for (deal in 1..3) {
                        val what = "$id@$n seed $seed deal $deal"
                        finish(t, what)
                        for (v in 0 until n) t.snapshot(defaultViewerSeat = v)
                        val copy = TableMatchController.fromPausedSnapshot(t.exportPausedSnapshot(), p, p.defaultRuleset)
                        assertEquals("$what replay", t.cumulativeScores, copy.cumulativeScores)
                        assertEquals("$what replay ledger", t.snapshot().lastDealSummary?.rows?.associate { it.seatIndex to it.dealDelta },
                            copy.snapshot().lastDealSummary?.rows?.associate { it.seatIndex to it.dealDelta })
                        t.triggerAction(0, "NEXT_DEAL")
                    }
                }.exceptionOrNull()?.let { return@map "$id@$n seed $seed: ${it::class.simpleName} ${it.message} ${it.stackTrace.filter { f -> "games" in f.className }.take(3)}" }
            }
            ""
        }.toList().filter { it.isNotEmpty() }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun hiddenCardsStayHidden() {
        for (id in GameRegistry.presetIds) {
            val p = registry.getPreset(id)!!
            val n = p.recommendedPlayers.first().coerceAtLeast(2)
            val t = table(id, n, 5)
            repeat(12) { if (!t.isDealComplete()) t.stepAiTurnIfNeeded() }
            for (v in 0 until n) {
                val snap = t.snapshot(defaultViewerSeat = v)
                for (i in snap.faceDownHandIndices) assertTrue("$id shows a face-down card", TableGame.isFaceDown(snap.handCards[i]))
            }
        }
    }

    @Test
    fun everyMessageUsedByAGameIsTranslated() {
        val source = java.io.File("src/commonMain/kotlin/com/cardgames/core/games").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val keys = Regex("""(?:Msg|log)\((?:if \([^"]*\) )?"([A-Za-z0-9_]+)"(?: else (?:if \([^"]*\) )?"([A-Za-z0-9_]+)")*""").findAll(source)
            .flatMap { it.groupValues.drop(1) }.filter { it.isNotEmpty() && !it.endsWith("_") }.toSet()
        val en = GameplayLocalization.loadedSections("en")["games"].orEmpty()
        val missing = keys.filter { it !in en && en.keys.none { k -> k.startsWith(it) } }
        assertTrue("missing in en.json: $missing", missing.isEmpty())
        for (loc in listOf("ar", "de", "es", "fr", "hi", "it", "ja", "ko", "pt", "tl", "uk", "yue", "zh")) {
            val have = GameplayLocalization.loadedSections(loc)["games"].orEmpty()
            assertEquals("$loc keys", en.keys, have.keys)
            for ((k, v) in en) assertEquals("$loc.$k placeholders", placeholders(v), placeholders(have.getValue(k)))
        }
        assertFalse(en.isEmpty())
    }

    private fun placeholders(text: String) = Regex("%\\d+\\$[sd]").findAll(text).map { it.value }.toSortedSet().toList()

    private companion object {
        const val MAX_STEPS = 6000
        const val SEEDS = 1L
    }
}
