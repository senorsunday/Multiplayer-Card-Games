package com.cardgames.core.catalog

import com.cardgames.core.platform.normalizeNfd
import com.cardgames.core.platform.Synchronized


enum class GlossaryCategory(val label: String) {
    TRICK_TAKING("Trick-Taking"),
    POKER_BETTING("Poker & Betting"),
    RUMMY_MELDING("Rummy & Melding"),
    CRIBBAGE_FISHING_SHEDDING("Cribbage, Fishing & Shedding")
}

data class GlossaryEntry(
    val id: String,
    val term: String,
    val category: GlossaryCategory,
    val definition: String,
    val example: String,
    val relatedTermIds: List<String> = emptyList()
)

/**
 * Pure-Kotlin searchable glossary of common traditional card-game terms across all 10 families.
 */
object CardGameGlossary {

    val entries: List<GlossaryEntry> = listOf(
        // --- Trick-Taking ---
        GlossaryEntry(
            id = "trick",
            term = "Trick",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "One complete round in which each player plays a single card face up to the center. The highest card of the led suit—or the highest trump card—wins the trick and its cards.",
            example = "In Spades, a 4-player deal has 13 tricks; whoever wins a trick leads the first card of the next trick.",
            relatedTermIds = listOf("lead", "follow-suit", "trump")
        ),
        GlossaryEntry(
            id = "trump",
            term = "Trump",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "A designated suit (or special set of cards, like Tarot trumps) that outranks every card of the other plain suits during a Deal.",
            example = "If Hearts are trump and Clubs are led, a player with no Clubs can play the 2♥ to beat the A♣.",
            relatedTermIds = listOf("trick", "ruff", "bower", "break-trump")
        ),
        GlossaryEntry(
            id = "shoot-the-moon",
            term = "Shoot the Moon",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "A dramatic high-risk reversal in penalty-avoidance games (especially Hearts) where a player intentionally captures EVERY single penalty card in a Deal—converting disaster into a massive advantage.",
            example = "In Hearts, taking all 13 Hearts plus the Q♠ either adds +26 penalty points to every opponent or subtracts 26 points from your own score.",
            relatedTermIds = listOf("trick", "slough", "misere")
        ),
        GlossaryEntry(
            id = "bower",
            term = "Bower (Right & Left Bower)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "The two highest trump cards in Euchre, Five Hundred, and related German-origin games (from German 'Bauer', meaning farmer/Jack). The Right Bower is the Jack of the trump suit; the Left Bower is the Jack of the other suit of the same color, which temporarily becomes part of the trump suit.",
            example = "When Spades are trump, J♠ is the Right Bower (highest card in the deck) and J♣ is the Left Bower (second highest, treated as a Spade for following suit).",
            relatedTermIds = listOf("trump", "follow-suit", "kitty")
        ),
        GlossaryEntry(
            id = "lead",
            term = "Lead",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "To play the very first card of a trick, setting the suit that all other players must follow if they can.",
            example = "In Hearts, whoever holds the 2♣ must lead it on Trick 1.",
            relatedTermIds = listOf("trick", "follow-suit", "break-trump")
        ),
        GlossaryEntry(
            id = "follow-suit",
            term = "Follow Suit",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "The rule requiring players to play a card matching the suit that was led to the trick whenever they hold at least one card of that suit.",
            example = "If Diamonds are led and you hold 4♦ and A♠, you must play 4♦ (unless playing a free-play game like Briscola).",
            relatedTermIds = listOf("lead", "renege", "ruff", "slough")
        ),
        GlossaryEntry(
            id = "ruff",
            term = "Ruff (Trumping)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "Playing a trump card when you have no cards left in the suit that was led, allowing you to win the trick even against a high plain-suit card.",
            example = "Void in Clubs, you ruff the opponent's A♣ with a low Spade.",
            relatedTermIds = listOf("trump", "follow-suit", "slough")
        ),
        GlossaryEntry(
            id = "slough",
            term = "Slough (Discard / Throw Off)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "Playing an off-suit non-trump card when you cannot follow suit—either to dump dangerous penalty cards onto an opponent or to shed useless low cards.",
            example = "Void in Diamonds in Hearts, you slough the Q♠ onto an opponent's winning A♦.",
            relatedTermIds = listOf("follow-suit", "shoot-the-moon")
        ),
        GlossaryEntry(
            id = "renege",
            term = "Renege (Revoke)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "Illegally failing to follow suit when you actually hold a card of the led suit. Digital rule validation prevents accidental reneges.",
            example = "Playing a Spade while still holding a Heart on a Heart lead is a renege.",
            relatedTermIds = listOf("follow-suit", "trick")
        ),
        GlossaryEntry(
            id = "break-trump",
            term = "Breaking Trump / Hearts",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "The first time a trump card (in Spades) or a Heart (in Hearts) is discarded onto another suit's trick. Many games prohibit leading that suit until it has been 'broken'.",
            example = "In Spades, you cannot lead a Spade until someone ruffs with a Spade or your hand contains only Spades.",
            relatedTermIds = listOf("trump", "lead", "ruff")
        ),
        GlossaryEntry(
            id = "nil",
            term = "Nil (Zero Bid)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "A bid of zero tricks. In Spades, taking no tricks earns +100 and taking even one costs 100. In Oh Hell, making a zero bid scores 10 points like any exact bid, and missing it scores 0.",
            example = "Your partner bids 6 and you bid Nil—your partner tries to win tricks to cover your risky middle cards.",
            relatedTermIds = listOf("bags", "misere", "trick")
        ),
        GlossaryEntry(
            id = "bags",
            term = "Bags (Sandbags / Overtricks)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "Extra tricks won beyond your team's bid in Spades. Each overtrick adds +1 point and 1 bag; accumulating 10 bags triggers a -100 point penalty to discourage chronic underbidding.",
            example = "Bidding 5 and taking 7 tricks scores 52 points and adds 2 bags toward the 10-bag cliff.",
            relatedTermIds = listOf("nil", "trick")
        ),
        GlossaryEntry(
            id = "screw-the-dealer",
            term = "Screw the Dealer (The Hook)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "A bidding rule in Oh Hell, Bid Euchre, and similar games forbidding the dealer (last bidder) from choosing a bid that makes total bids equal the number of tricks in the Deal—guaranteeing at least one player fails.",
            example = "In a 7-card deal where earlier bids total 5, the dealer is forbidden from bidding 2.",
            relatedTermIds = listOf("trick", "nil")
        ),
        GlossaryEntry(
            id = "kitty",
            term = "Kitty (Widow / Skat / Talon)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "Extra face-down cards set aside during the deal. Depending on the game, the auction winner exchanges cards with the kitty, turns its top card to propose trump, or scores it at the end.",
            example = "In Skat, the 2-card 'Skat' goes to the declarer to improve their hand before discarding 2 cards.",
            relatedTermIds = listOf("trump", "bower")
        ),
        GlossaryEntry(
            id = "marriage",
            term = "Marriage (King & Queen)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "Holding both the King and Queen of the same suit in games like Pinochle, Sixty-Six, Belote, and Bézique. A Trump Marriage (Royal Marriage) scores double points (typically 40 vs. 20).",
            example = "Declaring K♥ + Q♥ when Hearts are trump awards 40 bonus points in Sixty-Six or Pinochle.",
            relatedTermIds = listOf("trump", "ace-ten")
        ),
        GlossaryEntry(
            id = "ace-ten",
            term = "Ace-Ten Scoring",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "A classic Central & Southern European point system where Aces (11 pts) and Tens (10 pts)—or Threes (10 pts) in Italian Briscola—rank and score above Kings (4), Queens/Knights (3), and Jacks/Knaves (2).",
            example = "In Pinochle, Skat, and Schnapsen, a 10 beats a King and is worth 10 card points (while Italian Briscola gives that 10-point role to the 3).",
            relatedTermIds = listOf("marriage", "trick")
        ),
        GlossaryEntry(
            id = "misere",
            term = "Misère (Null)",
            category = GlossaryCategory.TRICK_TAKING,
            definition = "A special contract in Skat, Solo Whist, Five Hundred, and Compendium games where the declarer pledges to win zero tricks with no trump suit.",
            example = "In Open Misère (Null Ouvert), the declarer even lays their entire hand face up on the table and still avoids every trick.",
            relatedTermIds = listOf("nil", "shoot-the-moon")
        ),

        // --- Poker & Betting ---
        GlossaryEntry(
            id = "ante-blinds",
            term = "Ante & Blinds",
            category = GlossaryCategory.POKER_BETTING,
            definition = "Forced starting bets that seed the pot before cards are played. An Ante is paid equally by every seated player; Blinds (Small Blind and Big Blind) are rotating forced bets posted by the two seats left of the dealer button.",
            example = "In Texas Hold'em, blinds force action every hand even without an ante.",
            relatedTermIds = listOf("straddle", "side-pot", "showdown")
        ),
        GlossaryEntry(
            id = "hole-community",
            term = "Hole Cards & Community Board",
            category = GlossaryCategory.POKER_BETTING,
            definition = "Hole cards are private cards dealt face down to an individual player; community cards (Flop, Turn, River) are dealt face up in the center and shared by everyone at the table.",
            example = "In Omaha, you receive 4 hole cards and must combine exactly 2 of them with 3 of the 5 community cards.",
            relatedTermIds = listOf("showdown", "run-it-twice")
        ),
        GlossaryEntry(
            id = "side-pot",
            term = "All-In & Side Pot",
            category = GlossaryCategory.POKER_BETTING,
            definition = "When a short-stacked player puts all remaining chips in (All-In), their contribution forms a Main Pot they can win, while deeper-stacked players continue betting into a separate Side Pot.",
            example = "Player A is all-in for 100 chips; Players B and C bet another 200 into a Side Pot that only B or C can win.",
            relatedTermIds = listOf("ante-blinds", "showdown")
        ),
        GlossaryEntry(
            id = "straddle",
            term = "Under-the-Gun Straddle",
            category = GlossaryCategory.POKER_BETTING,
            definition = "An optional blind bet (usually 2× the Big Blind) posted voluntarily by the player immediately left of the Big Blind before cards are seen, raising the stakes and granting last preflop action.",
            example = "In a 10/20 blind game, a 40-chip straddle effectively doubles the table stakes for that hand.",
            relatedTermIds = listOf("ante-blinds", "side-pot")
        ),
        GlossaryEntry(
            id = "run-it-twice",
            term = "Run It Twice",
            category = GlossaryCategory.POKER_BETTING,
            definition = "A variance-reducing poker option where, after all players are all-in with no further betting, the remaining community cards are dealt twice—each board awarding half of the pot.",
            example = "If you win Board 1 and your opponent hits a flush on Board 2, you chop the pot 50/50 instead of losing everything.",
            relatedTermIds = listOf("side-pot", "hole-community")
        ),
        GlossaryEntry(
            id = "lowball",
            term = "Lowball (A–5 vs. 2–7)",
            category = GlossaryCategory.POKER_BETTING,
            definition = "Poker variants where the LOWEST hand wins. In Ace-to-5 (California) lowball, Aces are low and straights/flushes don't hurt you (best hand: A-2-3-4-5). In 2-to-7 (Kansas City) lowball, Aces are high and straights/flushes count against you (best hand: 2-3-4-5-7 offsuit).",
            example = "In Deuce-to-Seven Triple Draw, making 7-5-4-3-2 with mixed suits is the unbeatable 'Number One'.",
            relatedTermIds = listOf("hi-lo", "showdown")
        ),
        GlossaryEntry(
            id = "hi-lo",
            term = "Hi-Lo Split (8-or-Better)",
            category = GlossaryCategory.POKER_BETTING,
            definition = "A split-pot format where the best High hand wins half the pot and the best qualifying Low hand (five unpaired cards 8 or lower) wins the other half. If nobody qualifies for Low, High scoops the whole pot.",
            example = "In Omaha Hi-Lo, holding A-2 gives strong 'wheel' (A-2-3-4-5) low potential while still chasing a high flush.",
            relatedTermIds = listOf("lowball", "showdown")
        ),
        GlossaryEntry(
            id = "showdown",
            term = "Showdown",
            category = GlossaryCategory.POKER_BETTING,
            definition = "The final reveal after the last betting round where remaining players turn their cards face up to compare hand ranks and settle the pot. Folded hands stay hidden forever.",
            example = "If everyone folds to a river bet, there is no showdown and the bettor wins without showing.",
            relatedTermIds = listOf("hole-community", "side-pot")
        ),

        // --- Rummy & Melding ---
        GlossaryEntry(
            id = "meld",
            term = "Meld (Set & Run)",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "A valid scoring combination of cards: either a Set/Book (3 or 4 cards of the same rank in different suits) or a Run/Sequence (3 or more consecutive cards of the same suit).",
            example = "7♠-7♥-7♦ is a Set; 9♣-10♣-J♣-Q♣ is a Run.",
            relatedTermIds = listOf("deadwood", "pure-sequence", "lay-off")
        ),
        GlossaryEntry(
            id = "pure-sequence",
            term = "Pure Sequence",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "A consecutive same-suit run formed entirely of natural cards with NO Jokers or wild cards—mandatory to declare a valid hand in Indian Rummy and Paplu.",
            example = "4♥-5♥-6♥ is a pure sequence; 4♥-Joker-6♥ is an impure sequence.",
            relatedTermIds = listOf("meld", "deadwood")
        ),
        GlossaryEntry(
            id = "deadwood",
            term = "Deadwood",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "Unmatched cards remaining in your hand that are not part of any valid Set or Run. Face cards typically count 10 points each and Aces count 1.",
            example = "In Gin Rummy, you may Knock only when your total deadwood is 10 points or less.",
            relatedTermIds = listOf("meld", "knock-gin", "undercut")
        ),
        GlossaryEntry(
            id = "knock-gin",
            term = "Knock & Gin",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "Ending a Gin Rummy deal once your deadwood is at or below the Knock limit (usually 10). Going out with 0 deadwood is 'Gin', awarding a bonus (+25) and preventing your opponent from laying off cards.",
            example = "With only a lone 3♦ left unmatched, you Knock with 3 deadwood.",
            relatedTermIds = listOf("deadwood", "undercut", "lay-off")
        ),
        GlossaryEntry(
            id = "undercut",
            term = "Undercut",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "When the defending player in Gin Rummy ends up with deadwood equal to or LOWER than the Knocker's deadwood (after laying off cards), winning the deal plus an Undercut bonus (typically +25).",
            example = "Alice knocks with 8 deadwood; Bob lays off a card to drop to 6 and scores the Undercut bonus plus 2 points.",
            relatedTermIds = listOf("knock-gin", "deadwood", "lay-off")
        ),
        GlossaryEntry(
            id = "lay-off",
            term = "Laying Off",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "Adding single cards from your hand onto existing melds already on the table (yours or an opponent's) to shrink your hand and reduce deadwood.",
            example = "If a 6♠-7♠-8♠ run is on the table, you can lay off your 5♠ or 9♠ onto it.",
            relatedTermIds = listOf("meld", "knock-gin")
        ),
        GlossaryEntry(
            id = "canasta",
            term = "Canasta (Natural vs. Dirty)",
            category = GlossaryCategory.RUMMY_MELDING,
            definition = "A completed 7-card meld of the same rank in Canasta and Samba. A Natural (Red) Canasta uses zero wild cards (+500 pts); a Mixed/Dirty (Black) Canasta includes wild 2s or Jokers (+300 pts).",
            example = "Completing at least one Canasta is required before your partnership can go out.",
            relatedTermIds = listOf("meld", "deadwood")
        ),

        // --- Cribbage, Fishing & Shedding ---
        GlossaryEntry(
            id = "crib",
            term = "The Crib",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "A bonus 4-card hand belonging to the Dealer in Cribbage, assembled from cards discarded by each player at the start of the Deal and scored separately after the main hands.",
            example = "Non-dealers avoid throwing 5s or consecutive pairs into the Dealer's Crib.",
            relatedTermIds = listOf("pegging-go", "muggins", "skunk")
        ),
        GlossaryEntry(
            id = "pegging-go",
            term = "Pegging & Go",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "The interactive play phase of Cribbage where players alternate laying cards up to a running count of 31, scoring immediately for 15s (+2), pairs (+2/+6/+12), runs, and hitting 31 (+2). If you cannot play without exceeding 31, you call 'Go' (+1 to the last player).",
            example = "Playing a 7 onto an 8 hits 15 for 2 points right during pegging.",
            relatedTermIds = listOf("crib", "muggins", "skunk")
        ),
        GlossaryEntry(
            id = "muggins",
            term = "Muggins",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "An optional traditional Cribbage rule allowing an opponent to call 'Muggins!' and claim any points that you accidentally forgot to count in your own hand or crib.",
            example = "If you miss a 15-2 combination while counting your hand, your opponent pegs those 2 points under Muggins.",
            relatedTermIds = listOf("crib", "pegging-go")
        ),
        GlossaryEntry(
            id = "skunk",
            term = "Skunk & Double Skunk",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "A lopsided Cribbage victory on a 121-point board: finishing while your opponent is below 91 points counts as a Skunk (2 match wins); below 61 points is a Double Skunk (4 match wins).",
            example = "Reaching 121 while your opponent sits at 84 earns a Skunk.",
            relatedTermIds = listOf("crib", "pegging-go")
        ),
        GlossaryEntry(
            id = "sweep-scopa",
            term = "Sweep (Scopa / Basra / Seep)",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "Clearing every single remaining card off the center table in one capture in Fishing games like Italian Scopa, Egyptian Basra, or South Asian Seep—earning a special bonus point or huge bonus score.",
            example = "Playing a 9 to capture a 4 and 5 sitting alone on the table clears the felt for a Scopa (+1 pt).",
            relatedTermIds = listOf("yaku-koikoi")
        ),
        GlossaryEntry(
            id = "yaku-koikoi",
            term = "Yaku & Koi-Koi",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "In Japanese Hanafuda Koi-Koi, a 'Yaku' is a scoring collection of captured flower cards (such as Brights, Poetry Ribbons, or Boar-Deer-Butterfly). Once you complete a Yaku, you either bank your points or call 'Koi-Koi!' ('Come on!') to keep playing for a bigger score—risking zero if your opponent completes a Yaku first.",
            example = "Capturing the Sake Cup (Sept) plus Cherry Curtain (March) scores the 5-point Hanami-zake viewing Yaku.",
            relatedTermIds = listOf("sweep-scopa")
        ),
        GlossaryEntry(
            id = "shedding-climbing",
            term = "Shedding vs. Climbing",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "In Shedding games (Crazy Eights, Color Shift), you empty your hand by matching suit, color, or rank on a discard pile. In Climbing games (Big Two, President, Dou Dizhu, Tien Len), you beat the previous card or combo (pair, straight, bomb) with a higher-ranking combo until everyone else passes.",
            example = "In Big Two, a 2♠ beats an Ace, and a 5-card full house can only be beaten by a higher full house, four of a kind plus one card, or a straight flush.",
            relatedTermIds = listOf("revolution")
        ),
        GlossaryEntry(
            id = "revolution",
            term = "Revolution (Rank Reversal)",
            category = GlossaryCategory.CRIBBAGE_FISHING_SHEDDING,
            definition = "A signature Japanese Daifugo/President house rule where playing four cards of the same rank flips the entire card hierarchy upside-down—turning low 3s into monsters and former top cards into weaklings.",
            example = "Playing four 6s triggers a Revolution so 3s now beat 2s until another 4-of-a-kind flips ranks back.",
            relatedTermIds = listOf("shedding-climbing")
        )
    )

    private val byId: Map<String, GlossaryEntry> = entries.associateBy { it.id }
    private val localizedCache = HashMap<String, List<GlossaryEntry>>()
    private val COMBINING_MARKS = Regex("\\p{Mn}+")

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun entriesForLocale(localeTag: String = "en"): List<GlossaryEntry> {
        val lang = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code
        if (lang == "en") return entries
        localizedCache[lang]?.let { return it }
        // The browser may still be fetching this locale: fall back for now without caching it.
        val root = CatalogLocalizationRegistry.loadJsonObjectResource("catalog/i18n/glossary/$lang.json")
            ?: return entries
        val rawEntries = root?.get("entries") as? Map<String, Any?> ?: emptyMap()
        val resolved = entries.map { base ->
            val m = rawEntries[base.id] as? Map<String, Any?>
            if (m == null) {
                base
            } else {
                base.copy(
                    term = m["term"]?.toString()?.takeIf { it.isNotBlank() } ?: base.term,
                    definition = m["definition"]?.toString()?.takeIf { it.isNotBlank() } ?: base.definition,
                    example = m["example"]?.toString()?.takeIf { it.isNotBlank() } ?: base.example
                )
            }
        }
        localizedCache[lang] = resolved
        return resolved
    }

    fun getById(id: String, localeTag: String = "en"): GlossaryEntry? {
        val lang = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code
        if (lang == "en") return byId[id]
        return entriesForLocale(lang).firstOrNull { it.id == id }
    }

    fun search(
        query: String = "",
        category: GlossaryCategory? = null,
        localeTag: String = "en"
    ): List<GlossaryEntry> {
        val norm = normalize(query.trim())
        val localizedList = entriesForLocale(localeTag)
        return localizedList.filter { entry ->
            if (category != null && entry.category != category) return@filter false
            if (norm.isEmpty()) return@filter true
            val englishBase = byId[entry.id]
            val hay = normalize(buildString {
                append(entry.term).append(' ')
                append(entry.definition).append(' ')
                append(entry.example).append(' ')
                append(entry.category.label).append(' ')
                if (englishBase != null && englishBase.term != entry.term) {
                    append(englishBase.term).append(' ')
                    append(englishBase.definition).append(' ')
                }
            })
            norm in hay
        }
    }

    private fun normalize(input: String): String {
        val decomposed = normalizeNfd(input.lowercase().replace('ı', 'i'))
        return COMBINING_MARKS.replace(decomposed, "")
    }
}
