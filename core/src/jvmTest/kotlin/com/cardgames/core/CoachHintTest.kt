package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.games.GameSetup
import com.cardgames.core.games.Msg
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class CoachHintTest {
    private val registry = DefaultFamilyRegistry.create()
    private val languages = CatalogLocalizationRegistry.supportedLocales.map { it.code }

    private fun table(preset: PresetMetadata, seed: Long, mode: PlayMode = PlayMode.SOLO_AI, people: Int = 1): TableMatchController {
        val n = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers).coerceAtLeast(preset.minPlayers)
        val seats = (0 until n).map { Seat(it, "p$it", "Player$it", isAi = it >= people, aiDifficultyTier = 7, playChips = preset.defaultRuleset.startingPlayChips) }
        return TableMatchController("hint-${preset.id}-$seed", preset, preset.defaultRuleset, mode, seats, explicitInitialSeed = seed)
    }

    private fun table(id: String, seed: Long = 1) = table(registry.getPreset(id)!!, seed)

    /** Plays Deals of [preset] and calls [look] before every move, until [enough]. */
    private fun play(preset: PresetMetadata, seeds: LongRange, steps: Int, millis: Long, look: (TableMatchController) -> Unit) {
        val end = System.nanoTime() + millis * 1_000_000
        for (seed in seeds) {
            val table = table(preset, seed * 7919)
            for (i in 0 until steps) {
                if (seed > seeds.first && System.nanoTime() > end) break
                if (table.isDealComplete()) { if (table.triggerAction(0, "NEXT_DEAL:${seed * 31 + i}")) continue else break }
                look(table)
                val moved = if (table.snapshot(0).activeSeatIndex == 0) table.autoPlayForTimeout(0) else table.stepAiTurnIfNeeded()
                if (!moved) break
            }
        }
    }

    @Test
    fun everyGameNamesAMoveOnThePlayersTurn() {
        val problems = Collections.synchronizedList(mutableListOf<String>())
        registry.allPresets().parallelStream().forEach { preset ->
            var named = 0
            play(preset, 1L..60L, 80, 40) { table ->
                val move = table.suggestedMove(0, "en")
                if (move != null) named++
                if (move == null && table.snapshot(0).activeSeatIndex == 0) problems += "${preset.id}: no move on the player's turn"
                if (move != null && (move.isBlank() || "??" in move || "%" in move || "HIDDEN" in move)) problems += "${preset.id}: $move"
            }
            if (named == 0) problems += "${preset.id}: never named a move"
        }
        assertTrue(problems.distinct().joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun hintsAreInThePlayersLanguage() {
        for (lang in languages) {
            val pattern = GameplayLocalization.loadedSections(lang).getValue("coach")
            assertEquals(lang, GameplayLocalization.loadedSections("en").getValue("coach").keys, pattern.keys)
            for ((id, waiting) in listOf("crazy-eights" to false, "texas-holdem" to false, "hearts" to true)) {
                val table = table(id)
                while (table.snapshot(0).activeSeatIndex != 0) assertTrue(table.stepAiTurnIfNeeded())
                val hint = table.coachHint(0, lang)
                assertEquals("$id $lang", pattern.getValue("suggests").replace("%1\$s", table.suggestedMove(0, lang)!!), hint)
                if (lang != "en") assertFalse("$id $lang: $hint", hint == table.coachHint(0, "en"))
                if (waiting) {
                    table.autoPlayForTimeout(0)
                    assertEquals(pattern.getValue("waiting").replace("%1\$s", table.snapshot(0).seats[table.snapshot(0).activeSeatIndex].displayName), table.coachHint(0, lang))
                }
            }
        }
    }

    @Test
    fun askingForAHintChangesNothing() {
        for (id in listOf("hearts", "crazy-eights", "texas-holdem", "cheat", "go-fish", "gin-rummy", "commodity-pit", "liars-dice", "court-intrigue")) {
            val preset = registry.getPreset(id) ?: continue
            val asked = table(preset, 5)
            val plain = table(preset, 5)
            repeat(60) {
                if (plain.isDealComplete()) return@repeat
                repeat(2) { asked.coachHint(0) }
                for (t in listOf(asked, plain)) if (t.snapshot(0).activeSeatIndex == 0) t.autoPlayForTimeout(0) else t.stepAiTurnIfNeeded()
                assertEquals(id, plain.currentActionHistory(), asked.currentActionHistory())
            }
        }
    }

    @Test
    fun aHintNeverSpeaksOfAHandThisScreenDoesNotShow() {
        val table = table(registry.getPreset("crazy-eights")!!, 3, PlayMode.PASS_AND_PLAY, people = 2)
        table.confirmPassAndPlayHandoff()
        val first = table.snapshot().activeSeatIndex
        assertNotNull(table.suggestedMove(first))
        val next = 1 - first
        while (table.snapshot().activeSeatIndex != next) {
            assertTrue(if (table.snapshot().activeSeatIndex == first) table.autoPlayForTimeout(first) else table.stepAiTurnIfNeeded())
        }
        assertNull("the next Player hasn't taken the screen yet", table.suggestedMove(next))
        table.confirmPassAndPlayHandoff()
        assertNotNull(table.suggestedMove(next))
        table.screenSharingSeats = emptySet()
        assertNull("no Seat plays on this screen", table.suggestedMove(next))
        assertNull("an AI's hand is nobody's business", table("hearts").suggestedMove(1))
    }

    @Test
    fun lowPokerHintsGoForALowHand() {
        for (id in listOf("razz", "deuce-to-seven-triple-draw", "badugi")) {
            val moves = mutableMapOf<String, Int>()
            play(registry.getPreset(id)!!, 1L..60L, 40, 5_000) { table ->
                val move = table.suggestedMove(0, "en") ?: return@play
                moves.merge(move.substringBefore(' '), 1, Int::plus)
                if (id != "deuce-to-seven-triple-draw") return@play
                val hand = table.snapshot(0).handCards
                // Only three cards can be changed, so of four high ones the highest go.
                if (move.startsWith("Discard")) assertTrue("$move from ${hand.map { it.displayName }}", hand.filter { it.rank > 9 }.sortedByDescending { it.rank }.take(3).all { move.contains(it.code.drop(1)) })
                if (move.startsWith("Stand")) assertTrue("${hand.map { it.displayName }}", hand.all { it.rank <= 9 } && hand.map { it.rank }.toSet().size == 5)
            }
            assertTrue("$id $moves", moves.getValue("Fold") > 0 && moves.getValue("Raise") > 0 && (moves["Call"] ?: 0) > 0)
        }
    }

    // ---- Hidden cards ----

    /**
     * Deals the cards the Player has never seen out again among the places they lie in, and asks again. A hint that
     * changes has looked at one of them.
     */
    @Test
    fun hintsOnlyUseWhatThePlayerMaySee() {
        val peeks = Collections.synchronizedList(mutableListOf<String>())
        registry.allPresets().parallelStream().forEach { preset ->
            val known = HashSet<Int>()
            var step = 0
            var deal: Pair<String, Int>? = null
            play(preset, 1L..60L, 80, HIDDEN_CARD_MILLIS) { table ->
                val now = table.matchId to table.dealNumber
                if (deal != now) {
                    known.clear()
                    // Swept up by the dealer in plain view, before the first turn.
                    if (preset.id in SWEPT_AT_THE_DEAL) known += cardsIn(game(table)!!.let { g -> field(g.javaClass, "won").get(g) }).map { it.id }
                }
                deal = now
                known += openCards(preset.id, table)
                val hint = table.suggestedMove(0, "en") ?: return@play
                val hidden = reach(table).filter { it.id !in known && !TableGame.isFaceDown(it) }.groupBy { it.id }.values.toList()
                if (hidden.size < 2) return@play
                step++
                for (round in 1..2) {
                    val other = shuffled(table, hidden, Random(step * 31 + round)) { runCatching { table.suggestedMove(0, "en") }.getOrElse { it.toString() } }
                    // That button only shows, for everybody, while nobody can play.
                    if (preset.id == "speed" && hint.startsWith("Flip")) break
                    if (other != hint) { peeks += "${preset.id}: \"$hint\" became \"$other\""; break }
                }
                assertEquals("the cards are back where they were", hint, table.suggestedMove(0, "en"))
            }
        }
        assertTrue("${peeks.map { it.substringBefore(':') }.distinct()}\n${peeks.take(40).joinToString("\n")}", peeks.isEmpty())
    }

    private fun game(table: TableMatchController) = field(TableMatchController::class.java, "game").get(table) as TableGame?

    /** Every card [table] has shown the Player in Seat 0 up to now, in their hand, on the table or in the log. */
    private fun openCards(presetId: String, table: TableMatchController): Set<Int> = buildSet {
        val view = table.snapshot(0, forceViewerSeat = true)
        view.handCards.forEachIndexed { i, c -> if (i !in view.faceDownHandIndices) add(c.id) }
        view.tableCards.forEach { add(it.id) }
        view.visibleSeatCards.forEach { row -> row.cards.forEach { add(it.id) } }
        view.lastCompletedTrickCards.forEach { add(it.second.id) }
        val log = field(TableMatchController::class.java, "eventLog").get(table) as List<*>
        for (entry in log.takeLast(40)) entry!!.javaClass.declaredFields.firstOrNull { it.type == Msg::class.java }?.let { f -> f.isAccessible = true; addAll(cardsIn(f.get(entry)).map { it.id }) }
        game(table)?.let { g -> addAll(cardsIn(g.status(0)).map { it.id }); g.rows(0).forEach { row -> addAll(cardsIn(row.note).map { it.id }) } }
        // Peeked at with the Seer, or swapped away and so still known.
        if (presetId == "royal-courier") game(table)!!.let { g -> (field(g.javaClass, "known").get(g) as List<*>)[0] as Map<*, *> }.values.forEach { add((it as Card).id) }
        // The last card of a trick goes to the waste at once, where the table no longer shows it.
        if (presetId == "bhabhi-thulla") table.currentActionHistory().forEach { h -> h.substringAfterLast("PLAY:", "").substringAfterLast(':').split(',').mapNotNullTo(this) { it.toIntOrNull() } }
    }

    private fun cardsIn(x: Any?): List<Card> = when (x) {
        is Card -> listOf(x)
        is Msg -> x.args.flatMap { cardsIn(it) }
        is Iterable<*> -> x.flatMap { cardsIn(it) }
        else -> emptyList()
    }

    /** Runs [ask] while the cards in [hidden] (each with all its copies) have traded identities. */
    private fun shuffled(table: TableMatchController, hidden: List<List<Card>>, random: Random, ask: () -> String?): String? {
        val was = hidden.map { group -> cardFields.map { it.get(group[0]) } }
        val now = was.indices.shuffled(random)
        // What a game notes about a card by name stays with the name.
        val notes = cardMaps(table).map { map -> map to map.entries.map { it.key to it.value } }
        val home = IdentityHashMap<Card, Int>().apply { hidden.forEachIndexed { i, group -> group.forEach { put(it, i) } } }
        fun put(order: List<Int>) = hidden.forEachIndexed { i, group -> for (c in group) cardFields.forEachIndexed { k, f -> f.set(c, was[order[i]][k]) } }
        put(now)
        for ((map, entries) in notes) { map.clear(); for ((c, v) in entries) map[home[c]?.let { hidden[now.indexOf(it)][0] } ?: c] = v }
        try {
            return ask()
        } finally {
            put(was.indices.toList())
            for ((map, entries) in notes) { map.clear(); for ((c, v) in entries) map[c] = v }
        }
    }

    private fun reach(root: Any): List<Card> = walk(root).filterIsInstance<Card>()

    @Suppress("UNCHECKED_CAST")
    private fun cardMaps(root: Any): List<MutableMap<Card, Any?>> =
        walk(root).filter { it is MutableMap<*, *> && it.keys.firstOrNull() is Card } as List<MutableMap<Card, Any?>>

    /** Everything [root] holds, apart from the rules and the log. */
    private fun walk(root: Any): List<Any> {
        val seen = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val next = ArrayDeque(listOf(root))
        while (next.isNotEmpty()) {
            val o = next.removeLast()
            if (!seen.add(o)) continue
            when (o) {
                is Card, is GameSetup, is Ruleset, is PresetMetadata, is Msg -> Unit
                is Map<*, *> -> { next.addAll(o.keys.filterNotNull()); next.addAll(o.values.filterNotNull()) }
                is Iterable<*> -> next.addAll(o.filterNotNull())
                is Array<*> -> next.addAll(o.filterNotNull())
                is Pair<*, *> -> next.addAll(listOfNotNull(o.first, o.second))
                is Lazy<*> -> if (o.isInitialized()) o.value?.let { next.add(it) }
                else -> if (o.javaClass.name.startsWith("com.cardgames") && o !is Enum<*>) fieldsOf(o.javaClass).mapNotNullTo(next) { it.get(o) }
            }
        }
        return seen.toList()
    }

    private companion object {
        /** The first moves of every game are always checked, and more while this lasts. */
        const val HIDDEN_CARD_MILLIS = 50L
        val SWEPT_AT_THE_DEAL = setOf("escoba", "cirulla")
        val fields = ConcurrentHashMap<Class<*>, List<Field>>()
        fun fieldsOf(type: Class<*>): List<Field> = fields.getOrPut(type) {
            generateSequence<Class<*>>(type) { it.superclass }.takeWhile { it != Any::class.java }
                .flatMap { it.declaredFields.asSequence() }.filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive }
                .onEach { it.isAccessible = true }.toList()
        }
        fun field(type: Class<*>, name: String): Field = fieldsOf(type).first { it.name == name }
        val cardFields: List<Field> = Card::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
    }
}
