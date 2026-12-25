package com.cardgames.core.games

import com.cardgames.core.model.HouseRuleSpec
import com.cardgames.core.model.Ruleset

/**
 * House rules about the Match as a whole, which work the same in every game that adds its Deals up.
 *
 * The games know nothing about them: [com.cardgames.core.engine.TableMatchController] applies them between a
 * finished Deal and the scoreboard. A game that settles its Match by itself (lives, a fixed set of contracts,
 * a knockout score) is left out, because the two would disagree about who has won.
 */
object MatchRules {
    const val DEAL_LIMIT = "dealLimit"
    const val GOLDEN_DEAL = "goldenDeal"
    const val CATCH_UP = "catchUp"
    const val MERCY = "mercyRule"

    private val limit = GameRules.pick(DEAL_LIMIT, 0, listOf(0, 4, 8, 12, 20), "Deal Limit", "The Match ends after this many Deals at the latest, and the leader wins. A tie for first place plays another Deal.")
    private val golden = GameRules.pick(GOLDEN_DEAL, 0, listOf(0, 3, 5), "Golden Deal", "Every third or fifth Deal counts double.")
    private val catchUp = GameRules.flag(CATCH_UP, false, "Catch-Up Bonus", "Whoever is last when a Deal starts scores half as much again, or takes only half the penalty points.")
    private val mercy = GameRules.pick(MERCY, 0, listOf(0, 50, 75), "Mercy Rule", "The Match also ends when the leader is this far ahead of everyone else, as a percentage of the match target.")

    /** Raced to a high total, so half a Deal's points is a fair handicap. */
    private val longRaces = setOf(
        "agonia-greek", "baloot", "basra", "belote", "belote-algerian", "bezique", "biriba-greek", "bolivia-canasta", "buraco",
        "canasta", "cinch-double-pedro", "cirulla", "classic-rummy-500", "clockwork-race", "coinche", "color-shift",
        "commodity-pit", "crazy-eights", "crown-57", "deberts-kharkiv", "diloti", "four-seasons-climbing", "go-boom",
        "go-stop-hwatu", "hearts", "indian-rummy", "kaiser", "kalabrias", "khanhoo", "kings-in-the-corner", "klawerjas-sa",
        "lightning-deck-race", "manille", "matatu-uganda", "mau-mau", "nertz", "ninety-nine-trick", "ocho-loco", "pasur",
        "pepper-bid-euchre", "pishe-pasha", "pisti", "polish-bezique", "racing-demon", "reverse-hearts", "samba-canasta",
        "satte-pe-satta", "seven-bridge", "sevens", "shelem-persian", "spades", "spades-with-jokers", "swiss-jass", "swoop",
        "tablanette", "tarneeb", "tranca-brazil", "west-african-shapes", "zetema", "zheng-shangyou", "zwickern"
    )

    /** Raced to a low total, where a Deal is worth a point or two and can't be halved. */
    private val shortRaces = setOf(
        "albastini", "aluette-signals", "bisca", "briscola", "buck-euchre", "cacho-brisca-puerto-rico", "casino",
        "casino-south-africa", "casita-robada", "chahar-barg-persian", "chkobba-tunisian", "conquian", "court-intrigue",
        "daifugo-tycoon", "dam-cameroon", "escoba", "euchre", "fifty-one-commerce", "hokm", "kemps", "kenyan-kadi", "kitti",
        "konkian-ghana-spar", "kozel-ukrainian", "macau-polish", "mao", "mendikot", "my-ship-sails", "omi-sri-lanka",
        "one-card-korean", "page-one", "president", "royal-casino", "royal-courier", "sampen", "schnapsen", "scopa",
        "scopa-d-assi", "scopone", "scum-warlords", "sixty-six", "sueca", "switch-last-card", "thunee", "tien-len",
        "tressette", "tuta-moroccan", "tute", "tute-cabrero", "whisky-poker", "whist"
    )

    /** Decided during a Deal or by the bidder, so the points themselves must stay as the game counts them. */
    private val ownCount = setOf(
        "all-fours", "bid-whist", "california-jack", "cassino-build", "cuarenta-ecuador", "dhumbal-jhyap", "double-deck-pinochle",
        "ecarte", "five-hundred", "forty-five", "gin-rummy", "knock-rummy", "kout-bo-6", "le-truc", "marjapussi", "mus",
        "noddy", "oklahoma-gin", "pinochle", "pitch-setback", "porrazo", "ronda", "shasta-sam", "truco", "tysiac-1000",
        "tysiacha-lviv", "yaniv"
    )

    /** Played for as long as the Players like, in points that can be shared out more finely. */
    private val openPoints = setOf(
        "big-two", "calypso", "capsa-banting", "chinese-poker", "cinquillo-spanish", "devyatka-ukrainian-nine", "dou-dizhu",
        "fan-tan-parliament", "german-whist", "gops-goofspiel", "haggle-sackson", "kowah", "mahjong-card-rummy",
        "marriage-nepali", "michigan-rummy", "pattern-prophet", "pope-joan-stops", "pusoy-dos", "rubicon-bezique",
        "russian-bank-crapette"
    )

    /** Played for as long as the Players like, for single wins, or for stakes that one side pays the other. */
    private val openWins = setOf(
        "authors-literature", "bhabhi-thulla", "booray-bourre", "bura-thirty-one", "concentration-pairs", "doppelkopf", "durak",
        "french-tarot", "hoola-korean", "konigrufen-tarock", "linger-longer", "machiavelli-rummy", "mentiroso", "mighty",
        "napoleon-nap", "old-maid-babanuki", "ombre", "palace-castle", "peep-nap", "perevodnoy-durak-kyiv", "play-or-pay",
        "quartets", "rolling-stone", "schafkopf", "sergeant-major-358", "sheepshead", "sir-garnet", "skat", "skitgubbe",
        "snip-snap-snorem", "teen-do-paanch", "tong-its", "tonk", "ulti", "verish-ne-verish", "whist-solo"
    )

    /** Races to stay under a total: nobody gets far enough ahead of the runner-up for the mercy rule to matter. */
    private val penaltyRaces = setOf(
        "agonia-greek", "dhumbal-jhyap", "hearts", "indian-rummy", "kozel-ukrainian", "mau-mau", "satte-pe-satta", "sevens",
        "swoop", "tute-cabrero", "west-african-shapes", "yaniv"
    )

    /** The Match rules offered for [presetId], after the game's own. */
    fun specsFor(presetId: String): List<HouseRuleSpec> = when (presetId) {
        in longRaces -> listOf(limit, golden, catchUp, mercy)
        in shortRaces -> listOf(limit, golden, mercy)
        in ownCount -> listOf(limit, mercy)
        in openPoints -> listOf(limit, golden, catchUp)
        in openWins -> listOf(limit, golden)
        in BuiltRules.specs -> listOf(limit, golden, mercy)
        else -> emptyList()
    }.let { specs -> if (presetId in penaltyRaces) specs - mercy else specs }

    val presetIds: Set<String> get() = longRaces + shortRaces + ownCount + openPoints + openWins

    /** Whether [presetId] is a race to stay under a total, where lighter penalties make the Match longer. */
    fun isPenaltyRace(presetId: String): Boolean = presetId in penaltyRaces

    /** Whether Deal [dealNumber] counts double. */
    fun isGolden(rules: Ruleset, dealNumber: Int): Boolean = rules.intRule(GOLDEN_DEAL, 0).let { it > 0 && dealNumber % it == 0 }

    /** Seats in last place in [totals]; none while everyone is level. */
    fun trailing(totals: List<Int>, lowerWins: Boolean): Set<Int> {
        val last = if (lowerWins) totals.max() else totals.min()
        return if (totals.all { it == last }) emptySet() else totals.indices.filter { totals[it] == last }.toSet()
    }

    /** What a Deal worth [points] adds to [totals] under these [rules]. */
    fun settle(rules: Ruleset, dealNumber: Int, totals: List<Int>, points: List<Int>, lowerWins: Boolean): List<Int> {
        val times = if (isGolden(rules, dealNumber)) 2 else 1
        val behind = if (rules.boolRule(CATCH_UP, false)) trailing(totals, lowerWins) else emptySet()
        return points.mapIndexed { x, p ->
            val d = p * times
            if (x !in behind || d <= 0) d else if (lowerWins) (d + 1) / 2 else d + (d + 1) / 2
        }
    }

    /** How a Match ended early: at the Deal limit, or by [byMercy]. */
    class Ending(val winner: Int, val byMercy: Boolean)

    /** Whether the Match is over after Deal [dealNumber]; [sides] are the partnerships, or null when everyone plays alone. */
    fun ending(rules: Ruleset, dealNumber: Int, totals: List<Int>, lowerWins: Boolean, target: Int?, sides: List<List<Int>>?): Ending? {
        val ranked = (sides?.map { it.first() } ?: totals.indices.toList()).sortedByDescending { if (lowerWins) -totals[it] else totals[it] }
        if (ranked.size < 2) return null
        val lead = kotlin.math.abs(totals[ranked[0]] - totals[ranked[1]])
        val share = rules.intRule(MERCY, 0)
        if (share > 0 && target != null && lead * 100L >= target.toLong() * share) return Ending(ranked[0], true)
        val most = rules.intRule(DEAL_LIMIT, 0)
        return if (most in 1..dealNumber && lead > 0) Ending(ranked[0], false) else null
    }
}
