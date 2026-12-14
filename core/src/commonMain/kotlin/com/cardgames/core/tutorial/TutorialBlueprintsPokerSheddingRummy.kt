package com.cardgames.core.tutorial

internal fun pokerSheddingRummyTutorialBlueprints(): Map<String, PresetTutorialBlueprint> = mapOf(
    // --- Poker & Vying (21) ---
    "texas-holdem" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–10 players with Play-Chips. Two seats left of the Dealer Button post Small Blind and Big Blind; everyone gets 2 private hole cards.",
        turnExample = "You hold A♠ K♠. Bet Pre-Flop, see 3 community Flop cards (Q♠ 7♠ 2♦), then bet across Turn (4th card) and River (5th card).",
        signatureRuleTitle = "Any 5 of 7 Cards + All-In Side Pots",
        signatureRuleDetail = "Build your strongest 5-card Poker hand using 2, 1, or 0 of your hole cards combined with the 5 shared community cards. Folded hands stay permanently hidden!",
        signatureExample = "Board is 9♠ 9♥ 9♦ K♣ 2♣; your K♠ 4♦ makes a Full House (Nines full of Kings) using 1 hole card + 4 board cards!",
        scoringExample = "Royal Flush > Straight Flush > 4-of-a-Kind > Full House > Flush > Straight > Trips > 2 Pair > 1 Pair > High Card. Winner claims the pot (split evenly on exact ties).",
        strategyTip = "Position is power—acting last on the Button lets you see everyone else's checks and bets before risking Play-Chips.",
        commonMistakes = listOf("Calling big bets with weak low pairs when facing a coordinated flush/straight board.", "Forgetting that folded hands NEVER have to be shown.")
    ),
    "omaha" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 4 private hole cards to each of 2–9 players, using Pot-Limit betting across Pre-Flop, Flop (3), Turn (1), and River (1).",
        turnExample = "You hold A♥ K♥ Q♣ J♦ on a 10♥ 8♥ 2♥ board—you MUST use 2 hearts from your hand (A♥ K♥) + 3 board cards for the Nut Flush!",
        signatureRuleTitle = "The Golden Rule: EXACTLY 2 Hole + 3 Board Cards",
        signatureRuleDetail = "Unlike Hold'em, you can NEVER play 1 hole card or 4 hole cards—you MUST combine EXACTLY TWO of your 4 hole cards with EXACTLY THREE of the 5 community cards!",
        signatureExample = "If the board shows 4 Spades (K♠ 9♠ 7♠ 3♠ 2♣) and you hold ONLY A♠ (plus three off-suit cards), you do NOT have a Flush!",
        scoringExample = "Highest exact 2+3 hand wins (or splits 50/50 with the lowest 8-or-better 2+3 Low in Omaha Hi-Lo!).",
        strategyTip = "Wait for hands where all 4 cards work together (double-suited rundowns like J♠ 10♠ 9♥ 8♥)—naked top pair rarely holds up in Omaha.",
        commonMistakes = listOf("Thinking a single Ace of Spades makes a Flush on a 4-Spade board—you need TWO Spades in hand!", "Overplaying an unimproved pair of Aces post-flop.")
    ),
    "five-card-draw" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 private cards each to 2–6 players (zero community cards!). Post antes or blinds before Betting Round 1.",
        turnExample = "You hold K♠ K♦ 8♣ 5♥ 2♦. Call Round 1, discard 3 cards (8♣ 5♥ 2♦) to draw 3 fresh replacements, then bet in Round 2 before Showdown!",
        signatureRuleTitle = "Single Replacement Draw & 'Standing Pat'",
        signatureRuleDetail = "Every surviving player gets ONE draw phase (typically discarding 0–3 cards, or up to 4 with an Ace). Taking 0 cards ('Standing Pat') signals a finished Straight, Flush, or Full House—or a bold bluff!",
        signatureExample = "Opponent stands pat (0 cards drawn) while you drew 1 card and hit a Full House—value-bet strongly!",
        scoringExample = "Standard 5-card Poker hierarchy (plus Five-of-a-Kind when Deuces/Jokers Wild House Rules are enabled).",
        strategyTip = "Watch how many cards opponents draw: 3 cards usually means One Pair, 1 card means Two Pair or a 4-card Flush/Straight draw!",
        commonMistakes = listOf("Chasing an inside ('gutshot') straight draw against heavy Round 1 betting.", "Forgetting to check whether Wild Cards are toggled on.")
    ),
    "seven-card-stud" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Everyone antes, then receives 2 private down cards + 1 visible face-up 'door card'. Lowest door card pays the Bring-In.",
        turnExample = "You receive 4 more streets (3 face-up, 1 final 7th-Street down card) with betting after every card. Highest visible board leads each betting street!",
        signatureRuleTitle = "Exposed Up-Cards & Dead-Card Tracking",
        signatureRuleDetail = "With ZERO shared board cards, up to 4 of every player's 7 cards sit face-up on the table—letting attentive players deduce exact outs and hidden pairs!",
        signatureExample = "You hold a Flush draw in Hearts, but three opponents already folded 5 visible Hearts on 3rd Street—your draw is nearly dead, so fold early!",
        scoringExample = "Best 5-card Poker hand out of your 7 personal cards wins the pot.",
        strategyTip = "Start with 'live' cards—a concealed pair of Queens whose remaining two Queens haven't been seen in anyone's up-cards is gold.",
        commonMistakes = listOf("Ignoring folded players' visible up-cards when counting your outs.", "Chasing low pairs into a table full of visible Aces and Kings.")
    ),
    "short-deck-6-plus" to PresetTutorialBlueprint(
        setupDetail = "36-card Stripped pack (6–A; all 2s–5s removed!) for 2–9 players. Everyone posts an Ante (Dealer posts double Button Ante) and gets 2 hole cards.",
        turnExample = "Play flows identically to Texas Hold'em across Pre-Flop, Flop (3), Turn (1), and River (1)—but big hands collide on almost every board!",
        signatureRuleTitle = "Flush Beats Full House + A-6-7-8-9 Straight",
        signatureRuleDetail = "Because 16 low cards are missing, hitting a Flush is harder than hitting a Full House—so FLUSH > FULL HOUSE! And Aces wrap low to form the lowest straight: A-6-7-8-9.",
        signatureExample = "Your A♠ 9♠ hits a Spade Flush on a paired 8-8-Q board—and CRUSHES your opponent's Q-Q-8-8-8 Full House!",
        scoringExample = "Royal Flush > Straight Flush > 4-of-a-Kind > Flush > Full House > Straight > Trips > 2 Pair > 1 Pair > High Card.",
        strategyTip = "Suited connectors like J♠ 10♠ skyrocket in value in Short-Deck because flushes outrank full houses and straights connect everywhere!",
        commonMistakes = listOf("Forgetting that a Flush beats a Full House!", "Missing that A-6-7-8-9 is a legal straight.")
    ),
    "teen-patti" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–12 players. Everyone posts an Ante ('Boot') and receives 3 face-down cards—don't peek immediately if you want to play Blind!",
        turnExample = "You bet 10 chips Blind; the next player looks at their cards ('Seen') and must pay AT LEAST double (20 chips) to stay in!",
        signatureRuleTitle = "Blind vs. Seen Betting & 3-Card Hand Order",
        signatureRuleDetail = "Blind players bet half as much as Seen players and can request a 'Sideshow' compromise with the prior Seen player. Hand order: Trail (3-of-a-kind) > Pure Sequence (Straight Flush) > Sequence (Straight) > Color (Flush) > Pair > High Card!",
        signatureExample = "A-2-3 is the 2nd-highest Sequence right behind A-K-Q—and beats K-Q-J!",
        scoringExample = "Last remaining player—or strongest 3-card hand at 2-player Showdown—sweeps the entire Boot pot.",
        strategyTip = "Playing the first 1–2 rounds Blind keeps your cost low and puts massive pressure on Seen players holding mediocre Pairs.",
        commonMistakes = listOf("Thinking a Flush ('Color') beats a Straight ('Sequence')—in 3-card Teen Patti, Sequence beats Color!", "Forgetting A-2-3 is higher than K-Q-J.")
    ),
    "badugi" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Deal 4 private cards each with 3 draw rounds and 4 Fixed-Limit betting streets.",
        turnExample = "You hold A♠ 2♥ 4♦ 7♠. Notice TWO Spades! Discard 7♠ to draw 1 card hoping for a low Club (like 3♣ or 5♣) to complete a 4-card Badugi!",
        signatureRuleTitle = "4 Distinct Suits, 4 Distinct Ranks (Low Wins!)",
        signatureRuleDetail = "Pairs AND same-suit cards BOTH eliminate duplicate cards from your hand! Any 4-card rainbow Badugi beats EVERY 3-card hand, which beats every 2-card hand.",
        signatureExample = "K♠ Q♥ 10♦ 9♣ (a terrible-looking 4-card Badugi) BEATS A♠ 2♥ 3♦ 3♣ (only a 3-card hand because of the paired 3s)!",
        scoringExample = "Best possible hand is A-2-3-4 across all four suits (Aces are always low=1).",
        strategyTip = "Draw aggressively to a 3-card A-2-4 rainbow—completing even an 8- or 9-high 4-card Badugi wins most pots!",
        commonMistakes = listOf("Keeping two cards of the SAME SUIT by mistake.", "Thinking Ace is high (Ace is ALWAYS 1/lowest in Badugi!).")
    ),
    "truco" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (Coins, Cups, Swords, Batons) dealt 3 cards each to 2, 4, or 6 players (best 2v2!).",
        turnExample = "Play a best-of-3 card clash: your opponent drops a 3 of Coins; you shout 'TRUCO!' raising the hand from 1 to 2 points—and they fire back 'RETRUCO!' (3 pts)!",
        signatureRuleTitle = "Envido Side-Bet + Escalating Truco Bluffs",
        signatureRuleDetail = "On Round 1 ONLY, challenge 'Envido' (highest 2-card same-suit sum + 20; 7+6 same suit = 33!). Meanwhile, escalate the main clash: Truco (2) → Retruco (3) → Vale Cuatro (4)!",
        signatureExample = "Truco card hierarchy: Ace of Swords > Ace of Batons > 7 of Swords > 7 of Coins > all 3s > all 2s > Aces of Coins/Cups > Kings > Knights > Knaves!",
        scoringExample = "First side to 30 points (15 'Malas' + 15 'Buenas') wins the Match!",
        strategyTip = "Winning Round 1 of the 3-card clash is huge—if Round 2 ties, the Round 1 winner takes the whole hand!",
        commonMistakes = listOf("Forgetting to call Envido BEFORE Round 2 begins.", "Not knowing that Ace of Swords & Ace of Batons crush the other two Aces.")
    ),
    "blackjack" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (1–6 decks) for 1–10 seats against a Banker. Place your Play-Chips wager; receive 2 face-up cards while the Banker shows 1 up + 1 hole card.",
        turnExample = "You hold 8♠ 3♦ (11) vs. Banker's 6♣: tap Double Down to double your wager and receive 1 decisive card—catching a 10 for 21!",
        signatureRuleTitle = "Soft Aces (1 or 11), Splitting & Natural 21",
        signatureRuleDetail = "Aces count as 11 unless that would bust over 21 (then they drop to 1). Split matching pairs into two hands, Double Down on 10/11, or Surrender tough hands!",
        signatureExample = "An opening Ace + 10/J/Q/K is a 'Natural Blackjack', paying 3:2 (150 chips on a 100 bet—or 6:5 if toggled in House Rules).",
        scoringExample = "Beat the Banker's total without exceeding 21 (Banker must hit to 17+). Ties ('Push') return your wager.",
        strategyTip = "Stand on 12–16 whenever the Banker shows a weak bust card (4, 5, or 6); hit against a Banker 7 through Ace.",
        commonMistakes = listOf("Hitting a hard 16 against a Banker 6 (let the Banker bust!).", "Splitting 10s (20 is already a powerhouse hand!).")
    ),
    "oicho-kabu" to PresetTutorialBlueprint(
        setupDetail = "40-card Japanese Kabufuda pack (ranks 1–10 × 4) for 2–6 players. Players wager Play-Chips on table fields against a rotating Banker.",
        turnExample = "You are dealt a 4 and a 5 (sum = 9, 'Kabu'!)—Stand immediately! With a 6 and a 7 (13 → 3), draw a 3rd card chasing 6 to hit 9!",
        signatureRuleTitle = "Modulo-10 Scoring (Kabu = 9) & Triple Arashi",
        signatureRuleDetail = "Only the LAST DIGIT of your card sum counts (19 = 9, 10 = 0 'Buta'). Three identical ranks (e.g., 7-7-7) form a super-hand 'Arashi' that beats even a 9 and pays 3×!",
        signatureExample = "Hands ranked: Arashi (triples) > 9 (Kabu) > 8 (Oicho) > 7 > ... > 0 (Buta, such as 8-9-3 = 20!).",
        scoringExample = "Higher final digit than the Banker wins 1:1 (3:1 on Arashi); Banker wins ties in classic rules.",
        strategyTip = "Always stand on 7, 8, or 9, and almost always draw a 3rd card on 0–3 since you can never bust past 0!",
        commonMistakes = listOf("Thinking you can 'bust' over 10—going from 8 to 15 simply becomes 5.", "Forgetting 10s count as 0 toward the last digit.")
    ),
    "mus" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack dealt 4 cards each to 4 players in 2 partnerships. Before betting, everyone votes 'Mus' (discard/redraw) or 'No hay Mus' (lock hands!).",
        turnExample = "Hands lock! Now both teams bet Play-Chips/stones across FOUR sequential clashes using the EXACT same 4 cards: Grande, Chica, Pares, and Juego!",
        signatureRuleTitle = "Four Clashes in One Hand + Órdago!",
        signatureRuleDetail = "1) Grande (highest cards), 2) Chica (lowest cards), 3) Pares (pairs/trips/two-pair), 4) Juego (sum ≥31, with 31 best, then 32, then 40 down to 33). Shout 'Órdago!' to bet the ENTIRE 40-point game!",
        signatureExample = "Under '8 Kings' rules, 3s count as Kings and 2s count as Aces—so K-3-3-A gives you THREE Kings for Grande AND Pares AND 31 Juego!",
        scoringExample = "Refused bets score 1 point immediately; called bets settle at Showdown. First team to 40 stones wins!",
        strategyTip = "Even with terrible Grande cards (like 4-4-2-A), you might dominate Chica AND Pares—use legal partner winks/signals to coordinate!",
        commonMistakes = listOf("Calling 'No hay Mus' when your partner desperately wanted to redraw.", "Forgetting that 31 beats 32 and 40 in Juego!")
    ),
    "chinese-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 2–4 players. Everyone arranges their 13 cards secretly into 3 rows: Back (5 cards), Middle (5 cards), and Front (3 cards).",
        turnExample = "Set Back = Flush (A♠-J♠-9♠-5♠-2♠), Middle = Pair of 10s, Front = Ace-high. Reveal all 3 rows simultaneously and compare row-by-row!",
        signatureRuleTitle = "Back ≥ Middle ≥ Front (Don't Foul!) + Royalties",
        signatureRuleDetail = "Your Back 5-card hand MUST equal or beat your Middle 5-card hand, which MUST equal or beat your 3-card Front! Violating this is a 'Foul' that automatically loses all 3 rows!",
        signatureExample = "You beat East in Back, Middle, AND Front (a 3-row 'Scoop')—scoring 6 points (doubled!) instead of 3!",
        scoringExample = "+1 pt per row won, ×2 for a 3-row Scoop, plus big Royalty bonuses (e.g., Front Trips, Back Quads/Straight Flush).",
        strategyTip = "Don't make your Back absurdly huge while leaving your Middle and Front weak—winning 2 of 3 rows consistently beats chasing rare scoops.",
        commonMistakes = listOf("Accidentally placing Two Pair in Middle and only One Pair in Back—instant Foul!", "Forgetting Front has only 3 cards (so only High Card, Pair, or Trips are possible).")
    ),
    "crazy-pineapple" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–9 players. Identical to Texas Hold'em blinds & streets, EXCEPT every player receives 3 private hole cards!",
        turnExample = "You hold A♠ K♠ 7♦. Pre-flop you bet; the Flop lands Q♠ 7♣ 2♠—now you MUST discard 1 hole card (dump 7♦ to keep A♠ K♠ Nut Flush draw!).",
        signatureRuleTitle = "The Post-Flop Discard Decision",
        signatureRuleDetail = "In Crazy Pineapple, you see the 3-card Flop BEFORE choosing which 1 of your 3 hole cards to throw away forever—then play Turn and River with 2 hole cards like Hold'em!",
        signatureExample = "Holding J♥ J♦ 10♠ on a K♠ Q♠ 4♣ Flop forces a thrilling choice: keep Pocket Jacks or keep J♥ 10♠ for the straight draw!",
        scoringExample = "Standard Texas Hold'em 5-card hand rankings win the pot.",
        strategyTip = "Having 3 starting cards boosts everyone's Flop strength—top pair is much weaker here than in regular Hold'em, so aim for Two Pair, Sets, Straights, or Flushes!",
        commonMistakes = listOf("Forgetting you only keep TWO cards after the Flop.", "Overvaluing single top pair on wet Flops.")
    ),
    "razz" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Same 7-card Stud deal (2 down + 1 up, then 3 up + 1 down), EXCEPT the HIGHEST door card posts the Bring-In and LOWEST visible hand leads betting!",
        turnExample = "You hold (A♣ 4♦) 2♠ on 3rd Street—a dream starting hand! Keep calling/raising as long as you dodge high cards and pairs.",
        signatureRuleTitle = "Ace-to-Five Lowball (Straights & Flushes DON'T Hurt!)",
        signatureRuleDetail = "Aces are ALWAYS 1 (low), and straights or flushes are completely ignored! Lowest 5-card unpaired hand out of your 7 cards wins.",
        signatureExample = "A♠-2♠-3♠-4♠-5♠ (the 'Wheel'!) beats 6-4-3-2-A, which beats 7-5-4-2-A. Any unpaired low beats ANY pair!",
        scoringExample = "Compare from the HIGHEST card of each 5-card low downward (7-6-4-2-A beats 8-4-3-2-A).",
        strategyTip = "Watch folded up-cards closely! If opponents already folded four 3s and three 4s, your draw to a low card is severely crippled.",
        commonMistakes = listOf("Thinking a Straight or Flush ruins your hand in Razz (that's 2-7 Lowball—NOT Razz!).", "Staying in past 3rd Street holding a King or Queen door card.")
    ),
    "baccarat-punto-banco" to PresetTutorialBlueprint(
        setupDetail = "Multi-deck 52-card shoe for 2–14 players. Wager Play-Chips on Player ('Punto'), Banker ('Banco'), or Tie before 2 cards are dealt to each side.",
        turnExample = "Player flips 6♥ + 3♠ = 9 (Natural 9!). Banker flips K♦ + 7♣ = 7. Natural 9 wins immediately without drawing a 3rd card!",
        signatureRuleTitle = "Natural 8 / 9 & Zero-Value Tens/Faces",
        signatureRuleDetail = "10, J, Q, K = 0; Ace = 1; 2–9 = face value, taken modulo 10! A 2-card 8 or 9 ('Natural') ends the Deal immediately; otherwise fixed 3rd-card draw rules apply.",
        signatureExample = "A hand of 8♣ + 7♦ sums to 15 → final digit 5. Drawing a 4 improves it to 9!",
        scoringExample = "Player wins pay 1:1; Banker wins pay 1:1; Ties pay 8:1.",
        strategyTip = "Mathematically, Banker has a tiny edge over Player because Banker acts second with full knowledge of the Player's 3rd card.",
        commonMistakes = listOf("Thinking 10/J/Q/K add 10 (they count 0!).", "Chasing the 8:1 Tie bet too often despite its much lower odds.")
    ),
    "schwimmen-blitz" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 2–9 players, each starting with 3 life tokens. Deal 3 cards to each seat PLUS a 3-card face-up shared table pool.",
        turnExample = "Your hand is A♥ K♥ 7♠ (21 Hearts). Table shows 10♥ Q♣ 8♦. Swap your 7♠ for 10♥—boom, 31 in Hearts ('Blitz') wins the Deal instantly!",
        signatureRuleTitle = "Blitz (31), Feuer (33) & 'Swimming' on 0 Lives",
        signatureRuleDetail = "Swap 1 card (or all 3!) with the table pool, Pass, or Knock to give everyone 1 final turn. Losing your 3rd life lets you 'swim' on 0 lives—one more loss sinks you!",
        signatureExample = "A=11, K/Q/J/10=10, 7–9=face. Three-of-a-kind = 30.5; single-suit 31 = instant Blitz; three Aces = 33 ('Feuer')!",
        scoringExample = "Lowest single-suit total when a Deal ends loses 1 life token. Last player still afloat wins!",
        strategyTip = "Knock early whenever you hold 27–29—waiting too long lets an opponent steal a 30 or 31 from the table pool!",
        commonMistakes = listOf("Forgetting that swapping ALL THREE cards with the table pool is legal (and huge when the table has a 28+ suit!).", "Thinking 0 lives means immediate elimination—you still get to 'swim'!")
    ),
    "plo5-courchevel" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Everyone gets FIVE private hole cards—and in Courchevel, the FIRST card of the Flop is dealt face-up BEFORE Pre-Flop betting!",
        turnExample = "The exposed Courchevel spit card is A♠! You hold A♥ K♠ Q♠ 10♦ 9♣—already holding a huge combo draw before Pre-Flop betting even starts!",
        signatureRuleTitle = "5 Hole Cards + Exposed Pre-Flop Spit Card",
        signatureRuleDetail = "Just like 4-card Omaha, you MUST use EXACTLY 2 of your 5 hole cards + 3 of the 5 board cards—giving you 10 different two-card combos per hand!",
        signatureExample = "With 10 combos in every player's hand, Nut Flushes, Full Houses, and Wrap Straights collide constantly!",
        scoringExample = "Highest exact 2+3 Poker hand scoops the Pot-Limit pot.",
        strategyTip = "Play strictly for the 'Nuts' (best possible Flush/Straight/Full House)—second-best flushes get crushed in 5-card Omaha.",
        commonMistakes = listOf("Forgetting the mandatory exact-2-hole-card rule.", "Calling big Pot-Limit raises with non-nut flush draws.")
    ),
    "deuce-to-seven-triple-draw" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–6 players. Deal 5 private cards each; play 4 Fixed-Limit betting streets separated by 3 discard-and-draw rounds.",
        turnExample = "You hold 7♠ 5♥ 4♣ 2♦ K♠. Discard K♠ on Draw 1 hoping for a 3 (offsuit!) or 8—never an Ace or 6!",
        signatureRuleTitle = "Aces Are HIGH & Straights/Flushes HURT!",
        signatureRuleDetail = "Exact opposite of regular Poker: the WORST high-hand wins! Aces are strictly 14 (high), and hitting 2-3-4-5-6 makes a disastrous Straight!",
        signatureExample = "7♠ 5♥ 4♣ 3♦ 2♠ ('Number One') is unbeatable! Even 8-6-5-3-2 crushes A-2-3-4-5 (which is only Ace-high here!).",
        scoringExample = "Lowest category (High Card < Pair < ... < Straight < Flush) and lowest top card wins at Showdown.",
        strategyTip = "Break any Ace or Pair immediately on Draw 1, and stand pat on any smooth 8-low or 7-low—or try a rare 'Snow' bluff!",
        commonMistakes = listOf("Keeping an Ace thinking it's low (Aces are WORSE than Kings in 2-7!).", "Accidentally making a 6-5-4-3-2 Straight or 5-card Flush.")
    ),
    "five-card-stud" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–10 players. Deal 1 private hole card + 1 visible up-card, followed by 3 more visible up-cards with betting on each street.",
        turnExample = "Your board shows K♠ 9♦ 9♣ 4♥ while your opponent shows A♣ Q♦ 7♠ 2♣—your visible Pair of 9s leads the betting!",
        signatureRuleTitle = "Maximum Information: 4 of 5 Cards Face-Up!",
        signatureRuleDetail = "With only 5 cards total (no extra 6th/7th cards) and 4 of them exposed, every single bet tells a razor-sharp story about that ONE hidden hole card!",
        signatureExample = "An opponent showing 3 Hearts bets aggressively on 4th Street: if their hole card isn't a Heart, they're pure bluffing!",
        scoringExample = "Best 5-card Poker hand wins—even a single Pair of Tens or Jacks wins far more pots than in Hold'em!",
        strategyTip = "Fold early whenever your opponent's VISIBLE cards already beat your entire 5-card hand—never call 'beat on board'!",
        commonMistakes = listOf("Calling down hoping for miracle 2-pair when opponent already shows a bigger pair face-up.", "Overestimating Flush odds with only 5 cards total.")
    ),
    "seka-three-card" to PresetTutorialBlueprint(
        setupDetail = "36-card Stripped pack (6–A) for 2–10 players. Post Antes and receive 3 private cards.",
        turnExample = "You hold A♥ K♥ 9♣ (21 Hearts). Raise in the light—or stay 'in the dark' (blind) at half cost!",
        signatureRuleTitle = "Same-Suit Point Totals & Svara Ties",
        signatureRuleDetail = "Score your highest single-suit sum (A=11, K/Q/J/10=10, 6–9=face), two Aces (22), or three-of-a-kind (triple Aces = 33!). Tied winners trigger a dramatic 'Svara' rematch pot!",
        signatureExample = "A♠ 10♠ K♠ = 31 points, beating Q♥ J♥ 9♥ (29) and losing only to three-of-a-kind or triple Aces (33)!",
        scoringExample = "Last standing player or highest Seka total takes the Play-Chips pot.",
        strategyTip = "Keep an eye on 2-card suited Aces (like A♦ 10♦ = 21) and remember that two Aces of ANY suit count 22!",
        commonMistakes = listOf("Adding cards of DIFFERENT suits together—only matching suits (or Pairs of Aces / Triples) combine!", "Forgetting Aces count 11.")
    ),
    "red-dog-acey-deucey" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–12 players. Post an Ante and receive TWO face-up 'post' cards (e.g., 4♠ and Q♥).",
        turnExample = "Posts are 4 and Q (a huge 7-card spread: 5, 6, 7, 8, 9, 10, J!). Tap Raise to double your wager before flipping the 3rd card!",
        signatureRuleTitle = "Spread Multipliers (Up to 5:1 & 11:1!)",
        signatureRuleDetail = "Wager whether the 3rd card falls STRICTLY between your two posts: 1-card spread pays 5:1, 2-card pays 4:1, 3-card pays 2:1, 4+ pays 1:1! Consecutive posts push; matching pair posts pay 11:1 on a triple!",
        signatureExample = "Posts are 7♦ and 9♣ (spread = 1, only an 8 wins): hitting 8♥ pays 5-to-1!",
        scoringExample = "Hit inside the spread to win at the spread multiplier; land on or outside either post to lose your bet.",
        strategyTip = "Always Raise (2×) whenever your spread is 7 or wider (more than 50% chance to win!); never raise on a 1–6 spread.",
        commonMistakes = listOf("Thinking hitting the EXACT rank of a post card wins—the 3rd card must be STRICTLY between the two posts!", "Raising on a tight 3-card spread.")
    ),

    // --- Shedding & Climbing (18) ---
    "crazy-eights" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (auto-scaled to 2–3 decks for 6–16+ seats). Deal 7 cards each (5 for large groups) and flip 1 starter card face-up.",
        turnExample = "Top card is 6♥. Play any Heart (like Q♥), any 6 (like 6♣), or ANY Eight to change the active suit to Spades!",
        signatureRuleTitle = "Wild Eights & Customizable Power Cards",
        signatureRuleDetail = "Eights are ALWAYS wild—play one anytime to declare a new suit! Optional House Rules turn 2s into +2 Draw Penalties (stackable!), Jacks into Skip, and Queens into Reverse.",
        signatureExample = "Opponent plays 2♠ (+2). With stacking enabled, drop 2♦ on top to pass a +4 penalty to the next seat!",
        scoringExample = "First player to empty their Hand wins! Leftover cards score penalties (8=50, face=10, pip=face).",
        strategyTip = "Hold onto at least one Eight as your emergency exit—and switch suits to whatever suit you hold the MOST of!",
        commonMistakes = listOf("Playing your last Eight early when you already had a normal suit match.", "Forgetting to call 'Last Card!' when down to 1 card.")
    ),
    "color-shift" to PresetTutorialBlueprint(
        setupDetail = "108-card 4-Color Action pack (Crimson ●, Cobalt ▲, Emerald ■, Amber ◆) dealt 7 cards each to 2–16+ players.",
        turnExample = "Top card is Emerald 5 ■. Play any Emerald card, any 5, or a Wild / Wild +4 card to shift the color!",
        signatureRuleTitle = "Stackable Draw Chains & Colorblind Shapes",
        signatureRuleDetail = "Every color has a unique geometric shape (● ▲ ■ ◆) for instant clarity. Skip, Reverse, Draw +2, and Wild +4 disrupt turns—and House Rules unlock Draw Stacking and 7-Swap / 0-Rotate!",
        signatureExample = "In a 2-player game, playing Reverse acts like a Skip, immediately giving YOU another turn!",
        scoringExample = "First player out wins the Deal (and scores opponents' leftover cards: Action=20, Wild=50).",
        strategyTip = "Shed high-point Action and Wild cards when an opponent drops to 1–2 cards so you aren't caught holding 50-point bombs!",
        commonMistakes = listOf("Forgetting Reverse acts as a Skip in 2-player games.", "Saving Wild +4 too late and getting stuck holding it.")
    ),
    "big-two" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. The holder of the 3 of Diamonds leads Trick 1!",
        turnExample = "Leader plays a pair of 6s. You must beat it with a HIGHER pair (like 9♠ 9♥) or Pass until everyone passes and the table clears!",
        signatureRuleTitle = "2 of Spades Highest + 5-Card Poker Combos",
        signatureRuleDetail = "Cards rank 3 (lowest) up to A, with 2s HIGHEST! Suit tiebreaker is ♠ > ♥ > ♣ > ♦. You can lead Singles, Pairs, Triples, OR 5-card Poker hands (Straight < Flush < Full House < Quads+1 < Straight Flush)!",
        signatureExample = "Opponent plays a 9-high Straight; you crush it with a 5-card Flush or Full House (even low 3s full of 4s)!",
        scoringExample = "First player to shed all 13 cards wins; opponents pay per card left (doubled at 10+ cards!).",
        strategyTip = "Group your awkward low cards (3s, 4s, 5s) into 5-card Straights, Flushes, or Full Houses to shed five cards in a single turn!",
        commonMistakes = listOf("Breaking up a 5-card Full House just to win one early Single trick.", "Forgetting 2♠ is the single highest card in the entire deck.")
    ),
    "president" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly to 3–12 players. Finish order awards titles: President (1st) down to Scum (last)!",
        turnExample = "Leader drops two 7s. You play two Jacks to beat it—or drop FOUR Queens to trigger a table-flipping REVOLUTION!",
        signatureRuleTitle = "Card Tax Between Deals & 4-of-a-Kind Revolution",
        signatureRuleDetail = "Before Deal #2+, Scum must hand their 1–2 HIGHEST cards to the President (receiving junk in return!). Playing 4-of-a-kind triggers 'Revolution', inverting rank order so 3s beat 2s!",
        signatureExample = "Normal order: 3 < 4 ... < A < 2. During Revolution: 2 < A ... < 4 < 3—suddenly your junk 3s are unstoppable!",
        scoringExample = "Climb to President and hold the crown across multiple Deals!",
        strategyTip = "Save a 2 (or a pair of high cards) to regain the lead right before emptying your final low singles.",
        commonMistakes = listOf("Dumping all your high cards early and getting stranded with lone 3s and 4s.", "Forgetting Revolution flips EVERY rank immediately!")
    ),
    "tien-len" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. Holder of 3♠ leads Deal #1!",
        turnExample = "Lead a 4-card straight (5-6-7-8) or a single 10♥—suits rank ♥ > ♦ > ♣ > ♠, making 2♥ the strongest single card!",
        signatureRuleTitle = "3+ Card Straights & Chopping 2s with Bombs",
        signatureRuleDetail = "Unlike Big Two, ANY consecutive run of 3+ cards (never including a 2!) is legal! And 4-of-a-kind or 3+ consecutive pairs (e.g., 66-77-88) can CHOP a mighty 2 right off the table!",
        signatureExample = "Opponent smugly drops 2♥ (highest single!)—you slam down four 5s (Bomb!) to chop their 2♥ and seize control!",
        scoringExample = "First out wins! Holding a 2 or unused Bomb when someone wins incurs heavy penalty points.",
        strategyTip = "Remember Hearts > Diamonds > Clubs > Spades—even matching the same rank beats the prior card if your top suit is higher!",
        commonMistakes = listOf("Trying to include a 2 inside a straight (2s are forbidden in Tiến Lên straights!).", "Confusing Big Two's Spades-high suit order with Tiến Lên's Hearts-high order.")
    ),
    "dou-dizhu" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (with 2 Jokers) for 3 players. Deal 17 cards each plus a 3-card Kitty; bid 1/2/3 to become the solo Landlord (20 cards) vs. 2 Peasant partners (17 each)!",
        turnExample = "Lead a Triple-with-Kicker (e.g., 8-8-8 + 4), an Airplane (consecutive triples), or a 5+ card Straight!",
        signatureRuleTitle = "1-vs-2 Teamwork + Joker Rocket Bomb",
        signatureRuleDetail = "The two Peasants share victory: if EITHER Peasant empties their hand first, BOTH win! Four-of-a-kind Bombs and the double-Joker 'Rocket' beat any play and DOUBLE the Deal stakes!",
        signatureExample = "Landlord plays a massive 8-card straight—Peasant slams Small Joker + Big Joker ('Rocket!') to wipe the board and let their teammate go out!",
        scoringExample = "Base bid × 2 for every Bomb/Rocket played (and ×2 for 'Spring' if losers never played a card!).",
        strategyTip = "As a Peasant sitting right before the Landlord, play high blockers to stop the Landlord; when your teammate leads, pass freely to let them shed!",
        commonMistakes = listOf("Competing against your own Peasant partner instead of helping whichever Peasant is closer to going out!", "Forgetting Bombs double the stakes.")
    ),
    "durak" to PresetTutorialBlueprint(
        setupDetail = "36-card Stripped pack (6–A) for 2–6 players. Deal 6 cards each and place 1 face-up Trump card crosswise beneath the stock.",
        turnExample = "Attacker plays 8♣ to the Defender. Defender must beat it with a higher Club (e.g., J♣) OR any Trump card—otherwise Defender picks up ALL table cards!",
        signatureRuleTitle = "Attack-Defend Throw-Ins & Passing Attacks",
        signatureRuleDetail = "Any player may throw in additional attack cards matching ANY rank already on the table (up to 6 bouts or Defender's hand size). With Passing enabled, Defender can forward an un-defended attack onward by playing the same rank!",
        signatureExample = "Attacker leads 9♦; Defender drops 9♠ to PASS both 9s to the NEXT player!",
        scoringExample = "Draw back up to 6 cards until the stock runs dry. Everyone who empties their hand escapes—the final player holding cards is the 'Durak' (Fool)!",
        strategyTip = "Don't waste trumps defending a single low card early—sometimes picking up 2 strong cards is smarter than burning your Trump Ace!",
        commonMistakes = listOf("Throwing in a rank that isn't already on the table (illegal!).", "Forgetting that once the stock empties, every card you pick up stays in your hand.")
    ),
    "four-seasons-climbing" to PresetTutorialBlueprint(
        setupDetail = "56-card Special Climbing pack (52 standard + 4 Special cards: Start-1, Partner Relay, Wild Phoenix, High Dragon) dealt 14 cards each to 4 players in 2 partnerships.",
        turnExample = "Before Trick 1, pass 1 card face-down to each of the other 3 players (give your Partner a strong card, and opponents awkward singles!).",
        signatureRuleTitle = "4 Special Cards & Bold First-Out Declarations",
        signatureRuleDetail = "Start-1 leads first (and can demand a rank!); Partner Relay immediately passes the lead across to your Partner; Wild Phoenix substitutes in combos or beats any single by +0.5; High Dragon (+25) beats everything—but gifts the trick to an opponent!",
        signatureExample = "Hold 5s (5 pts), 10s (10 pts), and Kings (10 pts) = 100 pts per Deal, OR finish 1st & 2nd as a team ('Double Out') for an instant 200 points!",
        scoringExample = "First partnership to 1,000 points wins (+100/-100 for Small Call, +200/-200 for Grand Call).",
        strategyTip = "Never pass your Partner a weak junk card—hand them an Ace, Dragon, or Phoenix so your team controls the table!",
        commonMistakes = listOf("Forgetting the Phoenix is worth -25 points if you capture it in a trick!", "Forgetting you cannot Bomb with a Phoenix.")
    ),
    "palace-castle" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Deal each player 3 BLIND face-down Castle cards, 3 FACE-UP cards on top of them, and 3 Hand cards (you may swap Hand & Face-Up before Turn 1!).",
        turnExample = "Top pile card is 8♦. Play any 8 or higher (like Q♠, or a pair of 9s!)—then draw from stock back up to 3 Hand cards.",
        signatureRuleTitle = "2s Reset, 7s Cap Low & 10s Burn the Pile!",
        signatureRuleDetail = "2s play on ANYTHING and reset the pile; 10s (or four-of-a-kind) BURN the entire pile out of play and give you another turn; 7s force the next player to play 7 or LOWER! Clear Hand → Face-Up → Blind!",
        signatureExample = "Top card is A♠! Drop a 10♣ to incinerate the entire 15-card stack and immediately lead your lowest card!",
        scoringExample = "Everyone who clears all 3 Blind cards escapes; last player remaining loses.",
        strategyTip = "Always place your BEST power cards (2s, 10s, Aces) on your 3 FACE-UP Castle slots before Turn 1 so they protect you in the endgame!",
        commonMistakes = listOf("Forgetting to put 2s and 10s onto your face-up Castle before starting.", "Playing a high card onto a 7 when the 7-or-lower rule is active.")
    ),
    "yaniv" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (with 2 Jokers = 0 pts!) dealt 5 cards each to 2–6 players; flip 1 discard starter card.",
        turnExample = "Discard a single card, a set (e.g., 8♠ 8♥), OR a 3+ card same-suit run (4♦ 5♦ 6♦), THEN draw 1 card from the stock or the previous player's discard!",
        signatureRuleTitle = "Call Yaniv at ≤7 — Beware the +30 Assaf!",
        signatureRuleDetail = "When your hand total is 7 or less (Joker=0, A=1, 2–10=face, J/Q/K=10), call 'Yaniv!' at the start of your turn. If ANY opponent holds an EQUAL OR LOWER total, they shout 'ASSAF!'—winning the round and slapping you with +30 penalty points!",
        signatureExample = "You call Yaniv with 6 points (3♠ + 3♥), but East flips 2♣ + 3♦ = 5 points: ASSAF! You take 6 + 30 = +36 points!",
        scoringExample = "Lowest cumulative score wins; hitting EXACTLY 100 or 200 cuts your score in HALF (50 / 100)!",
        strategyTip = "Discard first, draw second—so you can drop a 3-card run and draw 1 card, shrinking your hand from 5 down to 3 cards in a single turn!",
        commonMistakes = listOf("Calling Yaniv at 7 when an opponent is holding just 1 or 2 cards (begging for an Assaf!).", "Drawing before discarding (always discard FIRST!).")
    ),
    "switch-last-card" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–10 players; flip 1 card to start the discard pile.",
        turnExample = "Match suit or rank on the discard pile—or drop a wild Jack to change suits and keep opponents scrambling!",
        signatureRuleTitle = "Power-Card Chaos (+2 Twos & +5 Black Kings/Jacks)",
        signatureRuleDetail = "Switch supercharges Crazy Eights: 2s stack +2 draw penalties, Black Kings (or Black Jacks) deal +5 penalties, 8s skip, Aces reverse, and Jacks are wild! Always call 'Last Card!' at 1 card.",
        signatureExample = "West plays 2♥ (+2); you stack 2♣ (+4) onto East, who has no 2 and must draw 4 cards!",
        scoringExample = "First player to empty their Hand legally wins the Deal.",
        strategyTip = "Hold a 2 or a matching defensive card in reserve whenever opponents have 2–3 cards left so you can bounce draw penalties right back!",
        commonMistakes = listOf("Forgetting to tap 'Last Card' when playing down to 1 card.", "Finishing on a power card when your group's House Rule forbids it.")
    ),
    "mau-mau" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 2–4 players (combine extra packs for 5–8 players), dealt 7 cards each; flip 1 starter card.",
        turnExample = "Top card is 9♠. Play any Spade, any 9, or a Wild Jack to switch the suit to Hearts!",
        signatureRuleTitle = "Classic 32-Card Action Triad (7, 8, Jack)",
        signatureRuleDetail = "Three crisp power cards define Mau-Mau: 7s force +2 cards (stackable!), 8s skip the next seat, and Jacks are wild (can't be played on another Jack in strict German rules!).",
        signatureExample = "Drop your second-to-last card and tap 'Mau!'—if you win on a Wild Jack, score double ('Mau-Mau!')!",
        scoringExample = "Leftover cards count against losers (Jack = 20 pts, Ace = 11, 10 = 10, K = 4, Q = 3).",
        strategyTip = "Because a 32-card pack has only 8 cards per suit, switching suits frequently forces opponents to draw fast!",
        commonMistakes = listOf("Forgetting to declare 'Mau!' on your penultimate card.", "Holding onto 20-point Jacks when someone else is about to go out.")
    ),
    "mao" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3–6 players (combine two packs for 7–10 players), dealt 7 cards each. Core play follows Mau-Mau/Crazy Eights matching, PLUS secret House Rules!",
        turnExample = "Play a matching suit or rank cleanly—if you accidentally violate an unspoken rule (like playing a 7 without tapping the phrase button), you receive 1 penalty card with a subtle clue!",
        signatureRuleTitle = "Secret Rules & Inductive Discovery",
        signatureRuleDetail = "Every round winner secretly adds one new rule to the Ruleset (hidden from other players until deduced or revealed post-Deal)!",
        signatureExample = "You play a Spade and get a penalty card: 'Failed to salute the Spade!'—aha, now you know every Spade needs a salute!",
        scoringExample = "First player to clear their Hand wins the Deal and becomes the rule-maker for the next Deal.",
        strategyTip = "Watch carefully when OTHER players receive penalty cards—learning from their mistakes lets you deduce secret rules for free!",
        commonMistakes = listOf("Playing too fast without noticing why the previous player just took a penalty card.", "Forgetting rules carried over from earlier Deals.")
    ),
    "guan-dan" to PresetTutorialBlueprint(
        setupDetail = "TWO 54-card packs combined (108 cards!) dealt 27 cards each to 4 players in 2 across-the-table partnerships. Both teams start at Level 2 and race up to Level Ace!",
        turnExample = "Lead Singles, Pairs, Triples, Full Houses, 5-card Straights, Tube Pairs (33-44-55), or Steel Plates (777-888)!",
        signatureRuleTitle = "Wild Level-Rank Hearts & Bomb Hierarchy",
        signatureRuleDetail = "The two HEART cards of your current Level rank act as WILD CARDS to complete huge Bombs or Straight Flushes! Bomb order: 4-of-a-kind < 5-of-a-kind < 5-card Straight Flush < 6+ of-a-kind < 4-Joker 'Heavenly King'!",
        signatureExample = "At Level 4, your two 4♥ cards substitute into 8♠-9♠-10♠-J♠-4♥ to form an explosive Straight-Flush Bomb!",
        scoringExample = "Finishing 1st & 2nd jumps your team +3 levels; 1st & 3rd jumps +2; 1st & 4th jumps +1. Win at Level Ace to take the Match!",
        strategyTip = "Always use your two wild Level-Hearts to upgrade a 4-card Bomb into a 5-card Bomb or Straight Flush—never waste them as plain singles!",
        commonMistakes = listOf("Forgetting that ALL 8 cards of the current level rank outrank Aces (below only Jokers!).", "Playing selfishly instead of passing control to your Partner.")
    ),
    "west-african-shapes" to PresetTutorialBlueprint(
        setupDetail = "54-card West African Five-Symbol pack (Circles ●, Triangles ▲, Crosses ✚, Squares ■, Stars ★ + 5 Wild 20s) dealt 5 or 6 cards each to 2–8 players.",
        turnExample = "Top card is Triangle 7 ▲. Play any Triangle, any 7, or a Wild 20 to call a new shape!",
        signatureRuleTitle = "Action Numbers (1, 2, 5, 8, 14) & Double-Cost Stars",
        signatureRuleDetail = "1 = Hold On (play again!), 2 = Pick Two, 5 = Pick Three, 8 = Suspension (skip next seat), 14 = General Market (EVERY opponent draws 1!), 20 = Wild Shape! Star cards count DOUBLE penalty if left in hand!",
        signatureExample = "Play Cross 1 (Hold On!) followed immediately by Cross 14 (General Market!) to make every opponent draw while shedding two cards in one turn!",
        scoringExample = "First player out wins; if the market runs out, lowest leftover card sum wins (Stars ×2!).",
        strategyTip = "Shed high Star cards (Star 7 = 14 penalty pts, Star 8 = 16 penalty pts!) as early as possible.",
        commonMistakes = listOf("Forgetting to announce 'Last Card!' when playing down to 1 card.", "Holding onto high Star cards until the end of the Deal.")
    ),
    "kenyan-kadi" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (with 2 Jokers) dealt 4 cards each to 2–10 players; flip 1 non-power starter card.",
        turnExample = "Play a Question card (Q♠ or 8♠) TOGETHER with a matching Answer card (e.g., 5♠) on the exact same turn—or draw 1 card if you have no Answer!",
        signatureRuleTitle = "Question/Answer Pairs, Ace Deflection & 'Niko Kadi!'",
        signatureRuleDetail = "2s (+2), 3s (+3), and Jokers (+5) stack penalties—or get neutralized by dropping an Ace! J jumps, K reverses, and you MUST declare 'Niko Kadi!' one turn BEFORE going out on a clean Answer card!",
        signatureExample = "East drops a Joker (+5) onto you—slam down A♣ to cancel the +5 completely and choose Clubs as the new suit!",
        scoringExample = "First player to declare 'Niko Kadi!' and legally clear their hand on a non-power card wins!",
        strategyTip = "Keep one Ace tucked in your hand as a shield against devastating +5 Joker attacks—and never forget to tap 'Niko Kadi!' one turn early!",
        commonMistakes = listOf("Trying to win without declaring 'Niko Kadi!' on your previous turn.", "Playing a Queen or 8 without an Answer card in hand.")
    ),
    "skitgubbe" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 3 cards each to 2–6 players; remaining cards form the Phase 1 stock.",
        turnExample = "Phase 1: Duel 1-vs-1 for stock tricks (higher card wins both cards to their pile, draw back to 3). Phase 2: Play trick-beating shedding until only ONE loser remains!",
        signatureRuleTitle = "Two-Phase Transformation",
        signatureRuleDetail = "In Phase 1 you build your future Phase 2 hand (winning high cards is great, winning low junk is risky!). In Phase 2, beat led cards in suit or trump—or pick up the entire table pile!",
        signatureExample = "In Phase 2, Hearts is trump: West leads 10♣; you beat it with K♣ (or trump with 4♥) so you don't have to scoop the pile!",
        scoringExample = "Everyone who empties their Phase 2 hand escapes; the last player left holding cards is the 'Skitgubbe'!",
        strategyTip = "During Phase 1, deliberately lose small junk tricks so your Phase 2 hand stays lean and packed with high cards and trumps!",
        commonMistakes = listOf("Trying to win every single Phase 1 trick (which bloats your Phase 2 hand with terrible 2s, 3s, and 4s!).", "Forgetting trump suit carries into Phase 2.")
    ),
    "capsa-banting" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. Holder of 3♦ leads Trick 1!",
        turnExample = "Slam down Singles, Pairs, Triples, or 5-card Poker combos—beating the previous play in rank (2s highest!) or suit tiebreaker!",
        signatureRuleTitle = "Dragon Instant-Win & 2-Bomb Chops",
        signatureRuleDetail = "Holding all 13 ranks (2–A) at Deal start is an instant 'Dragon' win! Four-of-a-kind or a Straight Flush acts as a Bomb that chops any single 2!",
        signatureExample = "Opponent plays 2♠ to grab control; you slam down four 7s (Bomb!) to crush it and seize the lead!",
        scoringExample = "First out wins; remaining cards count 1× (×2 if 10+ cards left, or extra penalty for getting stuck with a 2!).",
        strategyTip = "Don't hoard your 2s until the very last turn—getting stuck with a 2 in hand costs heavy penalty multipliers!",
        commonMistakes = listOf("Forgetting 3♦ leads Trick 1.", "Leaving a lone 2 stranded in hand when another player drops to 1–2 cards.")
    ),

    // --- Rummy & Melding (16) ---
    "gin-rummy" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 players. Deal 10 cards each and flip 1 up-card; non-dealer gets first refusal on the up-card.",
        turnExample = "Draw 1 card from stock or discard pile, organize Sets (3–4 of a rank) and Runs (3+ same suit) privately in your hand, then discard 1 card!",
        signatureRuleTitle = "Knocking (≤10 Deadwood), Gin & Undercuts",
        signatureRuleDetail = "When your unmatched deadwood totals 10 or less, tap 'Knock!' (or 'Gin!' at 0 deadwood for +25!). Warning: if the defender ties or beats your deadwood, they score an 'Undercut' (+25 bonus + difference)!",
        signatureExample = "You Knock with 6 deadwood, but your rival lays off a card onto your meld and drops to 4 deadwood—UNDERCUT! Rival scores 25 + 2 = 27 pts!",
        scoringExample = "First player to 100 points wins the Game (plus +100 game bonus and +25 per box/hand won).",
        strategyTip = "Knock fast at 7–10 early in the Deal before your opponent builds melds, and discard high cards (K/Q/J = 10 deadwood each) early!",
        commonMistakes = listOf("Knocking with 9 or 10 deadwood late in a Deal when your opponent is likely under 6 (inviting a +25 Undercut!).", "Forgetting Aces are LOW only (A-2-3 valid, K-A-2 invalid).")
    ),
    "classic-rummy-500" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 3–6 players (10 cards for 2 players); flip 1 starter discard.",
        turnExample = "You see K♥ buried 3 cards deep in the discard pile—scoop ALL 3 cards as long as you IMMEDIATELY meld K♥ with K♠ K♦ from your hand!",
        signatureRuleTitle = "Deep Discard Pickup & Open Table Layoffs",
        signatureRuleDetail = "Unlike Gin Rummy, melds are laid face-up on the table immediately AND any player can 'lay off' matching cards onto ANYONE's table melds for instant points!",
        signatureExample = "Opponent melds 5♣ 6♣ 7♣. On your turn you lay off 8♣ (+8 pts!) and 4♣ (+4 pts!) onto their run!",
        scoringExample = "Melded cards score positive (A=15/1, Face=10, Pip=face); cards left in hand when someone goes out SUBTRACT! First to 500 wins.",
        strategyTip = "Don't take a giant 8-card discard stack late in the Deal unless you can meld almost all of it—getting caught with 60 points in hand wipes out your score!",
        commonMistakes = listOf("Trying to deep-pick a buried discard without melding that exact bottom card immediately.", "Hoarding Aces and Kings when an opponent is down to 1 card.")
    ),
    "tonk" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt just 5 cards each to 2–5 players; flip 1 discard card.",
        turnExample = "Draw 1 card, lay a 3-card Spread (set or run) or 'Hit' an opponent's table spread, and discard 1—OR tap 'Drop!' before drawing if your hand total is tiny!",
        signatureRuleTitle = "49–50 Instant Tonk & Low-Hand Dropping",
        signatureRuleDetail = "Being dealt 49 or 50 points in your opening 5 cards wins INSTANTLY ('Tonk!'). Otherwise, go out by spreading/hitting—or Drop with a low hand hoping nobody ties or beats you!",
        signatureExample = "You hold A♠ 2♥ 3♦ (6 pts) and tap Drop! If everyone else has 7+, you win immediately—if anyone has ≤6, you pay double!",
        scoringExample = "A=1, 2–10=face, J/Q/K=10. Instant Tonk or going out pays double stakes!",
        strategyTip = "Watch carefully when someone Hits your spread—their hand size shrinks fast, signaling they may go out next turn!",
        commonMistakes = listOf("Forgetting to check your opening 5-card sum for a 49/50 instant Tonk!", "Dropping with 12+ points when opponents have already discarded high cards.")
    ),
    "canasta" to PresetTutorialBlueprint(
        setupDetail = "TWO 54-card packs combined (108 cards: 4 Jokers + 8 wild Twos!) dealt 11 cards each to 4 players in 2 teams.",
        turnExample = "Draw 2 cards, lay down Sets of 3+ matching ranks (meeting your team's initial meld minimum: 50/90/120 pts!), and discard 1 card.",
        signatureRuleTitle = "7-Card Canastas, Red Threes & Frozen Discard Pile",
        signatureRuleDetail = "Build 7-card sets ('Canastas'): Natural/Red (+500) vs. Mixed/Black (+300). Discarding a Wild card (2 or Joker) FREEZES the discard pile—requiring a natural pair to pick up the entire stack! Black 3s block the next player!",
        signatureExample = "Your team melds seven 9s with zero wilds (Natural Canasta = +500!) plus two Red 3s (+200)!",
        scoringExample = "First partnership to 5,000 points wins! You must complete at least 1 Canasta before going out.",
        strategyTip = "Drop a Wild card onto a large discard pile to FREEZE it whenever you suspect opponents are waiting to scoop the stack!",
        commonMistakes = listOf("Trying to meld runs—in classic Canasta, ONLY rank Sets (never runs!) are legal melds!", "Forgetting Black 3s cannot be melded until going out.")
    ),
    "indian-rummy" to PresetTutorialBlueprint(
        setupDetail = "Multi-deck 54-card pack dealt 13 cards each to 2–6 players. Cut 1 face-up card under the stock—ALL cards of that cut rank become dynamic Wild Jokers for the Deal!",
        turnExample = "The cut card is 6♦, so ALL 6s (plus printed Jokers) are wild! Arrange your 13 cards into valid sequences and sets, then discard your 14th card to Declare!",
        signatureRuleTitle = "Mandatory Pure Sequence + Cut-Card Dynamic Wild",
        signatureRuleDetail = "Your declaration MUST contain at least TWO sequences—and AT LEAST ONE must be a 100% PURE natural run with ZERO wild cards! Without a Pure Sequence, ALL 13 cards count as penalty deadwood!",
        signatureExample = "Valid 13-card show: 4♥-5♥-6♥ (wait: if 6 is wild, 4♥-5♥-6♥ is STILL pure if 6♥ sits in its natural spot!), plus 9♠-10♠-Wild-Q♠, plus K♣-K♦-K♥!",
        scoringExample = "Winner scores 0; losers sum unmatched deadwood (capped at 80 pts; early Drop costs only 20 pts!).",
        strategyTip = "Build your 100% Pure Sequence FIRST before anything else—even a 3-card run like 7♣-8♣-9♣ protects you from an 80-point full count!",
        commonMistakes = listOf("Declaring a show without at least ONE natural Pure Sequence (invalid show = 80-point penalty!).", "Discarding a dynamic cut-rank wild card by mistake.")
    ),
    "contract-rummy" to PresetTutorialBlueprint(
        setupDetail = "Multi-deck 54-card packs dealt 10–12 cards each to 3–8 players across 7 progressive Contract Deals.",
        turnExample = "Deal 1 requires 2 Sets of 3. Draw 1, lay down both Sets once ready, tack extra cards onto any table melds, and discard 1!",
        signatureRuleTitle = "7 Escalating Round Contracts",
        signatureRuleDetail = "Every Deal raises the bar: Deal 1 = 2 Sets → Deal 2 = 1 Set + 1 Run → Deal 3 = 2 Runs → Deal 4 = 3 Sets → Deal 5 = 2 Sets + 1 Run → Deal 6 = 1 Set + 2 Runs → Deal 7 = 3 Runs!",
        signatureExample = "On Deal 5 (2 Sets + 1 Run), you lay down 777 + QQQ + 4♠5♠6♠7♠, leaving just 1 card to discard and win!",
        scoringExample = "Winner scores 0; leftover cards add penalty points (Joker=25/50, A=15, Face=10). Lowest total after Deal 7 wins!",
        strategyTip = "Save Jokers specifically for the hardest late-Deal Runs (Deals 6 & 7) where missing a single middle card can stall your whole hand.",
        commonMistakes = listOf("Laying down melds piecemeal before completing the FULL round contract.", "Forgetting you cannot lay off onto other players' melds until you've laid down your own contract.")
    ),
    "mahjong-card-rummy" to PresetTutorialBlueprint(
        setupDetail = "136-card Mahjong-Card pack (Bamboo, Circles, Characters 1–9 × 4 + 4 Winds × 4 + 3 Dragons × 4) dealt 13 cards each to 2–4 players.",
        turnExample = "Draw from stock—or claim an opponent's discard to complete a 3-card Pung (set) or Chow (run)—then discard 1 card!",
        signatureRuleTitle = "4 Melds + 1 Pair (Pungs, Chows, Kongs & Honors)",
        signatureRuleDetail = "Complete 4 three-card melds (Pungs of identical cards, Chows of 3 consecutive suited cards, or 4-card Kongs) PLUS 1 matching Pair (14 cards total) to declare Mahjong!",
        signatureExample = "3 Red Dragons (Pung) + Bamboo 2-3-4 (Chow) + Bamboo 6-7-8 (Chow) + Circles 9-9-9 (Pung) + East Wind pair = Winning Hand!",
        scoringExample = "Base win + bonus doubles for Dragon Pungs, Seat Wind, All-Pungs, or Pure Single Suit!",
        strategyTip = "Remember you can only claim a Chow from the player directly to your LEFT, whereas ANY player can claim a Pung or winning card!",
        commonMistakes = listOf("Trying to make a Chow (run) out of Winds or Dragons (Honor cards can ONLY form Pungs, Kongs, or Pairs!).", "Exposing too many melds early and revealing your exact winning wait.")
    ),
    "chinchon" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (Coins, Cups, Swords, Batons) for 2–4 players (combine two packs for 5–6 players), dealt 7 cards each.",
        turnExample = "Draw from stock or discard, form sets and same-suit runs privately, discard 1—and when your deadwood is ≤5, close the Deal face-down!",
        signatureRuleTitle = "The 7-Card Chinchón Instant Win & -10 Bonus",
        signatureRuleDetail = "Arranging ALL 7 cards into one unbroken same-suit straight ('Chinchón') wins the ENTIRE Match immediately! Closing with 0 deadwood subtracts -10 points from your running total!",
        signatureExample = "Cups 1-2-3-4-5-6-7 = pure 7-card Chinchón—instant Match victory!",
        scoringExample = "Stay under 100 cumulative points (exceeding 100 eliminates you, or allows a 're-hook' at the highest active score!).",
        strategyTip = "Remember 40-card Spanish packs omit 8s, 9s, and 10s—so Knave (8), Knight (9), and King (10) connect DIRECTLY above the 7!",
        commonMistakes = listOf("Closing at 5 deadwood when an opponent can lay off onto your melds and beat you.", "Forgetting 7 connects directly to Knave in Latin-40 runs.")
    ),
    "buraco" to PresetTutorialBlueprint(
        setupDetail = "108-card double pack (with 4 Jokers + wild 2s) dealt 11 cards each to 2 or 4 players PLUS two secret 11-card 'Morto' reserve pots on the table!",
        turnExample = "Draw 1 from stock OR scoop the ENTIRE discard pile, meld sets/runs (3+ cards), and empty your first 11-card hand to grab your Morto!",
        signatureRuleTitle = "The 11-Card Morto Pot & Clean/Dirty Canastras",
        signatureRuleDetail = "You CANNOT win a Deal until your team has: 1) picked up a Morto, 2) completed at least one 7-card Canastra (Clean = +200, Dirty = +100), and 3) emptied that second hand!",
        signatureExample = "You meld 7 consecutive Spades (4♠–10♠) with zero wilds = Clean Canastra (+200)! Going out adds +100!",
        scoringExample = "First side to 3,000 points wins. Leaving your Morto untouched when opponents go out costs -100!",
        strategyTip = "Don't waste a wild 2 inside a 6-card natural run if you can wait 1 turn for the natural 7th card—Clean Canastras are worth double (+200 vs +100)!",
        commonMistakes = listOf("Trying to go out without a completed 7-card Canastra.", "Forgetting you can scoop the ENTIRE discard pile whenever you want (no freeze rule in Buraco!).")
    ),
    "kalooki" to PresetTutorialBlueprint(
        setupDetail = "Multi-deck 54-card packs dealt 9 cards each (or 13 in Super Kalooki) to 3–6 players across escalating contract rounds.",
        turnExample = "Round 1 contract is 3-3 (two 3-card sets/runs). Draw 1, meet the exact contract to lay down, tack onto opponents' melds, and discard 1!",
        signatureRuleTitle = "No Adjacent Wilds & Super Kalooki Double!",
        signatureRuleDetail = "Strict Kalooki rules forbid placing two wild cards side-by-side in a run and require natural cards to outnumber wilds. Going out completely in ONE turn ('Super Kalooki') DOUBLES every opponent's penalty!",
        signatureExample = "Holding a complete 9-card hand for 3-3-3 without laying down early, you drop all 9 cards at once—Super Kalooki (×2 penalties)!",
        scoringExample = "Winner scores 0; losers count remaining deadwood (Jokers=50, Aces=15, Face=10). Lowest total wins!",
        strategyTip = "Watch what opponents pick up from the discard pile—never feed the card that finishes someone's Super Kalooki!",
        commonMistakes = listOf("Placing two Jokers adjacent in a single run (illegal in Kalooki!).", "Forgetting to tack onto table melds after meeting your contract.")
    ),
    "five-star-rummy" to PresetTutorialBlueprint(
        setupDetail = "Double 65-card Five-Suit pack (Spades ♠, Hearts ♥, Diamonds ♦, Clubs ♣, Stars ★) dealt progressively from 3 cards in Deal 1 up to 13 cards in Deal 11!",
        turnExample = "In Deal 4 (6 cards dealt), ALL Sixes are WILD! Draw 1, arrange all 6 cards into sets/runs, discard 1 to go out!",
        signatureRuleTitle = "5th Suit (Stars ★) + Rotating Deal-Count Wilds",
        signatureRuleDetail = "Every Deal's starting hand size IS the wild rank (Deal 1 = 3s wild, Deal 2 = 4s wild ... Deal 11 = Kings wild!). The 5th Stars suit unlocks 5-of-a-kind sets!",
        signatureExample = "On Deal 7 (9 cards, 9s wild), you lay down 4★-5★-6★, 8♠-8♥-8★, and K♦-K♣-9♥ (wild) = 0 deadwood!",
        scoringExample = "Once a player goes out, every other seat gets ONE final turn to meld before scoring remaining deadwood (Wilds = 20 pts!). Lowest cumulative score after Deal 11 wins.",
        strategyTip = "Never hang onto an unmatched current-round Wild when someone looks ready to go out—getting stuck holding a 20-point Wild hurts!",
        commonMistakes = listOf("Forgetting which rank is wild on the current Deal.", "Overlooking Stars ★ runs when sorting your hand.")
    ),
    "michigan-rummy" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3–9 players plus a 5-pot Play-Chips board (10♠, J♦, Q♣, K♥, A♠). Deal all cards to every seat PLUS one extra face-down 'Dead/Widow' hand!",
        turnExample = "Lead your lowest Black card (e.g., 2♣). Whoever holds 3♣ plays it, then 4♣, 5♣... until hitting a Stop card sitting in the hidden Widow!",
        signatureRuleTitle = "Hidden Stop Cards & 5 Bonus Pay-Card Pots",
        signatureRuleDetail = "Because one full hand sits face-down unplayed, ascending same-suit runs suddenly hit dead 'Stops'—letting the blocker switch to the OPPOSITE color! Playing any of the 5 pot cards sweeps its Play-Chips!",
        signatureExample = "The Spade run climbs 8♠ → 9♠ → YOU slam down 10♠ and sweep the entire 10♠ chip pot!",
        scoringExample = "First player to empty their hand collects 1 chip per remaining card in every opponent's hand!",
        strategyTip = "Whenever you trigger a Stop and earn a fresh lead, pick your LONGEST suit in the opposite color to shed 3–4 cards cleanly.",
        commonMistakes = listOf("Trying to lead the same color twice in a row after a Stop (you must switch Red ↔ Black!).", "Forgetting to claim the chip pot when playing 10♠, J♦, Q♣, K♥, or A♠!")
    ),
    "scala-40" to PresetTutorialBlueprint(
        setupDetail = "108-card double pack (with 4 Jokers) dealt 13 cards each to 2–6 players; flip 1 discard card.",
        turnExample = "Draw 1 from stock, lay down at least 40 points of valid sets/runs to 'Open' (e.g., Q-K-A of Hearts = 31 + three 4s = 12 → 43 pts!), then discard 1.",
        signatureRuleTitle = "40-Point Opening Meld & Live Joker Swapping",
        signatureRuleDetail = "You CANNOT pick up the discard pile or lay off onto table melds until you Open with 40+ points! Once open, you may SWAP a natural card from your hand for any matching Joker sitting on the table!",
        signatureExample = "Table has 7♠-Joker(8♠)-9♠. You hold 8♠—swap it onto the table and steal that Joker straight into your hand!",
        scoringExample = "Winner scores 0; losers add leftover cards (Joker=25, A=11, Face=10). Crossing 101 eliminates (or play lowest total!).",
        strategyTip = "Hold high court melds (Kings/Queens/Aces) to hit 40 points fast—and always scan table melds for swappable Jokers!",
        commonMistakes = listOf("Trying to take the top discard before laying down your 40-point Opening meld.", "Using an Ace as 1 in A-2-3 and counting it as 11 toward your 40-point opening (low Ace counts 1!).")
    ),
    "hand-and-foot" to PresetTutorialBlueprint(
        setupDetail = "5+ shuffled 54-card packs (~270+ cards) for 2–6 players. Every player gets TWO 11-card piles: an active 'Hand' and a secret face-down 'Foot'!",
        turnExample = "Draw 2 cards each turn, meet your round's opening minimum (50/90/120/150 pts), meld sets, empty your Hand to pick up your Foot, and discard 1!",
        signatureRuleTitle = "Two 11-Card Piles + Clean & Dirty Books",
        signatureRuleDetail = "To go out, your partnership MUST have picked up BOTH players' Feet AND completed at least one Clean Book (7 natural cards = +500) and one Dirty Book (with wilds = +300)!",
        signatureExample = "You discard your very last Hand card—and immediately pick up your 11-card Foot for your next turn!",
        scoringExample = "4 progressive Deals (50 → 90 → 120 → 150 opening minimums). Highest cumulative partnership total wins!",
        strategyTip = "Race into your Foot quickly—leaving your Foot untouched when opponents go out subtracts the entire 11-card pile from your score!",
        commonMistakes = listOf("Forgetting to ask your partner's permission before going out (in classic partnership rules).", "Holding Red 3s (-300 pts!) instead of keeping them out of hand.")
    ),
    "continental-rummy" to PresetTutorialBlueprint(
        setupDetail = "Multi-deck 54-card packs dealt 11 cards each to 3–8 players across 7 progressive Contract Deals.",
        turnExample = "Player A discards 9♥ to Player B, who draws from the stock instead. You shout 'MAY I?'—taking 9♥ PLUS 1 penalty card from the stock!",
        signatureRuleTitle = "Out-of-Turn 'May I?' Claims",
        signatureRuleDetail = "Whenever the active player skips the top discard, ANY other player (in clockwise priority) can call 'May I?' to grab that discard along with 1 extra stock card—building melds faster at the risk of a bigger hand!",
        signatureExample = "Calling 'May I?' for the exact 9♥ that completes your 8♥-9♥-10♥-J♥ run lets you lay down your entire Round 3 contract on your very next turn!",
        scoringExample = "Lowest cumulative deadwood across all 7 escalating Contracts wins.",
        strategyTip = "Use 'May I?' eagerly early in a Deal to assemble contracts fast—stop calling 'May I?' once an opponent has already laid down!",
        commonMistakes = listOf("Calling 'May I?' impulsively and bloating your hand to 18 cards right before someone goes out.", "Forgetting clockwise priority when two players call 'May I?' simultaneously.")
    ),
    "conquian" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (Coins, Cups, Swords, Batons; no 8s/9s/10s) dealt 10 cards each to 2 players.",
        turnExample = "Flip the top stock card face-up. Either meld it immediately onto the table with cards from your hand—or pass it to your opponent!",
        signatureRuleTitle = "Forced Melding & 11-Card Win Target",
        signatureRuleDetail = "Uniquely in Rummy history, you start with 10 cards and must meld ELEVEN cards! Even wilder: if you discard a card that legally fits your opponent's table melds, you may FORCE them to pick it up and meld it!",
        signatureExample = "Opponent has melded 4-5-6 of Swords. You discard 7 of Swords and shout 'Force!'—they MUST add 7 of Swords to their run and discard something from their hand!",
        scoringExample = "First player to lay down 11 melded cards wins the pot (if the stock runs out with no winner, it's a 'Cooncan' tie carrying over to double the next pot!).",
        strategyTip = "Use the 'Force' rule ruthlessly to break up your opponent's remaining 3-card plans in hand!",
        commonMistakes = listOf("Forgetting you need ELEVEN melded cards (10 starting + 1 drawn/flipped), not 10!", "Leaving an exposed 3-card meld open to being forced.")
    ),
    "omaha-hi-lo" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–9 players. Each player receives 4 private hole cards followed by 5 shared community cards (Flop, Turn, River) with 4 betting rounds.",
        turnExample = "Board shows 3♣-5♥-7♠-K♦-Q♣. Holding A♣-2♦-K♠-K♥, you use K♠+K♥ for Trip Kings (High) AND A♣+2♦ for a 7-5-3-2-A Low—scooping BOTH halves!",
        signatureRuleTitle = "Exact 2-Hole-Card Rule + 8-or-Better Split Pot",
        signatureRuleDetail = "You MUST use exactly 2 of your 4 hole cards + 3 board cards for your High hand, AND independently pick 2 hole + 3 board cards to make an unpaired 8-or-lower Low (A-2-3-4-5 best).",
        signatureExample = "If the board has only two cards 8-or-lower (e.g., 4-7-J-Q-K), NO Low hand can qualify—so the best High hand scoops 100% of the pot!",
        scoringExample = "Best High wins 50% of the Play-Chips pot, best qualifying 8-or-Better Low wins 50%; winning both halves is a 'Scoop'!",
        strategyTip = "Don't chase half the pot ('getting quartered' when tying the Low)! Favor 'two-way' hands like A-2-K-Q suited that can win High AND Low!",
        commonMistakes = listOf("Trying to play 1 hole card + 4 board cards (ALWAYS strictly 2 hole + 3 board!).", "Forgetting at least 3 unpaired cards of rank 8-or-lower must appear on the board for a Low to qualify.")
    ),
    "three-card-brag" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 3 face-down cards to 3–8 players after everyone posts an ante into the Play-Chips pot.",
        turnExample = "You stay 'Blind' (without peeking) and toss in 5 chips; your Seen opponent must pay 10 chips (2×) just to match your Blind bet!",
        signatureRuleTitle = "Prial of Threes Reigns + Blind vs. Seen Betting",
        signatureRuleDetail = "A Prial (3-of-a-kind) of 3-3-3 beats even A-A-A! Players who bet Blind pay half the stake of Seen players and cannot be forced to show until only two players remain.",
        signatureExample = "Two players remain: Seen player pays double the current bet to 'See'—both flip 3 cards; Running Flush A-2-3 beats K-Q-J Running Flush!",
        scoringExample = "Hand order: Prial (3-3-3 top, then A-A-A down to 2-2-2) > Running Flush > Run > Flush > Pair > High Card.",
        strategyTip = "Because 3-card hands are mostly High Card or Pair, staying Blind early puts huge mathematical pressure on Seen opponents!",
        commonMistakes = listOf("Thinking A-A-A beats 3-3-3 (in Three-Card Brag, 3-3-3 is the #1 supreme Prial!).", "Paying to See a Blind player on a marginal Pair instead of waiting for a Run or Flush.")
    ),
    "guts-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–10 players. Everyone antes Play-Chips into the pot and receives 2 (or 3) face-down cards.",
        turnExample = "On the simultaneous reveal signal, 3 players declare HOLD and 4 declare DROP. The 3 holders flip—the best hand takes the pot, and BOTH losers must match the full pot!",
        signatureRuleTitle = "Simultaneous Hold-or-Drop + Pot-Matching Penalty",
        signatureRuleDetail = "No drawn-out betting rounds: everyone chooses HOLD or DROP simultaneously! Every losing holder pays 100% of the pot into the next Deal, making pots snowball wildly!",
        signatureExample = "Pot is 30 chips; two players Hold. Pair of 9s beats A-K high: Pair of 9s wins 30 chips, and A-K must pay 30 chips to seed the next Deal!",
        scoringExample = "Lone holder wins the pot uncontested; if everyone Drops, cards re-deal with the same pot!",
        strategyTip = "When the pot grows huge, tighten your Hold threshold—matching a giant pot with Ace-High can wipe out your chip stack fast!",
        commonMistakes = listOf("Holding weak medium cards into a 6-player table where someone almost surely holds a Pair or Ace-high.", "Forgetting you pay the ENTIRE pot if you Hold and lose!")
    ),
    "zheng-shangyou" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly to 3–4 players. The holder of 3♦ leads the opening combination (usually containing 3♦).",
        turnExample = "Opponent leads 6-7-8-9-10 straight. You beat it with 7-8-9-10-J—or slam down four 5s (a Bomb!) to crush the combo and seize the lead!",
        signatureRuleTitle = "Mandatory Beat ('Run Fast') + Bombs & Spring Doubles",
        signatureRuleDetail = "Unlike casual climbing games where you can sandbag, classic Pao De Kuai requires you to beat the active play if able—and 4-of-a-kind Bombs smash any combo while awarding instant bonus points!",
        signatureExample = "You shed all 13 cards before Seat 3 ever plays a single card—triggering a 'Spring' that doubles Seat 3's card penalty!",
        scoringExample = "First player to 0 cards wins 1 point per rival leftover card (2× on Spring, plus Bomb bonuses).",
        strategyTip = "Clear out awkward low singles via Triple+Wings or long Straights early, saving your highest 2 or Bomb to guarantee the final lead!",
        commonMistakes = listOf("Holding back a playable higher card when mandatory-beat rules require you to play it.", "Breaking up a 4-of-a-kind Bomb unnecessarily early in the Deal.")
    ),
    "agonia-greek" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–6 players; flip 1 starter card face-up and leave the rest as Stock.",
        turnExample = "Center card is 7♥. You drop 7♣—stacking the draw penalty to +4 for the next Seat unless they also hold a 7!",
        signatureRuleTitle = "The Four Greek Action Ranks (7, 8, 9, Ace)",
        signatureRuleDetail = "7 = next player draws +2 (stackable with another 7!), 8 = you MUST play again immediately, 9 = skip the next Seat, Ace = wild suit change (playable on anything except an active 7 stack).",
        signatureExample = "You hold 8♦ and 4♦—drop 8♦ to take a bonus turn, then immediately play 4♦ to go out cleanly!",
        scoringExample = "Winner scores 0; rivals add leftover hand points (A=11, K/Q/J=10, 2–10=face). First player to hit 50 points loses the Match!",
        strategyTip = "Never leave an 8 as your very last card without a follow-up—playing an 8 alone forces you to draw a card instead of winning!",
        commonMistakes = listOf("Trying to win by dropping an 8 as your last card (you must play again or draw!).", "Holding onto an Ace too long and getting caught with an 11-point penalty when a rival goes out.")
    ),
    "pusoy-dos" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt all 13 cards to 4 players (or evenly for 2–3). The player holding 3♣ leads the very first play containing 3♣.",
        turnExample = "Opponent plays 2♥ as a single. You slam down 2♦—in Filipino Pusoy Dos, Diamonds outrank Hearts, Spades, and Clubs, so 2♦ is the unbeatable #1 card!",
        signatureRuleTitle = "Filipino Suit Hierarchy (♣ < ♠ < ♥ < ♦) & 2♦ King",
        signatureRuleDetail = "Ranks run 3 low up to 2 high, and ties break by Pusoy Dos' signature suit order: Clubs (lowest) < Spades < Hearts < Diamonds (highest)!",
        signatureExample = "Your 5-card Flush of Diamonds beats an Ace-high Flush of Spades; a Full House beats any Flush, and a 4-of-a-kind+1 beats any Full House!",
        scoringExample = "First player to shed all 13 cards wins the Deal; rivals count remaining cards (often doubled for unplayed 2s or 10+ cards left).",
        strategyTip = "Watch which 2s have been played—once 2♦ is gone, 2♥ becomes your guaranteed 'control card' to steal back the lead for your 5-card combos!",
        commonMistakes = listOf("Confusing Pusoy Dos suit order with Hong Kong Big Two (in Pusoy Dos, ♦ is HIGHEST and ♣ is lowest!).", "Passing too soon and getting trapped with 2s when someone sheds their final 5-card combo.")
    ),
    "samba-canasta" to PresetTutorialBlueprint(
        setupDetail = "3 decks with Jokers (162 cards!) dealt 15 cards each to 4 players in 2v2 teams, with 1 starter discard flipped face-up.",
        turnExample = "Draw 2 cards from Stock, meld 4♥-5♥-6♥-7♥-8♥-9♥-10♥ with ZERO wild cards—scoring a colossal 1,500-point Samba sequence!",
        signatureRuleTitle = "1,500-Point Natural Sequences ('Sambas') & 3-Deck Scale",
        signatureRuleDetail = "In addition to standard Red (+500) and Black (+300) rank Canastas (max 2 wilds), you can meld 3+ same-suit natural runs and extend them to 7 cards for a 1,500-point Samba!",
        signatureExample = "Your team needs 2 completed Canastas (or Sambas) before going out; one Samba (+1,500) plus a Red Canasta (+500) launches you straight past 2,000 bonus points!",
        scoringExample = "First team to 10,000 points wins! Initial meld minimums scale up to 150 points once your team passes 7,000.",
        strategyTip = "Freeze the discard pile with a wild card whenever opponents have big hands—and protect your natural suit runs from getting split into ordinary rank sets!",
        commonMistakes = listOf("Trying to put a Wild 2 or Joker into a Samba sequence (Sambas must be 100% natural!).", "Trying to go out with only 1 Canasta (Samba requires TWO completed Canastas/Sambas!).")
    ),
    "oklahoma-gin" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 10 cards each to 2 players, flipping 1 upcard face-up beside the Stock. That upcard's rank sets this Deal's Knock ceiling!",
        turnExample = "The initial upcard flips as 4♠: the max Knock deadwood for this Deal is ONLY 4 points—AND because it's a Spade, EVERY point scored doubles!",
        signatureRuleTitle = "Dynamic Upcard Knock Limit & Double-Point Spades",
        signatureRuleDetail = "Whatever card flips up sets the max Knock deadwood (2–9 = face value, 10/J/Q/K = 10, Ace = 0 Gin-Only!). If the upcard is a Spade, the entire Deal scores 2×!",
        signatureExample = "Upcard is A♦ → you CANNOT knock with 5 deadwood; you must reach 0 deadwood (Gin!) to end the Deal!",
        scoringExample = "Standard Gin (+25), Undercut (+25), and deadwood difference—multiplied by 2 whenever the opening upcard was a Spade!",
        strategyTip = "On low upcards (2, 3, 4) or Ace upcards, discard high cards (K/Q/J/10) immediately so you aren't caught with massive deadwood on a double-Spade Gin!",
        commonMistakes = listOf("Forgetting the Deal's custom Knock limit and trying to knock with 8 deadwood on a 4-upcard Deal.", "Ignoring a Spade upcard's 2× multiplier and playing too loosely.")
    ),
    "machiavelli-rummy" to PresetTutorialBlueprint(
        setupDetail = "Double 52-card pack (104 cards) dealt 15 cards each to 2–5 players. No discard pile—each turn you either play onto the table or draw 1 card.",
        turnExample = "Table has 7♥-8♥-9♥-10♥ and 7♣-7♦-7♠. You hold 10♣ and 10♦: split 10♥ off the run, pair it with your 10♣+10♦ into a legal 3-card Ten set, and shed 2 cards!",
        signatureRuleTitle = "Free Table-Meld Rearrangement (The Machiavelli Puzzle)",
        signatureRuleDetail = "On your turn you may break, shift, and recombine ANY melds already on the table—as long as EVERY remaining group on the table is a valid 3+ set or same-suit run when your turn ends!",
        signatureExample = "By sliding the 6♠ off a 4-card run (6♠-7♠-8♠-9♠) to join your 6♥ and 6♦, you legally empty your hand in one chain reaction!",
        scoringExample = "First player to shed their last card wins the Deal; opponents count leftover card points as penalties.",
        strategyTip = "Scan 4-card sets and 4+ card runs on the table every turn—their spare end cards are free 'building blocks' waiting to unlock your stranded cards!",
        commonMistakes = listOf("Trying to rearrange the table and accidentally leaving behind a 2-card orphan (all table melds must end at 3+ cards!).", "Forgetting to draw 1 card when you cannot play anything.")
    ),
    "seven-card-stud-hi-lo" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Everyone antes and receives 2 face-down hole cards + 1 face-up door card; lowest upcard posts the Bring-In.",
        turnExample = "By 7th street your 7 cards include A♣-2♣-3♣-4♣-5♣-K♦-9♠: your A-2-3-4-5 Straight Flush Scoops BOTH the High half AND the 8-or-Better Low half!",
        signatureRuleTitle = "Exposed Board Tracking + 8-or-Better Split Pot",
        signatureRuleDetail = "Across 5 betting streets (3rd through 7th), four of every player's 7 cards sit face-up! At showdown, best 5-card High takes 50% and best unpaired 8-or-lower Low takes 50% (if none qualifies, High scoops 100%).",
        signatureExample = "All three opponents show high Kings, Queens, and Jacks face-up—so your clean 7-6-4-3-A Low is virtually guaranteed at least half the pot!",
        scoringExample = "Best High = 50% of pot, best 8-or-Better Low (A-2-3-4-5 best) = 50%; Scoop = 100%!",
        strategyTip = "Start with 3 live low cards (A-2-3 through A-4-6, ideally suited!) that can scoop BOTH Low and a Straight/Flush High—avoid middling 9-10-J traps!",
        commonMistakes = listOf("Calling down to 7th street with a 9-high hand thinking it qualifies for Low (ONLY 8-or-lower qualifies!).", "Ignoring dead low cards folded face-up by other players.")
    ),
    "island-stud" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players vs. a Dealer hand. Post your Ante, receive 5 private cards, and inspect the Dealer's 1 face-up card.",
        turnExample = "Dealer shows 7♦. You look down at Pair of Jacks (J♠-J♥-9♣-5♦-2♠)—Raise 2× immediately! Dealer flips A-K-8-4-3 (qualifies!) and your Jacks win both Ante and Raise!",
        signatureRuleTitle = "Single-Decision Fold/Raise 2× & Dealer Ace-King Qualification",
        signatureRuleDetail = "No drawing or bluffing: peek your 5 cards and either Fold (losing Ante) or Raise 2× Ante. Dealer MUST hold Ace-King or better to qualify—if Dealer doesn't qualify, Ante pays 1:1 and Raise pushes!",
        signatureExample = "You hit a Full House and Dealer qualifies with a Pair of 4s: Ante pays 1:1 AND your 2× Raise pays a juicy 7:1 bonus!",
        scoringExample = "Qualifying Raise bonus ladder: Pair 1:1, Two Pair 2:1, Trips 3:1, Straight 4:1, Flush 5:1, Full House 7:1, Quads 20:1, Straight Flush 50:1, Royal 100:1!",
        strategyTip = "Follow the golden math rule: ALWAYS Raise any Pair or better, ALWAYS Fold weaker than A-K, and Raise A-K when your 3rd card matches or beats the Dealer's upcard!",
        commonMistakes = listOf("Raising weak Q-J-10 high hands hoping the Dealer won't qualify.", "Folding a low Pair (like 2-2) because it looks small—Pairs are profitable raises every single time!")
    ),
    "in-between-yablon" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–10 players. Everyone antes Play-Chips into a shared center pot; on your turn you receive 2 face-up 'post' cards.",
        turnExample = "Your posts are 3♥ and K♠ (a huge 9-rank spread!). You wager 20 chips from the pot and flip 8♣—strictly between 3 and K, so you pocket +20 chips!",
        signatureRuleTitle = "Bet Up to the Pot — Beware the Double-Fine Post Hit!",
        signatureRuleDetail = "Bet any amount up to the full pot that the 3rd card falls strictly between your two posts. Hit outside and pay your bet; hit EITHER post rank and pay DOUBLE your bet into the pot!",
        signatureExample = "Posts are 4♦ and Q♣. You bet 15 chips and flip 4♠ (a post hit!)—you owe 30 chips into the pot, making the next player's pot huge!",
        scoringExample = "Consecutive posts (e.g., 7-8) or paired posts auto-pass (or allow a High/Low guess); pot refills via antes whenever emptied.",
        strategyTip = "A spread of 7+ ranks (e.g., 3 to Jack) gives >50% winning odds—never bet big on narrow 2- or 3-rank gaps where the post-hit penalty crushes your expected value!",
        commonMistakes = listOf("Shouting 'Pot!' on a 5-to-10 spread (only 4 winning ranks out of 13—heavy underdog!).", "Forgetting to declare whether a first-card Ace is Low (1) or High (14) before seeing the 2nd post.")
    ),
    "bouillotte" to PresetTutorialBlueprint(
        setupDetail = "Stripped 20-card pack (A, K, Q, 9, 8 in all 4 suits) dealt 3 cards each to 4 players plus 1 face-up community 'Retourne' card after posting antes.",
        turnExample = "The Retourne card flips as Q♥. You hold Q♠-Q♦-Q♣—forming an unbeatable 4-of-a-kind 'Brélan Carré' of Queens!",
        signatureRuleTitle = "20-Card Stripped Deck, Retourne Card & Table Stakes",
        signatureRuleDetail = "Combine your 3 private cards with the shared Retourne card! With only 5 ranks in the deck, 3-of-a-kind ('Simple Brélan') and 4-of-a-kind ('Brélan Carré') clash constantly, with full all-in Table Stakes!",
        signatureExample = "No one holds a Brélan: your A♥ + K♥ + 9♥ (30 points in Hearts) beats your rival's A♠ + Q♠ + 8♠ (29 points in Spades)!",
        scoringExample = "Brélan Carré (4-of-a-kind) > Simple Brélan (3-of-a-kind, Aces highest) > Highest Point total in one suit (A=11, K/Q=10, pip=face).",
        strategyTip = "Whenever you hold a pair matching the face-up Retourne card, you already own a hidden Simple Brélan—value-bet boldly against single-suit point hands!",
        commonMistakes = listOf("Forgetting the Retourne card can pair with your hand to create a Brélan or Brélan Carré!", "Overvaluing a 2-card suit total when someone else is betting like they hold a Brélan.")
    ),
    "daifugo-tycoon" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (with 2 Jokers) dealt completely to 3–8 players. Normal rank order runs 3 (lowest) up to 2, then Joker (highest).",
        turnExample = "You hold four 5s—slam all four down at once to trigger a 'REVOLUTION!' Instantly, rank order flips upside-down so 3s now crush 2s!",
        signatureRuleTitle = "4-of-a-Kind Revolutions, 8-Stops & 3♠ Joker-Killers",
        signatureRuleDetail = "Playing 4 identical cards triggers a Revolution (inverting 3↔2 until another 4-of-a-kind flips it back!). Playing any 8 ('8-Giri') clears the pile immediately, and 3♠ kills a lone Joker!",
        signatureExample = "The reigning Tycoon drops a lone Joker to lock up the game—you calmly drop 3♠ ('Spade 3 Return!'), kill the Joker, and win!",
        scoringExample = "Finishing order assigns Daifugō (Tycoon) down to Daihinmin (Beggar); next Deal, Beggar hands their 2 best cards to Tycoon!",
        strategyTip = "Keep an 8 in reserve to guarantee a free lead-reset—and hold onto 3♠ whenever a Joker is still unaccounted for!",
        commonMistakes = listOf("Forgetting a Revolution is active and accidentally dumping your newly-powerful 3s!", "Finishing on a Joker or 2 in strict house rules (forbidden finish card triggers instant Demotion!).")
    ),
    "ocho-loco" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–8 players; flip 1 starter card face-up and leave the rest as Stock.",
        turnExample = "Center card is 2♠. Drop 2♦ to stack the penalty to +4 for the next player—or finish cleanly by playing an 8 to call your last card's suit!",
        signatureRuleTitle = "Latin Action Cards (8 Wild, 2 +2 Stack, J Skip, A Reverse) & '¡Última Carta!'",
        signatureRuleDetail = "Match rank or suit on the discard pile: 8 = wild suit change, 2 = +2 (stackable!), Jack = skip next Seat, Ace = reverse direction. Always announce '¡Última Carta!' on 1 card!",
        signatureExample = "You play A♥ to reverse direction away from a rival holding 1 card, buying yourself time to shed your last two Diamonds!",
        scoringExample = "Winner scores rivals' leftover card points (8=50, K/Q/J/10=10, 2–9=face) or play lowest-penalty cumulative scoring!",
        strategyTip = "Hold an 8 until your final 2–3 cards so you never get stuck drawing from the Stock—and watch rivals' hand sizes before reversing direction!",
        commonMistakes = listOf("Forgetting to tap the 'Last Card!' callout when dropping to 1 card (+2 penalty!).", "Wasting your Wild 8 early on Turn 1 when you had a regular matching suit card.")
    ),
    "macau-polish" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 players; flip 1 non-action starter card face-up to begin the discard pile.",
        turnExample = "Opponent drops K♥ (+5 cards!). You counter with K♠—deflecting +10 cards BACKWARD to the player who just attacked you!",
        signatureRuleTitle = "War Kings (K♥ +5 / K♠ -5), Jack Demands & 'Makao!'",
        signatureRuleDetail = "2=+2, 3=+3, K♥=+5 forward, K♠=+5 backward (all stackable on matching rank/suit!), 4=skip turn, Jack=demand any rank 5–10 for a full orbit, Ace=change suit!",
        signatureExample = "You drop J♣ and demand 'Sevens!'—every player around the table must play a 7 (or another Jack to override!) or draw 1 card!",
        scoringExample = "Shout 'Makao!' with 1 card left; first player to 0 cards wins the Deal (missed 'Makao!' costs +5 penalty cards!).",
        strategyTip = "Keep a 2, 3, or War King in your pocket as a defensive shield so you can deflect incoming draw chains instead of absorbing +6 or +10 cards!",
        commonMistakes = listOf("Trying to demand a 2, 3, 4, or face card with a Jack (Jacks may ONLY demand non-action ranks 5–10!).", "Forgetting to call 'Makao!' before dropping to 1 card.")
    ),
    "scum-warlords" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly to 3–8 players (3 low up to A, with 2 as the ultimate Pile-Clearing Bomb!).",
        turnExample = "Opponent plays pair of 9s. You play pair of 9s right on top—completing all FOUR 9s in a row, instantly Burning the pile and winning a fresh lead!",
        signatureRuleTitle = "4-of-a-Kind Pile Burns, Rank-Match Skips & Warlord Tax",
        signatureRuleDetail = "Beat the active combo with higher rank, OR match the exact rank to Skip the next Seat! Completing 4-of-a-kind across the pile (or dropping a 2) instantly Burns the pile and hands you the lead!",
        signatureExample = "You finish 1st (Warlord) and Seat 4 finishes last (Scumbag): next Deal, Scumbag hands you their two highest cards (like 2♠ and A♥) in exchange for your two worst!",
        scoringExample = "Play multi-Deal seasons tracking consecutive rounds spent on the Warlord throne!",
        strategyTip = "Pairs and triples are far harder to beat than singles—lead pairs early to empty low cards while saving a lone 2 to burn the pile right before your final combo!",
        commonMistakes = listOf("Burning your lone 2 on Turn 1 instead of saving it to seize control at the finish.", "Breaking up a strong triple into three awkward singles.")
    ),
    "hollywood-gin" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 10 cards each to 2 players—playing standard Gin Rummy on a special 3-column Hollywood Scorecard (Game 1, Game 2, Game 3)!",
        turnExample = "You win Deal 1 (+24 pts → Game 1 only). You win Deal 2 (+31 pts → Games 1 & 2!). You win Deal 3 with Gin (+45 pts → ALL THREE games simultaneously!)",
        signatureRuleTitle = "Three Parallel 100-Point Games on One Scorecard",
        signatureRuleDetail = "Each player's 1st winning Deal opens Game 1, 2nd winning Deal enters Games 1 & 2, and 3rd+ winning Deals score across ALL THREE columns at once—with +100 Game bonuses (+200 Shutouts) on each column!",
        signatureExample = "You finish Game 1 at 105–0 (Shutout = +200!) while already leading 76–0 in Game 2 and 45–0 in Game 3!",
        scoringExample = "Score each column to 100 pts (+100 Game, +200 Shutout, +25 per winning box) and sum all 3 columns when Game 3 finishes!",
        strategyTip = "Because your 3rd+ wins count TRIPLE across all three columns, play extra aggressively to deny your rival their 1st win (protecting Shutouts!) and knock sharply once all 3 columns are live!",
        commonMistakes = listOf("Forgetting that a single late Deal affects all open columns at once—an Undercut late in the match can swing 100+ total points across 3 games!", "Not tracking how close you are to 100 in Column 1 before risking a loose knock.")
    ),
    "remigio-spanish" to PresetTutorialBlueprint(
        setupDetail = "Two 54-card packs (108 cards with Jokers) dealt 10 cards each to 2–6 players; flip 1 discard starter face-up.",
        turnExample = "No one lays cards early! You quietly assemble 4♥-5♥-6♥-7♥, K♣-K♦-K♠, and 9♠-9♦-Joker—then drop all 10 cards at once to Close with 0 deadwood (-10 bonus)!",
        signatureRuleTitle = "All-At-Once Hand Closure & Instant-Win 10-Card Chinchón",
        signatureRuleDetail = "Unlike table-melding Rummy, you keep all melds hidden in hand until you can Close the entire Deal at once (0 deadwood = -10 pts, or ≤5 deadwood). A 10-card pure single-suit run ('Remigio/Chinchón') wins the ENTIRE Match instantly!",
        signatureExample = "You close with 0 deadwood (-10); Rival A is caught holding 42 unmatched points and Rival B holds 28—pushing Rival A near the 100-point elimination cap!",
        scoringExample = "Closer scores -10 (for 0 deadwood) or leftover deadwood; rivals score all unmelded cards (Joker=25, face=10). Last player under 100 wins!",
        strategyTip = "Watch every card opponents grab from the discard pile—if a rival takes two medium cards in a row, dump high face cards immediately before they Close!",
        commonMistakes = listOf("Holding onto 40+ points of unmelded Kings and Queens while an opponent is 1 card away from Closing.", "Trying to put 2 Jokers side-by-side in the same run (only 1 Joker per meld in classic Remigio!).")
    ),
    "bolivia-canasta" to PresetTutorialBlueprint(
        setupDetail = "Three 54-card packs (162 cards!) dealt 15 cards each to 4 players in 2v2 partnerships, with 1 starter discard flipped face-up.",
        turnExample = "You and your partner meld SEVEN wild cards together (five 2s + two Jokers)—completing a legendary 2,500-point Pure Wild-Card 'Bolivia' Canasta!",
        signatureRuleTitle = "2,500-Point Wild-Card 'Bolivias' & 1,500-Point Escaleras",
        signatureRuleDetail = "Bolivia lets you build THREE elite 7-card structures: Standard Red (+500) / Black (+300) Canastas, natural 7-card suit runs called Escaleras (+1,500), AND pure 7-card Wild-Card Bolivias (+2,500)!",
        signatureExample = "Your team needs at least 2 Canastas—including ONE Escalera—before going out; scoring a Bolivia (+2,500) + Escalera (+1,500) rockets you toward 15,000!",
        scoringExample = "First team to 15,000 points wins! Beware unplayed Black Threes stuck in hand at Deal end (-100 points each!).",
        strategyTip = "Don't waste your wild 2s and Jokers patching weak 3-card sets early—pool them with your partner to threaten a massive 2,500-point Bolivia!",
        commonMistakes = listOf("Forgetting to get rid of Black Threes before someone goes out (each leftover Black Three costs -100!).", "Trying to go out without completing at least one Escalera sequence.")
    ),
    "andar-bahar" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–10 players. Dealer flips 1 center target card ('Joker' / Middle Card) face-up, then everyone places Play-Chips wagers on Andar (Inside) or Bahar (Outside).",
        turnExample = "Center card flips as 8♥. Players place chips on Andar or Bahar; Dealer deals alternating cards left and right—on the 9th card, 8♣ lands on Andar and every Andar bet wins!",
        signatureRuleTitle = "Pure 50/50 Alternating Match Suspense (Andar vs. Bahar)",
        signatureRuleDetail = "No hand-ranking tables to memorize! Once wagers lock, cards flip alternating onto Andar and Bahar until ANY suit of the center card's rank appears—paying winners immediately!",
        signatureExample = "Center card is K♠ (black → Andar deals first!). Four cards deal quickly and K♦ hits Bahar—Bahar backers collect 1:1 payouts!",
        scoringExample = "Correct prediction wins 1:1 Play-Chips (or 0.9:1 on the first-dealt side in balanced house rules); play quick multi-round streaks!",
        strategyTip = "Manage your Play-Chips stack across quick streaks—since every round is independent and fast, flat-betting keeps you in the action longest!",
        commonMistakes = listOf("Chasing losses by doubling bets after a 3-round streak (each shuffled Deal is completely independent!).", "Confusing which side receives the first dealt card when balancing 0.9:1 vs. 1:1 payouts.")
    ),
    "dhumbal-jhyap" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 players; flip 1 card face-up beside the Stock. Card values: A=1, 2–10=face, J=11, Q=12, K=13.",
        turnExample = "You hold K♠-K♥-K♦, 2♣, and A♥ (42 pts!). Drop ALL THREE Kings at once and draw 1 low card (3♦)—instantly collapsing your hand from 42 down to 6 points!",
        signatureRuleTitle = "Multi-Card Shedding + Calling 'Jhyap!' at ≤5 Points",
        signatureRuleDetail = "On your turn drop 1 card, a pair/set, or a 3+ same-suit run, then draw 1 card (from Stock OR the previous player's discard). Once your hand totals ≤5 points, call 'Jhyap!' to trigger showdown!",
        signatureExample = "You hold A♠ + 2♥ + 2♦ (= 5 pts) and shout 'Jhyap!'—everyone flips! Seat 2 holds 4 pts (beats you!) → YOU pay the undercut penalty while Seat 2 scores 0!",
        scoringExample = "Lowest hand scores 0; rivals add their hand totals. Failed Jhyap caller absorbs the whole table's sum (or +30 penalty)!",
        strategyTip = "Whenever you hold 5 points on Turn 4+ and an opponent has only 1–2 cards left, be cautious—wait to trim to 1–3 points before calling Jhyap so you don't get undercut!",
        commonMistakes = listOf("Calling Jhyap at 5 points when a rival with 1 card left obviously holds an Ace, 2, or 3!", "Forgetting you can pick up the discard the previous player JUST dropped (if it completes a pair or run!).")
    ),
    "matatu-uganda" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–6 players; flip 1 starter discard AND place 1 face-up 'Kikopo' (Cutter) card sticking out under the Stock!",
        turnExample = "The Kikopo Cutter card is 4♥ (Hearts!). You hold 7♥ and only 5 leftover points while opponents still hold 45+ points—drop 7♥ to end the round IMMEDIATELY and win on low points!",
        signatureRuleTitle = "The 'Kikopo' Cutter Card (7 of Cutter Ends the Round!)",
        signatureRuleDetail = "Standard East African matching (2=+2 draw, J/8=Jump, A=change suit) PLUS Uganda's iconic Cutter twist: playing the 7 of the Cutter suit immediately halts the Deal and awards victory to the lowest hand total!",
        signatureExample = "You play A♠ to switch the suit to Diamonds, then shed your last card on the next turn—winning cleanly before anyone can drop the 7 Cutter!",
        scoringExample = "First to 0 cards wins immediately; if halted by the 7 of Cutter (or empty Stock), lowest card-point sum wins!",
        strategyTip = "Pay attention to the Cutter suit from Turn 1—if you draw the 7 of Cutter, shed your high face cards first, then drop the 7 of Cutter to steal the round!",
        commonMistakes = listOf("Playing the 7 of Cutter while YOU are still holding the highest hand points!", "Forgetting Aces let you call any suit (or deflect a 2 draw under classic house rules).")
    ),
    "inter-cameroon" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5–7 cards each to 2–7 players; flip 1 starter card face-up and leave the rest as Stock.",
        turnExample = "Center card is 7♦ (+2!). You drop 7♠ (+4!) and the next player drops 7♥ (+6!)—forcing Seat 4 to draw 6 cards!",
        signatureRuleTitle = "Stackable 7s (+2), Skip Aces, 20-Point Wild Jacks & 151 Limit",
        signatureRuleDetail = "Match rank or suit: 7 = +2 (stackable!), Ace = skip next Seat, Jack = wild suit change (playable on any non-7 card!). Every Deal winner scores 0 while rivals add leftover points toward the 151 elimination ceiling!",
        signatureExample = "Seat 2 goes out while you're still holding a Jack (20), Ace (11), and King (10) = +41 penalty points toward 151!",
        scoringExample = "J=20, A=11, K/Q/10=10, 2–9=face. Crossing 151 points eliminates you; last survivor wins!",
        strategyTip = "Because Wild Jacks carry a steep 20-point penalty if stuck in hand, don't hoard two Jacks late—use one proactively to steer the suit into your winning hand!",
        commonMistakes = listOf("Getting caught holding a 20-point Jack when an opponent has 1 card left.", "Trying to block a stacked 7 (+2/+4) with a Jack instead of another 7.")
    ),
    "tuta-moroccan" to PresetTutorialBlueprint(
        setupDetail = "40-card Moroccan/Spanish pack (Coins, Cups, Swords, Batons; 1–7, 10=Sota, 11=Caballo, 12=Rey) dealt 4–5 cards each to 2–6 players!",
        turnExample = "Center card is 2 of Cups ('Hez 2!'). You drop 2 of Swords ('Hez 4!')—forcing your neighbor to either drop another 2 or pick up 4 cards!",
        signatureRuleTitle = "40-Card Spanish Deck Action Ranks (2=Hez2, 1=Skip, 7=Wild Suit)",
        signatureRuleDetail = "With 8s and 9s removed from the 40-card Spanish deck, THREE signature action cards drive every turn: 2 = Hez2 (+2 stackable draw!), 1 (Ace) = Skip next Seat, and 7 = Wild Suit Call!",
        signatureExample = "You drop 7 of Batons on Swords, call 'Coins!', and empty your final Coin card on your very next turn!",
        scoringExample = "First player to shed all cards wins the Deal (best of 3 or 5 Deals wins the café Match!).",
        strategyTip = "Hold a 2 or a 7 as insurance whenever an opponent drops to 1–2 cards—hitting them with a Hez2 right before they finish can flip the whole game!",
        commonMistakes = listOf("Trying to play an 8 as wild (there are NO 8s in a 40-card Moroccan deck—SEVENS are the wild suit-changers!).", "Forgetting that 1 (Ace) skips the next player's turn.")
    ),
    "chahar-barg-persian" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–7 players; flip 1 starter card face-up beside the Stock.",
        turnExample = "Center card is 7♣ (+2!). You drop 7♥ (+4!), then on your next turn play 8♥ (play again!) followed by 3♥ to shout 'Tak Kart!' (1 card left)!",
        signatureRuleTitle = "Persian Action Suite (7 +2, 8 Repeat, A Skip, 10 Reverse, J Wild)",
        signatureRuleDetail = "Five ranks carry powers: 7 = +2 stackable draw, 8 = take another turn immediately, Ace = skip next Seat, 10 = reverse turn order, and Jack = wild suit change!",
        signatureExample = "You hold 8♠ and J♦ as your final two cards: play 8♠ (repeat turn!) and immediately drop J♦ to win in one unstoppable combo!",
        scoringExample = "First player to 0 cards wins the Deal (remember to call 'Tak Kart!' on 1 card!).",
        strategyTip = "Never finish on a lone 8 without a second card in hand—playing an 8 requires you to play again or draw!",
        commonMistakes = listOf("Forgetting 10s reverse play direction around the table.", "Forgetting to tap 'Last Card!' ('Tak Kart!') when dropping down to 1 card.")
    ),
    "marriage-nepali" to PresetTutorialBlueprint(
        setupDetail = "Triple 52-card pack (156 cards!) dealt 21 cards each to 2–5 players. One secret 'Tiplu' card is placed face-down—nobody can peek it until they 'Go Seen'!",
        turnExample = "You lay down THREE pure sequences (e.g., 3♥-4♥-5♥, 7♠-8♠-9♠, J♣-Q♣-K♣) to 'Go Seen!'—now you peek the Tiplu (say 8♦), revealing all 8♦s, 9♦s (Poplu), and 7♦s (Jhiplu) as wild Maal treasures!",
        signatureRuleTitle = "Going 'Seen' (3 Pure Runs), Secret Tiplu Wildcards & Maal Treasures",
        signatureRuleDetail = "Until you meld 3 pure natural sequences (or 8 tunnels/dublee pairs), you are 'Unseen' and CANNOT see the Tiplu wildcard! Once Seen, Tiplu, Poplu (+1), Jhiplu (-1), and Alter cards act as wildcards and score massive Maal points!",
        signatureExample = "You hold Tiplu (8♦) + Poplu (9♦) + Jhiplu (7♦) together—a royal 'Marriage' worth 100 Maal points on top of finishing all 21 cards!",
        scoringExample = "Winner collects everyone's Maal differential PLUS 3 points from each Seen rival and 10 points from every Unseen rival!",
        strategyTip = "Race to form 3 pure sequences FIRST so you unlock the Tiplu wildcard early—staying Unseen while a rival finishes costs a painful 10-point fee AND hides your Maal cards!",
        commonMistakes = listOf("Using a wildcard inside your first 3 opening sequences (they MUST be 100% pure natural same-suit runs!).", "Forgetting to check for 'Tunnela' (3 identical cards of exact same rank AND suit across the 3 decks!).")
    ),
    "hand-rummy-levant" to PresetTutorialBlueprint(
        setupDetail = "Two 54-card packs (108 cards with 4 Jokers) dealt 14 cards each to 2–4 players (15 to the first leader); flip 1 starter discard face-up.",
        turnExample = "You keep all 14 cards hidden until Turn 9, when you assemble 4♥-5♥-6♥-7♥, 9♦-10♦-J♦, Q♥-Q♦-Q♥, and A♥-A♦-A♦ + discard a Joker—closing with a 2× Joker-Finish 'Hand' (-60 pts)!",
        signatureRuleTitle = "Secret 14-Card All-At-Once Finish & 2× Color / Joker Hands",
        signatureRuleDetail = "Nobody melds onto the table mid-Deal! Build sets (distinct suits) and same-suit runs secretly in hand until all 14 cards fit cleanly in one sweep—scoring -30 (or -60 with 2× rival penalties for a Color Hand or Joker Finish)!",
        signatureExample = "You finish with a standard Hand (-30 pts); Rival A holds 38 deadwood (+38) and Rival B holds 52 (+52). Lowest total after 5 Deals wins!",
        scoringExample = "Winner = -30 (normal) or -60 (Color Hand / Joker Finish); rivals add unmelded deadwood (doubled on special finishes!).",
        strategyTip = "Don't pass up a clean normal -30 finish chasing a risky Color Hand—if an opponent closes while you're holding 60+ deadwood, it can swing 120 points!",
        commonMistakes = listOf("Putting two identical cards (like two Q♥s from the double deck) into the same 3-of-a-kind set (suits in a set must be distinct!).", "Waiting too long to shed high face cards when opponents are drawing from the discard pile.")
    ),
    "tranca-brazil" to PresetTutorialBlueprint(
        setupDetail = "Two 52-card packs (104 cards, NO Jokers—only Twos are wild!) dealt 11 cards each to 4 players (2v2 teams) PLUS two 11-card reserve 'Mortos'!",
        turnExample = "The discard pile has grown to 9 juicy cards! Before opponents can scoop it, drop 3♠ (a Black Three!) to LOCK ('trancar') the pile so the next player cannot buy it!",
        signatureRuleTitle = "Black Three 'Tranca' Locks, Meld-to-Scoop & 11-Card Mortos",
        signatureRuleDetail = "To pick up the discard pile, you MUST immediately meld its top card with 2 matching cards from your hand—and dropping a Black Three (3♠/3♣) locks the pile! Empty your first 11 cards to claim your team's 11-card Morto!",
        signatureExample = "Your team finishes a Clean Canasta (+200), a Dirty Canasta (+100), claims the Morto, and banks two Red Threes (+200) → huge leap toward 3,000!",
        scoringExample = "Clean Canasta = +200, Dirty = +100, Red Three = +100 (each!), Going Out = +100, plus individual card values; first team to 3,000 wins!",
        strategyTip = "Always drop a Black Three whenever the discard pile grows past 5–6 cards—denying rivals a 10-card scoop wins more games than any single meld!",
        commonMistakes = listOf("Trying to scoop the discard pile without being able to meld its TOP card immediately!", "Forgetting you must claim your Morto and complete at least one Canasta before going out.")
    ),
    "pife-cacheta" to PresetTutorialBlueprint(
        setupDetail = "Two 52-card packs (104 cards) dealt 9 cards each to 2–8 players. Flip 1 'Vira' card face-up beneath the Stock: the NEXT rank up of the SAME color becomes Wild!",
        turnExample = "The Vira flips as 9♣ (black!). Instantly BOTH 10♣ and 10♠ are wild 'Curingas'! You assemble 4♥-5♥-6♥, K♣-K♦-10♠(wild), and 2♠-2♥-2♦—and shout 'BATI!'",
        signatureRuleTitle = "Dynamic 'Vira' Wildcards & Blazing-Fast 9-Card 'Bati!' Melds",
        signatureRuleDetail = "With only 9 cards in hand, you only need THREE crisp 3-card sets or runs to go out! Watch the flipped Vira card closely—the next rank up in the same color (e.g., Vira 5♦ → 6♦ & 6♥) is Wild!",
        signatureExample = "On Turn 4 you draw the 7♠ you needed, complete your 3rd trio, and call 'Bati!'—every other seat loses 1 life token!",
        scoringExample = "Every non-winner loses 1 life token (last player with life tokens remaining wins the pot!).",
        strategyTip = "Because Deals end in 3–6 turns, grab ANY helpful discard immediately and never split a completed 3-card meld unless it wins on that exact turn!",
        commonMistakes = listOf("Forgetting which two cards are Wild from the current Deal's Vira indicator!", "Trying to form a 4-card set + 5-card run without noticing all 9 cards must fit cleanly into valid 3+ melds.")
    ),
    "manila-holdem" to PresetTutorialBlueprint(
        setupDetail = "32-card stripped deck (7, 8, 9, 10, J, Q, K, A only!) for 2–8 players. Deal 2 private hole cards each + 1 face-up center card!",
        turnExample = "You hold A♠-K♠ and the 5 community cards flip one-by-one: 9♠, 7♠, J♣, 9♥, 10♠! You use BOTH hole cards + 3 board cards for an Ace-High Flush—BEATING Seat 2's Full House!",
        signatureRuleTitle = "Use BOTH Hole Cards, 5 Single-Card Streets & Flush BEATS Full House!",
        signatureRuleDetail = "Unlike Texas Hold'em: 1) you MUST use BOTH hole cards + exactly 3 community cards, 2) the 5 board cards flip ONE AT A TIME across 5 betting streets, 3) FLUSH BEATS FULL HOUSE, and 4) A-7-8-9-10 is NOT a straight!",
        signatureExample = "Seat 1 flips K-K-K-7-7 (Full House), but your 8♥-Q♥ hits a Heart Flush on Street 5 and scoops the entire pot!",
        scoringExample = "Straight Flush > Quads > FLUSH > Full House > Straight > Trips > Two Pair > One Pair!",
        strategyTip = "Suited high-card pairs (A-K, K-Q, Q-J suited) are gold in Manila because Flushes beat Full Houses and you must always play both hole cards!",
        commonMistakes = listOf("Thinking a Full House beats a Flush (in 32-card Manila, Flush ALWAYS beats Full House!).", "Trying to play only 1 hole card with 4 board cards (you MUST use BOTH hole cards!).")
    ),
    "cincinnati-liz" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players. Deal 5 private cards to every player PLUS 5 face-down community cards in a row across the center!",
        turnExample = "Board cards #1 (Q♣) and #2 (9♦) flip with betting rounds. Then the MIDDLE card (#3) flips as 7♠—instantly making ALL SEVENS WILD for the entire table!",
        signatureRuleTitle = "5 Private + 5 Board Cards & The Wild Middle Card ('Liz')!",
        signatureRuleDetail = "Board cards turn face-up one by one with a betting round after each. The 3rd (middle) community card designates its rank as WILD for everyone—combine any 5 of your 10 available cards (5 hole + 5 board)!",
        signatureExample = "You hold two 7s and three Kings—when a 7 flips in the center slot, you suddenly hold FIVE KINGS (Five-of-a-Kind beats Straight Flush!)!",
        scoringExample = "Five-of-a-Kind > Straight Flush > Quads > Full House > Flush > Straight; best 5-card hand wins the pot!",
        strategyTip = "Stay cautious before Card #3 flips—once the middle wild rank is revealed, re-evaluate immediately because a mere Two Pair rarely wins a 10-card wild showdown!",
        commonMistakes = listOf("Over-betting a simple Flush or Straight after the middle card makes 4 cards wild across everyone's 10-card pools!", "Forgetting Five-of-a-Kind is legal and beats a Straight Flush.")
    ),
    "anaconda-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players. Ante into the pot and receive 7 private cards—get ready for 3 passing rounds followed by Roll-Your-Own Stud!",
        turnExample = "After passing 3 left, passing 2 left, and passing 1 left, you hold a hidden Full House! You bury 2 junk cards, order your 5 cards so the pair flips first, and slow-play opponents across 4 betting streets!",
        signatureRuleTitle = "Pass 3 → Pass 2 → Pass 1 & Roll-Your-Own Card Reveals!",
        signatureRuleDetail = "Bet, pass 3 unwanted cards left; bet, pass 2 left; bet, pass 1 left; discard 2 down to 5 cards! Then lock your 5 cards' reveal order—flipping 1 card face-up per betting round until showdown!",
        signatureExample = "You reveal K♠, then Q♠, then J♠—looking like a Flush draw—before flipping K♥ and K♦ on Streets 4 & 5 for a crushing Full House!",
        scoringExample = "Best 5-card Poker hand (or High-Low split by house rule!) wins the massive multi-street pot!",
        strategyTip = "NEVER pass 3 cards of the same suit or connected ranks to your left neighbor—break up potential Flushes and Straights in the cards you pass!",
        commonMistakes = listOf("Passing three matching Hearts left and handing your neighbor an effortless Flush!", "Showing your strongest pair on Flip #1 and scaring every opponent into folding immediately.")
    ),
    "bull-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players. Deal 3 cards FACE DOWN to each player—arrange them in permanent left-to-right order (Slot 1, Slot 2, Slot 3) BEFORE seeing any up-cards!",
        turnExample = "You hide A♠ in Slot 3 and 2♣ in Slot 1. Over 4 up-card streets you catch 3♦-4♥-5♠-A♦—now you reveal Slot 1 (2♣!), locking in an unbeatable A-2-3-4-5 Wheel Low while threatening Trips/Aces High!",
        signatureRuleTitle = "Locked 3-Down Order, 4 Up-Cards & Slow-Rolling Your Down Cards!",
        signatureRuleDetail = "After locking your 3 down-cards' order, bet across 4 face-up cards (1 per round). Then EVERY player flips Down Card #1 (bet!), Down Card #2 (bet!), and finally Down Card #3 for a dramatic High-Low showdown!",
        signatureExample = "Seat 2 goes all-in for High with a Flush, while your hidden Wheel (A-2-3-4-5) splits 50% of the huge pot—or scoops when High folds!",
        scoringExample = "Best 5-of-7 High hand takes 50% and lowest 5-of-7 Low hand takes 50% (same player can Scoop both halves!).",
        strategyTip = "Put your most deceptive or decisive card in Slot 3 (revealed last!) so opponents can't tell whether you're chasing High, Low, or a Scoop until the final bet!",
        commonMistakes = listOf("Forgetting you CANNOT reorder your 3 down cards once the first up-card is dealt!", "Chasing only a weak Low when two opponents are showing clean low boards.")
    ),
    "go-boom" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–6 players; place the remaining pack face-down as the Stock.",
        turnExample = "Seat 1 leads the Jack of Diamonds (J♦). You have no Diamonds, so you play J♠ (matching rank!)—avoiding a draw while Seat 3 takes the lead with A♦!",
        signatureRuleTitle = "Match Suit OR Rank — Highest of the LED Suit Leads Next!",
        signatureRuleDetail = "Each player must follow the led card's SUIT or RANK—if you hold neither, draw from the Stock until you find a match! Only cards matching the LED SUIT can win the trick and earn the next lead!",
        signatureExample = "You lead K♣ (winning the trick!), then drop your final card 4♣ on the next lead to shout 'Go Boom!' and collect 47 points from rivals' hands!",
        scoringExample = "First player out collects all leftover opponent cards (Face=10, Ace=1, 2–10=pip value)!",
        strategyTip = "Dump high 10s and Face cards early—and use off-suit rank matches to shed awkward cards without winning unwanted leads!",
        commonMistakes = listOf("Thinking playing an off-suit Ace matching an Ace lead wins the trick (only the highest card of the LED SUIT wins the lead!).", "Forgetting to draw until playable when holding neither the led suit nor led rank.")
    ),
    "page-one" to PresetTutorialBlueprint(
        setupDetail = "53-card pack (52 + 1 Joker!) dealt 4 cards each to 2–6 players; remaining cards form the Stock.",
        turnExample = "Seat 1 leads 8♥. You hold no Hearts and no Joker, so you draw from the Stock until a Heart arrives—then next trick you drop the unbeatable JOKER to seize control!",
        signatureRuleTitle = "4-Card Start, Forced Suit Draws, Unbeatable Joker & Calling 'Page One!'",
        signatureRuleDetail = "Follow the led suit if able (the Joker beats EVERY card and can be played anytime!), otherwise draw from Stock until you draw that suit. Shout 'Page One!' when down to 1 card—emptying your hand wins!",
        signatureExample = "Holding only K♠ and the Joker, you win Trick 3 with the Joker, call 'Page One!', and drop K♠ uncontested for the win!",
        scoringExample = "First player to shed their final card wins the Deal immediately!",
        strategyTip = "Hold the Joker until you're down to 2 cards so you can guarantee the final lead—and lead suits where opponents recently had to draw!",
        commonMistakes = listOf("Burning the Joker on Trick 1 instead of saving it to clinch the endgame!", "Forgetting to call 'Page One!' when dropping to your last card.")
    ),
    "hollywood-eights" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 players; turn 1 Starter card face-up (burying any 8) and open a 3-column Hollywood scorecard!",
        turnExample = "You win your 3rd Deal of the session for 34 points—those 34 points record simultaneously in Game 1, Game 2, AND Game 3 at once!",
        signatureRuleTitle = "Wild 8s + Three-Column Cascading Hollywood Scoring!",
        signatureRuleDetail = "Play classic Crazy Eights (match suit or rank; 8s are wild suit-changers!). Your 1st win enters Game 1, your 2nd win enters Games 1 & 2, and your 3rd+ wins score in ALL THREE 100-point columns simultaneously!",
        signatureExample = "You close out Game 1 at 108 pts while already sitting at 74 in Game 2 and 40 in Game 3!",
        scoringExample = "Leftover rival cards score: 8=20 pts, Ace=15, Face=10, 2–10=pip value; first to 100 wins each open game column!",
        strategyTip = "Shed 8s (20 pts) and Aces (15 pts) before an opponent goes out—giving away 45 points on a rival's 3rd win hurts across THREE columns at once!",
        commonMistakes = listOf("Holding onto an Ace (15 pts!) when a rival drops to 1 card.", "Forgetting that in Hollywood Eights, Eights count 20 points (not 50) and Aces count 15!")
    ),
    "arlington-rummy" to PresetTutorialBlueprint(
        setupDetail = "105-card pack (two 52-card decks + 1 Joker; all 2s & Joker wild!) dealt 13 cards each to 2–4 players (solo or 2v2). Notice: there is NO discard pile!",
        turnExample = "An opponent melded 9♠-10♠-2♥(wild)-Q♠ on the table. You hold the natural J♠—swap your J♠ straight into their meld to STEAL their wild 2♥ into your hand and go out!",
        signatureRuleTitle = "Zero Discard Pile, Stealing Opponent Wilds & Escalating 7-Hand Bonuses!",
        signatureRuleDetail = "Draw 1 card from the Stock each turn—you NEVER discard! Reduce your hand strictly by melding sets/runs, laying off, or swapping a natural card to steal any 2 or Joker acting as a wild in an opponent's meld!",
        signatureExample = "You meld your final card on Hand 4 ('Rummies!') for a +200 hand bonus PLUS 145 melded card points!",
        scoringExample = "Meld card points + escalating Rummy bonuses (+100 Hands 1–3, +200 Hand 4, higher later) across 7 Hands!",
        strategyTip = "Avoid exposing wild 2s in easy-to-replace run slots early—if an opponent holds the exact natural card, they'll swipe your wild right off the table!",
        commonMistakes = listOf("Trying to discard at the end of your turn (Arlington has NO discard pile—you simply end your turn after melding or passing!).", "Trying to steal a 2 that was melded naturally inside a set of 2s (only WILD 2s/Jokers can be stolen!).")
    ),
    "knock-rummy" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–6 players (10 cards each for 2 players, 7 for 3–4, 6 for 5–6). Flip 1 upcard beside the Stock—ZERO table melding during play!",
        turnExample = "On Turn 3 you hold a 3-card run (4♥-5♥-6♥) and just 11 deadwood—you KNOCK immediately before opponents finish their sets and sweep +38 points!",
        signatureRuleTitle = "Knock on ANY Turn (No 10-Point Limit!) & Secret Hands!",
        signatureRuleDetail = "Draw 1 from Stock or Discard and discard 1—never lay melds onto the table! On ANY turn before discarding, you may KNOCK regardless of your deadwood total (even 20+!) to force an immediate deadwood showdown!",
        signatureExample = "You Knock with 8 deadwood vs. rivals holding 24, 19, and 31 → you collect (16 + 11 + 23) = +50 points in one swift strike!",
        scoringExample = "Knocker collects deadwood difference from every rival (+25 for Going Rum with 0 deadwood); tie or lower rival hand undercuts Knocker for +10 penalty!",
        strategyTip = "Knock aggressively on Turns 2–4 whenever your deadwood drops under 15—waiting too long for 'Rum' invites someone else to knock first!",
        commonMistakes = listOf("Waiting until you hit ≤10 deadwood like Gin Rummy (in Knock Rummy, you can Knock at ANY deadwood count!).", "Knocking late with 18 deadwood and eating a painful +10 Undercut from a player quietly holding 6!")
    ),
    "queen-city-rum" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–6 players (10 for 2 players). Flip 1 upcard beside the Stock—no partial melds allowed until you Go Rummy!",
        turnExample = "You hold K♠-K♥-K♦ (30 pts!) and 10♣-J♣-Q♣-K♣ (40 pts!)—you Go Rummy all at once and collect YOUR OWN 70-point hand from EVERY opponent at the table!",
        signatureRuleTitle = "Go Rummy All At Once & Collect YOUR OWN Hand's Value!",
        signatureRuleDetail = "Unlike standard Rummy, you CANNOT lay partial melds—wait until ALL 7 (or all 8!) cards meld together! And when you go out, every opponent pays YOU the point value of YOUR OWN melded hand (never double)!",
        signatureExample = "Going out with K-Q-J-10♠ + Q♥-Q♦-Q♣ pays 70 points FROM EACH OPPONENT (210 points in a 4-player game!)—beating a low A-2-3 meld by miles!",
        scoringExample = "Face=10, Ace=1, 2–10=pip value; winner collects their OWN hand total from every opponent!",
        strategyTip = "Hold high Kings, Queens, Jacks, and 10s to build lucrative melds—in Queen City Rum, big cards are your jackpot, not deadwood danger!",
        commonMistakes = listOf("Dumping Kings and Queens early out of Gin Rummy habit (high cards boost YOUR OWN winning payout!).", "Trying to lay down a single 3-card meld before your whole hand is ready.")
    ),
    "sviten-special" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–6 players. Deal 5 private hole cards each, bet Pre-Flop, then flip a 3-card Flop followed by a post-flop Draw round!",
        turnExample = "You hold K♠-K♥-Q♠-J♠-9♦ on a Q♥-10♠-2♣ Flop. You keep K-K-Q-J and draw 1 card—the dealer flips it FACE UP as A♠! You accept A♠, locking in BOTH a Pair-of-Kings/Ace-high Draw hand AND a nut Royal/Flush Omaha draw!",
        signatureRuleTitle = "5-Card Draw + 5-Card Omaha Split Pot & Face-Up Single-Card Draw!",
        signatureRuleDetail = "After Flop betting, each player discards 0–5 hole cards and draws replacements (if drawing exactly 1 card, it's dealt FACE UP—keep it or decline it for a blind card!). After Turn & River, the pot splits 50/50: Half to Best 5-Card Draw hand (hole cards ONLY!), Half to Best Omaha hand (EXACTLY 2 hole + 3 board cards!).",
        signatureExample = "Your 5 hole cards make a pat Flush (winning the Draw half) while two of those cards pair the River for a Full House (winning the Omaha half—TOTAL SCOOP!)!",
        scoringExample = "Pot splits 50% Best 5-Card Draw + 50% Best Omaha (2 hole + 3 board); winning both scoops 100%!",
        strategyTip = "Look for 'two-way' hands during the Draw—keeping a strong pat 5-Card Draw hand (Trips or Straight) that ALSO connects nicely with the Flop puts you in prime scoop position!",
        commonMistakes = listOf("Forgetting the strict Omaha rule (you MUST use EXACTLY 2 hole cards + 3 board cards for the Omaha half!).", "Throwing away a strong pat Draw hand like Two Pair or Trips just to chase a thin Omaha flush.")
    ),
    "follow-the-queen" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players, dealt classic 7-Card Stud style: 2 face-down + 1 face-up on 3rd Street, then 3 more face-up streets and 1 final face-down River card!",
        turnExample = "On 4th Street, Seat 2 catches Q♥ and Seat 3 receives 6♣ right after—instantly making Queens AND 6s WILD! On 6th Street, Seat 4 catches Q♠ followed by J♦—now 6s lose their magic and Jacks take over as wild!",
        signatureRuleTitle = "Queens Are Always Wild — Plus Whatever Face-Up Rank Follows the Latest Queen!",
        signatureRuleDetail = "Every Queen is always wild. Whenever ANY face-up Queen is dealt, the VERY NEXT face-up card dealt sets the table's active second wild rank! Every subsequent face-up Queen overwrites the previous wild rank immediately!",
        signatureExample = "Holding a pair of Jacks in the hole, a late 6th-Street Queen followed by a Jack suddenly gives you FOUR wild Jacks and a monster Five-of-a-Kind!",
        scoringExample = "Standard Poker showdown (including Five-of-a-Kind above Straight Flush!) sweeps the pot!",
        strategyTip = "Never fall completely in love with a temporary wild rank on 4th Street—if 3 Queens are still unseen in the deck, another Queen can flip the whole board on 5th or 6th Street!",
        commonMistakes = listOf("Thinking a Queen dealt face-DOWN changes the wild card (ONLY face-up Queens shift the wild rank!).", "Forgetting that if the very last face-up card of the Deal is a Queen, ONLY Queens are wild!")
    ),
    "baseball-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players, dealt classic 7-Card Stud style (2 down, 4 up, 1 down) with two permanent wild ranks: 3s ('3 strikes') and 9s ('9 innings')!",
        turnExample = "On 4th Street you peel a face-up 4♦ ('Ball Four—Take a Base!') and immediately receive an extra face-down bonus card—giving you 8 total cards to form your best 5-card hand!",
        signatureRuleTitle = "3s & 9s Wild, Face-Up 3 Buys the Pot, Face-Up 4 Earns a Free Card!",
        signatureRuleDetail = "Every 3 and 9 is wild! If dealt a 3 FACE UP, you must either match the entire current pot to keep it or fold immediately (a face-down 3 is wild for FREE!). Every 4 dealt face-up awards an extra bonus card!",
        signatureExample = "You hold a hidden 9♠ in the hole, catch two face-up 4s for 2 extra cards, and crush the showdown with a wild Five-of-a-Kind Aces!",
        scoringExample = "Best 5-card Poker hand (Five-of-a-Kind beats Straight Flush!) takes the pot!",
        strategyTip = "When a face-up 3 hits early while the pot is still small, paying the pot to lock in a guaranteed wild card is almost always a bargain!",
        commonMistakes = listOf("Thinking you have to pay the pot for a face-DOWN 3 (only face-UP 3s require matching the pot!).", "Forgetting that a bonus card from a face-up 4 increases your total hand size—you still pick your best 5 cards at showdown!")
    ),
    "iron-cross-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–8 players. Deal 4 (or 5) private hole cards each, plus 5 face-down community cards arranged in a '+' cross (North, South, East, West, and Center pivot)!",
        turnExample = "The Cross reveals A♥ (North), K♦ (West), Q♥ (Center), 10♥ (East), 7♠ (South). You pair your J♥-9♥ with the Horizontal row (K♦-Q♥-10♥) for a clean Straight—or use Vertical (A♥-Q♥-7♠) for an Ace-high Flush!",
        signatureRuleTitle = "Pick Horizontal OR Vertical Cross Line (Sharing the Center Pivot!)",
        signatureRuleDetail = "Reveal the 4 outer arms across betting rounds and flip the Center pivot card last! At showdown, build your best 5-card hand using your hole cards plus EITHER the 3-card Horizontal row OR the 3-card Vertical column—never mixing both!",
        signatureExample = "Everyone chases the Vertical Flush, but when the Center flips 8♣ it pairs your pocket 8s along the Horizontal line for surprise Quads!",
        scoringExample = "Highest legal 5-card Poker hand using one cross line sweeps the pot!",
        strategyTip = "Hold hands that connect with BOTH the Horizontal and Vertical arms—so no matter what the Center pivot flips on the River, you've got live outs on two fronts!",
        commonMistakes = listOf("Trying to combine the North card and East card in the same hand (you MUST stay strictly on EITHER the Horizontal row OR the Vertical column!).", "Over-betting before the Center card flips—that single pivot transforms both lines at once!")
    ),
    "swoop" to PresetTutorialBlueprint(
        setupDetail = "Multi-deck 54-card packs (2 decks for 3–5 players, 3 for 6–8). Every player gets 4 face-down Mystery cards, 4 face-up table cards on top, and 11 cards in Hand! Aces = 1 (LOW!), Kings = 13 (HIGH!).",
        turnExample = "The pile shows a 7. You drop THREE 5s (5≤7!)—then on your next turn you slam a 10 to 'SWOOP!' the entire discard pile off the table and take an immediate FREE extra turn!",
        signatureRuleTitle = "Play Equal-or-Lower Sets, Clear Piles with 'Swoops' & Brave 4 Mystery Cards!",
        signatureRuleDetail = "Play any number of equal-rank cards EQUAL TO OR LOWER than the top pile card (from Hand or face-up table cards!). Can't play? Pick up the entire pile! Playing a 10, Joker, or completing 4-of-a-kind on top SWOOPS the pile clear and grants another turn!",
        signatureExample = "Empty-handed with 1 Mystery card left, you flip it blind—it's a 2 (beating the table's 6!) and you win the Deal with 0 points!",
        scoringExample = "Winner scores 0; rivals pay leftover points (A=1, 2–9=face, J/Q/K=10, 10s & Jokers=50!). Lowest total after 5 Deals wins!",
        strategyTip = "Don't hoard 10s and Jokers too long late in a Deal—getting caught with a 50-point Swoop card when a rival goes out can wreck your entire Match score!",
        commonMistakes = listOf("Thinking Aces are high (in Swoop, Aces are the LOWEST rank = 1, beating everything except another Ace!).", "Peeking at your 4 face-down Mystery cards before playing them (you can only flip a Mystery card blind once the face-up card on top of it is gone!).")
    ),
    "one-card-korean" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (with Black & White Joker and Color Joker) dealt 7 cards each to 2–6 players; flip 1 Starter card face-up beside the Stock!",
        turnExample = "Seat 1 hits you with A♠ (+5 draw attack!). You defend by stacking the Color Joker (+12 total!)—forcing Seat 3 to either play a 3 Shield or draw 12 cards and risk busting past 20!",
        signatureRuleTitle = "Stackable Attack Chains, 3-Shield Defense, Action Royals & 20-Card Bust!",
        signatureRuleDetail = "Match suit or rank! Attacks stack: 2 (+2), Ace (+3, A♠ +5), B&W Joker (+5), Color Joker (+7)—defend by stacking an equal-or-stronger attack OR playing a 3 to cancel it! J=Skip, Q=Reverse, K=Play Again, 7=Change Suit! Exceeding 20 cards busts you out!",
        signatureExample = "You drop K♦ (play again!), slam 7♦ calling Clubs, shout 'One Card!', and shed 4♣ on your next turn for the victory!",
        scoringExample = "First player to empty their Hand (or last survivor after rivals bust past 20 cards) wins!",
        strategyTip = "Save a 3 or a 2/Ace in your pocket as emergency armor—holding zero defense when a +7 Color Joker comes flying toward you can jump your hand straight to a 20-card bust!",
        commonMistakes = listOf("Forgetting to shout 'One Card!' the moment you play down to 1 card (costs a penalty draw!).", "Playing a King as your final card without remembering you get to play again—save a paired follow-up card to close out in one combo!")
    ),
    "tong-its" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3 players: Dealer receives 13 cards and the other two seats receive 12 cards each; remaining 15 cards form the central Stock!",
        turnExample = "You lay down 4♥-5♥-6♥ and keep four Queens face-down as a 'Secret Set' (+3 bonus!). Next turn you drop your 12th card ('Tongit!')—collecting +3 base + 3 Secret bonus + 1 extra from Seat 3 who stayed 'Sunog'!",
        signatureRuleTitle = "'Tongit!' Sweeps, Secret Quartets, 'Draw' Challenges & 'Sunog' Burns!",
        signatureRuleDetail = "Draw from Stock (or take the top discard to meld immediately), expose sets/runs (4-of-a-kind may be tucked face-down as a 'Secret'!), lay off onto ANY table meld, and discard 1. Once you've exposed at least 1 meld, you may call 'Draw!' at turn start to force a low-deadwood showdown!",
        signatureExample = "Holding only 4 deadwood points after melding twice, you call 'Draw!'—Seat 2 challenges ('Fight!') with 9 points and pays you triple!",
        scoringExample = "Win = +1 chip (+3 for Tongit or won Draw), +1 per Ace, +3 per Secret 4-of-a-kind, +1 bonus from any 'Sunog' (unopened) rival!",
        strategyTip = "Expose at least ONE meld early before the Stock thins out—getting caught 'Sunog' (zero exposed melds when Stock runs out) automatically loses the Deal regardless of your low cards!",
        commonMistakes = listOf("Calling 'Draw!' before laying down at least one exposed meld (you MUST have opened first—and nobody can have laid off onto your melds since your previous turn!).", "Holding onto 4-of-a-kind in hand instead of tucking it face-down as a protected Secret Quartet.")
    ),
    "three-thirteen" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (2 packs for 5–6 players) across 11 progressive Deals: Deal 1 gives 3 cards (3s wild!), Deal 2 gives 4 cards (4s wild!), climbing all the way to Deal 11 (13 cards, Kings wild!).",
        turnExample = "On Deal 7 (7 cards each, 7s WILD!), you hold 4♣-5♣-7♦(wild) and Q♠-Q♥-Q♦-7♠(wild)! You meld all 7 cards, discard your 8th card, and trigger everyone else's final turn!",
        signatureRuleTitle = "11 Escalating Rounds Where Every Round's Card Count Becomes Wild!",
        signatureRuleDetail = "Draw 1 from Stock or Discard and discard 1—keep melds secret until your ENTIRE hand forms valid 3+ card sets and runs! Going out scores 0 and grants every other player 1 final draw-and-meld turn to dump deadwood!",
        signatureExample = "Rival goes out on Deal 10 (10s wild)—on your single final turn you draw a wild 10♥ to complete a 4-card run, slashing your deadwood from 42 down to just 4!",
        scoringExample = "Winner scores 0; rivals score unmatched cards (A=1, 2–10=face, J/Q/K=10). Lowest cumulative total after Deal 11 wins!",
        strategyTip = "Dump high Face cards (10 pts each) early unless they already fit a meld—especially once a rival starts grabbing discards, signaling they're 1 card from going out!",
        commonMistakes = listOf("Forgetting which rank is Wild in the current Deal (always check the HUD—Round 6 = 6s wild, Round 11 = Kings wild!).", "Trying to lay down partial melds mid-round instead of waiting until your entire hand goes out cleanly.")
    ),
    "seven-bridge" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–5 players; place remaining cards as the central Stock with 1 face-up Discard!",
        turnExample = "You lay down 7♠ ALL BY ITSELF as a solo meld—then on your next turn Seat 1 discards 8♠! You shout 'Chî!', grab 8♠ to extend your 7♠ ladder, lay down 9♠, and discard your final card to win!",
        signatureRuleTitle = "Solo-Meldable Sevens, Mahjong 'Chî'/'Pon' Grabs & Mandatory Final Discard!",
        signatureRuleDetail = "Any 7 can be melded ALL ALONE (immediately allowing 6s and 8s of that suit to lay off!). Claim a rival's discard via 'Pon' (set, any seat!) or 'Chî' (sequence, left neighbor!) to meld immediately—and ALWAYS end your winning turn with a final discard!",
        signatureExample = "You go out in a single turn with zero prior melds while Seat 2 is still holding two 7s—doubling their leftover hand points into a massive +112-point burst!",
        scoringExample = "Winner scores opponents' leftover cards (A=1, 2–10=face, J/Q/K=10; 2× for unplayed 7s or 1-turn sweep). First to 200 wins!",
        strategyTip = "Never get stuck holding a 7 in your hand late in the Deal—even if you have no other melds, drop any 7 onto the table immediately so it can't double your penalty!",
        commonMistakes = listOf("Trying to meld your very last card with 0 cards left to discard (in Seven Bridge, you MUST finish by discarding 1 final card!).", "Calling 'Chî' from a player who isn't directly to your left ('Pon' works from ANY seat, 'Chî' only from your left neighbor!).")
    ),
    "hoola-korean" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–5 players; flip 1 card to start the Discard pile beside the Stock!",
        turnExample = "Seat 2 discards K♣—you already hold K♠ and K♦, so you shout 'Thank You!' out of turn, snatch K♣ into a triple-King meld, and drop a 7♥ solo onto the table!",
        signatureRuleTitle = "'Thank You!' Discard Steals, Solo Sevens, 'Stop!' Calls & Four-Sevens Sweep!",
        signatureRuleDetail = "Melding works like Seven Bridge (any 7 melds solo!). Any player may shout 'Thank You!' to snatch a fresh discard that completes a new meld immediately! Or call 'Stop!' at turn start if you believe your hand's point total is lowest!",
        signatureExample = "Holding only A♣ + 2♦ (3 points total!) after laying down a run, you call 'Stop!'—beating Seat 2's 11 points and Seat 3's 19 points cleanly!",
        scoringExample = "Lowest deadwood or 'Hoola!' winner collects opponents' hand totals (2× penalty for Going Hoola in one turn or catching a rival with zero melds!).",
        strategyTip = "Watch rivals' meld counts closely—if an opponent drops to 2 cards while you still haven't opened a single meld, open fast to dodge the brutal 2× 'No Meld' penalty!",
        commonMistakes = listOf("Calling 'Stop!' with 12 points when another player is quietly holding a 2-card hand worth 7—if someone ties or beats your Stop, YOU pay double!", "Forgetting that collecting all four 7s wins the Deal instantaneously!")
    ),
    "biriba-greek" to PresetTutorialBlueprint(
        setupDetail = "108-card pack (two 52-card decks + 4 Jokers; all 2s & Jokers wild!) for 2v2 teams (or 2–3 solo). Deal 11 cards each + two 11-card face-down 'Biribakia' reserves—and flip 1 card to set the Deal's 'Kózi' bonus suit!",
        turnExample = "Hearts is flipped as the Deal's 'Kózi' bonus suit! Your team completes a natural 7-card Heart run (4♥–10♥) with zero wilds—banking a colossal +400 Kózi Clean Biriba!",
        signatureRuleTitle = "11-Card 'Biribakia' Reserves & Double-Value 'Kózi' Bonus Suit Biribas!",
        signatureRuleDetail = "Draw 1 from Stock OR scoop the ENTIRE discard pile! Empty your first 11 cards to claim your team's 11-card Biribaki reserve. To close the Deal, your team MUST have picked up a Biribaki AND completed at least one 7+ card Biriba!",
        signatureExample = "You stretch your 7-card Biriba all the way from A♣ to K♣ (13 cards!) for a legendary +500 Full Biriba and close out the 3,050-point Match!",
        scoringExample = "Clean Biriba = +200 (+400 in Kózi suit!), Dirty Biriba = +100, 13-card Full Biriba = +500, Going Out = +100, plus melded card points!",
        strategyTip = "Prioritize keeping your Kózi-suit run 100% PURE (no wild 2s or Jokers!)—converting a +100 Dirty Biriba into a +400 Clean Kózi Biriba is a massive +300-point swing!",
        commonMistakes = listOf("Trying to end the Deal before claiming a Biribaki and finishing at least one 7-card Biriba!", "Putting a wild 2 into your Kózi-suit sequence when you're only 1 natural card away from a +400 Clean Kózi Biriba!")
    ),
    "le-truc" to PresetTutorialBlueprint(
        setupDetail = "32-card French pack (7–A) dealt just 3 cards each to 2 players (or 2v2 teams!). There are NO TRUMPS—and the rank order is famously inverted: 7 (highest!) > 8 > A > K > Q > J > 10 > 9!",
        turnExample = "Holding 7♣, A♥, and 9♠, you lead A♥ on Trick 1 and your rival ties with A♦! Now Trick 2 is sudden death—so you slam down 7♣ and shout 'Truc!' to raise the stakes to 2 points!",
        signatureRuleTitle = "Inverted 7-High Ranking, Best-of-3 Tricks & 'Truc!' Stake Raises!",
        signatureRuleDetail = "Play up to 3 face-up tricks (suits don't matter at all—only rank!). Ties on Trick 1 make Trick 2 decisive; winning Trick 1 then tying Trick 2 wins the Deal! At any moment, call 'Truc!' (raising the Deal from 1→2→3→6 points)—your opponent must Accept, Re-raise, or Fold immediately!",
        signatureExample = "With nothing but 10♦-9♣-9♥, you boldly bark 'Truc!' on Trick 1 after a weak lead—your opponent fears a 7 and folds, handing you a stolen 1-point Deal!",
        scoringExample = "Uncontested Deal = 1 pt; accepted Truc = 2 pts; escalated Re-Truc = 3 or 6 pts; first side to 12 points wins the Match!",
        strategyTip = "If you tie Trick 1, remember that ANY 7 guarantees an immediate Trick 2 knockout—so raise to 'Truc!' BEFORE revealing your 7 to squeeze maximum points (or bluff when you don't have one)!",
        commonMistakes = listOf("Thinking Aces beat 7s and 8s (in Le Truc, 7s are the kings of the deck and 8s rank 2nd!).", "Trying to follow suit—suits have ZERO power in Le Truc; ONLY rank compares!")
    ),
    "sampen" to PresetTutorialBlueprint(
        setupDetail = "104-card double pack (two identical 52-card decks shuffled together!) dealt evenly (or 8 cards each + Stock) to 2–8 players—every single card in the game has an exact twin!",
        turnExample = "The center table shows 6♥ and Q♠. You hold the exact twin Q♠ in your hand, snap it straight onto the table to shed it cleanly, and pass play clockwise!",
        signatureRuleTitle = "Match the EXACT Twin (Same Rank AND Same Suit!) to Shed Fast!",
        signatureRuleDetail = "On your turn, play a card from your hand that matches an active table card's EXACT rank and suit (or play any card to open a new target if no twin is available, drawing if required). First player to shed their very last card wins the Deal!",
        signatureExample = "Holding the twin of the card your neighbor just dropped, you shed immediately on consecutive turns and empty your final card while rivals still hold 4!",
        scoringExample = "First player to 0 cards wins the Deal (or scores opponents' remaining cards as penalty points in multi-Deal matches!).",
        strategyTip = "Watch which cards have ALREADY been paired off—if you hold a card whose twin hasn't appeared yet, save it to ambush the table the moment someone drops its match!",
        commonMistakes = listOf("Trying to match rank-only (like 6♦ on 6♥) when Sampen's signature double-deck twist demands the EXACT same rank AND suit!", "Forgetting which twins have already been played out of the 104-card pack!")
    ),
    "khanhoo" to PresetTutorialBlueprint(
        setupDetail = "Classic Chinese Money-Suited / Mahjong-Card deck (136 cards across Coins, Strings, Myriads & Honor Treasures!) dealt 15 cards each to 2–5 players!",
        turnExample = "You draw 6-Coins from the Stock to complete your fifth 3-card meld (4-5-6 Coins + three 9-Strings + Royal Treasure combo!) and lay down all 15 cards to declare 'Khanhoo!'",
        signatureRuleTitle = "15-Card Chinese Melding: 3-Card Runs, Triplets & 'Royal' Treasure Sets!",
        signatureRuleDetail = "Each turn, draw 1 card from the Stock (or claim the fresh discard if it finishes a meld) and discard 1 card—building five 3-card combinations (same-suit 3-card Sequences, 3-of-a-Kind Triplets, or special 3-card 'Royal' Treasure sets like Old Thousand / Red Flower / White Flower) to go out!",
        signatureExample = "Completing a 'Royal' Treasure set alongside four clean suit runs multiplies your winning hand bonus dramatically over every opponent!",
        scoringExample = "Winner scores base hand points + bonuses for Royal sets, Triplets, and Honor Treasures from every rival (higher score across Deals wins!).",
        strategyTip = "Keep middle cards (3–7) early for maximum 3-card sequence flexibility, and watch opponents' discards closely to avoid feeding their final Khanhoo card!",
        commonMistakes = listOf("Mixing cards from different money suits inside a sequence (sequences MUST share the exact same suit: all Coins, all Strings, or all Myriads!).", "Discarding rare Honor/Royal Treasure cards without checking whether they complete a bonus combination!")
    ),
    "kowah" to PresetTutorialBlueprint(
        setupDetail = "104-card double pack (two 52-card decks shuffled together) dealt 8 cards each to 2–6 players; flip 1 card beside the Stock to open the Discard pile!",
        turnExample = "You draw a 9♣ from the Stock to pair with your twin 9♣, forming 3 complete melds + a twin Eye pair across your 9 cards, and declare 'Kowah!'",
        signatureRuleTitle = "Javanese Double-Deck Rummy: Exact Twins, 3-Card Melds & 'Kowah!'",
        signatureRuleDetail = "Draw 1 card from the Stock or claim the top Discard, assemble valid 3-card sequences (same suit), 3-card sets, and exact identical-card pairs (same rank AND suit from the double deck!), then discard 1 card—first player to arrange their whole hand into valid combinations calls 'Kowah!'",
        signatureExample = "Holding two identical A♠s plus two 3-card Spade sequences, you snatch the discard that completes a pure-Spade 'Kowah!' for a double-score sweep!",
        scoringExample = "Going 'Kowah!' scores base points + extra bonuses for identical-twin pairs and single-suit/color hands collected from every opponent!",
        strategyTip = "In a 104-card double deck, exact twins (like 7♥ + 7♥) are twice as flexible because they can either stand as a pair OR split into two overlapping runs!",
        commonMistakes = listOf("Forgetting that an identical twin pair requires BOTH the same rank AND the same suit (unlike ordinary pairs in 1-deck Rummy)!", "Holding dead high cards late when a rival is only 1 card away from declaring Kowah!")
    ),
    "zetema" to PresetTutorialBlueprint(
        setupDetail = "65-card Five-Suit pack (standard 52 cards + a full 13-card 5th Eagle suit!) dealt 6 cards each to 2–6 players—plus an open discard line where you can capture matching ranks!",
        turnExample = "You draw 1 card, meld a K♥-Q♥ Royal Marriage (+20), then complete a legendary 'Zetema' (four + the 5th-suit Ace!) to bank a massive bonus!",
        signatureRuleTitle = "65-Card Five-Suit Quest: Marriages, Flushes, Runs & 5-of-a-Kind 'Zetema'!",
        signatureRuleDetail = "Each turn, draw from the Stock (or capture a matching-rank card from the open table!), declare legal melds—Marriages (K+Q of same suit), 3+ card Runs, 4-of-a-Kind, 5-card Flushes, or the iconic 5-of-a-Kind 'Zetema!'—and discard 1 card until the Stock and hands run out!",
        signatureExample = "Because 5 suits exist, holding four Kings isn't the ceiling—drawing the 5th King completes a full 'Zetema' worth huge bonus points over ordinary Quads!",
        scoringExample = "Points accumulate live from every declared Marriage, Sequence, Flush, Four-of-a-Kind, and 5-of-a-Kind 'Zetema', plus endgame hand-clearing bonus!",
        strategyTip = "Keep an eye on the open discard line—matching a King or Queen sitting on the table lets you scoop it straight into a Marriage or toward a 5-of-a-Kind Zetema!",
        commonMistakes = listOf("Forgetting there is a 5th suit in the 65-card pack—meaning 5 copies of every rank exist instead of 4!", "Waiting too long to meld a Marriage or Flush and getting caught with unmelded cards when the Stock empties!")
    ),
    "perevodnoy-durak-kyiv" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) for 2–6 players: deal 6 cards each and place the bottom Talon card face-up sideways to set Trump. Holder of the lowest Trump launches the opening attack!",
        turnExample = "Seat 1 attacks you with 8♣. Instead of spending a high Club or Trump to beat it, you drop 8♦ to TRANSFER the combined two-card attack (8♣ + 8♦) clockwise onto Seat 3!",
        signatureRuleTitle = "Transfer Attacks, Kyiv Mid-Bout Redirects & 'Proyiznyi' Trump Pass!",
        signatureRuleDetail = "Whenever attacked, instead of defending you may play a matching-rank card to pass the ENTIRE attack clockwise to the next player (as long as they hold enough cards to defend it!). In Kyiv rules, even fresh throw-in ranks added after you beat the first card can be transferred—and with 'Proyiznyi', flashing a matching-rank Trump passes the attack without spending it!",
        signatureExample = "Seat 1 leads 9♠, you hold 9♥ (Trump!). Under Proyiznyi, you briefly reveal 9♥ to bounce 9♠ straight to Seat 3 while keeping 9♥ safely in your hand!",
        scoringExample = "No winner—every player who empties their hand after the Talon runs out escapes; the last player left holding cards is the Durak (Fool)!",
        strategyTip = "Keep pairs of matching ranks in your hand early so you can bounce attacks away while preserving your valuable high trumps for the empty-Talon endgame!",
        commonMistakes = listOf("Trying to transfer an attack when the next player has fewer cards than the resulting attack size!", "Spending high trumps early instead of taking a small 2-card pile while the Talon still has plenty of cards!")
    ),
    "sto-odyn-bridge" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) for 2–6 players: deal 4 or 5 cards each, flip 1 starter card beside the Stock, and track cumulative penalty points across Deals—staying at or under 101!",
        turnExample = "You drop 6♥ and IMMEDIATELY cover it with 7♥—forcing the next player to draw 2 cards! On your last card, you finish with Q♠ to subtract a massive -40 points from your score!",
        signatureRuleTitle = "Cover Sixes, Wild Queens (-20/-40 Finish!) & Exact-101 Score Reset!",
        signatureRuleDetail = "Match the top card's suit or rank with classic Ukrainian 36-card powers: playing a 6 forces you to cover it immediately (drawing until you can!), 7=+2 draw, 8=+1 & skip, Ace=skip, King of Spades=+4 (or +5!), and any Queen is WILD to change suit! Hitting EXACTLY 101 penalty points resets your score back to 0!",
        signatureExample = "Sitting at 81 penalty points, you get caught holding one Queen (+20): 81 + 20 = EXACTLY 101—wiping your score all the way back down to 0!",
        scoringExample = "Leftover penalties: 6–10 = face (or 0 for 6/7/8/9, 10 for 10), J=2, K=4, A=11, Q=20 (Q♠=40!). Finishing on a Queen subtracts 20 (-40 for Q♠!). Crossing 102+ eliminates you!",
        strategyTip = "Save a Queen as your final card whenever possible—going out on a Queen doesn't just win the Deal, it actively erases 20 (or 40!) points from your running tally!",
        commonMistakes = listOf("Playing a 6 with no matching card to cover it, forcing you to draw from the Stock!", "Getting caught holding Q♠ (+40 penalty!) when another player is down to 1 card!")
    ),
    "ochko-twenty-one" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) for 2–7 players: one rotating player holds the Bank while everyone else places a wager and draws cards to beat the Banker without exceeding 21!",
        turnExample = "You start with K♠ (4) + 9♥ (9) = 13. You Hit and draw 8♣ (8) for a crisp 21—then Stand and watch the Banker bust trying to match you!",
        signatureRuleTitle = "36-Card Court Values (J=2, Q=3, K=4) & 'Zolote Ochko' (Two Aces!)",
        signatureRuleDetail = "Because 2s through 5s aren't in a 36-card pack, face cards fill the low slots: Jack = 2, Queen = 3, King = 4, 6–10 = face value, and Ace = 11! Being dealt Two Aces right away scores 'Zolote Ochko' ('Golden Point')—an automatic unbeatable instant win!",
        signatureExample = "Holding A♦ + Q♣ (11 + 3 = 14), you Hit safely knowing only 8, 9, 10, or Ace can bust you—and draw 7♠ for an exact 21!",
        scoringExample = "Zolote Ochko (A+A) beats everything! Otherwise closest total ≤ 21 beats the Banker (ties go to the Banker in traditional rules); going over 21 ('Perebor') loses immediately!",
        strategyTip = "Remember that Jacks (2), Queens (3), and Kings (4) are LOW cards in Ochko—so hitting on 14, 15, or 16 is much safer than in 52-card Blackjack!",
        commonMistakes = listOf("Assuming Kings, Queens, and Jacks count as 10 like casino Blackjack—in 36-card Ochko they are 4, 3, and 2!", "Thinking Two Aces (11+11=22) is a bust—Two Aces is the legendary unbeatable 'Zolote Ochko'!")
    )
)
