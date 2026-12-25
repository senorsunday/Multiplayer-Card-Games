package com.cardgames.core.games

import com.cardgames.core.catalog.BuiltGameCheck
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.RulesetCodec
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Issue #17: games put together in the Game Builder, played by AI Players in many combinations of parts. */
class BuiltGamesTest {
    private val registry = DefaultFamilyRegistry.create()
    private val gameField = TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }
    private fun kind(id: String) = GameBuilder.kind(id)!!

    private fun game(kind: PresetMetadata, vararg parts: Pair<String, Any>) = GameBuilder.create(kind, "g", "Test", parts.associate { it.first to it.second.toString() })
    private fun table(r: Ruleset, seats: Int, seed: Long, tier: (Int) -> Int = { 1 + ((seed + it) % 10).toInt() }) = TableMatchController(
        "t", registry.getPreset(r.presetId)!!, r, PlayMode.SOLO_AI, (0 until seats).map { Seat(it, "p$it", "P$it", isAi = true, aiDifficultyTier = tier(it)) },
        Random(seed), autoStartFirstDeal = true, explicitInitialSeed = seed)
    private fun TableMatchController.dealt() = gameField.get(this) as TableGame
    private fun TableMatchController.finishDeal() {
        var moves = 0
        while (!isDealComplete()) check(stepAiTurnIfNeeded() && ++moves < 3000) { "stuck after $moves moves at ${snapshot().statusBanner}" }
    }
    private fun Ruleset.parts() = houseRules.filter { (k, v) -> kind(presetId).defaultRuleset.houseRules[k] != v }.toString()

    /** Games that between them put every setting of every part beside every setting of every other part. */
    private fun everyPair(kind: PresetMetadata): List<Ruleset> {
        val specs = kind.houseRuleSpecs
        val left = LinkedHashSet<List<String>>()
        for ((i, a) in specs.withIndex()) for (b in specs.drop(i + 1)) for (x in a.allowedValues) for (y in b.allowedValues) left += listOf(a.key, x, b.key, y)
        val rng = Random(17)
        val out = mutableListOf<Ruleset>()
        fun pairs(r: Ruleset) = specs.withIndex().flatMap { (i, a) -> specs.drop(i + 1).map { b -> listOf(a.key, r.houseRules.getValue(a.key), b.key, r.houseRules.getValue(b.key)) } }
        while (left.isNotEmpty()) {
            val (a, x, b, y) = left.first()
            val fixed = mapOf(a to x, b to y)
            if (GameBuilder.clash(game(kind, *specs.map { it.key to "0" }.filter { it.first in BuiltRules.powerKeys }.toTypedArray(), a to x, b to y)) != null) { left -= left.first(); continue }
            val best = List(12) { game(kind, *(specs.associate { it.key to it.allowedValues[rng.nextInt(it.allowedValues.size)] } + fixed).toList().toTypedArray()) }
                .map { r -> unclash(r, fixed.keys) }.maxBy { r -> pairs(r).count { it in left } }
            out += best
            left -= pairs(best).toSet()
        }
        return out
    }

    /** Switches off powers until no two share a rank, leaving those in [keep] alone. */
    private fun unclash(r: Ruleset, keep: Set<String>): Ruleset {
        var out = r
        while (true) { val (a, b) = GameBuilder.clash(out) ?: return out; out = out.withHouseRule(if (b.key in keep) a.key else b.key, "0") }
    }

    @Test
    fun aiPlayersFinishEveryPairOfParts() {
        val games = GameBuilder.kinds.flatMap { everyPair(it) }
        println("Playing ${games.size} built games: ${games.groupingBy { it.presetId }.eachCount()}")
        val problems = games.withIndex().toList().parallelStream().map { (i, r) ->
            val p = kind(r.presetId)
            val n = p.minPlayers + i % (p.maxPlayers - p.minPlayers + 1)
            runCatching {
                assertNull(HouseRuleAdvisor.blockingIssue(p, r, n)?.message, HouseRuleAdvisor.blockingIssue(p, r, n))
                val t = table(r, n, i + 1L)
                for (deal in 1..2) {
                    t.finishDeal()
                    val g = t.dealt()
                    for (v in 0 until n) t.snapshot(defaultViewerSeat = v)
                    g.teams?.forEach { team -> assertEquals("partners score the same", 1, team.map { g.points[it] }.distinct().size) }
                    val copy = TableMatchController.fromPausedSnapshot(t.exportPausedSnapshot(), p, r)
                    assertEquals("replay", t.cumulativeScores, copy.cumulativeScores)
                    t.triggerAction(0, "NEXT_DEAL")
                }
            }.exceptionOrNull()?.let { "${r.presetId}@$n ${r.parts()}: $it ${it.stackTrace.filter { f -> "games" in f.className }.take(2)}" }.orEmpty()
        }.toList().filter { it.isNotEmpty() }
        assertTrue("${problems.size} of ${games.size}\n" + problems.take(20).joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun randomLegalMovesNeverBreakABuiltGame() {
        val rng = Random(5)
        val games = GameBuilder.kinds.flatMap { k -> List(80) { unclash(game(k, *k.houseRuleSpecs.map { it.key to it.allowedValues[rng.nextInt(it.allowedValues.size)] }.toTypedArray()), emptySet()) } }
        val problems = games.withIndex().toList().parallelStream().map { (i, r) ->
            val p = kind(r.presetId)
            val n = p.minPlayers + i % (p.maxPlayers - p.minPlayers + 1)
            runCatching {
                val g = table(r, n, i + 1L).dealt()
                val dice = Random(i)
                var moves = 0
                val cards = g.hands.flatten().size
                while (!g.over) {
                    val menu = g.options(g.turn)
                    assertTrue("no move", menu.isNotEmpty())
                    assertEquals("options can't be told apart", menu.size, menu.distinctBy { o -> o.id to o.cards.map { it.id } }.size)
                    val held = g.hands.flatten().map { it.id }
                    assertEquals("a card is in two hands", held.size, held.toSet().size)
                    check(++moves < 5000) { "never ends" }
                    val opt = if (moves < 200) menu[dice.nextInt(menu.size)] else g.choose(g.turn, 10, dice)
                    if (opt.cards.isNotEmpty()) assertTrue("${opt.id} can't be picked", g.match(g.turn, opt.cards).any { it.id == opt.id })
                    g.apply(g.turn, opt)
                    for (v in 0 until n) { g.handView(v); g.table(v); g.rows(v); g.status(v) }
                }
                assertTrue(cards > 0)
            }.exceptionOrNull()?.let { "${r.presetId}@$n ${r.parts()}: $it ${it.stackTrace.filter { f -> "games" in f.className }.take(3)}" }.orEmpty()
        }.toList().filter { it.isNotEmpty() }
        assertTrue("${problems.size}\n" + problems.take(20).joinToString("\n"), problems.isEmpty())
    }

    /** Share of Deals an AI Player does best in against Players who make any legal move. */
    private fun aiShare(r: Ruleset, n: Int, deals: Int = 500): Double = (1..deals).toList().parallelStream().mapToDouble { i ->
        val star = i % n
        val g = table(r, n, i * 31L).dealt()
        val dice = Random(i)
        while (!g.over) g.apply(g.turn, if (g.turn == star) g.choose(star, 10, dice) else g.options(g.turn).random(dice))
        val best = if (g.lowerWins) g.points.min() else g.points.max()
        if (g.points[star] == best) 1.0 / g.points.count { it == best } else 0.0
    }.sum() / deals

    @Test
    fun aiPlayersPlayTheirPartsWell() {
        val t = kind(BuiltRules.TRICKS); val m = kind(BuiltRules.MATCHING); val c = kind(BuiltRules.CLIMBING); val r = kind(BuiltRules.RUMMY)
        val shares = listOf(
            "tricks" to game(t), "fewest hearts" to game(t, "trickPoints" to "HEARTS", "takeFewest" to true, "trumpMode" to "NO_TRUMP"),
            "fewest tricks" to game(t, "takeFewest" to true), "card points" to game(t, "trickPoints" to "CARDS", "aceTenPointOrder" to true),
            "low cards win" to game(t, "reverseRankOrder" to true), "draws" to game(t, "dealtCards" to 5, "drawAfterTrick" to true, "mustFollowSuit" to false, "trickPoints" to "CARDS"),
            "exact bids" to game(t, "exactBids" to true, "dealtCards" to 7), "fewest with bids" to game(t, "exactBids" to true, "takeFewest" to true, "dealtCards" to 7),
            "chosen trumps with bowers" to game(t, "trumpMode" to "CHOSEN", "bowersEnabled" to true, "dealtCards" to 5),
            "matching" to game(m), "matching powers" to game(m, "skipRank" to 12, "againRank" to 10, "coverRank" to 6, "swapRank" to 7, "goingOut" to "OWN"),
            "climbing" to game(c), "climbing shapes" to game(c, "shortestRun" to 3, "pairRuns" to true, "fullHouses" to true, "fourBombs" to true, "revolutionEnabled" to true),
            "climbing left" to game(c, "climbScore" to "LEFT", "gameDeck" to "french-54-jokers", "jokersStandIn" to true),
            "rummy" to game(r), "wild rummy" to game(r, "wildRank" to 2, "meldKinds" to "SETS", "rummyScore" to "OWN")
        ).map { (name, rules) -> name to aiShare(rules, 4) }
        println(shares.joinToString { "${it.first} ${(it.second * 100).toInt()}%" })
        for ((name, share) in shares) assertTrue("an AI Player wins only ${(share * 100).toInt()}% of '$name' against three random ones", share > 0.33)
    }

    @Test
    fun trickPartsChangeThePlay() {
        val t = kind(BuiltRules.TRICKS)
        fun deal(vararg parts: Pair<String, Any>, n: Int = 4, seed: Long = 3) = table(game(t, *parts), n, seed)
        assertEquals("the whole deck, shared evenly", listOf(17, 17, 17), deal(n = 3).dealt().hands.map { it.size })
        assertEquals(listOf(5, 5, 5, 5), deal("dealtCards" to 5).dealt().hands.map { it.size })
        assertEquals("SPADES", deal("trumpMode" to "FIXED").dealt().trump)
        assertNull(deal("trumpMode" to "NO_TRUMP").dealt().trump)
        val chosen = deal("trumpMode" to "CHOSEN", "passCount" to 2, "exactBids" to true)
        assertEquals(4, chosen.dealt().options(chosen.dealt().turn).size)
        assertEquals("the Player after the dealer names trumps", (chosen.dealt().dealer + 1) % 4, chosen.dealt().turn)
        val phases = mutableListOf<GamePhase>()
        while (!chosen.isDealComplete()) { chosen.dealt().phase.let { if (phases.lastOrNull() != it) phases += it }; chosen.stepAiTurnIfNeeded() }
        assertEquals(listOf(GamePhase.BIDDING, GamePhase.PASSING, GamePhase.BIDDING, GamePhase.PLAYING), phases)
        val points = deal("trickPoints" to "CARDS", "lastTrickBonus" to 10).also { it.finishDeal() }.dealt().points
        assertEquals("120 points and the last trick", 130, points.sum())
        assertEquals(26, deal("trickPoints" to "HEARTS").also { it.finishDeal() }.dealt().points.sum())
        val pairs = deal("partnersPlay" to true).also { it.finishDeal() }.dealt()
        assertEquals(13, pairs.points[0] + pairs.points[1])
        assertEquals(pairs.points[0], pairs.points[2])
        assertNull("five Players can't pair up", deal("partnersPlay" to true, n = 5).dealt().teams)
        val draws = deal("dealtCards" to 3 + 2, "drawAfterTrick" to true).also { it.finishDeal() }.dealt()
        assertEquals("the stock is played out", 13, draws.points.sum())
    }

    @Test
    fun rankPowersMayNotClash() {
        val m = kind(BuiltRules.MATCHING)
        assertNull(GameBuilder.clash(game(m)))
        assertNull("a wild card may make somebody draw", GameBuilder.clash(game(m, "wildRank" to 8, "drawTwoRank" to 8)))
        val twice = game(m, "drawTwoRank" to 7, "skipRank" to 7)
        assertEquals("drawTwoRank" to "skipRank", GameBuilder.clash(twice)!!.let { it.first.key to it.second.key })
        assertTrue(HouseRuleAdvisor.blockingIssue(m, twice, 4)!!.blocking)
        assertNotNull(GameBuilder.clash(game(m, "wildRank" to 9, "coverRank" to 9)))
    }

    @Test
    fun sharedGamesKeepOnlyWhatTheBuilderOffers() {
        val made = game(kind(BuiltRules.CLIMBING), "shortestRun" to 5, "matchTarget" to 25).copy(displayName = "Stair Race")
        assertEquals(made, GameBuilder.clean(RulesetCodec.fromShareCode(RulesetCodec.toShareCode(made))))
        val edited = made.copy(displayName = " \u0001 ", deckSystemId = "tarot-78", deckCopiesOverride = 9, houseRules = made.houseRules + mapOf("dealtCards" to "900000", "junk" to "1"))
        val clean = GameBuilder.clean(edited)!!
        assertEquals("0", clean.houseRules["dealtCards"])
        assertFalse("junk" in clean.houseRules)
        assertEquals("Custom Climbing Game", clean.displayName)
        assertNull(clean.deckCopiesOverride)
        table(edited.copy(displayName = "x"), 4, 1).finishDeal()
        assertNull(GameBuilder.clean(registry.getPreset("hearts")!!.defaultRuleset))
    }

    @Test
    fun kindsStayOutOfTheCatalog() {
        for (k in GameBuilder.kinds) {
            assertEquals(k, registry.getPreset(k.id))
            assertFalse(registry.allPresets().any { it.id == k.id })
            for (p in k.houseRuleSpecs) GameBuilder.sourceOf(k.id, p.key)?.let { assertNotNull("${p.key} comes from $it", registry.allPresets().firstOrNull { g -> g.id == it }) }
        }
    }

    @Test
    fun theCheckReportsWhatItFinds() {
        for (k in GameBuilder.kinds) {
            val check = BuiltGameCheck(game(k), 4)
            while (check.step(50)) Unit
            assertNull(check.problem)
            assertEquals(check.deals, check.dealsDone)
            assertTrue(check.movesPerDeal > 0)
        }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun everyPartIsTranslated() {
        val catalog = registry.allPresets().flatMap { it.houseRuleSpecs }
        val missing = sortedSetOf<String>()
        for (loc in CatalogLocalizationRegistry.supportedLocales.filter { it.code != "en" }) {
            val root = CatalogLocalizationRegistry.loadJsonObjectResource("catalog/i18n/houserules/${loc.code}.json")!!
            fun of(key: String) = root[key] as Map<String, Any?>
            for (p in GameBuilder.kinds.flatMap { it.houseRuleSpecs }) {
                // A catalog rule with the very same words is translated under its key.
                val same = catalog.filter { it.key == p.key }
                if (p.label !in of("texts") && (p.key !in of("titles") || same.none { it.label == p.label })) missing += p.label
                if (p.description !in of("texts") && (p.key !in of("descriptions") || same.none { it.description == p.description })) missing += p.description
            }
            missing += GameBuilder.optionTexts - of("texts").keys
        }
        assertEquals("Add these to \"texts\" in houserules/<language>.json:\n${missing.joinToString("\n")}", 0, missing.size)
        for (game in GameBuilder.kinds) for (loc in CatalogLocalizationRegistry.supportedLocales.filter { it.code != "en" }) {
            val text = GameBuilder.localized(game.id, loc.code)!!
            val english = GameBuilder.localized(game.id, "en")!!
            assertNotEquals("${loc.code} ${game.id}", english.displayName, text.displayName)
            assertNotEquals("${loc.code} ${game.id}", english.turnFlow, text.turnFlow)
        }
        assertEquals(GameBuilder.kinds.first().displayName, GameBuilder.localized("custom-tricks", "en")!!.displayName)
    }

    @Test
    fun everyPartHasAPlaceInTheBuilder() {
        for (k in GameBuilder.kinds) {
            val groups = GameBuilder.groups(k)
            assertEquals(k.houseRuleSpecs.map { it.key }.toSet(), groups.flatMap { g -> g.parts.map { it.key } }.toSet())
            assertEquals(k.houseRuleSpecs.size, groups.sumOf { it.parts.size })
            for (g in groups) assertTrue(g.id, GameBuilder.text(g.id).isNotBlank())
        }
    }

    @Test
    fun sharedCodesBecomeGamesOfTheirOwn() {
        val made = game(kind(BuiltRules.RUMMY), "wildRank" to 2).copy(displayName = "Deuce Rummy")
        val copy = (GameBuilder.import("  " + RulesetCodec.toShareCode(made), "mine") as GameBuilder.Import.Game).ruleset
        assertEquals(made.copy(id = "mine"), copy)
        assertEquals("Deuce Rummy", GameBuilder.gameName(kind(BuiltRules.RUMMY), copy, "de"))
        assertEquals("Deuce Rummy", GameBuilder.savedName(made.presetId, RulesetCodec.toShareCode(made)))
        assertNull(GameBuilder.savedName("hearts", RulesetCodec.toShareCode(made)))
        assertEquals(GameBuilder.Import.CatalogGame, GameBuilder.import(RulesetCodec.toShareCode(registry.getPreset("hearts")!!.defaultRuleset), "x"))
        assertEquals(GameBuilder.Import.Unreadable, GameBuilder.import("MCG1:nonsense", "x"))
    }
}
