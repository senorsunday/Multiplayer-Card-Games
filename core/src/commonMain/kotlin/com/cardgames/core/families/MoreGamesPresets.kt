package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.QuickRules
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.Ruleset

/** Presets added for the families with the fewest games. Each plays its own rules from the `games` package. */
internal object MoreGamesPresets {
    private val turnModes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)
    private val liveModes = setOf(PlayMode.SOLO_AI, PlayMode.SPLIT_TABLE, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private const val SOLO = "Free-for-All"
    private const val PAIRS = "Fixed Partnerships"

    private fun preset(
        family: String, id: String, name: String, summary: String, players: IntRange, best: Set<Int>, deck: String,
        regions: Set<String>, mechanics: Set<String>, length: String, level: String, skill: String,
        objective: String, turn: String, scoring: String, related: Set<String>,
        sides: Set<String> = setOf(SOLO), live: Boolean = false, roles: Boolean = false, access: Set<String> = setOf("No Fast Reflexes", "Small Hand Size")
    ) = PresetMetadata(
        id = id, familyId = family, displayName = name, summary = summary,
        minPlayers = players.first, maxPlayers = players.last, recommendedPlayers = best,
        playTempo = if (live) PlayTempo.REAL_TIME_REFLEX else PlayTempo.TURN_BASED,
        supportedPlayModes = if (live) liveModes else turnModes,
        defaultRuleset = Ruleset("preset-$id", family, id, name, deck),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(family),
            CatalogFacets.PARTNERSHIP to sides,
            CatalogFacets.DECK_SYSTEM to setOf(deck),
            CatalogFacets.REGION to regions,
            CatalogFacets.TEMPO to if (live) setOf("Real-Time Reflex", "Split-Table", "Host-Dealt") else setOf("Turn-Based"),
            CatalogFacets.MECHANICS to mechanics,
            CatalogFacets.SESSION_LENGTH to setOf(length),
            CatalogFacets.COMPLEXITY to setOf(level),
            CatalogFacets.SKILL_LUCK to setOf(skill),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf(if (roles) "Text / Role Cards" else "Pure Symbols"),
            CatalogFacets.ACCESSIBILITY to access,
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(objective, turn, scoring),
        houseRuleSpecs = emptyList()
    )

    fun of(family: String): List<PresetMetadata> = all(family).filter { it.familyId == family }

    private const val QUICK = "Quick (<10 min)"
    private const val SHORT = "Short (10–20 min)"
    private const val MEDIUM = "Medium (20–30 min)"
    private const val LONG = "Long (30–60 min)"

    private fun all(family: String): List<PresetMetadata> = when (family) {
        "compendium" -> listOf(
            preset(family, "kein-stich", "Kein Stich", "German family evening in five deals: no tricks, no Hearts, no Queens, no King of Hearts, and a round of Dominoes to win it all back.",
                4..4, setOf(4), DeckSystemIds.STRIPPED_32, setOf("Western Europe", "Central/Eastern Europe"), setOf("Hand Management", "Table Building"), SHORT, "Easy", "Balanced",
                "Have the highest total after the five deals.",
                "Follow suit if you can; there are no trumps. The first four deals each have something to avoid. In the fifth, the Jack of Clubs starts a layout: put down a Jack or a card next to one in its suit, or pass.",
                "Tricks and Hearts cost 5 each, Queens 10 each and the King of Hearts 40. Winning every trick of a deal earns 50 and costs the others 30 each. In the Dominoes deal the first three out get 100, 50 and 10.", setOf("herzeln", "barbu", "rosbiratschka")),
            preset(family, "rosbiratschka", "Rosbiratschka", "Six quick deals with a sting: penalties double as soon as somebody stays clean, and taking everything is a triumph.",
                3..6, setOf(4), DeckSystemIds.STRIPPED_32, setOf("Western Europe", "Central/Eastern Europe"), setOf("Hand Management", "Table Building"), SHORT, "Medium", "Balanced",
                "Collect the fewest penalty points in the six deals.",
                "Avoid tricks, then Hearts, then Jacks, then the King of Hearts, following suit without trumps. Then add cards to a running count without being the one to pass 25, 50 or 100. Last, lay out the suits from the Jacks.",
                "Tricks and Hearts cost 1 each and Jacks 2, doubled if anybody took none. Taking all of them wins 8 points instead. The King of Hearts costs 8, passing 25, 50 and 100 costs 1, 2 and 5, and the last to hold cards in the layout pays 8.", setOf("kein-stich", "rentz-romanian", "barbu")),
            preset(family, "lorum", "Lórum", "Hungary's evening of seven games: every dealer deals the whole list, from Hearts and Queens to the Fast Train and the Lórum layout.",
                4..4, setOf(4), DeckSystemIds.STRIPPED_32, setOf("Central/Eastern Europe"), setOf("Hand Management", "Table Building"), LONG, "Hard", "Balanced",
                "Win the most points over 28 deals, seven from each dealer.",
                "Hearts, Queens and No Tricks are trick games without trumps. In Quads the next higher cards of the suit follow by themselves; in the Fast Train you play the next rank or pass. Then nobody wants the King of Hearts, and Lórum builds every suit up from the first card led.",
                "Penalties go to the players who stayed clean, or to the pot if nobody did, and taking everything makes the others pay you. In the race games the first one out collects a point for each card left, and in Lórum the pot as well.", setOf("lora-balkan", "rentz-romanian", "kein-stich"))
        )
        "memory-grid" -> listOf(
            preset(family, "poker-squares", "Poker Squares", "Everybody gets the same 25 cards, one at a time, and tries to build the best five by five square of poker hands.",
                2..8, setOf(2, 4), DeckSystemIds.FRENCH_52, setOf("Global", "North America", "Western Europe"), setOf("Table Building", "Hand Management"), QUICK, "Easy", "High Strategy",
                "Score the most with the ten poker hands in your rows and columns.",
                "A card is called. Everybody puts it on a free place of their own square, where it stays. Then the next card is called, until all 25 places are full.",
                "Royal flush 100, straight flush 75, four of a kind 50, full house 25, flush 20, straight 15, three of a kind 10, two pairs 5, one pair 2. A house rule switches to the English values.", setOf("cribbage-squares", "chinese-poker", "golf-grid")),
            preset(family, "cribbage-squares", "Cribbage Squares", "Sixteen cards, a four by four square and Cribbage scoring: every row and column is a hand, and the seventeenth card is the starter for all of them.",
                2..8, setOf(2, 4), DeckSystemIds.FRENCH_52, setOf("Global", "North America", "Western Europe"), setOf("Table Building", "Hand Management"), QUICK, "Medium", "High Strategy",
                "Score the most with the eight Cribbage hands in your rows and columns.",
                "A card is called and everybody puts it on their own square, next to a card already there, corners included. When the square is full, the starter is turned up and counts in every line.",
                "Each fifteen 2, a pair 2, three alike 6, four alike 12, runs a point a card, four cards of a suit 4 or 5 with the starter, the Jack of the starter's suit 1. If the starter is a Jack, everybody adds 2.", setOf("poker-squares", "cribbage", "noddy")),
            preset(family, "commerce", "Commerce", "The Victorian trading game: swap cards with a growing row on the table until the second knock, and hope somebody else has the worst hand.",
                3..10, setOf(5, 6), DeckSystemIds.FRENCH_52, setOf("Western Europe"), setOf("Card Passing", "Push-Your-Luck"), SHORT, "Easy", "Balanced",
                "Never hold the worst of the three-card hands, and be the last one with a life.",
                "On your turn swap one or two cards with the widow, swap all three once and be done, or knock. A card joins the widow every round. The deal ends with the second knock or when everybody has had as many turns as there are players.",
                "Three of a kind beats a suited sequence, a flush, a pair and the highest card total. The worst hand loses a life, and a player without lives gets one more chance.", setOf("stop-the-bus", "thirty-one", "whisky-poker")),
            preset(family, "my-ship-sails", "My Ship Sails", "The gentlest of passing games: collect seven cards of one suit before anybody else does.",
                4..7, setOf(4, 5), DeckSystemIds.FRENCH_52, setOf("Western Europe", "North America"), setOf("Card Passing"), QUICK, "Easy", "Light / Party",
                "Be the first to hold seven cards of the same suit.",
                "Everybody picks one card they don't need, and all cards move on to the left at the same time. Look at your new card and choose again.",
                "The first complete hand wins the deal, and if two are complete at once the higher cards decide. Five won deals make a match.", setOf("pig-race", "spoons", "go-fish")),
            preset(family, "stop-the-bus", "Stop the Bus", "Pub favourite with three cards and three lives: improve your Brag hand and stop the bus before the others catch up.",
                2..8, setOf(4, 5), DeckSystemIds.FRENCH_52, setOf("Western Europe"), setOf("Push-Your-Luck", "Hand Management"), SHORT, "Easy", "Balanced",
                "Be the last player with a life by never holding the worst hand.",
                "Draw from the stock or take the discard, then throw one card away. Instead of drawing you may stop the bus: everybody else gets one more turn, then the hands are compared.",
                "Three of a kind is best (Threes on top), then a suited run, a run (Ace-2-3 on top), a flush, a pair and high card. The worst hand loses a life, and a player without lives gets one more chance.", setOf("commerce", "thirty-one", "three-card-brag"))
        )
        "layout-adding" -> listOf(
            preset(family, "yellow-dwarf", "Yellow Dwarf (Nain Jaune)", "France's family board game: run your cards upwards without minding suits, and sweep the boxes of the five honours, with the Dwarf on the 7 of Diamonds.",
                3..8, setOf(4, 5), DeckSystemIds.FRENCH_52, setOf("Western Europe"), setOf("Table Building", "Hand Management"), MEDIUM, "Easy", "Balanced",
                "Win the most counters by emptying your hand and playing the honours while their boxes are full.",
                "Play any card and go on upwards, whatever the suit, as long as you can. Then the next player who can carry on does so, and if nobody can you start again. A King collects one from everybody and lets you start again.",
                "Playing the 10 of Diamonds, Jack of Clubs, Queen of Spades, King of Hearts or 7 of Diamonds takes its box. The first one out is paid for every point left in the other hands, and an honour left in hand doubles its box at its holder's expense.", setOf("pope-joan-stops", "michigan-rummy", "poch")),
            preset(family, "poch", "Poch", "Nearly six hundred years old and three games in one: collect the honours, bet on your best set, then race to be out of cards first.",
                3..6, setOf(4), DeckSystemIds.STRIPPED_32, setOf("Western Europe", "Central/Eastern Europe"), setOf("Betting / Vying", "Table Building"), MEDIUM, "Medium", "Balanced",
                "Win the most chips from the nine pools and from the other players.",
                "The turned card sets the pay suit, and its honours, marriage and sequence collect their pools. Then bet that you hold the best set, or fold. Finally play cards upwards in suit; whoever holds the next one plays it, and the last one to play leads again.",
                "Everybody puts a chip into each pool. The best set takes the bets and the Poch pool. The first one out takes the centre and a chip for each card the others still hold. Pools nobody wins stay on the board.", setOf("yellow-dwarf", "pope-joan-stops", "bouillotte")),
            preset(family, "noddy", "Noddy", "The Elizabethan ancestor of Cribbage: three cards each, no crib, one quick race to thirty-one.",
                2..2, setOf(2), DeckSystemIds.FRENCH_52, setOf("Western Europe"), setOf("Hand Management"), QUICK, "Medium", "Balanced",
                "Peg 31 points first, over as many deals as it takes.",
                "Three cards each and one turned up. Both hands are counted with the turned card, the non-dealer's first. Then play cards in turn, adding them up to 31 at most, and score for what each card makes with the ones before it.",
                "Fifteen 2, twenty-five and thirty-one a point a card, a pair 2, three alike 6, four alike 12, runs of three 2, of four 4 and longer ones a point a card, three or more of a suit a point a card. The last card scores 1, or 2 for exactly 31.", setOf("cribbage", "cribbage-squares", "ninety-nine"))
        )
        "bluffing-social" -> listOf(
            preset(family, "raja-mantri", "Raja, Mantri, Chor, Sipahi", "The Indian classroom classic of King, Minister, Thief and Soldier: the Soldier shows up and has to pick out the Thief.",
                4..6, setOf(4, 5), DeckSystemIds.FRENCH_52, setOf("South Asia"), setOf("Bluffing", "Hidden Roles"), QUICK, "Easy", "Light / Party",
                "Have the most points after ten deals.",
                "Everybody draws a role. The Raja and the Sipahi show theirs. The others say who they are, truthfully or not, and the Sipahi points at the player they take for the Chor.",
                "Raja 1000, Mantri 800, Sipahi 500, Chor nothing; with more players a Rani for 900 and a villager for 300. If the Sipahi is wrong, the Chor gets the Sipahi's points.", setOf("royal-courier", "court-intrigue", "cheat"),
                sides = setOf(SOLO, "1 vs. Many"), roles = true)
        )
        "real-time-reflex" -> listOf(
            preset(family, "irish-snap", "Irish Snap", "Flip and count: when the card matches the number called, every hand comes down, and the last one takes the pile.",
                2..8, setOf(4, 6), DeckSystemIds.FRENCH_52, setOf("Western Europe", "Global"), setOf("Slap/Grab", "Battle / Flip"), QUICK, "Easy", "Light / Party",
                "Don't be the last player who still has cards.",
                "In turn, flip your top card and call the next number: Ace, 2, 3 and so on to King, then Ace again. If card and call agree, everybody slaps the pile.",
                "The last hand down takes the pile, and so does a player who slaps for nothing. The count starts again at Ace. Whoever ends up as the only one with cards loses. In longer matches every loss costs a point.", setOf("egyptian-ratscrew", "slapjack", "snap"),
                live = true, access = setOf("Color-Independent", "One-Handed Friendly", "Small Hand Size"))
        )
        "fishing-capturing" -> listOf(
            preset(family, "cirulla", "Cirulla", "Genoa's livelier Scopa: capture by fifteen as well, let an Ace sweep the table, and knock with a lucky hand.",
                2..4, setOf(2, 4), DeckSystemIds.LATIN_40, setOf("Mediterranean"), setOf("Table Building"), MEDIUM, "Hard", "High Strategy",
                "Reach 51 points first, or win every Coin in one deal.",
                "Take a card of the same value, cards that add up to yours, or cards that make fifteen with it. An Ace takes everything if no other Ace lies there. With three cards of nine at most, or three alike, show your hand before you play for bonus sweeps.",
                "A point for each sweep, most cards, most Coins, the 7 of Coins and the primiera. The Ace, 2 and 3 of Coins score 3 and up to 6 with the cards that follow, and King, Knight and Jack of Coins 5.", setOf("scopa", "escoba", "scopa-d-assi"), sides = setOf(SOLO, PAIRS)),
            preset(family, "diloti", "Diloti", "Greek fishing at its sharpest: declare a total, defend it against raises, and clear the table for a ten-point xeri.",
                2..4, setOf(2, 4), DeckSystemIds.FRENCH_52, setOf("Mediterranean"), setOf("Table Building"), MEDIUM, "Hard", "High Strategy",
                "Reach 61 points first.",
                "Capture equal cards and sums, declare a total you hold the card for, or lay a card down. A court card takes exactly one like it. After declaring you must take your pile before doing anything else, and your opponents may raise it.",
                "Most cards 4, each Ace 1, the 10 of Diamonds 2 and the 2 of Clubs 1. Every xeri, a play that clears the table, is worth 10.", setOf("casino", "tablanette", "pisti"), sides = setOf(SOLO, PAIRS)),
            preset(family, "porrazo", "Porrazo", "Fast Mexican fishing where every hit counts at once: strike the card just played, get struck back, and win outright with the fourth.",
                2..4, setOf(2, 4), DeckSystemIds.FRENCH_52, setOf("Latin America"), setOf("Table Building"), SHORT, "Medium", "Balanced",
                "Reach 61 points first, even in the middle of a deal.",
                "Match a card on the table and take it along with the unbroken run above it. Matching the card just played is a porrazo. An Ace, 2, 3 or 4 laid down as the first, second, third or fourth card on the table scores its own value.",
                "Porrazos, pairs in hand and cleared tables score 4 for Kings, 3 for Queens, 2 for Jacks and 1 for the rest, and three alike count triple. A counter-hit takes the points back and triples them, and the fourth equal card wins the match. The bigger pile scores its lead in cards.", setOf("ronda", "cuarenta-ecuador", "escoba"), sides = setOf(SOLO, PAIRS))
        )
        "poker-vying" -> listOf(
            preset(family, "kitti", "Kitti (Nine-Card Showdown)", "The festival game of Nepal and northern India: split nine cards into three sets and win two of the three showdowns.",
                2..5, setOf(4, 5), DeckSystemIds.FRENCH_52, setOf("South Asia"), setOf("Hand Management", "Betting / Vying"), QUICK, "Easy", "Balanced",
                "Win two of the three sets.",
                "Arrange your nine cards into three sets of three, the best one first. Then everybody shows the first sets, the second and the third, and the best set wins each time.",
                "Three alike beat a suited run, a run, a flush, a pair and high card. Winning two sets scores a point, and winning all three scores two. If nobody wins two, it is a kitti and the next deal is worth a point more. Five points win the match.", setOf("teen-patti", "chinese-poker", "three-card-brag"))
        )
        "trick-taking" -> listOf(
            preset(family, "forty-one", "Forty-One (Syrian Tarneeb)", "Partners bid and score for themselves with Hearts always trumps, but neither can win while the other is below zero.",
                4..4, setOf(4), DeckSystemIds.FRENCH_52, setOf("Middle East"), setOf("Bidding", "Trump Suit"), LONG, "Medium", "High Strategy",
                "Reach 41 points while your partner's score is above zero.",
                "Everybody bids once how many tricks they will win. If the bids add up to less than 11, the cards are thrown in. Follow suit; Hearts are trumps.",
                "Making your bid scores it and failing loses it. Bids of seven or more count double.", setOf("tarneeb", "call-break", "spades"), sides = setOf(PAIRS), access = setOf("No Fast Reflexes")),
            preset(family, "albastini", "Albastini", "Tanzania's coffee-house favourite: a Seven almost as good as the Ace, no duty to follow, and a bet on the trump suit before it is turned.",
                2..6, setOf(4), DeckSystemIds.FRENCH_52, setOf("Africa"), setOf("Trump Suit", "Hand Management"), SHORT, "Medium", "High Strategy",
                "Win most of the 120 card points in a deal, and five game points in all.",
                "Before trumps are turned, the dealer's opponents may show a card. If its suit is turned, it is swapped for the turned card. Play any card you like; the highest trump or the highest card of the suit led wins, and everybody draws again.",
                "Ace 11, Seven 10, King 4, Jack 3, Queen 2. The best total earns a point, or two if a loser stayed under ten points a player.", setOf("briscola", "bisca", "sueca"), sides = setOf(SOLO, PAIRS))
        )
        else -> emptyList()
    }
}
