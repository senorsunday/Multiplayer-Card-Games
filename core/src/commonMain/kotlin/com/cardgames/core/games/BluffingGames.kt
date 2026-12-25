package com.cardgames.core.games

import com.cardgames.core.deck.DeckSystemIds

/** Bluffing, deduction and party games that play their own rules. */
private val burnRule = GameRules.flag("autoBurnFourOfAKind", true, "Auto-Burn 4-of-a-Kind", "All four cards of a rank leave the game as soon as one hand holds them.")
private fun claimRule(default: Int) = GameRules.pick("maxCardsPerClaim", default, listOf(2, 3, 4), "Max Cards Per Claim", "The most cards one play may put face down.")

internal val bluffingGames: Map<String, GameSpec> = mapOf(
    "liars-deck" to GameSpec(packs = { _, n -> if (n > 4) 2 else 1 }, houseRules = listOf(GameRules.lives(3, 1, 3, 5), GameRules.flag("liarWildAces", true, "Aces Wild", "Aces count as the table's target rank.")), drops = setOf("challengePenaltyWholePile", "autoBurnFourOfAKind")) { LiarsDeckGame(it) },
    "court-intrigue" to GameSpec(houseRules = listOf(GameRules.pick("startingTokens", 2, listOf(2, 3, 4), "Starting Tokens", "Tokens each Player begins with."), GameRules.pick("forcedCoupTokens", 10, listOf(7, 10), "Forced Coup", "Holding this many tokens, you must launch a Coup."), GameRules.target(3, 1, 3, 5)), drops = setOf("forcedEliminationTokens")) { CourtIntrigueGame(it) },
    "royal-courier" to GameSpec(houseRules = listOf(GameRules.pick("tokensToWin", 0, listOf(0, 3, 4, 7), "Favours To Win", "Favour tokens that win the Match. 0 sets it by table size."))) { RoyalCourierGame(it) },
    "kemps" to GameSpec(houseRules = listOf(GameRules.target(5, 3, 5, 10), GameRules.pick("stopKempsPenalty", 1, listOf(0, 1, 2), "Wrong Stop Penalty", "Points lost for calling Stop Kemps on a side that holds no four of a kind."))) { KempsGame(it) },
    "old-maid-babanuki" to GameSpec(drops = setOf("autoBurnFourOfAKind"), houseRules = listOf(GameRules.flag("mysteryOddCard", false, "Mystery Odd Card", "Both Jokers are left out and one hidden card is removed instead, so nobody knows which card can't be paired."))) { OldMaidGame(it) },
    "liars-poker-escalation" to GameSpec(houseRules = listOf(GameRules.pick("liarsPokerMaxCards", 5, listOf(4, 5, 6), "Card Limit", "A Player who would hold more cards than this is knocked out.")), drops = setOf("challengePenaltyWholePile", "autoBurnFourOfAKind")) { LiarsPokerGame(it) },
    "bhabhi-thulla" to GameSpec(houseRules = listOf(GameRules.flag("takeNeighbourHand", true, "Take A Neighbour's Hand", "On your lead you may pick up the hand on your left, letting that Player get away.")), drops = setOf("challengePenaltyWholePile", "autoBurnFourOfAKind")) { GetawayGame(it) },
    "quartets" to GameSpec(drops = setOf("autoBurnFourOfAKind"), houseRules = listOf(GameRules.flag("missPassesLeft", false, "Misses Pass Left", "After a wrong guess the next Player in order asks. Off: the Player who was asked takes over."))) { AskCardGame(it, literature = false) },
    "verish-ne-verish" to GameSpec(houseRules = listOf(burnRule, claimRule(4))) { PileBluffGame(it, oneCardTest = true) },
    "authors-literature" to GameSpec(deck = { _, _ -> DeckSystemIds.FRENCH_52 }, houseRules = listOf(GameRules.flag("misplacedClaimVoid", false, "Misplaced Claims Score Nothing", "A side that holds a whole set but names the wrong hands loses it to nobody. Off: the other side scores it."))) { AskCardGame(it, literature = true) },
    "mentiroso" to GameSpec(houseRules = listOf(burnRule, claimRule(3))) { PileBluffGame(it, oneCardTest = false) },
    "pattern-prophet" to GameSpec(packs = { _, _ -> 2 }, houseRules = listOf(GameRules.pick("wrongCardPenalty", 2, listOf(1, 2, 3), "Wrong Card Penalty", "Cards drawn when a play breaks the secret law."))) { PatternProphetGame(it) },
    "gops-goofspiel" to GameSpec(packs = { _, n -> if (n > 3) 2 else 1 }, houseRules = listOf(GameRules.flag("tieRolloverPrize", true, "Ties Carry Over", "A tied prize is added to the next one. Off: nobody wins it.")), drops = setOf("simultaneousBlindBid")) { GopsGame(it) },
    "haggle-sackson" to GameSpec(packs = { _, n -> (n * 10 + 53) / 54 }, houseRules = listOf(GameRules.pick("haggleRounds", 6, listOf(3, 6, 10), "Trading Rounds", "Offers each Player may make before hands are scored.")), drops = setOf("timedNegotiationMinutes")) { HaggleGame(it) },
    "csapd-le-csacsi" to GameSpec(houseRules = listOf(GameRules.flag("fakeSlaps", true, "Fake Lunges", "You may lunge without a finished suit. Anyone fooled takes the mark."))) { PassingRaceGame(it, suitSet = true, word = "DONKEY") },
    "aluette-signals" to GameSpec(houseRules = listOf(GameRules.pick("matchTargetPoints", 5, listOf(3, 5, 10), "Match Target", "Deals a side must win."), GameRules.flag("secretSignalsAllowed", true, "Signals", "Partners may signal their top cards. Rivals sometimes notice."), GameRules.flag("mordienne", true, "Mordienne", "Winning the most tricks by sweeping the last ones in a row counts double."))) { AluetteGame(it) }
)
