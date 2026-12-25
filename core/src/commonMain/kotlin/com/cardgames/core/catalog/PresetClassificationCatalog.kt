package com.cardgames.core.catalog

import com.cardgames.core.catalog.DifficultyLevel.*
import com.cardgames.core.catalog.EstimatedDuration.EXTENDED
import com.cardgames.core.catalog.EstimatedDuration.LONG
import com.cardgames.core.catalog.EstimatedDuration.MEDIUM as DUR_MEDIUM
import com.cardgames.core.catalog.EstimatedDuration.QUICK
import com.cardgames.core.catalog.EstimatedDuration.SHORT
import com.cardgames.core.catalog.SuggestedMinAge.*

data class PresetClassification(
    val difficulty: DifficultyLevel,
    val minAge: SuggestedMinAge,
    val duration: EstimatedDuration
)

/**
 * Curated difficulty, suggested minimum player age, and estimated session duration ratings
 * for all Curated Presets.
 *
 * Age tiers align with Bicycle Cards' published age recommendations (4+, 6+, 8+, 10+, 13+, 18+),
 * and duration estimates reflect a typical complete Match or casual session.
 */
object PresetClassificationCatalog {

    private val entries: Map<String, PresetClassification> = mapOf(
        // ============================================================
        // More games for the families with the fewest presets
        // ============================================================
        "kein-stich" to PresetClassification(EASY, AGE_8, SHORT),
        "rosbiratschka" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "lorum" to PresetClassification(HARD, AGE_10, LONG),
        "poker-squares" to PresetClassification(EASY, AGE_8, QUICK),
        "cribbage-squares" to PresetClassification(MEDIUM, AGE_8, QUICK),
        "commerce" to PresetClassification(EASY, AGE_8, SHORT),
        "my-ship-sails" to PresetClassification(EASY, AGE_4, QUICK),
        "stop-the-bus" to PresetClassification(EASY, AGE_8, SHORT),
        "yellow-dwarf" to PresetClassification(EASY, AGE_6, DUR_MEDIUM),
        "poch" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "noddy" to PresetClassification(MEDIUM, AGE_8, QUICK),
        "raja-mantri" to PresetClassification(EASY, AGE_6, QUICK),
        "irish-snap" to PresetClassification(EASY, AGE_6, QUICK),
        "cirulla" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "diloti" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "porrazo" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "kitti" to PresetClassification(EASY, AGE_13, QUICK),
        "forty-one" to PresetClassification(MEDIUM, AGE_10, LONG),
        "albastini" to PresetClassification(MEDIUM, AGE_8, SHORT),
        // ============================================================
        // 1. TRICK-TAKING (88)
        // ============================================================
        "spades" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "hearts" to PresetClassification(MEDIUM, AGE_13, DUR_MEDIUM),
        "oh-hell" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "briscola" to PresetClassification(EASY, AGE_8, QUICK),
        "euchre" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "whist" to PresetClassification(EASY, AGE_10, SHORT),
        "tressette" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "skat" to PresetClassification(EXPERT, AGE_13, LONG),
        "belote" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "pinochle" to PresetClassification(HARD, AGE_13, LONG),
        "french-tarot" to PresetClassification(EXPERT, AGE_13, LONG),
        "swiss-jass" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "schafkopf" to PresetClassification(EXPERT, AGE_13, LONG),
        "baloot" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "call-break" to PresetClassification(EASY, AGE_10, SHORT),
        "twenty-nine" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "five-hundred" to PresetClassification(HARD, AGE_10, LONG),
        "sheng-ji" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "crown-57" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "schnapsen" to PresetClassification(HARD, AGE_13, SHORT),
        "contract-bridge" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "doppelkopf" to PresetClassification(EXPERT, AGE_13, LONG),
        "klaverjas" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "konigrufen-tarock" to PresetClassification(EXPERT, AGE_13, LONG),
        "preferans" to PresetClassification(EXPERT, AGE_13, LONG),
        "pitch-setback" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "bid-whist" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "ninety-nine-trick" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "kaiser" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "piquet" to PresetClassification(EXPERT, AGE_13, DUR_MEDIUM),
        "bezique" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "tute" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "sueca" to PresetClassification(EASY, AGE_10, SHORT),
        "napoleon-nap" to PresetClassification(MEDIUM, AGE_13, SHORT),
        "sheepshead" to PresetClassification(HARD, AGE_13, LONG),
        "double-deck-pinochle" to PresetClassification(HARD, AGE_13, EXTENDED),
        "tarneeb" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "ulti" to PresetClassification(EXPERT, AGE_13, LONG),
        "sergeant-major-358" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "all-fours" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "marjapussi" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "manille" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "whist-solo" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "hokm" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "mighty" to PresetClassification(EXPERT, AGE_13, LONG),
        "sixty-six" to PresetClassification(HARD, AGE_13, SHORT),
        "ecarte" to PresetClassification(MEDIUM, AGE_13, QUICK),
        "ombre" to PresetClassification(EXPERT, AGE_13, LONG),
        "german-whist" to PresetClassification(EASY, AGE_8, QUICK),
        "bisca" to PresetClassification(EASY, AGE_8, QUICK),
        "coinche" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "tysiac-1000" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "teen-do-paanch" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "mendikot" to PresetClassification(EASY, AGE_8, SHORT),
        "omi-sri-lanka" to PresetClassification(EASY, AGE_8, SHORT),
        "judgement-kachuful" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "klawerjas-sa" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "belote-algerian" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "thunee" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "konkian-ghana-spar" to PresetClassification(EASY, AGE_8, QUICK),
        "estimation-egypt" to PresetClassification(HARD, AGE_13, LONG),
        "kout-bo-6" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "shelem-persian" to PresetClassification(HARD, AGE_13, LONG),
        "batak-turkish" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "leekha-levant" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "cacho-brisca-puerto-rico" to PresetClassification(EASY, AGE_8, QUICK),
        "tute-cabrero" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "booray-bourre" to PresetClassification(MEDIUM, AGE_18, SHORT),
        "forty-five" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "spoil-five" to PresetClassification(HARD, AGE_13, SHORT),
        "cinch-double-pedro" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "california-jack" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "shasta-sam" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "pepper-bid-euchre" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "spades-with-jokers" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "peep-nap" to PresetClassification(MEDIUM, AGE_18, SHORT),
        "sir-garnet" to PresetClassification(MEDIUM, AGE_18, SHORT),
        "linger-longer" to PresetClassification(EASY, AGE_8, QUICK),
        "rolling-stone" to PresetClassification(EASY, AGE_8, QUICK),
        // Batch 9 Pagat & Variant Trick-Taking
        "knockout-whist" to PresetClassification(EASY, AGE_8, SHORT),
        "toepen" to PresetClassification(MEDIUM, AGE_13, QUICK),
        "buck-euchre" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "calypso" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "cucumber-agurk" to PresetClassification(EASY, AGE_8, SHORT),
        "reverse-hearts" to PresetClassification(MEDIUM, AGE_13, DUR_MEDIUM),
        // Batch 10 Sid Sackson Classics (Issues #8 & #9)
        "polish-bezique" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "rubicon-bezique" to PresetClassification(EXPERT, AGE_13, LONG),
        "mate-capellen" to PresetClassification(HARD, AGE_10, QUICK),

        // ============================================================
        // 2. POKER & VYING (38)
        // ============================================================
        "texas-holdem" to PresetClassification(MEDIUM, AGE_18, LONG),
        "omaha" to PresetClassification(HARD, AGE_18, LONG),
        "five-card-draw" to PresetClassification(EASY, AGE_18, DUR_MEDIUM),
        "seven-card-stud" to PresetClassification(HARD, AGE_18, LONG),
        "short-deck-6-plus" to PresetClassification(HARD, AGE_18, DUR_MEDIUM),
        "teen-patti" to PresetClassification(EASY, AGE_18, SHORT),
        "badugi" to PresetClassification(HARD, AGE_18, DUR_MEDIUM),
        "truco" to PresetClassification(HARD, AGE_13, SHORT),
        "blackjack" to PresetClassification(EASY, AGE_18, SHORT),
        "oicho-kabu" to PresetClassification(EASY, AGE_18, QUICK),
        "mus" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "chinese-poker" to PresetClassification(EXPERT, AGE_18, DUR_MEDIUM),
        "crazy-pineapple" to PresetClassification(MEDIUM, AGE_18, DUR_MEDIUM),
        "razz" to PresetClassification(HARD, AGE_18, LONG),
        "baccarat-punto-banco" to PresetClassification(EASY, AGE_18, QUICK),
        "schwimmen-blitz" to PresetClassification(EASY, AGE_10, SHORT),
        "plo5-courchevel" to PresetClassification(EXPERT, AGE_18, LONG),
        "deuce-to-seven-triple-draw" to PresetClassification(EXPERT, AGE_18, LONG),
        "five-card-stud" to PresetClassification(MEDIUM, AGE_18, DUR_MEDIUM),
        "seka-three-card" to PresetClassification(EASY, AGE_18, SHORT),
        "red-dog-acey-deucey" to PresetClassification(EASY, AGE_18, QUICK),
        "omaha-hi-lo" to PresetClassification(EXPERT, AGE_18, LONG),
        "three-card-brag" to PresetClassification(EASY, AGE_18, SHORT),
        "guts-poker" to PresetClassification(EASY, AGE_18, QUICK),
        "seven-card-stud-hi-lo" to PresetClassification(EXPERT, AGE_18, LONG),
        "island-stud" to PresetClassification(EASY, AGE_18, QUICK),
        "in-between-yablon" to PresetClassification(EASY, AGE_18, QUICK),
        "bouillotte" to PresetClassification(MEDIUM, AGE_18, SHORT),
        "andar-bahar" to PresetClassification(EASY, AGE_18, QUICK),
        "manila-holdem" to PresetClassification(HARD, AGE_18, DUR_MEDIUM),
        "cincinnati-liz" to PresetClassification(MEDIUM, AGE_18, DUR_MEDIUM),
        "anaconda-poker" to PresetClassification(HARD, AGE_18, LONG),
        "bull-poker" to PresetClassification(HARD, AGE_18, DUR_MEDIUM),
        // Batch 9 Pagat Poker Variants
        "sviten-special" to PresetClassification(EXPERT, AGE_18, LONG),
        "follow-the-queen" to PresetClassification(MEDIUM, AGE_18, DUR_MEDIUM),
        "baseball-poker" to PresetClassification(MEDIUM, AGE_18, DUR_MEDIUM),
        "iron-cross-poker" to PresetClassification(MEDIUM, AGE_18, DUR_MEDIUM),
        // Batch 10 Sid Sackson Classics (Issue #9)
        "le-truc" to PresetClassification(MEDIUM, AGE_13, SHORT),

        // ============================================================
        // 3. SHEDDING & CLIMBING (36)
        // ============================================================
        "crazy-eights" to PresetClassification(EASY, AGE_4, SHORT),
        "color-shift" to PresetClassification(EASY, AGE_6, SHORT),
        "big-two" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "president" to PresetClassification(EASY, AGE_8, SHORT),
        "tien-len" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "dou-dizhu" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "durak" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "four-seasons-climbing" to PresetClassification(HARD, AGE_13, LONG),
        "palace-castle" to PresetClassification(EASY, AGE_8, SHORT),
        "yaniv" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "switch-last-card" to PresetClassification(EASY, AGE_6, SHORT),
        "mau-mau" to PresetClassification(EASY, AGE_6, SHORT),
        "mao" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "guan-dan" to PresetClassification(EXPERT, AGE_13, LONG),
        "west-african-shapes" to PresetClassification(EASY, AGE_6, SHORT),
        "kenyan-kadi" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "skitgubbe" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "capsa-banting" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "zheng-shangyou" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "agonia-greek" to PresetClassification(EASY, AGE_8, SHORT),
        "pusoy-dos" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "daifugo-tycoon" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "ocho-loco" to PresetClassification(EASY, AGE_6, SHORT),
        "macau-polish" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "scum-warlords" to PresetClassification(EASY, AGE_8, SHORT),
        "dhumbal-jhyap" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "matatu-uganda" to PresetClassification(EASY, AGE_8, SHORT),
        "inter-cameroon" to PresetClassification(EASY, AGE_8, SHORT),
        "tuta-moroccan" to PresetClassification(EASY, AGE_6, QUICK),
        "chahar-barg-persian" to PresetClassification(EASY, AGE_8, SHORT),
        "go-boom" to PresetClassification(EASY, AGE_6, QUICK),
        "page-one" to PresetClassification(EASY, AGE_6, QUICK),
        "hollywood-eights" to PresetClassification(MEDIUM, AGE_8, DUR_MEDIUM),
        // Batch 9 Pagat Shedding
        "swoop" to PresetClassification(EASY, AGE_8, SHORT),
        "one-card-korean" to PresetClassification(EASY, AGE_6, QUICK),
        // Batch 10 Sid Sackson Classics (Issue #8)
        "sampen" to PresetClassification(EASY, AGE_4, QUICK),

        // ============================================================
        // 4. RUMMY & MELDING (37)
        // ============================================================
        "gin-rummy" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "classic-rummy-500" to PresetClassification(MEDIUM, AGE_8, DUR_MEDIUM),
        "tonk" to PresetClassification(EASY, AGE_8, QUICK),
        "canasta" to PresetClassification(HARD, AGE_10, LONG),
        "indian-rummy" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "contract-rummy" to PresetClassification(MEDIUM, AGE_10, LONG),
        "mahjong-card-rummy" to PresetClassification(EXPERT, AGE_13, LONG),
        "chinchon" to PresetClassification(MEDIUM, AGE_8, DUR_MEDIUM),
        "buraco" to PresetClassification(HARD, AGE_10, LONG),
        "kalooki" to PresetClassification(HARD, AGE_10, LONG),
        "five-star-rummy" to PresetClassification(MEDIUM, AGE_8, LONG),
        "michigan-rummy" to PresetClassification(EASY, AGE_10, DUR_MEDIUM),
        "scala-40" to PresetClassification(HARD, AGE_10, LONG),
        "hand-and-foot" to PresetClassification(HARD, AGE_13, EXTENDED),
        "continental-rummy" to PresetClassification(MEDIUM, AGE_10, LONG),
        "conquian" to PresetClassification(HARD, AGE_10, SHORT),
        "samba-canasta" to PresetClassification(HARD, AGE_13, EXTENDED),
        "oklahoma-gin" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "machiavelli-rummy" to PresetClassification(HARD, AGE_10, LONG),
        "hollywood-gin" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "remigio-spanish" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "bolivia-canasta" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "marriage-nepali" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "hand-rummy-levant" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "tranca-brazil" to PresetClassification(HARD, AGE_10, LONG),
        "pife-cacheta" to PresetClassification(EASY, AGE_8, SHORT),
        "arlington-rummy" to PresetClassification(HARD, AGE_10, LONG),
        "knock-rummy" to PresetClassification(EASY, AGE_8, SHORT),
        "queen-city-rum" to PresetClassification(MEDIUM, AGE_8, SHORT),
        // Batch 9 Pagat Rummy
        "tong-its" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "three-thirteen" to PresetClassification(EASY, AGE_8, LONG),
        "seven-bridge" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "hoola-korean" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "biriba-greek" to PresetClassification(HARD, AGE_10, LONG),
        // Batch 10 Sid Sackson Classics (Issues #8 & #9)
        "khanhoo" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "kowah" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "zetema" to PresetClassification(HARD, AGE_13, LONG),

        // ============================================================
        // 5. FISHING & CAPTURING (23)
        // ============================================================
        "hanafuda-koi-koi" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "scopa" to PresetClassification(EASY, AGE_8, QUICK),
        "go-stop-hwatu" to PresetClassification(HARD, AGE_10, SHORT),
        "scopone" to PresetClassification(HARD, AGE_10, SHORT),
        "casino" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "basra" to PresetClassification(EASY, AGE_8, SHORT),
        "escoba" to PresetClassification(EASY, AGE_8, SHORT),
        "sakura-hanafuda" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "royal-casino" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "pasur" to PresetClassification(EASY, AGE_8, SHORT),
        "ronda" to PresetClassification(EASY, AGE_8, QUICK),
        "pisti" to PresetClassification(EASY, AGE_6, QUICK),
        "scopa-d-assi" to PresetClassification(EASY, AGE_8, QUICK),
        "tablanette" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "cassino-build" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "zwickern" to PresetClassification(EASY, AGE_8, SHORT),
        "chkobba-tunisian" to PresetClassification(EASY, AGE_8, QUICK),
        "sweep-seep" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "casino-south-africa" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "cuarenta-ecuador" to PresetClassification(MEDIUM, AGE_10, SHORT),
        // Batch 10 Sid Sackson Classics (Issue #8)
        "totit" to PresetClassification(EASY, AGE_6, SHORT),
        // Batch 11 Low-Count Tag Boosters
        "elewenjewe" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "casita-robada" to PresetClassification(EASY, AGE_4, QUICK),

        // ============================================================
        // 6. REAL-TIME & REFLEX (18)
        // ============================================================
        "egyptian-ratscrew" to PresetClassification(EASY, AGE_6, SHORT),
        "speed" to PresetClassification(EASY, AGE_6, QUICK),
        "nertz" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "spoons" to PresetClassification(EASY, AGE_6, QUICK),
        "commodity-pit" to PresetClassification(EASY, AGE_8, SHORT),
        "snap" to PresetClassification(EASY, AGE_4, QUICK),
        "lightning-deck-race" to PresetClassification(MEDIUM, AGE_8, QUICK),
        "slapjack" to PresetClassification(EASY, AGE_4, QUICK),
        "california-speed" to PresetClassification(EASY, AGE_6, QUICK),
        "four-of-a-kind-dash" to PresetClassification(EASY, AGE_6, QUICK),
        "spit" to PresetClassification(EASY, AGE_6, QUICK),
        "pig-race" to PresetClassification(EASY, AGE_4, QUICK),
        "racing-demon" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "beggar-my-neighbor" to PresetClassification(EASY, AGE_4, QUICK),
        "war-battle" to PresetClassification(EASY, AGE_4, QUICK),
        // Batch 9 Pagat / wikiHow Real-Time
        "spy-swap-quartets" to PresetClassification(EASY, AGE_6, QUICK),
        // Batch 11 Low-Count Tag Boosters
        "rang-milanti" to PresetClassification(EASY, AGE_4, QUICK),
        "money-floos" to PresetClassification(EASY, AGE_4, QUICK),

        // ============================================================
        // 7. BLUFFING, DEDUCTION & SOCIAL (18)
        // ============================================================
        "cheat" to PresetClassification(EASY, AGE_6, SHORT),
        "liars-deck" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "court-intrigue" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "royal-courier" to PresetClassification(EASY, AGE_8, QUICK),
        "kemps" to PresetClassification(EASY, AGE_8, QUICK),
        "old-maid-babanuki" to PresetClassification(EASY, AGE_4, QUICK),
        "liars-poker-escalation" to PresetClassification(MEDIUM, AGE_13, QUICK),
        "bhabhi-thulla" to PresetClassification(EASY, AGE_8, SHORT),
        "go-fish" to PresetClassification(EASY, AGE_4, QUICK),
        "quartets" to PresetClassification(EASY, AGE_6, SHORT),
        "verish-ne-verish" to PresetClassification(EASY, AGE_6, SHORT),
        "authors-literature" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "mentiroso" to PresetClassification(EASY, AGE_6, SHORT),
        "pattern-prophet" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        // Batch 9 Pagat Pure-Strategy Bluff
        "gops-goofspiel" to PresetClassification(EASY, AGE_8, QUICK),
        // Batch 10 Sid Sackson Classics (Issue #9)
        "haggle-sackson" to PresetClassification(MEDIUM, AGE_10, LONG),
        // Batch 11 Low-Count Tag Boosters
        "csapd-le-csacsi" to PresetClassification(EASY, AGE_4, QUICK),
        "aluette-signals" to PresetClassification(EXPERT, AGE_13, EXTENDED),

        // ============================================================
        // 8. MEMORY, GRID & EXCHANGE (14)
        // ============================================================
        "golf-grid" to PresetClassification(EASY, AGE_8, SHORT),
        "cabo-cambio" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "thirty-one" to PresetClassification(EASY, AGE_8, SHORT),
        "cuckoo" to PresetClassification(EASY, AGE_6, QUICK),
        "concentration-pairs" to PresetClassification(EASY, AGE_4, QUICK),
        "trash-garbage" to PresetClassification(EASY, AGE_4, SHORT),
        "six-card-golf" to PresetClassification(EASY, AGE_8, SHORT),
        "four-card-peek-swap" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "nine-card-golf" to PresetClassification(MEDIUM, AGE_8, DUR_MEDIUM),
        "knock-thirty-one" to PresetClassification(EASY, AGE_8, SHORT),
        // Batch 9 Pagat Commerce / Exchange
        "whisky-poker" to PresetClassification(EASY, AGE_10, SHORT),
        // Batch 11 Low-Count Tag Boosters
        "fifty-one-commerce" to PresetClassification(EASY, AGE_6, QUICK),
        "screw-your-neighbor" to PresetClassification(EASY, AGE_4, QUICK),
        "dam-cameroon" to PresetClassification(EASY, AGE_8, SHORT),

        // ============================================================
        // 9. LAYOUT, CONNECTING & ADDING (15)
        // ============================================================
        "cribbage" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "sevens" to PresetClassification(EASY, AGE_6, SHORT),
        "ninety-nine" to PresetClassification(EASY, AGE_8, SHORT),
        "kings-in-the-corner" to PresetClassification(EASY, AGE_8, SHORT),
        "spite-and-malice" to PresetClassification(MEDIUM, AGE_8, DUR_MEDIUM),
        "pope-joan-stops" to PresetClassification(EASY, AGE_10, DUR_MEDIUM),
        "russian-bank-crapette" to PresetClassification(HARD, AGE_10, DUR_MEDIUM),
        "fan-tan-parliament" to PresetClassification(EASY, AGE_8, SHORT),
        "clockwork-race" to PresetClassification(EASY, AGE_6, QUICK),
        "cribbage-three-hand" to PresetClassification(MEDIUM, AGE_10, DUR_MEDIUM),
        "satte-pe-satta" to PresetClassification(EASY, AGE_6, SHORT),
        "play-or-pay" to PresetClassification(EASY, AGE_6, QUICK),
        "snip-snap-snorem" to PresetClassification(EASY, AGE_6, QUICK),
        // Batch 11 Low-Count Tag Boosters
        "pishe-pasha" to PresetClassification(EASY, AGE_8, SHORT),
        "cinquillo-spanish" to PresetClassification(EASY, AGE_6, SHORT),

        // ============================================================
        // 10. COMPENDIUM / MULTI-CONTRACT (13)
        // ============================================================
        "barbu" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "king" to PresetClassification(HARD, AGE_13, EXTENDED),
        "trix" to PresetClassification(HARD, AGE_13, LONG),
        "coiffeur-jass" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "herzeln" to PresetClassification(HARD, AGE_13, LONG),
        "loba-carioca" to PresetClassification(MEDIUM, AGE_10, LONG),
        "telefunken" to PresetClassification(HARD, AGE_10, EXTENDED),
        "king-rifki-turkish" to PresetClassification(HARD, AGE_13, EXTENDED),
        "custom-medley" to PresetClassification(MEDIUM, AGE_10, LONG),
        // Batch 11 Low-Count Tag Boosters
        "lora-balkan" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "rentz-romanian" to PresetClassification(EXPERT, AGE_13, EXTENDED),
        "canadian-salad" to PresetClassification(MEDIUM, AGE_10, EXTENDED),
        "bismarck-swedish" to PresetClassification(EXPERT, AGE_13, EXTENDED),

        // ============================================================
        // BATCH 12: KALABRIAS & UKRAINIAN TRADITIONAL CLASSICS (10)
        // ============================================================
        "kalabrias" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "deberts-kharkiv" to PresetClassification(HARD, AGE_13, DUR_MEDIUM),
        "bura-thirty-one" to PresetClassification(MEDIUM, AGE_10, QUICK),
        "kozel-ukrainian" to PresetClassification(MEDIUM, AGE_10, SHORT),
        "tysiacha-lviv" to PresetClassification(HARD, AGE_13, LONG),
        "perevodnoy-durak-kyiv" to PresetClassification(MEDIUM, AGE_8, SHORT),
        "sto-odyn-bridge" to PresetClassification(EASY, AGE_8, SHORT),
        "devyatka-ukrainian-nine" to PresetClassification(EASY, AGE_6, SHORT),
        "ochko-twenty-one" to PresetClassification(EASY, AGE_13, QUICK),
        "pianytsia-ukrainian" to PresetClassification(EASY, AGE_4, QUICK)
    )

    fun registeredPresetIds(): Set<String> = entries.keys

    fun forPreset(preset: PresetMetadata): PresetClassification {
        entries[preset.id]?.let { return it }
        // Deterministic fallback for any dynamically registered user/plugin family preset
        val complexity = preset.tags[CatalogFacets.COMPLEXITY]?.firstOrNull()
        val difficulty = when (complexity) {
            "Easy" -> EASY
            "Complex" -> HARD
            else -> MEDIUM
        }
        val minAge = when {
            preset.familyId == "poker-vying" -> AGE_18
            difficulty == EASY -> AGE_8
            difficulty == HARD || difficulty == EXPERT -> AGE_13
            else -> AGE_10
        }
        val duration = when (difficulty) {
            EASY -> SHORT
            MEDIUM -> DUR_MEDIUM
            HARD -> LONG
            EXPERT -> LONG
        }
        return PresetClassification(difficulty, minAge, duration)
    }
}
