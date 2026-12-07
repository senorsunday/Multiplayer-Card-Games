package com.cardgames.core.catalog

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds

/**
 * A single annotated example card displayed in a Glossary entry's visual diagram (Issue #35).
 */
data class GlossaryVisualCard(
    val card: Card,
    val badge: String? = null,
    val emphasized: Boolean = false
)

/**
 * Visual card example block rendered on a Glossary entry's detail page (Issue #35).
 */
data class GlossaryVisualExample(
    val title: String,
    val caption: String,
    val cards: List<GlossaryVisualCard>
)

/**
 * Maps every [GlossaryEntry] ID to real catalog games (`PresetMetadata.id`) and illustrative card visuals (Issue #35).
 */
object GlossaryLinksAndVisuals {

    private var seq = 90000
    private fun card(suit: String, rank: Int, code: String, deckId: String = DeckSystemIds.FRENCH_52): Card =
        Card(id = seq++, deckSystemId = deckId, copyIndex = 0, suit = suit, rank = rank, code = code, displayName = code)

    private val linkedPresetsByTermId: Map<String, List<String>> = mapOf(
        "trick" to listOf("spades", "hearts", "whist", "euchre", "oh-hell", "contract-bridge"),
        "trump" to listOf("spades", "euchre", "briscola", "belote", "skat", "french-tarot"),
        "shoot-the-moon" to listOf("hearts", "barbu", "leekha-levant"),
        "bower" to listOf("euchre", "five-hundred", "buck-euchre", "pepper-bid-euchre"),
        "lead" to listOf("hearts", "spades", "whist", "contract-bridge", "oh-hell"),
        "follow-suit" to listOf("spades", "hearts", "euchre", "briscola", "tressette"),
        "ruff" to listOf("spades", "euchre", "belote", "contract-bridge", "skat"),
        "slough" to listOf("hearts", "spades", "barbu", "oh-hell"),
        "renege" to listOf("spades", "hearts", "euchre", "contract-bridge"),
        "break-trump" to listOf("spades", "hearts", "call-break"),
        "nil" to listOf("spades", "oh-hell", "judgement-kachuful"),
        "bags" to listOf("spades", "spades-with-jokers"),
        "screw-the-dealer" to listOf("oh-hell", "judgement-kachuful", "estimation-egypt"),
        "kitty" to listOf("skat", "euchre", "five-hundred", "french-tarot", "dou-dizhu"),
        "marriage" to listOf("pinochle", "double-deck-pinochle", "schnapsen", "belote", "bezique"),
        "ace-ten" to listOf("briscola", "pinochle", "skat", "schnapsen", "doppelkopf", "swiss-jass"),
        "misere" to listOf("skat", "five-hundred", "preferans", "barbu"),
        "ante-blinds" to listOf("texas-holdem", "omaha", "five-card-stud", "seven-card-stud"),
        "hole-community" to listOf("texas-holdem", "omaha", "omaha-hi-lo", "short-deck-6-plus", "crazy-pineapple"),
        "side-pot" to listOf("texas-holdem", "omaha", "short-deck-6-plus", "five-card-draw"),
        "straddle" to listOf("texas-holdem", "omaha", "plo5-courchevel"),
        "run-it-twice" to listOf("texas-holdem", "omaha", "short-deck-6-plus"),
        "lowball" to listOf("razz", "deuce-to-seven-triple-draw", "badugi"),
        "hi-lo" to listOf("omaha-hi-lo", "seven-card-stud-hi-lo"),
        "showdown" to listOf("texas-holdem", "five-card-stud", "seven-card-stud", "five-card-draw", "teen-patti"),
        "meld" to listOf("gin-rummy", "classic-rummy-500", "canasta", "indian-rummy", "contract-rummy"),
        "pure-sequence" to listOf("indian-rummy", "scala-40", "chinchon"),
        "deadwood" to listOf("gin-rummy", "oklahoma-gin", "knock-rummy", "tonk"),
        "knock-gin" to listOf("gin-rummy", "oklahoma-gin", "hollywood-gin", "knock-rummy"),
        "undercut" to listOf("gin-rummy", "oklahoma-gin", "yaniv"),
        "lay-off" to listOf("classic-rummy-500", "gin-rummy", "tonk", "contract-rummy"),
        "canasta" to listOf("canasta", "samba-canasta", "bolivia-canasta", "hand-and-foot"),
        "crib" to listOf("cribbage", "cribbage-three-hand"),
        "pegging-go" to listOf("cribbage", "cribbage-three-hand"),
        "muggins" to listOf("cribbage", "cribbage-three-hand"),
        "skunk" to listOf("cribbage", "cribbage-three-hand"),
        "sweep-scopa" to listOf("scopa", "scopone", "escoba", "basra", "pisti", "sweep-seep"),
        "yaku-koikoi" to listOf("hanafuda-koi-koi", "go-stop-hwatu"),
        "shedding-climbing" to listOf("crazy-eights", "color-shift", "big-two", "president", "dou-dizhu", "tien-len"),
        "revolution" to listOf("daifugo-tycoon", "president", "scum-warlords")
    )

    private val visualsByTermId: Map<String, GlossaryVisualExample> = mapOf(
        "trick" to GlossaryVisualExample(
            title = "How a Trick Resolves (Clubs Led, Spades Trump)",
            caption = "Seat 1 led A♣, Seats 2–3 followed suit, and Seat 4 had no Clubs so 2♠ trumps and wins the trick.",
            cards = listOf(
                GlossaryVisualCard(card("CLUBS", 14, "AC"), "Lead"),
                GlossaryVisualCard(card("CLUBS", 9, "9C"), "Follow"),
                GlossaryVisualCard(card("CLUBS", 13, "KC"), "Follow"),
                GlossaryVisualCard(card("SPADES", 2, "2S"), "Wins (Trump)", emphasized = true)
            )
        ),
        "trump" to GlossaryVisualExample(
            title = "Trump Beats Any Plain Suit",
            caption = "With Hearts as trump, even the lowest Heart (2♥) defeats the highest plain-suit Ace (A♣).",
            cards = listOf(
                GlossaryVisualCard(card("CLUBS", 14, "AC"), "Plain Ace"),
                GlossaryVisualCard(card("HEARTS", 2, "2H"), "Trump Wins!", emphasized = true)
            )
        ),
        "shoot-the-moon" to GlossaryVisualExample(
            title = "All 26 Penalty Points Captured",
            caption = "Capturing the Queen of Spades (13 pts) plus all 13 Hearts (13 pts) flips the round into +26 on every opponent.",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 12, "QS"), "13 pts", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 14, "AH"), "+1 pt"),
                GlossaryVisualCard(card("HEARTS", 13, "KH"), "+1 pt"),
                GlossaryVisualCard(card("HEARTS", 2, "2H"), "...all 13♥")
            )
        ),
        "bower" to GlossaryVisualExample(
            title = "Euchre Trump Hierarchy (Spades Trump)",
            caption = "Right Bower (J♠) is #1; Left Bower (J♣, same color) joins Spades as #2—both beat the Ace of Spades.",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 11, "JS"), "Right Bower #1", emphasized = true),
                GlossaryVisualCard(card("CLUBS", 11, "JC"), "Left Bower #2", emphasized = true),
                GlossaryVisualCard(card("SPADES", 14, "AS"), "#3"),
                GlossaryVisualCard(card("SPADES", 13, "KS"), "#4")
            )
        ),
        "ruff" to GlossaryVisualExample(
            title = "Ruffing When Void in Led Suit",
            caption = "Holding zero Diamonds lets you cut the opponent's A♦ with a trump 4♠.",
            cards = listOf(
                GlossaryVisualCard(card("DIAMONDS", 14, "AD"), "Led A♦"),
                GlossaryVisualCard(card("SPADES", 4, "4S"), "Ruff Wins!", emphasized = true)
            )
        ),
        "slough" to GlossaryVisualExample(
            title = "Sloughing a Danger Card",
            caption = "Void in Clubs in Hearts, you dump the 13-point Q♠ onto the opponent winning with A♣.",
            cards = listOf(
                GlossaryVisualCard(card("CLUBS", 14, "AC"), "Winning"),
                GlossaryVisualCard(card("SPADES", 12, "QS"), "Slough Q♠!", emphasized = true)
            )
        ),
        "marriage" to GlossaryVisualExample(
            title = "Royal (Trump) Marriage = 40 pts",
            caption = "King + Queen of the trump suit score 40 points (plain-suit marriages score 20).",
            cards = listOf(
                GlossaryVisualCard(card("HEARTS", 13, "KH"), "Trump K", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 12, "QH"), "Trump Q", emphasized = true)
            )
        ),
        "ace-ten" to GlossaryVisualExample(
            title = "Ace-Ten Point Hierarchy",
            caption = "Aces (11 pts) and Tens (10 pts) outrank Kings (4), Queens (3), and Jacks (2).",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 14, "AS"), "11 pts", emphasized = true),
                GlossaryVisualCard(card("SPADES", 10, "10S"), "10 pts", emphasized = true),
                GlossaryVisualCard(card("SPADES", 13, "KS"), "4 pts"),
                GlossaryVisualCard(card("SPADES", 12, "QS"), "3 pts")
            )
        ),
        "hole-community" to GlossaryVisualExample(
            title = "Hole Cards + Shared Community Board",
            caption = "Combine your private hole cards with the 5 shared board cards to make the strongest 5-card hand.",
            cards = listOf(
                GlossaryVisualCard(card("HEARTS", 14, "AH"), "Hole", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 13, "KH"), "Hole", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 12, "QH"), "Flop"),
                GlossaryVisualCard(card("HEARTS", 11, "JH"), "Flop"),
                GlossaryVisualCard(card("HEARTS", 10, "10H"), "River")
            )
        ),
        "lowball" to GlossaryVisualExample(
            title = "Best 2–7 Lowball Hand ('Number One')",
            caption = "In 2–7 Lowball, Aces are high and straights/flushes hurt you, making 7-5-4-3-2 offsuit unbeatable.",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 7, "7S"), "7-High", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 5, "5H")),
                GlossaryVisualCard(card("CLUBS", 4, "4C")),
                GlossaryVisualCard(card("DIAMONDS", 3, "3D")),
                GlossaryVisualCard(card("SPADES", 2, "2S"))
            )
        ),
        "hi-lo" to GlossaryVisualExample(
            title = "8-or-Better Wheel Low (A-2-3-4-5)",
            caption = "Five unpaired cards 8 or lower qualify for the Low half of the pot—A-2-3-4-5 is the best possible low.",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 14, "AS"), "Ace=Low", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 2, "2H")),
                GlossaryVisualCard(card("CLUBS", 3, "3C")),
                GlossaryVisualCard(card("DIAMONDS", 4, "4D")),
                GlossaryVisualCard(card("SPADES", 5, "5S"))
            )
        ),
        "meld" to GlossaryVisualExample(
            title = "Valid Set vs. Valid Run",
            caption = "A Set matches rank across different suits (7♠-7♥-7♦); a Run is 3+ consecutive cards of one suit.",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 7, "7S"), "Set", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 7, "7H"), "Set", emphasized = true),
                GlossaryVisualCard(card("DIAMONDS", 7, "7D"), "Set", emphasized = true),
                GlossaryVisualCard(card("CLUBS", 9, "9C"), "Run"),
                GlossaryVisualCard(card("CLUBS", 10, "10C"), "Run"),
                GlossaryVisualCard(card("CLUBS", 11, "JC"), "Run")
            )
        ),
        "pure-sequence" to GlossaryVisualExample(
            title = "Pure Sequence (Zero Wilds)",
            caption = "Indian Rummy requires at least one completely natural same-suit sequence before declaring.",
            cards = listOf(
                GlossaryVisualCard(card("HEARTS", 4, "4H"), "Natural", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 5, "5H"), "Natural", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 6, "6H"), "Natural", emphasized = true)
            )
        ),
        "deadwood" to GlossaryVisualExample(
            title = "Counting Unmatched Deadwood",
            caption = "Face cards = 10, numbers = face value, Ace = 1. Here 3♦ + 4♣ = 7 deadwood (eligible to Knock ≤10!).",
            cards = listOf(
                GlossaryVisualCard(card("DIAMONDS", 3, "3D"), "3 pts", emphasized = true),
                GlossaryVisualCard(card("CLUBS", 4, "4C"), "4 pts", emphasized = true)
            )
        ),
        "pegging-go" to GlossaryVisualExample(
            title = "Cribbage 15-for-2 & Pair Pegging",
            caption = "Playing 7♥ onto 8♠ hits 15 (+2 pts); matching with 7♣ scores a Pair (+2 pts) at count 22.",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 8, "8S"), "Count 8"),
                GlossaryVisualCard(card("HEARTS", 7, "7H"), "15 (+2)!", emphasized = true),
                GlossaryVisualCard(card("CLUBS", 7, "7C"), "Pair (+2)!", emphasized = true)
            )
        ),
        "sweep-scopa" to GlossaryVisualExample(
            title = "Scopa Sum-Capture Sweep (+1 pt)",
            caption = "Playing a 9 onto a lone 4 + 5 on the table captures both and clears the table for a Scopa!",
            cards = listOf(
                GlossaryVisualCard(card("COINS", 4, "4O", DeckSystemIds.LATIN_40), "Table 4"),
                GlossaryVisualCard(card("CUPS", 5, "5C", DeckSystemIds.LATIN_40), "Table 5"),
                GlossaryVisualCard(card("SWORDS", 9, "9S", DeckSystemIds.LATIN_40), "Play 9 = Sweep!", emphasized = true)
            )
        ),
        "revolution" to GlossaryVisualExample(
            title = "4-of-a-Kind Revolution Flips Hierarchy",
            caption = "Dropping four 6s activates Revolution—low 3s suddenly outrank former top 2s!",
            cards = listOf(
                GlossaryVisualCard(card("SPADES", 6, "6S"), "4×6", emphasized = true),
                GlossaryVisualCard(card("HEARTS", 6, "6H"), "4×6", emphasized = true),
                GlossaryVisualCard(card("CLUBS", 6, "6C"), "4×6", emphasized = true),
                GlossaryVisualCard(card("DIAMONDS", 6, "6D"), "4×6", emphasized = true)
            )
        )
    )

    fun linkedPresetIdsFor(termId: String): List<String> = linkedPresetsByTermId[termId].orEmpty()

    fun linkedPresetsFor(termId: String, registry: FamilyRegistry): List<PresetMetadata> =
        linkedPresetIdsFor(termId).mapNotNull { registry.getPreset(it) }

    fun visualFor(termId: String): GlossaryVisualExample? = visualsByTermId[termId]
}
