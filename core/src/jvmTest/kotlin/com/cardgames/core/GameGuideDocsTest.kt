package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.FishingEngine
import com.cardgames.core.families.LayoutAddingEngine
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.families.SheddingClimbingEngine
import com.cardgames.core.families.TrickTakingEngine
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.HouseRuleFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps the game guides in `docs/games/` and the English catalog bundle equal to what the app says about each game. After changing a game's
 * text or house rules, rewrite them with `./gradlew :core:jvmTest --tests '*GameGuideDocsTest' -PupdateGameGuides`.
 */
class GameGuideDocsTest {
    private val families = DefaultFamilyRegistry.create().allFamilies()
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val guides = root.resolve("docs/games")
    private val english = root.resolve("core/src/commonMain/resources/catalog/i18n/en.json")
    private val update = System.getProperty("updateGameGuides") != null
    private val howTo = "Run ./gradlew :core:jvmTest --tests '*GameGuideDocsTest' -PupdateGameGuides"

    /** Screenshot and its description at the top of a family's page. */
    private val screenshots = mapOf(
        TrickTakingEngine.FAMILY_ID to ("hearts-table" to "A Hearts table with a trick in play"),
        PokerVyingEngine.FAMILY_ID to ("holdem-table" to "Texas Hold'em after the flop, with a pair in hand"),
        SheddingClimbingEngine.FAMILY_ID to ("color-shift-table" to "A Color Shift table with cards of three colors and a wild card in hand"),
        FishingEngine.FAMILY_ID to ("scopa-table" to "A Scopa table played with Italian cards"),
        LayoutAddingEngine.FAMILY_ID to ("sevens-table" to "A Sevens table opened with the 7 of Diamonds")
    )

    @Test
    fun `game guides match the app`() {
        val expected = families.associate { fileName(it) to familyPage(it) } + ("README.md" to indexPage())
        if (update) {
            guides.mkdirs()
            guides.listFiles { f -> f.extension == "md" }.orEmpty().forEach { it.delete() }
            expected.forEach { (name, text) -> File(guides, name).writeText(text) }
        }
        assertEquals(howTo, expected.keys.sorted(), guides.listFiles { f -> f.extension == "md" }.orEmpty().map { it.name }.sorted())
        val stale = expected.filter { (name, text) -> File(guides, name).readText().replace("\r\n", "\n") != text }.keys
        assertTrue("Out of date: $stale. $howTo", stale.isEmpty())
    }

    @Test
    fun `English catalog bundle matches the app`() {
        val expected = CatalogLocalizationRegistry.exportBundleToJson(CatalogLocalizationRegistry.buildEnglishBundle(DefaultFamilyRegistry.create()))
        if (update) english.writeText(expected)
        assertTrue("en.json is out of date. $howTo", english.readText().replace("\r\n", "\n") == expected)
    }

    @Test
    fun `GitHub can show every guide`() {
        // GitHub stops rendering Markdown files above 512 KB.
        families.forEach { assertTrue(it.displayName, familyPage(it).toByteArray().size < 500_000) }
    }

    private fun fileName(family: GameFamilyEngine) = slug(family.displayName.substringBefore(" /")).replace(Regex("-+"), "-") + ".md"

    /** The anchor GitHub gives a heading. */
    private fun slug(heading: String) =
        heading.lowercase().filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }.replace(' ', '-')

    private fun anchors(family: GameFamilyEngine): Map<String, String> {
        val used = HashMap<String, Int>()
        return family.presets.associate { preset ->
            val base = slug(preset.displayName)
            val seen = used.merge(base, 1, Int::plus)!! - 1
            preset.id to if (seen == 0) base else "$base-$seen"
        }
    }

    private fun players(p: PresetMetadata) = if (p.minPlayers == p.maxPlayers) "${p.minPlayers}" else "${p.minPlayers}–${p.maxPlayers}"

    /** The kind of pack the table deals from. How many are mixed is part of the setup text. */
    private fun deck(p: PresetMetadata): String {
        val seats = p.recommendedPlayers.minOrNull() ?: p.minPlayers
        val id = GameRegistry.spec(p.id)?.deck?.invoke(p.defaultRuleset, seats) ?: p.defaultRuleset.deckSystemId
        return "![](../assets/decks/${deckPicture(id)}.svg)<br>${md(DeckSystems.get(id).displayName)}"
    }

    private fun deckPicture(deckSystemId: String) = when (deckSystemId) {
        DeckSystemIds.FRENCH_54_JOKERS -> "french-jokers"
        DeckSystemIds.SWISS_36 -> "swiss"
        DeckSystemIds.LATIN_40, DeckSystemIds.LATIN_48 -> "latin"
        DeckSystemIds.TAROT_78, DeckSystemIds.TAROCK_54 -> "tarot"
        DeckSystemIds.HANAFUDA_48 -> "hanafuda"
        DeckSystemIds.KABUFUDA_40 -> "kabufuda"
        DeckSystemIds.MAHJONG_CARD_136 -> "mahjong"
        DeckSystemIds.FIVE_SUIT_65 -> "five-suits"
        DeckSystemIds.FIVE_SYMBOL_54 -> "five-symbols"
        DeckSystemIds.FOUR_COLOR_ACTION_108, DeckSystemIds.FOUR_SUIT_ROOK_57 -> "four-colors"
        DeckSystemIds.MICRO_COURT_15, DeckSystemIds.MICRO_COURIER_16 -> "characters"
        else -> "french"
    }

    /** Text from the app may hold characters that Markdown would act on. */
    private fun md(text: String) = text.trim().replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_")
        .replace("<", "&lt;").replace("|", "\\|").replace("~", "\\~").replace(Regex("\\s*\\n+\\s*"), "<br>")

    private fun indexPage() = buildString {
        val total = families.sumOf { it.presets.size }
        appendLine("# Game guides")
        appendLine()
        appendLine("How to play all $total games, with tips, house rules and history. Each guide says what the app itself says in its tutorials and rules sheets.")
        appendLine()
        appendLine("## Families")
        appendLine()
        appendLine("| Family | Games | What you do |")
        appendLine("| :--- | ---: | :--- |")
        families.forEach { appendLine("| [${md(it.displayName)}](${fileName(it)}) | ${it.presets.size} | ${md(it.description)} |") }
        appendLine()
        appendLine("## All games, A to Z")
        appendLine()
        appendLine("| Game | Players | Best with | Time | Level | Age |")
        appendLine("| :--- | :---: | :---: | :--- | :--- | :---: |")
        families.flatMap { family -> anchors(family).let { a -> family.presets.map { it to "${fileName(family)}#${a[it.id]}" } } }
            .sortedBy { it.first.displayName.lowercase() }
            .forEach { (p, link) ->
                appendLine(
                    "| [${md(p.displayName)}]($link) | ${players(p)} | ${p.recommendedPlayers.sorted().joinToString(", ")} " +
                        "| ${p.estimatedDurationShortLabel.replace("<", "under ")} | ${p.difficultyLabel} | ${p.suggestedMinAgeLabel} |"
                )
            }
        appendLine()
        append(footer())
    }

    private fun familyPage(family: GameFamilyEngine) = buildString {
        val anchors = anchors(family)
        appendLine("# ${md(family.displayName)}")
        appendLine()
        appendLine("${md(family.description)}")
        appendLine()
        screenshots[family.familyId]?.let { (file, alt) -> appendLine("![$alt](../assets/screenshots/$file.png)\n") }
        appendLine("[All game guides](README.md) · [House rules explained](../catalog-and-house-rules.md)")
        appendLine()
        appendLine("## Games")
        appendLine()
        appendLine(family.presets.joinToString(" · ") { "[${md(it.displayName)}](#${anchors[it.id]})" })
        appendLine()
        family.presets.forEach { append(guide(it)) }
        append(footer())
    }

    private fun guide(p: PresetMetadata) = buildString {
        val steps = p.tutorialWalkthrough.steps
        val lore = p.historyAndLore
        appendLine("## ${md(p.displayName)}")
        appendLine()
        appendLine(md(p.summary))
        appendLine()
        appendLine("| Players | Time | Level | Age | Cards |")
        appendLine("| :---: | :---: | :---: | :---: | :--- |")
        val best = p.recommendedPlayers.sorted().joinToString(" or ")
        val playersCell = if (p.minPlayers == p.maxPlayers) players(p) else "${players(p)}, best with $best"
        appendLine("| $playersCell | ${p.estimatedDurationShortLabel.replace("<", "under ")} | ${p.difficultyLabel} | ${p.suggestedMinAgeLabel} | ${deck(p)} |")
        appendLine()
        if (p.aliases.isNotEmpty()) appendLine("Also known as ${p.aliases.joinToString(", ") { md(it) }}.\n")
        appendLine("**Goal.** ${md(p.quickRules.objective)}\n")
        appendLine("**Setup.** ${md(steps[0].explanation.substringAfter("\n\n"))}\n")
        appendLine("**Your turn.** ${md(p.quickRules.turnFlow)}\n")
        appendLine("> ${md(steps[1].exampleScenario)}\n")
        appendLine("**${md(steps[2].title).trimEnd('.', '!')}.** ${md(steps[2].explanation)}\n")
        appendLine("> ${md(steps[2].exampleScenario)}\n")
        appendLine("**Scoring.** ${md(p.quickRules.scoringSummary)}\n")
        appendLine("> ${md(steps[3].exampleScenario)}\n")
        appendLine("**Tip.** ${md(steps[4].explanation)}\n")
        appendLine("**Avoid these mistakes:**\n")
        p.tutorialWalkthrough.commonMistakes.forEach { appendLine("- ${md(it)}") }
        appendLine()
        val rules = HouseRuleAdvisor.visibleSpecs(p)
        if (rules.isNotEmpty()) {
            appendLine("<details>\n<summary>House rules</summary>\n")
            appendLine("The first choice is the normal rule.\n")
            appendLine("| Rule | Choices | What it changes |")
            appendLine("| :--- | :--- | :--- |")
            rules.forEach { spec ->
                val default = p.defaultRuleset.houseRules[spec.key] ?: spec.defaultValue
                val choices = (listOf(default) + spec.allowedValues).distinct().joinToString(", ") {
                    when (it) {
                        "true" -> "On"
                        "false" -> "Off"
                        else -> HouseRuleFormatter.formatOptionLabel(spec, it)
                    }
                }
                appendLine("| ${md(HouseRuleFormatter.formatRuleTitle(spec))} | ${md(choices)} | ${md(HouseRuleFormatter.formatRuleDescription(spec))} |")
            }
            appendLine("\n</details>\n")
        }
        appendLine("<details>\n<summary>History</summary>\n")
        appendLine("**${md(lore.originRegion)}, ${md(lore.originPeriod)}.** ${md(lore.history)}\n")
        lore.funFacts.forEach { appendLine("- ${md(it)}") }
        val sources = lore.sources.joinToString("; ") { s ->
            val title = s.url?.let { "[${md(s.title)}]($it)" } ?: md(s.title)
            listOfNotNull(title, md(s.authorOrOrg), s.year?.let(::md)).joinToString(", ")
        }
        appendLine("\nSources: $sources\n")
        appendLine("</details>\n")
    }

    private fun footer() =
        "---\n\nThis page is generated from the app's own text. To change it, see [the development guide](../development.md#game-guides).\n"
}
