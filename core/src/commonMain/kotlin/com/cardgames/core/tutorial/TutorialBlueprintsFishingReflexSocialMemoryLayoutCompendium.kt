package com.cardgames.core.tutorial

internal fun fishingReflexSocialMemoryLayoutCompendiumTutorialBlueprints(): Map<String, PresetTutorialBlueprint> = mapOf(
    // --- Fishing & Capturing (12) ---
    "hanafuda-koi-koi" to PresetTutorialBlueprint(
        setupDetail = "48-card Japanese Hanafuda pack (12 floral months × 4 cards) for 2 players. Deal 8 cards each and 8 face-up cards to the center field!",
        turnExample = "Play 1 card from your hand matching a Month on the table (e.g., March Cherry onto March Cherry) to capture both—then flip 1 stock card to try a second capture!",
        signatureRuleTitle = "Hanafuda Yaku & The Push-Your-Luck 'Koi-Koi!' Call",
        signatureRuleDetail = "Collect scoring Yaku (Five Brights=10, Boar-Deer-Butterfly=5, Poetry/Blue Ribbons=5, Moon/Cherry Viewing=5, 10 Chaff=1). The instant you complete a Yaku, choose: STOP and bank your points, or shout 'KOI-KOI!' to keep playing for more!",
        signatureExample = "You complete 3 Poetry Ribbons (5 pts) with 4 turns left: if you call Koi-Koi and your opponent scores a Yaku first, YOU get 0 and THEY score DOUBLE!",
        scoringExample = "7+ base Yaku points automatically double; play 6 or 12 monthly Deals—highest total wins!",
        strategyTip = "Enable the Hanafuda Month & Tier Learner Overlay at first—prioritize the 5 Brights and the Chrysanthemum Sake Cup (which combos into BOTH Moon and Cherry Viewing!).",
        commonMistakes = listOf("Calling Koi-Koi greedily when your opponent is only 1 card away from Ribbons or 10 Chaff.", "Forgetting the stock flip happens automatically after EVERY hand play.")
    ),
    "scopa" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (Coins, Cups, Swords, Batons) for 2–4 players. Deal 3 cards each and 4 face-up table cards.",
        turnExample = "Table shows 2 of Cups, 5 of Swords, and 4 of Batons. Play your 7 of Coins to capture 2 + 5 = 7! (If a single 7 were on the table, you MUST take the single 7 instead of a sum!)",
        signatureRuleTitle = "Exact Match Priority, Subset Sums & Scopa Sweeps",
        signatureRuleDetail = "Match a single equal card first, OR any table subset summing to your card's rank (A=1..7=7, Kn=8, Cv=9, K=10). Clearing the ENTIRE table scores a +1 'Scopa!' sweep bonus!",
        signatureExample = "Only a 6 of Cups remains on the table; you play 6 of Coins to sweep the table clean—SCOPA (+1 point)!",
        scoringExample = "4 base points per Deal: Most Cards (21+), Most Coins (6+), 7 of Coins ('Settebello'), and Primiera (best 4-suit scale where 7=21, 6=18, A=16) + 1 pt per Scopa! First to 11 wins.",
        strategyTip = "Never trail a card that leaves the table summing to 10 or less—otherwise your opponent will sweep an easy Scopa on the very next turn!",
        commonMistakes = listOf("Trying to capture 2+5 when an exact 7 is sitting on the table (exact match is mandatory!).", "Ignoring the 7 of Coins (worth 1 full Match point all by itself!).")
    ),
    "go-stop-hwatu" to PresetTutorialBlueprint(
        setupDetail = "48-card Korean Hwatu pack for 2–3 players (deal 7 cards each + 6 table cards for 3p; 10 each + 8 table for 2p Matgo).",
        turnExample = "Match a Month from hand + flip 1 stock card. If you hold 3 cards of the same Month and the 4th is on the table, slam all 3 down as a 'Bomb'!",
        signatureRuleTitle = "Go Multipliers (×2 / ×4!) & Ppeok Stacks",
        signatureRuleDetail = "Reach 3 points (7 in 2p Matgo) to choose 'Stop' (win now) or 'Go' (keep playing for +1, +2, then ×2 on 3rd Go, ×4 on 4th Go!). Flipping a 3rd card of the same month creates a locked 'Ppeok' stack!",
        signatureExample = "You hit 4 points and call 'Go #1', push to 6 ('Go #2'), and hit 7 ('Go #3' = ×2 multiplier!)—scoring huge!",
        scoringExample = "Brights (3–15 pts), Godori 3-Birds (5), Ribbons (3), Animals (5+), Chaff (10+ Pi). Watch for 'Pi-bak' (opponent <5 chaff) & 'Gwang-bak' (0 Brights) double penalties!",
        strategyTip = "Track opponent's Chaff ('Pi') count carefully—stopping when they have 5 or fewer Chaff doubles your entire payout!",
        commonMistakes = listOf("Calling 'Go' when an opponent is 1 card away from stopping you ('Go-bak' penalty!).", "Missing Double-Chaff cards (worth 2 Pi each!).")
    ),
    "scopone" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack: nine cards each to 4 players in partnerships and four on the table. By house rule (Scopone Scientifico) all ten are dealt and the table starts empty.",
        turnExample = "Four cards lie on the table and you hold nine. Play the 7 of Coins on a 3 and a 4 before somebody else takes them.",
        signatureRuleTitle = "Full-Information Partnership Counting",
        signatureRuleDetail = "With zero hidden stock, all 40 cards are in play from Turn 1! Partners coordinate to control the 4th card of each rank and protect the 7 of Coins & Sevens for Primiera.",
        signatureExample = "You know three 7s have been captured and your partner hasn't played the 4th—hold your capture to leave the 7 of Coins safe for your team!",
        scoringExample = "You take 22 cards, 6 Coins, the 7 of Coins and sweep once: 1 + 1 + 1 + 1 = 4 points, and maybe the Primiera. First to 11 wins.",
        strategyTip = "Count all four Sevens and all ten Coins—controlling the final trick scoops any leftover table cards toward the 21-card majority.",
        commonMistakes = listOf("Leaving a single card of rank 1–10 on the table when you don't know where its matching twin is.", "Forgetting your partner's captures combine with yours.")
    ),
    "casino" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–4 players. Deal 4 cards each and 4 face-up table cards; re-deal 4 cards each whenever hands empty.",
        turnExample = "Table has 3♠. You hold 5♥ and 8♦: play 5♥ onto 3♠ and announce 'Building 8!'—reserving that 8-stack to capture with your 8♦ next turn!",
        signatureRuleTitle = "Table Building + Big & Little Casino",
        signatureRuleDetail = "You can combine a hand card with table cards into a 'Build' (e.g., 3 + 5 = 8) ONLY if you hold the matching capture card (8) in hand! Beware: an opponent holding an 8 can steal your Build—or raise it to 10!",
        signatureExample = "You capture 10♦ ('Big Casino' = 2 pts) and 2♠ ('Little Casino' = 1 pt) plus 2 Aces (+2) = 5 of the 11 points in the Deal!",
        scoringExample = "11 points/Deal: Most Cards (3), Big Casino 10♦ (2), Most Spades (1), Little Casino 2♠ (1), each Ace (1) + 1 per Sweep. First to 21 wins!",
        strategyTip = "Make 'Double Builds' (e.g., placing an 8 on top of a 3+5=8 build) to LOCK the build so opponents can no longer raise it!",
        commonMistakes = listOf("Starting a Build without holding the capture card in your hand (illegal!).", "Leaving 10♦ or 2♠ unguarded on the table.")
    ),
    "basra" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 4 cards each to 2–4 players + 4 face-up table cards (never starting with a Jack on the table).",
        turnExample = "Only a single 9♣ sits on the table. You drop 9♥ onto it—BASRA (+10 bonus points!)—and sweep it clean!",
        signatureRuleTitle = "Universal Sweepers (Jacks & 7♦) + 10-Point Basras",
        signatureRuleDetail = "A Jack takes every card on the table, and so does the 7 of Diamonds, but a sweep with a Jack is no Basra. The 7 of Diamonds scores a Basra only when the cards it takes are number cards adding up to ten or less.",
        signatureExample = "Table has 4♠ and 5♥. Drop 9♦ to clear both cards—BASRA (+10 pts)!",
        scoringExample = "You take 28 of the 52 cards, two Aces and one Basra: 30 + 2 + 10 = 42 points.",
        strategyTip = "Whenever the table is empty, trail a Face card (Q/K) or a rank you already hold a twin of—never hand an opponent an easy sum-Basra!",
        commonMistakes = listOf("Forgetting the 7 of Diamonds sweeps the table just like a Jack, and can even score a Basra, which a Jack can't!", "Wasting a Jack on a 1-card table when you could save it to scoop a 6-card pile.")
    ),
    "escoba" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack dealt 3 cards each to 2–4 players + 4 face-up table cards (A=1..7=7, Kn=8, Cv=9, K=10).",
        turnExample = "Table has 5 of Cups, 3 of Swords, and 9 of Batons. Play 7 of Coins to capture 5 + 3 (7 + 5 + 3 = 15 exact!)—leaving the 9 behind.",
        signatureRuleTitle = "Every Capture MUST Sum to Exactly 15!",
        signatureRuleDetail = "Unlike Scopa, you do NOT match equal ranks—EVERY capture must combine your played card plus table cards to total EXACTLY 15! Clearing all table cards scores a +1 'Escoba' sweep!",
        signatureExample = "Table has just a 6 of Coins; you play Knight (9) of Coins → 9 + 6 = 15, sweeping the table for an Escoba (+1 pt)!",
        scoringExample = "1 pt each for Most Cards, Most Coins, Most Sevens, and 7 of Coins ('El Guindis') + 1 pt per Escoba. First to 15 wins!",
        strategyTip = "Never leave table cards totaling 5–14 when you trail—that guarantees your opponent an easy sum-to-15 Escoba sweep!",
        commonMistakes = listOf("Trying to match 7 onto 7 (7 + 7 = 14, NOT 15!).", "Forgetting Knave=8, Knight=9, King=10.")
    ),
    "sakura-hanafuda" to PresetTutorialBlueprint(
        setupDetail = "48-card Hanafuda pack for 2 to 4 players: 8 cards each for two, 7 for three and 5 for four, with some cards face up on the table.",
        turnExample = "Match a Month card from hand, flip 1 stock card, and keep playing until all hands are exhausted (no early Stop/Koi-Koi!).",
        signatureRuleTitle = "Direct Card Values + 50-Point Yaku Deductions",
        signatureRuleDetail = "Every Bright (20), Ribbon (10), and Animal (5) scores directly—AND each completed 3-card Sakura Yaku subtracts 50 points from EVERY opponent! The November Lightning card ('Gaji') is wild!",
        signatureExample = "Capturing Pine Crane (20) + Cherry Curtain (20) + Plum Warbler (5) scores 45 card points PLUS a 50-point Yaku penalty against every rival!",
        scoringExample = "Sum your captured card values minus opponents' 50-pt Yaku penalties across the Deal.",
        strategyTip = "Prioritize blocking opponents' 3-card Yaku (watch closely when someone holds 2 of a 3-card set!)—one single Yaku swings 100–150 net points!",
        commonMistakes = listOf("Confusing Koi-Koi's Yaku list with Sakura's 3-card Yaku sets.", "Forgetting Chaff cards count 0 points directly in Sakura.")
    ),
    "royal-casino" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 4 cards each to 2–4 players + 4 face-up table cards.",
        turnExample = "Table shows 5♣ and 7♦. Play a Queen (12!) from hand to capture 5 + 7 = 12 in one clean sweep!",
        signatureRuleTitle = "Numeric Court Cards (J=11, Q=12, K=13, A=1/14)",
        signatureRuleDetail = "Royal Casino unlocks ALL court cards for building and summing: J=11, Q=12, K=13, and Aces count as EITHER 1 or 14!",
        signatureExample = "Build 4♠ + 9♥ = 13 on the table while holding K♣, then capture your 13-build next turn!",
        scoringExample = "Same 11 points/Deal as Classic Casino (Most Cards 3, 10♦ 2, Most Spades 1, 2♠ 1, Aces 1 each). First to 21 wins!",
        strategyTip = "Use Aces flexibly as 14 to capture giant multi-card builds (like 10♦ + 4 = 14) that lock down Big Casino!",
        commonMistakes = listOf("Forgetting Aces can count as 14 as well as 1!", "Building a 13 without checking whether an opponent might hold a King to steal it.")
    ),
    "pasur" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 4 cards each to 2–4 players + 4 face-up table cards (re-dealing 4 each until the 52-card deck empties).",
        turnExample = "Table shows 5♥, 2♣, K♠, and 8♦. Play 4♠ to capture 5 + 2 (4 + 5 + 2 = 11 exact!)—or play any Jack to sweep 5, 2, and 8 (leaving the King!).",
        signatureRuleTitle = "Sum-to-11 Captures, Jack Sweeps & 7+ Clubs!",
        signatureRuleDetail = "Aces (1) through 10s capture subsets summing to EXACTLY 11; Kings/Queens pair directly; Jacks sweep all non-K/Q cards! Clearing the entire table scores a +5 'Sur' bonus!",
        signatureExample = "You capture 8 Clubs (+7 pts!), 10♦ (+3), 2♣ (+2), and 3 Aces/Jacks (+3) = 15 of the 20 base points!",
        scoringExample = "20 base points/Deal (7+ Clubs=7, 10♦=3, 2♣=2, each Ace/Jack=1) + 5 pts per Sur! First to 62 wins.",
        strategyTip = "Hunt Clubs relentlessly—capturing 7 of the 13 Clubs is worth 7 full points (over a third of the entire Deal!).",
        commonMistakes = listOf("Trying to sweep a King or Queen with a Jack (Jacks leave K and Q untouched in Pasur!).", "Aiming for 15 instead of 11.")
    ),
    "ronda" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (1–7, Knave=10, Knight=11, King=12) dealt 3 cards each to 2–4 players + 4 distinct-rank table cards.",
        turnExample = "Before playing, declare 'Ronda!' (+1 pt) if you hold a pair, or 'Tringa!' (+5 pts) for three-of-a-kind! Then play 1 card to match a table card.",
        signatureRuleTitle = "Chain Captures + Instant 'Esté!' Matches",
        signatureRuleDetail = "Matching a table card captures it PLUS every consecutive higher rank sitting on the table (playing a 3 scoops 3-4-5-6!). Matching the EXACT card your opponent just dropped scores an instant 'Esté!' (+1 pt, or +5 on a triple chain!)!",
        signatureExample = "West trails a 7 of Cups; you immediately slam 7 of Coins on top—ESTÉ (+1 pt)! And if East drops a 3rd 7 right back, East scores +5!",
        scoringExample = "Ronda=1, Tringa=5, Missa (sweep)=1, Esté=1/5, plus 1 pt per captured card above 20! First to 41 wins.",
        strategyTip = "Don't trail a rank that's still unplayed late in a Deal unless you want to invite an instant Esté ambush!",
        commonMistakes = listOf("Forgetting to check consecutive higher cards on the table when you capture.", "Forgetting to declare Ronda/Tringa before playing your first card of the 3-card hand!")
    ),
    "pisti" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–4 players. Place 3 cards face-down + 1 card face-up in ONE single center pile, then deal 4 cards each.",
        turnExample = "Center pile has 4 cards topped by 8♠. Drop 8♥ (or any Jack!) to capture the ENTIRE stack—leaving an empty table for the next seat!",
        signatureRuleTitle = "Single-Card +10 Pişti & +20 Double-Jack Pişti!",
        signatureRuleDetail = "Whenever ONLY ONE card sits in the center and you match its exact rank, you score a 10-point 'Pişti!'—and matching a lone Jack with another Jack scores a colossal 20-point Double-Jack Pişti!",
        signatureExample = "East trails a lone Q♦ onto an empty table—you slam Q♣ right on top: PIŞTI (+10 points)!",
        scoringExample = "Pişti=10, Double-Jack Pişti=20, 10♦=3, 2♣=2, each Ace/Jack=1, Most Cards=3. First to 101 wins!",
        strategyTip = "Whenever the table is empty, trail a card whose rank you've ALREADY seen 2–3 copies of so your opponent can't hit an easy 10-point Pişti!",
        commonMistakes = listOf("Dropping a Jack onto an EMPTY table (inviting a devastating 20-point Double-Jack Pişti!).", "Forgetting a Jack sweeps any non-empty stack.")
    ),

    // --- Real-Time & Reflex (10) ---
    "egyptian-ratscrew" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (auto-scaled for 7–16+ players!) dealt evenly face-down to every seat. Nobody looks at their stack!",
        turnExample = "Flip your top card quickly onto the center stack. The instant two matching ranks land back-to-back (7♣ then 7♦), SLAM the Slap button first to capture the whole pile!",
        signatureRuleTitle = "Face-Card Challenges & Reflex Slaps",
        signatureRuleDetail = "Flipping J/Q/K/A forces the next player to pay 1/2/3/4 chances to flip another face card—if they fail, the challenger wins the pile UNLESS someone slaps a Double or Sandwich first!",
        signatureExample = "West flips 9♥, North flips K♠, East flips 9♣ (a 9-K-9 'Sandwich'!)—Slap first to snatch the entire 25-card pile!",
        scoringExample = "Capture every card in play to win! False slaps burn 1–2 cards to the bottom of the center pile.",
        strategyTip = "Keep your thumb hovering near Slap during high-pressure face-card chains—that's when most Doubles and Sandwiches appear!",
        commonMistakes = listOf("Panic-slapping on non-enabled House Rule patterns and burning cards.", "Forgetting you can still slap back into the game even with 0 cards (when enabled!).")
    ),
    "speed" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 players. Each player gets a 5-card Hand + 15-card personal Draw stack; center starts with 2 play piles + two 5-card flip stacks.",
        turnExample = "No turns! Center shows 7♠ and Q♦. Rapidly drop 8♣ → 9♥ → 10♦ onto the 7 pile while refilling your hand up to 5 cards!",
        signatureRuleTitle = "Simultaneous ±1 Stacking & K↔A Wrap-Around",
        signatureRuleDetail = "Play ANY card exactly 1 rank higher OR lower than either center pile (suit doesn't matter!). Kings wrap around to Aces (Q-K-A-2)!",
        signatureExample = "Center shows Ace! Drop King → Queen → King → Ace → 2 in one lightning 5-card combo!",
        scoringExample = "First player to empty both their Hand and 15-card Draw stack wins!",
        strategyTip = "Keep your hand topped up to 5 cards at all times so you spot multi-card chains immediately—and try 2-player Split-Table Mode on one device!",
        commonMistakes = listOf("Pausing to wait for your opponent (there are NO turns in Speed!).", "Forgetting Kings wrap around to Aces.")
    ),
    "nertz" to PresetTutorialBlueprint(
        setupDetail = "Every player gets their own full 52-card deck: a 13-card face-up-top Nertz/Blitz pile, 4 personal tableau columns, and a stock flipped in 3s!",
        turnExample = "Everyone plays AT ONCE: toss Aces into the shared center to start ascending same-suit foundations (A→K) while unloading your 13-card Nertz pile!",
        signatureRuleTitle = "Simultaneous Shared Foundations vs. -2 Blitz Penalty",
        signatureRuleDetail = "Every card you place onto ANY shared center foundation scores +1 point, while every card left in your Nertz pile when someone yells 'NERTZ!' costs -2 points!",
        signatureExample = "You place 14 cards in the center (+14) and have 2 left in Nertz (-4) = +10 net points!",
        scoringExample = "Play multiple fast rounds until someone reaches 100 points!",
        strategyTip = "Always check your top Nertz card BEFORE flipping your stock—emptying your 13-card Nertz pile ends the round AND saves -2 per card!",
        commonMistakes = listOf("Spending all round building personal columns while ignoring shared center foundations.", "Forgetting to tap NERTZ the instant your 13-card pile hits zero!")
    ),
    "spoons" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (auto-scaled for large groups) for 3–16+ players. Deal 4 cards each; place N-1 tokens/spoons in the center!",
        turnExample = "Simultaneously draw 1 card and pass 1 unwanted card left at full speed until someone assembles 4-of-a-kind (e.g., four 8s) and grabs a center Spoon!",
        signatureRuleTitle = "4-of-a-Kind Chain Scramble",
        signatureRuleDetail = "The millisecond ANY player grabs a Spoon, EVERY other player—even without 4-of-a-kind!—must race to tap one of the remaining N-1 Spoons!",
        signatureExample = "You only hold two Kings and two 5s, but you spot the Spoon counter drop from 5 to 4—TAP GRAB IMMEDIATELY!",
        scoringExample = "The lone player left without a Spoon takes a letter (S-P-O-O-N-S) or is eliminated until 1 champion remains!",
        strategyTip = "Keep half an eye on the center Spoon counter at all times—don't get tunnel vision on your own 4 cards!",
        commonMistakes = listOf("Holding 5 cards instead of passing fast (clogging the whole table!).", "Not watching the center Spoon count.")
    ),
    "commodity-pit" to PresetTutorialBlueprint(
        setupDetail = "Nine cards of one commodity for each player: 5 players trade in 5 commodities, 45 cards in all. Everybody starts with 9 mixed cards. The ranks stand for the commodities.",
        turnExample = "Pick 1–4 cards of the same rank and offer them face down. Anybody who offers the same number can swap with you.",
        signatureRuleTitle = "Simultaneous Blind Bundle Swapping",
        signatureRuleDetail = "You never say what you are trading, only how many cards. Swap until all 9 cards in your hand are the same commodity, then ring the bell.",
        signatureExample = "You hold 7 Kings and 2 Nines. Offer the two Nines and hope for two Kings. When all nine match, ring the bell.",
        scoringExample = "A cornered commodity is worth 30 to 100 points, Aces the most. First to 500 wins.",
        strategyTip = "Settle early on the commodity you hold most of. Changing your mind costs trades.",
        commonMistakes = listOf("Offering cards of different ranks: a bundle has to be all alike.", "Forgetting to ring the bell once you hold all nine.")
    ),
    "snap" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly face-down to 2–12+ players. In rapid turns, flip your top card onto one shared face-up pile in the middle.",
        turnExample = "Seat 1 flips 4♣; Seat 2 flips Q♥; Seat 3 flips Q♠ on top of it—MATCHING QUEENS! Slam 'SNAP!' first to capture the whole pile!",
        signatureRuleTitle = "Instant Rank-Match Reflex Capture",
        signatureRuleDetail = "Any time a flipped card matches the rank of the card just before it, the fastest player to tap SNAP wins the whole pile! Host-Dealt arbitration resolves ties down to the millisecond.",
        signatureExample = "A 7 lands on another 7—the fastest tap wins every card in the pile!",
        scoringExample = "Capture the entire deck (or hold the most cards when the round timer expires) to win!",
        strategyTip = "Scan ONLY the rank numbers—ignoring suits completely shaves precious milliseconds off your reaction time!",
        commonMistakes = listOf("Slapping on matching SUITS instead of matching RANKS.", "Hesitating to double-check while an opponent snaps first.")
    ),
    "lightning-deck-race" to PresetTutorialBlueprint(
        setupDetail = "Every player has their own 4-color pack, for 2–8 players. Each seat starts with a 10-card Blitz pile, 3 personal Post cards, and a draw stack.",
        turnExample = "No turns! Play 1s onto the center in any color (● ▲ ■ ◆) and race to stack 1 → 10 of matching colors simultaneously!",
        signatureRuleTitle = "10-Card Blitz Sprint & 4-Color Stacking",
        signatureRuleDetail = "Every card placed in the center = +1 pt; every card remaining in your 10-card Blitz pile when someone finishes = -2 pts!",
        signatureExample = "You drop Emerald 1 → 2 → 3 in two seconds straight from your Blitz pile and yell BLITZ!",
        scoringExample = "First player to reach 75 cumulative points across fast rounds wins!",
        strategyTip = "Play your 3 Post cards first: every empty Post is refilled from your Blitz pile, so your Blitz stack drops toward zero!",
        commonMistakes = listOf("Stacking matching numbers instead of ascending 1→10 of the SAME color.", "Forgetting to tap BLITZ as soon as your 10-card pile empties!")
    ),
    "slapjack" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly face-down to 2–12 players. Players flip their top card swiftly into a single center stack.",
        turnExample = "5♣ → K♦ → 2♠ → J♥! A JACK HIT THE TABLE—tap SLAP immediately before anyone else!",
        signatureRuleTitle = "Jacks-Only Reflex Precision",
        signatureRuleDetail = "ONLY Jacks (J♠, J♥, J♦, J♣) are legal slaps! Slapping any non-Jack burns a penalty card to the pile.",
        signatureExample = "Someone flips Q♠ right after a tense pause—stay disciplined so you don't fake-out slap a Queen!",
        scoringExample = "First player to capture all 52 cards wins!",
        strategyTip = "Look specifically for the corner letter 'J' rather than court artwork so Kings and Queens never bait you into a false slap!",
        commonMistakes = listOf("False-slapping Kings or Queens during fast flips.", "Running out of cards without realizing you can still slap one final Jack to revive!")
    ),
    "california-speed" to PresetTutorialBlueprint(
        setupDetail = "52-card pack split 26 cards each for 2 players. Each player lays out 4 face-up piles in front of them (8 total table piles!).",
        turnExample = "Scan all 8 piles: Pile 2 shows 6♥ and Pile 7 shows 6♣! Slam fresh cards from your deck onto BOTH 6s simultaneously—no turns!",
        signatureRuleTitle = "8-Pile Matching Cascade",
        signatureRuleDetail = "Whenever 2 or more of the 8 piles share ANY rank, BOTH players can cover ANY of those matching piles as fast as they can tap!",
        signatureExample = "Covering a 6 flips a 9—which matches another 9—triggering a nonstop 8-card blitz!",
        scoringExample = "First player to empty their 26-card stack wins! (If all 8 piles show 8 unique ranks, both players scoop their 4 piles and deal fresh.)",
        strategyTip = "Cover YOUR OWN side's matching piles whenever possible so your 4 piles stay smaller if a deadlock scoop happens!",
        commonMistakes = listOf("Trying to play ±1 cards like regular Speed—California Speed matches EXACT ranks across the 8 piles!", "Forgetting you can play on your opponent's 4 piles too!")
    ),
    "four-of-a-kind-dash" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (scaled for 3–6 players). Each player gets SIX face-down 4-card piles + 4 face-up shared center cards.",
        turnExample = "Peek at Pile #1 (holds K♠ K♥ 4♦ 9♣), rapidly swap 4♦ for K♦ in the center pool, then flip to Pile #2—no turns!",
        signatureRuleTitle = "Six Simultaneous Quartets Under Pressure",
        signatureRuleDetail = "You can only inspect ONE of your six piles at a time while swapping cards with the shared 4-card center pool. Turn all six piles into 4-of-a-kind sets first!",
        signatureExample = "You finish 4 Kings, 4 Queens, 4 Eights, 4 Fives, 4 Threes, and 4 Aces—hit the buzzer to win!",
        scoringExample = "First player to complete all 6 quartets wins the Match.",
        strategyTip = "Dedicate each pile position to a consistent rank (e.g., Pile 1 = Kings, Pile 2 = 8s) so you never waste time re-checking which pile needs which card!",
        commonMistakes = listOf("Forgetting which rank belongs in which of your 6 piles.", "Missing a needed card sitting in the center pool before your rival snatches it!")
    ),

    // --- Bluffing, Deduction & Social (10) ---
    "cheat" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (auto-scaled up to 16+ seats!) dealt evenly to all players.",
        turnExample = "Target rank is Sevens. You drop 2 cards face-down declaring 'Two Sevens!'—anyone at the table may tap 'Challenge!' if they suspect a bluff!",
        signatureRuleTitle = "Face-Down Claims & Challenges",
        signatureRuleDetail = "Target rank climbs sequentially (A → 2 → 3 ... → K → A). If challenged, the played cards flip face-up: caught bluffer takes the ENTIRE pile; wrong challenger takes the pile!",
        signatureExample = "You hold ZERO 9s on your turn, so you boldly slip 1 card down saying 'One Nine'—everyone believes you and you get rid of a junk card!",
        scoringExample = "First player to empty their Hand (and survive any final challenge!) wins.",
        strategyTip = "Bluff with 1 card rather than 3–4—and NEVER challenge unless you hold 2+ copies of that rank yourself or the pile is still small!",
        commonMistakes = listOf("Claiming 'Three Jacks' when another player is holding two Jacks in hand (100% mathematically caught!).", "Forgetting four-of-a-kind auto-burns when enabled.")
    ),
    "liars-deck" to PresetTutorialBlueprint(
        setupDetail = "24-card stripped pack (9–A) for 2–4 players, two packs for 5–8. Five cards each, and everyone starts with 3 lives. Each round has one target rank, for example Queens.",
        turnExample = "Play 1–3 cards face-down claiming they all match the round's target rank—or tap 'Call Liar!' on the previous player!",
        signatureRuleTitle = "Short Pack, Short Lives",
        signatureRuleDetail = "A pack holds four cards of the target rank, and the four Aces count as that rank too unless you switch that off. Most hands cannot stay honest for long. A caught liar or a wrong accuser loses a life.",
        signatureExample = "Four players, one pack, and the target is Kings. The others have claimed seven Kings and you hold two Aces yourself: more than the eight cards that can count, so call Liar!",
        scoringExample = "Last surviving player with tokens wins the Match.",
        strategyTip = "Add up the claims and the target cards in your own hand. Past eight with one pack, or sixteen with two, somebody must be bluffing. Without wild Aces the limits are four and eight.",
        commonMistakes = listOf("Playing all your real target cards on Turn 1 and leaving yourself forced to bluff later.", "Calling Liar impulsively on Turn 1 without card-count evidence.")
    ),
    "court-intrigue" to PresetTutorialBlueprint(
        setupDetail = "15-card Micro-Court pack (5 roles × 3 copies: Treasurer, Assassin, Captain, Envoy, Warden) for 2–6 players. Deal 2 hidden Influence cards + 2 starting tokens each.",
        turnExample = "Claim 'I am the Treasurer—taking +3 tokens!' even if you don't hold a Treasurer. Anyone may Challenge your claim—or let it pass!",
        signatureRuleTitle = "Role Claims, Counter-Blocks & Influence Elimination",
        signatureRuleDetail = "Every role has a signature power or block (e.g., the Warden blocks the Assassin's strike!). Losing a Challenge or getting struck flips 1 of your 2 Influence cards face-up forever!",
        signatureExample = "You reach 7 tokens and launch an unblockable Forced Strike—forcing your rival to flip their last Influence card!",
        scoringExample = "Last player holding at least 1 face-down Influence card wins!",
        strategyTip = "Establish a believable role early (like claiming Treasurer on Turn 1) and keep track of which role cards have already been flipped face-up!",
        commonMistakes = listOf("Forgetting to check flipped face-up cards before bluffing a role (if all 3 Treasurers are dead, you'll be caught instantly!).", "Hoarding tokens until you hold 10 (a Forced Strike costs 7, and at 10+ tokens you MUST strike!).")
    ),
    "royal-courier" to PresetTutorialBlueprint(
        setupDetail = "16-card Royal Courier pack (Ranks 1–8) for 2–6 players. Set 1 card aside face-down, then deal 1 private card to each seat.",
        turnExample = "Draw 1 card (now holding 2), play 1 of them face-up to trigger its deduction effect (e.g., Scout #1 guesses an opponent's card!), and keep 1!",
        signatureRuleTitle = "1-Card Hand Deduction & Role Triggers",
        signatureRuleDetail = "1-Scout (5×): guess a non-1 card to eliminate; 2-Seer: peek a hand; 3-Duelist: compare hands; 4-Shield: protect 1 turn; 5-Envoy: force discard; 6-Regent: swap hands; 7-Chancellor: must play if holding 5/6; 8-Crown: highest card, eliminated if discarded!",
        signatureExample = "You hold Chancellor (7) + Regent (6)—you MUST play the Chancellor, tipping off sharp opponents that you're holding a 5 or 6!",
        scoringExample = "Last active Seat—or highest card when the deck empties—earns 1 Seal token. First to 4 Seals wins (5 with three players, 7 with two)!",
        strategyTip = "Track the 16-card roster carefully—by the last 3 cards, deduction often tells you your opponent's exact hidden card!",
        commonMistakes = listOf("Playing Envoy (5) on yourself when holding the Crown (8)—discarding Crown eliminates you instantly!", "Forgetting 1 mystery card was removed at Deal start.")
    ),
    "kemps" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 4 cards each to 4–8 players in 2-player partnerships + 4 face-up shared table cards.",
        turnExample = "Swap cards from your hand with the 4-card table pool until you assemble 4-of-a-kind (e.g., four Jacks)—then send your secret Signal to your Partner!",
        signatureRuleTitle = "Secret Partner Signals & 'Stop Kemps!' Intercepts",
        signatureRuleDetail = "You CANNOT call Kemps for yourself—your PARTNER must catch your signal and shout 'KEMPS!' (+1 pt). If an opponent spots your cue first and shouts 'STOP KEMPS!', THEY steal the point!",
        signatureExample = "You finish four 9s, tap your discreet Partner Signal cue, and your Partner calls 'KEMPS!' before rivals notice (+1 pt)!",
        scoringExample = "+1 pt for valid Kemps or Stop Kemps; -1 pt for any false call! First team to 5 wins.",
        strategyTip = "Watch what ranks opponents keep picking up from the center pool—if East grabbed three 7s, be ready to call Stop Kemps the second they glance at their partner!",
        commonMistakes = listOf("Calling Kemps for your OWN 4-of-a-kind (your Partner must call it!).", "Making your secret signal way too obvious.")
    ),
    "old-maid-babanuki" to PresetTutorialBlueprint(
        setupDetail = "54-card pack with ONE lone Joker (or 51 cards with 1 Queen removed) dealt evenly to 2–10 players. Immediately discard every matching rank pair in your starting hand!",
        turnExample = "Pick 1 blind face-down card from your neighbor's fanned hand—if it pairs a card you hold, discard the pair immediately!",
        signatureRuleTitle = "Poker-Face Blind Draw Survival",
        signatureRuleDetail = "Keep drawing blind clockwise until every pair is shed and ONE final player is stranded holding the lone unmatched Joker/Queen!",
        signatureExample = "Your neighbor holds 2 cards (including the Joker!)—watch their bluff and pick the safe card to clear your final pair!",
        scoringExample = "Everyone who clears their hand escapes; the final lone holder loses.",
        strategyTip = "Shuffle your hand order between draws so neighbors can't memorize which slot holds the dreaded Joker!",
        commonMistakes = listOf("Forgetting to discard a newly formed pair immediately after drawing.", "Leaving the Joker on the far edge of your hand every turn.")
    ),
    "liars-poker-escalation" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–10 players. Everyone starts with 1 hidden card in Deal #1 (adding +1 card each time you lose a challenge!).",
        turnExample = "Across 4 players (4 total hidden cards), Seat 1 claims 'Pair of 8s'; Seat 2 escalates to 'Pair of Kings'; Seat 3 doubts it and taps 'Call Liar!'",
        signatureRuleTitle = "Collective-Table Poker Escalation",
        signatureRuleDetail = "Every bid claims that a Poker hand exists somewhere among ALL players' combined hidden hands! Bids must strictly escalate until someone challenges and every hand flips face-up!",
        signatureExample = "With 12 total cards in play, Seat 1 bids 'Full House Aces over 9s'—all hands reveal only two Aces total, so Seat 1 loses and gets dealt +1 card next Deal!",
        scoringExample = "Reaching 6 penalty cards eliminates you; last Seat standing wins!",
        strategyTip = "Start your bid based on cards YOU actually hold—if you hold two Jacks, bidding 'Three Jacks' only needs one single Jack across the whole rest of the table!",
        commonMistakes = listOf("Bidding a hand using cards you don't realize have low odds across small card counts.", "Forgetting that losing gives you MORE cards—and more info—on the next Deal!")
    ),
    "bhabhi-thulla" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt completely to 3–8 players. The holder of the Ace of Spades leads Trick 1!",
        turnExample = "Trick 1 is pure Spades (everyone plays Spades if able). On Trick 2, Hearts is led—East is void and drops a 4♣ ('THULLA!')—play halts and whoever played the highest Heart MUST pick up the entire trick!",
        signatureRuleTitle = "The 'Thulla!' Mid-Trick Pickup Ambush",
        signatureRuleDetail = "As soon as ANY void player plays an off-suit card ('Thulla'), the trick stops IMMEDIATELY and the holder of the highest led-suit card scoops every card played so far!",
        signatureExample = "You played K♥ thinking you'd win cleanly—East drops a tiny 2♦ Thulla, forcing you to scoop 4 cards back into your hand!",
        scoringExample = "Everyone who empties their hand 'Gets Away' safely; the last player stranded with cards is the 'Bhabhi'!",
        strategyTip = "Dump your dangerous high cards (Aces, Kings, Queens) early while everyone still has cards in every suit—late in the Deal, high cards are Thulla magnets!",
        commonMistakes = listOf("Playing an Ace into a suit where another player is already void (guaranteed Thulla pickup!).", "Forgetting Ace of Spades always starts Trick 1.")
    ),
    "go-fish" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each (2–3 players) or 5 cards each (4–8 players); remaining cards form the center 'Pond'.",
        turnExample = "You hold two 7s. Ask Bob: 'Got any Sevens?' If Bob has any 7s, he hands them ALL over and you go again—otherwise 'Go Fish!' and draw 1 from the Pond!",
        signatureRuleTitle = "Books of Four & Streak Turns",
        signatureRuleDetail = "Whenever you collect all 4 cards of a rank, lay down a completed 'Book' for +1 point! Drawing the EXACT rank you just asked for ('Catching your wish!') ALSO grants you another turn!",
        signatureExample = "You asked for 9s, went fishing, and drew 9♦—reveal it, keep your turn, and ask Alice (who asked for 9s last turn!) for hers!",
        scoringExample = "Most completed 4-card Books when all 13 Books are laid down wins.",
        strategyTip = "Remember every single rank another player asks for—they MUST hold at least one copy of that rank right now!",
        commonMistakes = listOf("Asking for a rank you don't hold in your own hand (illegal!).", "Forgetting who just asked for which rank on the previous turn.")
    ),
    "quartets" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly to 3–8 players (no center draw pond once all cards are dealt!).",
        turnExample = "You hold Q♠ and Q♦. Ask Alice specifically: 'Do you have the Queen of Hearts?' If yes, she hands over Q♥ and you keep asking!",
        signatureRuleTitle = "Exact Suit-and-Rank Deduction",
        signatureRuleDetail = "Unlike Go Fish, you must name BOTH the exact rank AND exact missing suit you want from a specific Seat! Complete all 4 suits of a rank to lay down a Quartet (+1 pt).",
        signatureExample = "Bob just asked Alice for K♣ and missed—meaning Bob holds at least one King and Alice does NOT have K♣, so ask Carol for K♣!",
        scoringExample = "1 point per completed Quartet; highest total when all 13 Quartets finish wins!",
        strategyTip = "Listen closely to EVERY failed request around the table—it narrows down exact suit locations across all opponents!",
        commonMistakes = listOf("Asking for a suit you already hold or a rank you don't hold.", "Guessing randomly instead of tracking previous asks.")
    ),

    // --- Memory, Grid & Exchange (6) ---
    "golf-grid" to PresetTutorialBlueprint(
        setupDetail = "54-card pack dealt into a face-down 2×3 grid (6 cards per player; or 4/9-card grid in House Rules). Each player peeks/flips 2 starting cards face-up!",
        turnExample = "Draw from stock or discard; swap it with ANY of your 6 grid slots (face-up or face-down) to lower your total—or discard your stock draw and flip 1 hidden card!",
        signatureRuleTitle = "Matching Columns Cancel to ZERO!",
        signatureRuleDetail = "Whenever two cards stacked vertically in the SAME column share the same rank (even two 10-point Queens!), that entire column scores 0 points! Kings = 0, Jokers = -2!",
        signatureExample = "Column 1 has 9♠ over 9♦ (= 0!), Column 2 has K♣ (= 0) over A♥ (1), Column 3 has 2♦ over 3♣ (5) → total just 6 points!",
        scoringExample = "A=1, 2–10=face, J/Q=10, K=0, Joker=-2. Lowest cumulative total across 9 Deals ('holes') wins!",
        strategyTip = "Try to pair up any 8, 9, or 10 sitting in your grid rather than replacing it—canceling a column saves 10 points instantly!",
        commonMistakes = listOf("Discarding a card that would have canceled your opponent's exposed 10-point column!", "Flipping your final card too early when you still have high points.")
    ),
    "cabo-cambio" to PresetTutorialBlueprint(
        setupDetail = "54-card pack dealt 4 face-down cards to each of 2–8 players. Peek at your bottom 2 cards ONCE at the start—then memorize them!",
        turnExample = "Draw an 8♥ from stock, discard it to trigger its Spy Power (peek 1 of your own hidden cards!), and plan your next swap!",
        signatureRuleTitle = "Spy Action Cards, Out-of-Turn Snaps & Red Kings (-1)!",
        signatureRuleDetail = "Discarding 7–8 peeks your own card, 9–10 peeks an opponent's card, J–Q blind-swaps two cards, and Black K peeks & swaps! Snap ANY matching rank from your grid onto the discard pile out of turn to shrink your grid!",
        signatureExample = "Someone discards a 6♣; you remember your bottom-left card is 6♥—SNAP it onto the pile to drop from 4 cards down to 3!",
        scoringExample = "Red Kings=-1, Jokers=-2, A=1, 2–10=face, J/Q=10, Black K=13. Call 'Cambio!' when lowest (failing adds a penalty!).",
        strategyTip = "Memorize your 4 slots like compass points (TL, TR, BL, BR)—and snap aggressively whenever you're 100% sure of a match!",
        commonMistakes = listOf("Snapping the WRONG hidden card (costs a penalty card added to your grid!).", "Confusing Red Kings (-1!) with Black Kings (+13!).")
    ),
    "thirty-one" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 3 cards each to 2–9 players, each starting with 3 life tokens; flip 1 discard card.",
        turnExample = "You hold A♠ 9♠ 5♥ (20 Spades). Draw K♠ from the discard pile, drop 5♥—now you hold 30 Spades! Knock on your next turn!",
        signatureRuleTitle = "Single-Suit 31 (Blitz) & 30.5 Three-of-a-Kind",
        signatureRuleDetail = "Only cards of the SAME suit add together (A=11, K/Q/J/10=10, 2–9=face), EXCEPT three-of-a-kind (any rank!) scores 30.5! Hitting 31 ends the Deal immediately!",
        signatureExample = "Holding 4♠ 4♥ 4♣ scores 30.5—beating a 30-point single-suit hand (A-K-9)!",
        scoringExample = "Lowest hand after a Knock loses 1 life (if the Knocker alone is lowest, the Knocker loses 2 lives; a Knocker who only ties is safe!). Last survivor wins.",
        strategyTip = "Knock aggressively with 26–28 early in a Deal—opponents only get ONE draw to catch you!",
        commonMistakes = listOf("Forgetting to Knock when holding 28+ and getting ambushed by an instant 31.", "Adding cards of two different suits together.")
    ),
    "cuckoo" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt JUST ONE card to each of 3–16+ players, each starting with 3 life tokens.",
        turnExample = "You look at your single card: a terrible 3♣! Ask your neighbor on the left to swap—unless they hold a King and shout 'CUCKOO!' to block you!",
        signatureRuleTitle = "Single-Card Passing & King Blocks",
        signatureRuleDetail = "Clockwise around the table, keep your card or force a swap with your left neighbor (Dealer may swap with the top stock card). Kings ALWAYS block swaps!",
        signatureExample = "Everyone flips simultaneously: your 8♥ survives safely while Seat 4's lone Ace (low=1!) loses a life token!",
        scoringExample = "Lowest single rank (Aces low!) loses 1 life token each Deal. Last player standing wins!",
        strategyTip = "Keep anything 7 or higher—swapping a 7 risks trading right into an opponent's 2 or Ace!",
        commonMistakes = listOf("Thinking Ace is high (in classic Cuckoo / Chase the Ace, Ace is the LOWEST card!).", "Forgetting Kings block swaps.")
    ),
    "concentration-pairs" to PresetTutorialBlueprint(
        setupDetail = "52-card pack arranged face-down in a shared memory grid for 2–8 players.",
        turnExample = "Flip 2 face-down cards: 9♠ and 9♦—MATCH! Claim the pair (+1 point) and immediately take another turn!",
        signatureRuleTitle = "Memory Grid & Streak Turns",
        signatureRuleDetail = "Remember every single mismatched card flipped by yourself AND your opponents so you can chain 3, 4, or 5 pairs in a single streak turn!",
        signatureExample = "Opponent flips Q♣ and 4♥ (no match). You flip a new card—4♠!—and immediately snap up the 4♥ they just showed you!",
        scoringExample = "1 point per captured pair; highest pair count when the grid clears wins!",
        strategyTip = "Early on, always flip ONE brand-new unknown card first—if it matches something you've already seen, you guarantee a pair!",
        commonMistakes = listOf("Flipping two unknown cards when you already saw a match on the previous turn.", "Losing track of cards flipped on opponents' turns.")
    ),
    "trash-garbage" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2, one more pack for every two players after that. Ten cards face down each, in two rows of five.",
        turnExample = "You draw a 4 and put it in place four. A 9 lay there, so it goes to place nine, and so on until a card does not fit.",
        signatureRuleTitle = "Jacks Are Wild",
        signatureRuleDetail = "A Jack may stand in any place. When the real card turns up you put it there and move the Jack somewhere else. Queens and Kings fit nowhere and end your turn.",
        signatureExample = "A Jack stands in for your 6. You draw a 6, put it in and use the Jack for place eight.",
        scoringExample = "You need only four more places and turn up 2, 5, 7 and Ace one after another: your row is full in a single turn.",
        strategyTip = "Put a Jack where most copies of the real card are already gone.",
        commonMistakes = listOf("Leaving a usable card on the discard pile and drawing blindly.", "Using a Jack in a place whose card is likely to turn up soon.")
    ),

    // --- Layout, Connecting & Adding (7) ---
    "cribbage" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–4 players. Deal 6 cards each (2p), discard 2 cards face-down into the Dealer's 4-card Crib, then cut 1 'Starter' card!",
        turnExample = "Pegging Phase: play cards alternating up to 31—calling 'Fifteen for 2!', 'Pair for 2!', 'Run of 3 for 3!', or 'Go (+1)'!",
        signatureRuleTitle = "Play-to-31 Pegging + 15s, Runs, Pairs & The Crib",
        signatureRuleDetail = "Score TWICE per Deal: first during interactive Pegging (up to 31), then count your 4-card Hand + shared Starter card (15s=2, Pairs=2, Runs=length, 4/5-card Flush=4/5, Jack of Starter suit 'His Nobs'=1)—and Dealer scores the Crib too!",
        signatureExample = "5♥ 5♣ 5♦ J♠ + 5♠ Starter = 8 fifteens (16) + 4-of-a-kind (12) + His Nobs (1) = the legendary 29-point perfect hand!",
        scoringExample = "First player to peg 121 points (or 61 in short board) wins! Failing to pass 90 is a 'Skunk'!",
        strategyTip = "When it's your OPPONENT'S Crib, never throw them 5s, pairs, or connected cards (like 7-8)—save your 5s for your own Hand or Crib!",
        commonMistakes = listOf("Leading a 5 during Pegging (your opponent immediately drops a 10-card for Fifteen-2!).", "Forgetting to count the cut Starter card with your 4-card hand.")
    ),
    "sevens" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt completely to 3–8 players. The holder of the 7 of Diamonds (or any 7) opens the center layout!",
        turnExample = "Table shows 7♦ and 6♦. Play 8♦ (extending Diamonds up), 5♦ (down), or another 7 (opening a new suit row)—Pass only if you have zero legal plays!",
        signatureRuleTitle = "Domino Suit-Row Blocking",
        signatureRuleDetail = "Each suit builds strictly outward from its 7 (7 → 8..K up, and 7 → 6..A down). Holding onto a key 6 or 8 starves everyone else holding higher/lower cards of that suit!",
        signatureExample = "You hold 6♠ and 2♠, while rivals hold 5♠-4♠-3♠: delay playing 6♠ as long as possible to force opponents to pass!",
        scoringExample = "First player to empty their Hand wins; opponents score remaining card penalties.",
        strategyTip = "Play cards from suits where you hold EXTREME ends (Aces or Kings) right away so you don't get blocked yourself!",
        commonMistakes = listOf("Opening a suit row early when you hold ZERO high or low cards in that suit (helping only opponents!).", "Passing illegally when a legal play exists.")
    ),
    "ninety-nine" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 3 cards each to 2–10+ players, each starting with 3 life tokens. Running total starts at 0.",
        turnExample = "Total is 89. Play a 10 to SUBTRACT 10 (dropping to 79!), draw 1 replacement card, and pass the turn safely!",
        signatureRuleTitle = "Special Action Cards at 99!",
        signatureRuleDetail = "4 = Reverse (+0), 9 = Hold (+0), 10 = +10 OR -10, K = Jump straight to 99, A = +1 OR +11, all other cards add face value (J/Q = +10)! Never push the total over 99!",
        signatureExample = "Total is 99! Drop a 4 (reverses at 99!), a 9 (holds at 99!), a 10 (drops to 89!), or a King (holds at 99!) to force the next seat to bust!",
        scoringExample = "Unable to stay ≤99? Lose 1 life token and reset to 0. Last survivor wins!",
        strategyTip = "HOARD 4s, 9s, 10s, and Kings during the early 0–80 climb—they are your survival oxygen once the total hits 99!",
        commonMistakes = listOf("Wasting a 9 or 10 when the total is only 35.", "Forgetting to draw 1 replacement card after playing.")
    ),
    "kings-in-the-corner" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–6 players; place 4 single face-up cards N/S/E/W around the center stock!",
        turnExample = "Draw 1 card, stack red-on-black descending (e.g., 6♥ onto 7♠), slide an entire 7♠-6♥ pile onto 8♦ to open a blank space, and drop a King into a diagonal Corner!",
        signatureRuleTitle = "Diagonal King Corners & Whole-Pile Moves",
        signatureRuleDetail = "Kings open the 4 diagonal corners (NW/NE/SW/SE). Moving an entire N/S/E/W stack onto another pile frees an empty orthogonal slot where ANY card from your hand can be played!",
        signatureExample = "You hold K♣, Q♦, J♠: drop K♣ into a Corner, stack Q♦ and J♠ straight on top—shedding 3 cards in one turn!",
        scoringExample = "First out scores 1 pt per leftover opponent card (10 pts per King!).",
        strategyTip = "Play Kings into corners IMMEDIATELY—not only do they save you a 10-point penalty, they create brand-new landing pads for your Queens and Jacks!",
        commonMistakes = listOf("Forgetting you can move an ENTIRE pile onto another pile to free an empty space.", "Leaving a King in hand when someone is down to 1 card.")
    ),
    "spite-and-malice" to PresetTutorialBlueprint(
        setupDetail = "One 52-card pack for each of 2–4 players, shuffled together. Each player gets a 20-card Payoff stack (top card face-up), 5 Hand cards, and 4 personal side discard piles.",
        turnExample = "Play Aces to start shared center piles (A → 2 → ... → Q; Kings are WILD!). Chain plays from your Payoff stack, Hand, and Side piles—then end your turn by discarding 1 card!",
        signatureRuleTitle = "20-Card Payoff Race & Wild Kings",
        signatureRuleDetail = "Your ONLY goal is emptying your 20-card Payoff stack! Whenever your 5-card Hand empties mid-turn, immediately draw 5 fresh cards and KEEP GOING!",
        signatureExample = "Your Payoff top card is 4; center shows 2. Drop a Wild King (as 3!) from hand, then drop your Payoff 4 right on top!",
        scoringExample = "First player to play their 20th Payoff card wins the Match!",
        strategyTip = "Keep your 4 personal Side piles neatly ordered (high cards descending to low, or duplicates stacked) so you don't bury cards you'll need next turn!",
        commonMistakes = listOf("Burying a low card (like a 2 or 3) underneath a Queen in your Side piles.", "Playing cards that help your opponent's visible Payoff card instead of blocking them.")
    ),
    "pope-joan-stops" to PresetTutorialBlueprint(
        setupDetail = "52-card pack without the 8 of Diamonds, dealt to 3 to 8 players and one dead hand. The last card of the dead hand is turned up for trumps. The dealer dresses the board: 6 on Pope, 2 each on Matrimony and Intrigue and 1 on the others.",
        turnExample = "You lead the 5 of Clubs. The next player has the 6, you have the 7, and the 8 lies in the dead hand: the run stops and you lead again.",
        signatureRuleTitle = "Pools Roll Over",
        signatureRuleDetail = "A pool nobody wins stays on the board and grows with each Deal. The Pope and Matrimony can become the biggest prizes of the evening. If the card turned up for trumps is itself a pool card, the dealer wins that pool at once.",
        signatureExample = "Hearts are trumps and you hold King and Queen: play them in one run and you win King, Queen and Matrimony together.",
        scoringExample = "You go out while your rivals hold 9 cards: 9 chips and the Game pool.",
        strategyTip = "The 7 of Diamonds is always a stop, because the 8 is missing. Leading it keeps the lead with you.",
        commonMistakes = listOf("Thinking the Ace is high: it is the lowest card here.", "Holding the 9 of Diamonds too long. It can only be led when it is your lowest Diamond.")
    ),
    "russian-bank-crapette" to PresetTutorialBlueprint(
        setupDetail = "Two 52-card packs (104 cards) for 2 players. Each player has a 12-card Reserve, a Stock, a Waste pile, and 4 tableau spaces flanking 8 shared Ace-to-King center foundations!",
        turnExample = "Move Aces to the center foundations, build alternating-color descending tableau rows, and load ±1 same-suit cards directly onto your OPPONENT'S Waste or Reserve!",
        signatureRuleTitle = "Loading Your Rival's Piles & Shouting 'Crapette!'",
        signatureRuleDetail = "Uniquely, you can unload your own cards ONTO your opponent's exposed Reserve or Waste pile (±1 same suit)—burying their progress! Miss a mandatory Foundation move and your rival shouts 'CRAPETTE!' to end your turn!",
        signatureExample = "Opponent's Reserve shows 8♥; you load 9♥ and then 10♥ from your Reserve and the tableau onto it—blocking their 8♥ and shedding 2 cards!",
        scoringExample = "First player to empty Reserve, Stock, and Waste wins (30 bonus + 2 per rival Reserve card + 1 per Stock/Waste).",
        strategyTip = "Always scan ALL 8 center foundations BEFORE touching your tableau—otherwise your opponent will catch you with a 'Crapette!' stop!",
        commonMistakes = listOf("Missing an available Ace-to-King play onto the shared foundations (instant Crapette!).", "Forgetting you can load cards BOTH up (+1) and down (-1) in the same suit onto your rival's piles.")
    ),

    // --- Compendium / Multi-Contract (6) ---
    "barbu" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. The declarer stays for seven Deals in a row and has to play all seven contracts.",
        turnExample = "You are declarer with a long run of Clubs headed by the Ace and King, so you name Trumps and choose Clubs: every trick you win is worth 5 points.",
        signatureRuleTitle = "Doubling the Declarer",
        signatureRuleDetail = "After the contract is named, each player in turn may double. In the avoidance contracts you may double anyone, in Trumps and Dominoes only the declarer, and the declarer may double back. Every player must double each declarer at least twice in that declarer's seven Deals.",
        signatureExample = "You doubled the declarer in No Queens. You lose 6 points and they lose 18: the difference of 12 is paid once more, so you gain 12 and they lose 12 on top.",
        scoringExample = "In No Last Two you win trick 12 and trick 13: -10 and -20, so -30 for the Deal.",
        strategyTip = "Play your risky contracts while the hand suits them. Leaving Trumps or Dominoes for the last Deal means playing it with whatever you are dealt.",
        commonMistakes = listOf("Leading Hearts in No Hearts or No King of Hearts while you still hold another suit: it is not allowed.", "Forgetting your two compulsory doubles until the declarer's last Deals.")
    ),
    "king" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. The match always lasts ten Deals.",
        turnExample = "Deal 3 is No Men: King of Spades is led and you hold the Queen and the 4. Either is safe from winning, but throw the Queen while you can.",
        signatureRuleTitle = "Six to Lose, Four to Win",
        signatureRuleDetail = "The six negative Deals take away exactly 1,300 points and the four trump Deals give back exactly 1,300, so the whole match adds up to zero.",
        signatureExample = "You are at -380 after the six bad Deals. Eight tricks in your own trump Deal are worth 200 of that back.",
        scoringExample = "Taking the King of Hearts costs 160 points, as much as eight tricks in No Tricks. The Deal stops as soon as it falls.",
        strategyTip = "In No King of Hearts, get rid of the Ace of Hearts and keep small Hearts with the King so that you can duck.",
        commonMistakes = listOf("Leading a Heart in No Hearts or No King of Hearts while you still hold another suit: it is not allowed.", "Naming your longest suit as trumps when it has no top cards.")
    ),
    "trix" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. The first kingdom belongs to the holder of the 7 of Hearts, and each king stays for five Deals.",
        turnExample = "In Trix the 10 of Clubs is already out. You may add the 9 of Clubs, any Jack, or the Queen if the Jack of that suit lies there.",
        signatureRuleTitle = "Exposed Cards Count Double",
        signatureRuleDetail = "A Queen or the King of Hearts laid open before play costs whoever takes it twice as much, and its owner earns the single value. An owner who takes their own exposed card after leading it just loses the normal value.",
        signatureExample = "You expose the Queen of Spades and a rival has to take it: they lose 50 and you gain 25.",
        scoringExample = "All five contracts of a kingdom add up to zero: -75, -130, -100 and -195 against +500.",
        strategyTip = "Name Trix when you hold two or more Jacks, or an Ace and a Two whose way out you control.",
        commonMistakes = listOf("Exposing a Queen from a short suit and having to win it back yourself.", "Playing Trix cards that free your rivals while you hold the blockers.")
    ),
    "coiffeur-jass" to PresetTutorialBlueprint(
        setupDetail = "36-card Swiss pack dealt 9 cards each to 4 players in partnerships. A match is twenty Deals, ten for each side.",
        turnExample = "You hold three Aces and long suits: choose Tops-Down on line 5, where there are no trumps and Aces win.",
        signatureRuleTitle = "Ten Lines, Ten Multipliers",
        signatureRuleDetail = "In a trump line the Under is worth 20 and the Nine 14. Tops-Down and Bottoms-Up have no trumps and Eights count 8. Slalom changes direction every trick, Gusti after five tricks and Misère gives you points for what you do not take. The Joker line is any contract you like.",
        signatureExample = "You take 124 points in Slalom: the 4 is dropped, 12 times 7 makes 84 for your side.",
        scoringExample = "A match in Roses, all nine tricks, is 25 times 1 = 25. The same in Misère, without a single trick, is 25 times 9 = 225.",
        strategyTip = "Spend weak hands on the low lines. Eighty points on line 1 cost you little, on line 10 they cost a lot.",
        commonMistakes = listOf("Forgetting which way the current Slalom trick runs.", "Using up the Joker line on a hand that would do as well elsewhere.")
    ),
    "herzeln" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7 to Ace) dealt 8 cards each to 4 players. One match is eight Deals.",
        turnExample = "In Deal 1 the 9 of Hearts is led. The 8 costs you nothing if somebody else wins; the Ten could cost you 10 points and more.",
        signatureRuleTitle = "Eight Deals, Eight Different Games",
        signatureRuleDetail = "The Deals come in this order: No Hearts, Tricks, No Tricks, No Queens, No King of Hearts, Last Trick, No Last Trick and Dominoes. What was good in one Deal is bad in the next.",
        signatureExample = "In Deal 6 you keep the Ace of a suit nobody has left to win the last trick and 40 points. In Deal 7 the same Ace costs you 40.",
        scoringExample = "You take the Ace, the Ten and the 7 of Hearts in Deal 1: 11 + 10 + 1 = 22 points lost.",
        strategyTip = "Count suits from the first trick on: two of the eight Deals depend on who wins the very last trick.",
        commonMistakes = listOf("Forgetting that a Ten beats a King.", "Playing Deal 7 as if it were Deal 6.")
    ),
    "custom-medley" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt out evenly.",
        turnExample = "You have three Eights and cards on both sides of them: serve Dominoes.",
        signatureRuleTitle = "Dealer's Choice From One Menu",
        signatureRuleDetail = "The menu is the same for everyone, but the order is yours. Match each dish to the hand you hold, because at the end you have to serve the ones that are left.",
        signatureExample = "Your last dish is No King of Hearts and you are dealt that very King with one small Heart. That is the price of leaving it so late.",
        scoringExample = "Winning 8 tricks in your Trumps Deal scores 40.",
        strategyTip = "Serve the dish that suits your hand least badly first when nothing suits it well: small penalties are easier to win back early.",
        commonMistakes = listOf("Taking the last two tricks by accident with a lone Ace.", "Holding on to Eights in Dominoes when nobody else can use them.")
    ),
    "scopa-d-assi" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (A–7, Knave=8, Cavalier=9, King=10) dealt 3 cards each to 2–4 players with 4 cards placed face-up on the table.",
        turnExample = "The table holds the 7 and 5 of Coins, the 3 of Cups, and the Cavalier of Swords. Drop any Ace—'Asso Piglia Tutto!'—and sweep ALL FOUR cards into your capture pile in a single move!",
        signatureRuleTitle = "Ace Takes All ('Asso Piglia Tutto')",
        signatureRuleDetail = "Standard Scopa rank/sum capturing applies for 2–King, but playing any Ace automatically captures every single card on the table (scoring a bonus Scopa ONLY if another lone Ace was already on the board)!",
        signatureExample = "You sweep the 7 and 6 of Coins and the 4 of Cups with an Ace: you lock up Settebello (+1) and move closer to the Coins majority (+1) and the Card majority (+1) at once!",
        scoringExample = "Each Deal awards 1 pt each for Most Cards, Most Coins, 7 of Coins (Settebello), Primera, plus +1 per non-Ace Scopa sweep; first to 11 wins!",
        strategyTip = "Don't waste an Ace on a 1-card table—wait until 3–4 cards (especially Coins and 7s!) build up, or hold an Ace late to steal the final sweep!",
        commonMistakes = listOf("Expecting a bonus +1 Scopa point when sweeping a multi-card table with an Ace.", "Leaving the 7 of Coins (Settebello) sitting on the table while Aces are still unplayed.")
    ),
    "tablanette" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 6 cards each per wave to 2–4 players, starting with 4 cards face-up on the table.",
        turnExample = "Table holds 6♥, 5♠, and 3♦. Play a King (value 14!) to capture 6 + 5 + 3 = 14 and sweep the entire board for a +1 Tabla!",
        signatureRuleTitle = "Court Sums (J=12, Q=13, K=14) & Flexible Ace (1 or 11)",
        signatureRuleDetail = "Unlike Casino, face cards have numeric capture sums (Jack=12, Queen=13, King=14) and Aces count as EITHER 1 or 11—allowing massive multi-card sweeps!",
        signatureExample = "Drop an Ace (as 11) to capture 7 + 4 AND 9 + 2 simultaneously—clearing all 4 cards for a Tabla!",
        scoringExample = "10♦ = +2, every other 10/J/Q/K/A and 2♣ = +1 each, Most Cards = +3, every Tabla sweep = +1; first to 101 wins!",
        strategyTip = "Prioritize capturing 10♦ (+2), 2♣ (+1), and high point cards—and avoid leaving a low sum (under 14) that hands your rival an effortless Tabla!",
        commonMistakes = listOf("Forgetting Jacks=12, Queens=13, and Kings=14 (not 11/12/13!).", "Forgetting an Ace can capture as 11 to sweep high-value table combinations.")
    ),
    "spit" to PresetTutorialBlueprint(
        setupDetail = "52-card pack split 26 cards each for 2 players. Each builds 5 tableau stacks (1, 2, 3, 4, 5 cards with top card face-up) and keeps the remaining 11 cards as their Spit stockpile.",
        turnExample = "Both players tap 'Spit!' to flip center starters (say 6♥ and Q♠). Immediately slam 5♣/7♦ onto 6♥ and J♥/K♣ onto Q♠ as fast as you can—no turns!",
        signatureRuleTitle = "5-Stack Tableau Race & Slap the Smaller Pile!",
        signatureRuleDetail = "Play ±1 rank (Aces wrap K↔2) from your 5 stacks onto either center pile, flipping newly exposed stack cards instantly. The first player to empty all 5 stacks slaps the SMALLER center pile!",
        signatureExample = "You clear your 5th stack first: Left Spit pile has 4 cards and Right has 19. Slap the 4-card pile so your rival gets stuck absorbing the 19-card pile for Round 2!",
        scoringExample = "Continue rounds until one player runs completely out of cards across both tableau and Spit stockpile!",
        strategyTip = "Work down your tallest stacks (the 4- and 5-card piles) early so you don't get stuck with unflipped hidden cards at the end!",
        commonMistakes = listOf("Accidentally slapping the BIGGER Spit pile when you empty your tableau first!", "Forgetting you can move a top card into an empty tableau slot to flip a hidden stack faster.")
    ),
    "pig-race" to PresetTutorialBlueprint(
        setupDetail = "Use 4 cards of one rank per player (e.g., 20 cards for 5 players, up to 52 for 13 players) dealt 4 cards each.",
        turnExample = "Everyone simultaneously passes 1 unwanted card left until you assemble four Queens—quietly tap Signal and watch who notices last!",
        signatureRuleTitle = "Silent Quartet Signal & P-I-G Elimination",
        signatureRuleDetail = "No noisy grabbing—once someone hits 4-of-a-kind and quietly activates Signal, every other player must immediately tap Signal too; the slowest seat gains a letter of P-I-G!",
        signatureExample = "Seat 2 hits four 8s and quietly taps Signal. Seats 1, 3, and 4 react within 1 second; Seat 5 misses it and earns a 'P'!",
        scoringExample = "Spell P → I → G to be eliminated; last remaining player (or lowest letter count) wins!",
        strategyTip = "Pick your target quartet rank quickly on pass #1 and keep one eye on the Signal indicator at all times so you never get caught daydreaming!",
        commonMistakes = listOf("Switching which rank you're collecting three times while neighbors assemble a clean quartet.", "Tapping Signal early as a false alarm before anyone actually holds 4-of-a-kind.")
    ),
    "verish-ne-verish" to PresetTutorialBlueprint(
        setupDetail = "Stripped 36-card pack (6 through Ace) dealt evenly to 2–6 players; any 4-of-a-kind in hand automatically burns face-up!",
        turnExample = "You lead two cards face-down calling 'Two Queens' (actually Q♠ + 7♦). Next player must either call 'Ne Verish!' (Challenge) or add more cards claiming Queens!",
        signatureRuleTitle = "Free-Rank Bluffs, 'Ne Verish!' Challenges & Auto-Burn",
        signatureRuleDetail = "Unlike Cheat's fixed A→2→3 order, the leader picks ANY rank—and the next player can pile onto that same claim or call 'Ne Verish!' to inspect the last play!",
        signatureExample = "You catch Seat 2 bluffing on 'Three Aces': Seat 2 absorbs the entire center pile, and if they accidentally assemble four 9s they burn them immediately!",
        scoringExample = "First player to empty their Hand wins; last player stuck with cards loses.",
        strategyTip = "Because only 36 cards exist, count how many of a rank have already burned—claiming 'Three Kings' when a rival holds two Kings is instant trouble!",
        commonMistakes = listOf("Bluffing a rank that another player is already holding 2–3 copies of.", "Challenging every single turn instead of letting small bluffs pass while the pile is tiny.")
    ),
    "authors-literature" to PresetTutorialBlueprint(
        setupDetail = "48-card pack (all four 8s removed) dealt 8 cards each to 6 players in two 3-player teams (sitting alternating around the table).",
        turnExample = "You hold 3♠ and 6♠ (Low Spades: 2–7). Ask Opponent B: 'Do you have the 4♠?'—if yes, they hand it over and you keep asking!",
        signatureRuleTitle = "Eight 6-Card Half-Suits & Zero-Error Team Declarations",
        signatureRuleDetail = "Each suit splits into Low (2–7) and High (9–A). You may only ask for a card in a Half-Suit you ALREADY hold (and don't own yet). To score a Half-Suit, name the EXACT teammate holding all 6 cards!",
        signatureExample = "Your team owns all 6 High Hearts (9–A): you declare 'I have 9♥ & Q♥, Partner A has 10♥ & K♥, Partner B has J♥ & A♥' → +1 Half-Suit!",
        scoringExample = "First team to claim 5 of the 8 Half-Suits wins the Match (any wrong card assignment awards the Half-Suit to the rivals!).",
        strategyTip = "Listen to EVERY question asked at the table—whenever an opponent asks for 5♣, you immediately know they hold at least one Low Club AND don't hold 5♣!",
        commonMistakes = listOf("Asking for a card from a Half-Suit you don't hold any card in (illegal!).", "Declaring a Half-Suit while guessing which of your two teammates holds a missing card—a single slip hands the point away!")
    ),
    "six-card-golf" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt into a 2×3 face-down grid (6 cards) per player for 2–6 players; flip any 2 of your 6 cards face-up before Turn 1.",
        turnExample = "Column 1 has 9♥ on top and a face-down card below. You draw 9♣—swap it underneath 9♥ to cancel the entire column from 18 down to 0!",
        signatureRuleTitle = "Vertical Column Cancellations & Negative-2 Twos",
        signatureRuleDetail = "A vertical pair of matching ranks scores ZERO—even high Queens or Jacks! Kings score 0 individually, and Twos score -2 (so never pair two 2s in the same column!).",
        signatureExample = "Grid shows: [K, 2, Q] over [7, 4, Q]. Column 3 (Q/Q) = 0, K = 0, 2 = -2, 7+4 = 11 → crisp 9-point hole!",
        scoringExample = "A=1, 2=-2, 3–10=face, J/Q=10, K=0; lowest cumulative total after 9 holes wins!",
        strategyTip = "Avoid flipping your 6th card if you still hold a high total—wait until your grid is near 6 points or less before triggering everyone's final turn!",
        commonMistakes = listOf("Stacking two Twos in the same column (canceling -4 into 0 instead of keeping -4!).", "Discarding a card that completes an opponent's high vertical pair.")
    ),
    "four-card-peek-swap" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt as a 1×4 face-down row per player for 2–6 players. Peek once at your leftmost and rightmost outer cards, then place them back face-down.",
        turnExample = "Your outer cards are 2♣ and K♦ (remembered!). Draw a 3♥ from Stock—swap it blindly into Slot 2, flipping out a 10♠ to the discard pile!",
        signatureRuleTitle = "Hidden 4-Card Row Memory & Peek / Swap Powers",
        signatureRuleDetail = "Keep all 4 slots face-down in memory while trading out high ranks via Stock/Discard draws and power cards (Peek own card, Blind-Swap with a rival, or Draw-2) before calling Knock!",
        signatureExample = "You know your 4 hidden cards are 2, 3, A, 4 (= 10 total). Call Knock—every rival gets 1 last turn, then all rows flip!",
        scoringExample = "Lowest 4-card sum wins the Deal; cumulative totals across 5 Deals determine the overall winner (lowest wins).",
        strategyTip = "Replace your unknown middle slots early when you draw a low card (A–4) so you quickly know all 4 positions in your row!",
        commonMistakes = listOf("Forgetting which card you swapped into Slot 2 or Slot 3!", "Knocking too early with 18+ points when an opponent is sitting on single digits.")
    ),
    "fan-tan-parliament" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt completely around the table to 3–8 players; everyone puts 1 Play-Chip ante into the center pot.",
        turnExample = "7♥ is already on the table. You play 8♥ (or open a new suit with 7♠). If you have no legal card, pay 1 Play-Chip to the pot and Pass!",
        signatureRuleTitle = "Play-or-Pay Chip Fines & 5-Chip Seven Penalty",
        signatureRuleDetail = "Every suit builds outward from its 7 (up to K, down to A). Every Pass costs 1 Play-Chip—and passing while secretly holding a playable 7 costs a steep 5-chip fine!",
        signatureExample = "You hold 9♠ and K♠ but keep 8♠ in hand for two turns—forcing two rivals holding 10♠/J♠/Q♠ to pay Pass chips into the pot you're about to sweep!",
        scoringExample = "First player to empty their Hand sweeps the entire Play-Chips pot PLUS 1 chip per card remaining in rivals' Hands!",
        strategyTip = "Hold back middle cards (6s and 8s) in suits where you don't own the end cards (A/K), while rushing to extend suits where you hold the Ace or King!",
        commonMistakes = listOf("Opening a suit's 7 too early when you hold zero neighbors in that suit (helping rivals more than yourself!).", "Accidentally passing with a playable 7 in hand and eating the 5-chip penalty.")
    ),
    "loba-carioca" to PresetTutorialBlueprint(
        setupDetail = "Two packs with four Jokers for 2 to 4 players. Eleven cards each, twelve in the last Deal.",
        turnExample = "Deal 2 asks for a trio and a run of four. You hold three 9s and 4-5-6 of Hearts: a 7 or a 3 of Hearts, or a Joker, completes it.",
        signatureRuleTitle = "Seven Contracts",
        signatureRuleDetail = "Two trios; a trio and a run; two runs; three trios; two trios and a run; a trio and two runs; three runs. A trio is three cards of a rank, a run is four or more cards of one suit in order.",
        signatureExample = "In Deal 7 you need three runs of four, which is your whole hand, so you lay everything down and go out in one go.",
        scoringExample = "Caught with a Joker, an Ace and a King: 50 + 20 + 10 = 80 points.",
        strategyTip = "Lay the contract down as soon as you have it. Once it lies there you can shed cards on every meld on the table.",
        commonMistakes = listOf("Collecting trios in a Deal that asks for runs.", "Keeping a Joker one turn too long.")
    ),
    "cassino-build" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 4 cards each per wave to 2–4 players, placing 4 starter cards face-up on the table.",
        turnExample = "You capture 10♦ (Big Casino = +2), A♠ (+2: Ace + Spade!), and 5♠ (+1 Spade!) in one turn—pegging +5 live points straight toward 61!",
        signatureRuleTitle = "Every Spade Scores +1 Live Toward 61 (Cribbage-Style!)",
        signatureRuleDetail = "Unlike standard 11-point Casino, EVERY single Spade captured scores +1 point immediately—A♠, J♠ and 2♠ (Little Casino) are even worth 2 points each—and you can win the Match mid-Deal the moment you hit 61!",
        signatureExample = "At 58 points, you capture 2♠ (+2) and 8♠ (+1) → 61 points! You win the Match on the spot without even finishing the Deal!",
        scoringExample = "24 base points per Deal: 13 Spades + 4 Aces + Big Casino (2) + Little Casino (1 extra) + Jack of Spades (1 extra) + Most Cards (3) + Sweeps (+1 each)!",
        strategyTip = "Never trail a Spade to the table if you have a non-Spade alternative—handing your opponent a free Spade is handing them a guaranteed point!",
        commonMistakes = listOf("Trailing low Spades (like 3♠ or 4♠) thinking they're worthless—EVERY Spade is worth a full point!", "Forgetting to check your opponent's live score when they're sitting at 57–60.")
    ),
    "zwickern" to PresetTutorialBlueprint(
        setupDetail = "52-card pack and three Jokers for up to 4 players, six Jokers for more. Four cards at a time, and a few cards on the table to start.",
        turnExample = "A 9 and a 6 lie there: the small Joker is worth 15 and takes both.",
        signatureRuleTitle = "High or Low",
        signatureRuleDetail = "An Ace counts 1 or 11, a Jack 2 or 12, a Queen 3 or 13 and a King 4 or 14. A pile can be built up by adding or down by subtracting, as long as you hold the card that takes the new value.",
        signatureExample = "On a King worth 14 you lay a 5 and call nine, because you hold a 9.",
        scoringExample = "A Zwick with the Joker worth 25: 1 point for the Zwick and 7 for the Joker.",
        strategyTip = "A loose Joker is too high for any other card. Build it down to a value you hold and it is yours.",
        commonMistakes = listOf("Overlooking that a court card also has a low value.", "Building a pile and then playing the card that should take it.")
    ),
    "chkobba-tunisian" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin/Tunisian pack (A–7, Q=8, J=9, K=10) dealt 3 cards each per wave to 2–4 players with 4 cards face-up on the table.",
        turnExample = "Table holds 7♦ (El Haya!), 4♣, and 3♠. You play 7♥—because a single 7♦ sits on the table, you MUST take 7♦ directly (claiming El Haya + a 7 toward Bermila)!",
        signatureRuleTitle = "Single-Card Capture Priority + Carta, Dinari, Bermila & El Haya",
        signatureRuleDetail = "If a single card on the table matches your card's rank, you MUST capture that single card instead of a multi-card sum! Clear every card off the board to shout 'Chkobba!' (+1 pt)!",
        signatureExample = "You win Carta (21+ cards = +1), Dinari (6+ Coins/Diamonds = +1), Bermila (3 Sevens = +1), El Haya (7♦ = +1), and 2 Chkobbas (+2) = 6 points in one Deal!",
        scoringExample = "First player or team to 11 (or 21) points wins the Match!",
        strategyTip = "Count all four 7s obsessively—winning at least three 7s locks up Bermila, and capturing 7♦ (El Haya) counts toward ALL FOUR scoring categories at once!",
        commonMistakes = listOf("Trying to capture 4+3 with a 7 when a lone 7 is already sitting on the table (single-rank match takes priority!).", "Leaving a sum of 10 or less on the table that hands your rival an easy Chkobba.")
    ),
    "racing-demon" to PresetTutorialBlueprint(
        setupDetail = "Each of 2–6 players uses their OWN 52-card pack: deal a 13-card 'Demon' pile (top card face-up), 4 single-card work piles, and keep 35 cards in hand!",
        turnExample = "All players go simultaneously! Flip your Ace of Hearts to the shared center, stack 2♥-3♥-4♥ from your Demon pile while opponents race to play 5♥ before you!",
        signatureRuleTitle = "Simultaneous Multi-Deck Race to Empty Your 13-Card Demon Pile",
        signatureRuleDetail = "No turns! Build alternating-color descending columns on your 4 personal work piles, cycle your stock by 3s, and fire cards onto ANY shared Ace→King center pile until someone empties their 13-card Demon pile and shouts 'Out!'",
        signatureExample = "You place 18 cards in the center (+18) and empty your Demon pile (0 left = 0 penalty) → +18 pts! A slow rival placed 10 (+10) with 7 Demon cards left (-14) → -4 pts!",
        scoringExample = "+1 pt per card you placed in the shared center, -2 pts per card still left in your Demon pile; first to 100 wins!",
        strategyTip = "Always prioritize moving your top Demon card FIRST—every leftover Demon card costs -2 points, so keeping your Demon pile moving is worth double!",
        commonMistakes = listOf("Spending too long rearranging your 4 work piles while forgetting to play your exposed Demon card.", "Forgetting you can play onto ANY player's center Ace pile, not just your own!")
    ),
    "beggar-my-neighbor" to PresetTutorialBlueprint(
        setupDetail = "52-card pack divided evenly face-down between 2–4 players (26 cards each in 2-player). Nobody peeks at their stack!",
        turnExample = "You flip Q♠! Your opponent must pay 2 tribute cards: they flip 6♣, then K♦—STOP! Their King bounces a 3-card tribute right back onto YOU!",
        signatureRuleTitle = "Court-Card Tribute Chains (J=1, Q=2, K=3, A=4)",
        signatureRuleDetail = "Flip top cards rapidly onto the center stack. Any court card demands tribute from the next player (J=1, Q=2, K=3, A=4). If they flip only number cards, you sweep the entire pile; if they flip ANY court card, tribute reverses immediately!",
        signatureExample = "Opponent flips A♥ (4 tribute!). You flip 9♠, 4♦, 2♣, and on the very last chance flip J♣—turning the tables! Now your opponent owes 1 card, and if it is a number card, the whole pile is yours!",
        scoringExample = "Sweep cards onto the bottom of your stack; last player holding all 52 cards wins!",
        strategyTip = "In Split-Table 2-player mode, keep a steady rhythm and track how many Aces and Kings are buried in the current pile—winning a 20-card tribute war swings the whole duel!",
        commonMistakes = listOf("Stopping a tribute chain early—an Ace demands FOUR full cards unless interrupted by another J/Q/K/A.", "Forgetting that Aces count as the highest tribute (4 cards) in Beggar-My-Neighbor.")
    ),
    "mentiroso" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack dealt evenly to 3–8 players; any 4-of-a-kind collected in hand automatically burns face-up!",
        turnExample = "You lead two cards face-down declaring 'Two Kings!' (actually K♠ + 4♦). Seat 2 adds a card saying 'One more King!'—Seat 3 shouts '¡Mentiroso!' and catches Seat 2's bluff!",
        signatureRuleTitle = "40-Card Spanish Deck Claims & '¡Mentiroso!' Challenges",
        signatureRuleDetail = "The leader picks any rank (1–7, Knave, Knight, King) and plays 1–3 cards face-down. Each next Seat adds more cards of that same claimed rank OR shouts '¡Mentiroso!' to flip the last play!",
        signatureExample = "Seat 1 claims 'Three Aces' while you ALREADY hold two Aces in your hand—shout '¡Mentiroso!' immediately for a guaranteed catch!",
        scoringExample = "Caught liar takes the entire center pile; wrong challenger absorbs the pile! First to 0 cards wins.",
        strategyTip = "Play truthful 2- and 3-card drops early to build credibility, then slip a single awkward card into a big pile when nobody wants to risk picking up 12 cards!",
        commonMistakes = listOf("Adding onto a claimed rank when 4+ cards have already been claimed (almost guaranteed to trigger '¡Mentiroso!'!).", "Bluffing a rank that already burned out of the 40-card pack.")
    ),
    "pattern-prophet" to PresetTutorialBlueprint(
        setupDetail = "Two 52-card packs for 3–6 players. One player acts as 'Nature' (Dealer) and secretly chooses a sequence rule (e.g., 'Alternate Red & Black' or 'Same Suit OR Higher Rank'); each Scientist gets 14 cards, and 1 starter card opens the Mainline.",
        turnExample = "Mainline shows 4♥ → 7♠ → 9♦. You test 8♦: Nature marks it REJECTED (moves to Sideline + draw 2 penalty cards!). Next player tests 3♣: ACCEPTED (stays on Mainline!).",
        signatureRuleTitle = "Scientific-Method Hypothesis Testing & Declaring Prophet",
        signatureRuleDetail = "Every Accepted card shrinks your hand; every Rejected card stays visible on the Sideline as a clue while costing you 2 extra cards! Crack the secret law to declare Prophet and guide the rest of the round!",
        signatureExample = "From the Accepted Mainline (4♥→7♠→9♦→3♣) and Rejected Sideline (8♦ after 9♦), you deduce 'Alternate Red & Black!' and empty your hand without a single error!",
        scoringExample = "Scientists score based on fewest cards left (+bonus for going out first / accurate Prophet); Nature scores highest when at least one Scientist cracks the rule but not everyone instantly!",
        strategyTip = "Don't just play safe cards—early on, run a deliberate 'falsification experiment' to eliminate competing hypotheses quickly!",
        commonMistakes = listOf("As Nature, inventing a hyper-obscure rule nobody can ever deduce (Nature scores 0 if everyone stalls!).", "Ignoring Rejected sideline cards—negative experiments are often your strongest clues!")
    ),
    "nine-card-golf" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (2 packs for 4+ players) dealt into a 3×3 face-down grid (9 cards) per player; flip any 2 of your 9 cards face-up before Turn 1.",
        turnExample = "Column 2 already shows two 10s (10♥ and 10♠) with one face-down slot left. You draw 10♦—drop it into Column 2 to cancel ALL THREE Tens from +30 straight down to 0!",
        signatureRuleTitle = "3×3 Grid Triple-Column Cancellations & -2 Jokers",
        signatureRuleDetail = "In Nine-Card Golf, matching all THREE cards vertically in a column cancels the entire column to 0 points! Kings = 0, Jokers = -2, and matching pairs alone do NOT cancel—you need the full vertical triple!",
        signatureExample = "Column 1 = [Q, Q, Q] (0!), Column 2 = [K, Joker, A] (-1!), Column 3 = [2, 3, K] (5) → dazzling 4-point 9-card hole!",
        scoringExample = "Joker=-2, K=0, A=1, 2–10=face, J/Q=10; lowest cumulative score over 9 holes wins!",
        strategyTip = "Build vertical triples out of medium/high cards (8s, 9s, 10s, Qs) that opponents happily discard—while keeping low Aces, 2s, Kings, and Jokers in your other columns!",
        commonMistakes = listOf("Assuming a 2-card vertical pair cancels like in Six-Card Golf (Nine-Card Golf requires all THREE cards in the column to match!).", "Discarding a card that completes an opponent's 3-card column.")
    ),
    "knock-thirty-one" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 3 cards each to 2–9 players, flipping 1 card face-up beside the Stock. Everyone starts with 3 life tokens!",
        turnExample = "You hold A♥ (11), K♥ (10), and 9♣. Draw Q♥ from the discard pile, drop 9♣, and flip your hand shouting '31 BLITZ!'—every other player instantly loses a life!",
        signatureRuleTitle = "Instant 31 'Blitz!', 30.5 Trips & Double-Penalty Bad Knocks",
        signatureRuleDetail = "Score your highest single-suit total (A=11, K/Q/J=10, 2–10=face), or 30.5 for any 3-of-a-kind! Hitting 31 ends the Deal instantly; Knocking gives everyone 1 final turn (but the Knocker loses 2 lives if they finish lowest!).",
        signatureExample = "You hold 28 in Spades (A♠+10♠+7♠) on Turn 2 and Knock early—catching two rivals stuck at 19 and 22!",
        scoringExample = "Lowest hand loses 1 life token (Knocker loses 2 if lowest; 0 lives = 'On Fire / Swimming' on last chance or eliminated!). Last survivor wins!",
        strategyTip = "Knock aggressively on Turn 1 or 2 with 24+ points before opponents have time to assemble 29–31—and watch every suit opponents pick up from the discard pile!",
        commonMistakes = listOf("Knocking late with 22 points when everyone has been drawing the same suit for four turns (risking the 2-life penalty!).", "Forgetting three-of-a-kind (even three 2s!) beats every hand except 31 at 30.5 points!")
    ),
    "clockwork-race" to PresetTutorialBlueprint(
        setupDetail = "52-card pack laid out in 13 piles of four around a clock: Ace at one, Jack at eleven, Queen at twelve, Kings in the middle.",
        turnExample = "You turn a 5 at two o'clock, go on to five o'clock and turn a Jack there, and so on until a King stops you.",
        signatureRuleTitle = "The Fourth King",
        signatureRuleDetail = "Each King locks one place in the middle and passes the turn. When the fourth appears the Deal is over at once, no matter how many cards are still face down.",
        signatureExample = "Three Kings are out and you turn a long chain of nine cards. The tenth is the last King: you keep nine points and the Deal ends.",
        scoringExample = "Seven cards and the fourth 9 among them: 7 + 5 = 12 points.",
        strategyTip = "Start at the hour with the most face-down cards: a chain ends when it reaches an hour that has run out.",
        commonMistakes = listOf("Counting on a long chain: every King ends your turn, not only the fourth one.", "Starting at an hour with a single face-down card, which can end the chain early.")
    ),
    "cribbage-three-hand" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3 cutthroat players. Deal 5 cards each PLUS 1 face-down mystery card straight into the Dealer's Crib; each player discards 1 card to complete the 4-card Crib!",
        turnExample = "Pegging count sits at 19 after Seat 1 played 10♥ and Seat 2 played 9♣—you drop 8♠ for a 3-card Run (+3!) and 27, setting up a Go!",
        signatureRuleTitle = "5-Card Deal + Mystery Crib Card & 3-Way Pegging Traps",
        signatureRuleDetail = "Unlike 2-player Cribbage (6 cards, discard 2), every player discards just 1 card to the Crib alongside a blind card from the deck—and 3-way Pegging to 31 creates explosive 3-of-a-kind (+6) and 4-card Run (+4) combos!",
        signatureExample = "You hold 5♥-5♠-6♣-J♦ and the cut Starter flips 4♦: four 15s (8 pts) + Pair (2) + Double Run (6) + His Nobs (1) = 17 points in the Show!",
        scoringExample = "First of the 3 players to peg 121 points wins immediately (non-dealers count their Hands BEFORE the Dealer counts Hand + Crib)!",
        strategyTip = "When you are NOT Dealer, NEVER toss a 5 or a middle connector (6/7/8) into the Crib—and in 3-way Pegging, avoid leaving the count at 21 (handing the next seat a 10 for 31)!",
        commonMistakes = listOf("Forgetting the Dealer's Crib contains 1 totally random blind card from the deck!", "Discarding a 5 into an opponent's Crib to keep a marginal hand.")
    ),
    "telefunken" to PresetTutorialBlueprint(
        setupDetail = "Two packs with four Jokers for 2 to 4 players, eleven cards each.",
        turnExample = "Deal 3 asks for four of a kind. You hold three Tens and a rival throws the fourth: spend a token and buy it.",
        signatureRuleTitle = "Seven Contracts, Seven Tokens",
        signatureRuleDetail = "Three of a kind without a wild card; two threes; one four; two fours; one five; two fives; and at last a three with a run of seven, which has to be laid down in one go. Every buy uses one of your seven tokens, and they are never refilled.",
        signatureExample = "You used five tokens in the first four Deals. Two are left for the two fives and the long run.",
        scoringExample = "You are caught with two Kings and a 4 after somebody goes out: 24 points.",
        strategyTip = "Keep at least three tokens for the last three Deals. Five of a kind is hard to draw on your own.",
        commonMistakes = listOf("Buying cards that do not finish anything: each one is also an extra card in your hand.", "Using a Joker in the first contract, which has to be pure.")
    ),
    "sweep-seep" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 or 4 players (2v2). First player receives 4 cards + 4 table cards and bids a starting 'House' value from 9 to 13 (J=11, Q=12, K=13)—then everyone receives the rest of their 12 cards!",
        turnExample = "Table has a lone 4♠ and 6♥. You drop 2♦ onto them building a 12-House (4+6+2=12!), cementing it with your Queen on the next turn—then sweep the entire table for a +50 SEEP!",
        signatureRuleTitle = "Fortified 9–13 'Houses', 100-Point Deck & 50-Point Sweeps ('Seeps')",
        signatureRuleDetail = "Only values 9–13 can form Houses (builds), and cementing two matching stacks into a 'Pucca' (Double) House stops opponents from increasing it! Card points total 100 (all Spades = face value 1..13 + 3 other Aces + 10♦=6), and clearing the table scores +50!",
        signatureExample = "Your team captures 64 of the 100 card points PLUS one 50-point Seep = 114 pts vs. rivals' 36 pts!",
        scoringExample = "Card points (100 total: Spades=1..13, other Aces=1, 10♦=6) + 50 pts per Seep sweep! First team ahead by 100+ wins the Baazi!",
        strategyTip = "NEVER leave the table summing to 13 or less with an easy single-card sweep—conceding a 50-point Seep is brutal! Cement your Houses into Pucca double-houses fast!",
        commonMistakes = listOf("Trying to build a House lower than 9 (Seep Houses MUST be 9, 10, 11, 12, or 13!).", "Forgetting that high Spades (K♠=13, Q♠=12, J♠=11, 10♠=10) are worth massive points—protect them!")
    ),
    "casino-south-africa" to PresetTutorialBlueprint(
        setupDetail = "40 cards without Jacks, Queens and Kings. Ten each for 4 players in partnerships or for 2 players, who play two rounds; 13 each for 3 players and one card on the table.",
        turnExample = "A 6 lies on the table and you hold a 3 and a 9: put the 3 on it and say nine.",
        signatureRuleTitle = "Big Builds",
        signatureRuleDetail = "With ten cards in hand you can plan several turns ahead. A build of several groups with the same total cannot be raised any more, and partners may add to each other's builds.",
        signatureExample = "Your partner built 8. Lay your 5 with a loose 3 on it: the build now holds two groups and nobody can turn it into 9.",
        scoringExample = "You take 24 cards, 6 Spades and two Aces: 2 + 1 + 2 = 5 points.",
        strategyTip = "With all cards dealt from the start you can count: after a few turns you know which totals nobody can take any more.",
        commonMistakes = listOf("Building a total for which you hold no second card and then having to take it at once.", "Leaving the Two of Spades or an Ace loose on the table.")
    ),
    "cuarenta-ecuador" to PresetTutorialBlueprint(
        setupDetail = "40-card Spanish/Ecuadorian pack (8s, 9s, 10s removed; sequence jumps directly from 7 → J → Q → K!) dealt 5 cards each per wave to 4 players (2v2) onto an EMPTY table!",
        turnExample = "Opponent plays 4♥ onto a table holding 5♠, 6♣, and 7♦. You drop 4♦—scoring a +2 CAÍDA (instant match of the last play!), sweeping 4+5+6+7 in an ascending chain, AND scoring +2 LIMPIA for clearing the table (+4 pts in 1 card!)",
        signatureRuleTitle = "Caída (+2), Limpia (+2), Consecutive Chain Sweeps & The 38-Point Lock",
        signatureRuleDetail = "Match a card (or sum) AND automatically scoop every consecutive ascending card sitting on the table above it (7→J→Q→K)! Instant-matching the previous player's card scores +2 'Caída', clearing the board scores +2 'Limpia', and from 38 points on a Limpia scores nothing, so only a Caída or the card count can reach 40!",
        signatureExample = "Your team sits at 38 points ('Dos por Cuarenta!'): on Wave 2 you hit a 2-point Caída on Seat 2's 6♣ → 40 points ('¡Cuarenta!') Victory!",
        scoringExample = "Three Jacks in your hand score 4 at once, a Caída and a Limpia 2 each, and 24 captured cards 10. First to 40 wins.",
        strategyTip = "Remember 7 connects directly to Jack (J=8, Q=9, K=10 in sequence!)—and never trail a card matching a rank you suspect the next Seat holds, or you'll eat a -2 Caída!",
        commonMistakes = listOf("Forgetting that 8, 9, and 10 are absent so a 7 chains directly into J-Q-K!", "Clearing the table to finish from 38: a Limpia no longer scores there, so look for a Caída or the larger pile.")
    ),
    "satte-pe-satta" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt completely around the table to 3–8 players. The player holding the 7 of Hearts ('Badam Satti') ALWAYS opens Turn 1!",
        turnExample = "7♥ is down! Next player opens 7♠ or extends Hearts with 6♥ or 8♥. You hold 8♥ and K♥—play 8♥ right away so the way up to your King opens before rivals trap you!",
        signatureRuleTitle = "7♥ Opens the Board & Blocking Your Rivals' End Cards",
        signatureRuleDetail = "Start with 7♥, then unlock any other suit with its 7 and extend outward (8→K upward, 6→A downward). If you have no legal card, you must Pass—so controlling 6s and 8s locks opponents out!",
        signatureExample = "You hold 6♦ and NO lower Diamonds—hold 6♦ back for 3 turns while playing Clubs and Spades, forcing rivals stuck with A♦–5♦ to Pass repeatedly!",
        scoringExample = "First player to empty their Hand wins the Deal (optional cumulative scoring counts leftover card ranks as penalties).",
        strategyTip = "Extend suits where YOU hold the Ace or King early (so you don't get stuck with them!), and stall suits where you hold only a middle stopper (6 or 8)!",
        commonMistakes = listOf("Eagerly dropping every 7 in your hand on Turn 2 when you hold zero cards in those suits (freeing your opponents!).", "Holding onto an Ace or King too long and getting blocked from ever playing it.")
    ),
    "king-rifki-turkish" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. Whoever holds the 2 of Diamonds declares first, and the declaration then passes round.",
        turnExample = "You are void in the Clubs that were led during No Queens. If you hold a Queen you have to throw it now.",
        signatureRuleTitle = "Three Penalties and Two Trumps Each",
        signatureRuleDetail = "Each player declares exactly three penalty contracts and two trump contracts, and no penalty contract may be played more than twice at the table, so the last declarers take what is left.",
        signatureExample = "Rıfkı and No Queens have both been played twice. With a hand full of Hearts you have to choose from the four penalties that remain.",
        scoringExample = "Winning trick 12 and trick 13 in No Last Two costs 360 points, more than the King of Hearts itself.",
        strategyTip = "Hold small cards in every suit for the penalty Deals, and keep your two trump declarations for hands with six trumps or several Aces.",
        commonMistakes = listOf("Leading Hearts before one has been thrown.", "Saving both trump declarations for the end and then being dealt nothing to use them on.")
    ),
    "play-or-pay" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt completely around the table to 3–8 players after everyone antes 1 chip into the pot (players dealt 1 fewer card ante 1 extra chip).",
        turnExample = "Seat 1 opens with J♠ → next player plays Q♠ → next plays K♠ → next wraps around with A♠ → 2♠ → ... until the player holding 10♠ plays the 13th Spade and chooses the next suit!",
        signatureRuleTitle = "Continuous K→A→2 Wrap-Around Suit Ladders & Pay-to-Pass!",
        signatureRuleDetail = "Whichever card starts a suit, players in clockwise order must play the next higher card in that exact suit—wrapping continuously from King → Ace → 2 until all 13 cards of that suit are down! Unable to play? Pay 1 chip into the pot!",
        signatureExample = "You hold 9♥ and 10♥ as the 12th and 13th Hearts—you play 10♥ to finish Hearts, immediately start Diamonds with your isolated 4♦, and empty your hand to sweep the pot!",
        scoringExample = "First player to empty their Hand sweeps the entire accumulated Play-Chips pot!",
        strategyTip = "Whenever you play the 13th card of a suit, start the NEXT suit with a card where you ALSO hold the card directly below it—guaranteeing you finish that suit too!",
        commonMistakes = listOf("Forgetting the suit sequence wraps smoothly from King → Ace → 2 (it does NOT stop at King!).", "Starting a new suit with a card that gives your left neighbor an easy chain of plays.")
    ),
    "snip-snap-snorem" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt completely around the table to 3–8 players after everyone antes 1 chip into the pot.",
        turnExample = "You lead 8♣! Seat 2 drops 8♥ ('Snip!'), Seat 3 passes (+1 chip to the pot!), Seat 4 drops 8♦ ('Snap!'), and you drop 8♠ ('Snorem!')—winning the right to lead any fresh rank!",
        signatureRuleTitle = "Matching Quartets ('Snip! Snap! Snorem!') & Free-Lead Control!",
        signatureRuleDetail = "Lead any card from your hand; players clockwise must play one of the other three cards of that SAME RANK (shouting 'Snip!', 'Snap!', 'Snorem!') or pay 1 chip to Pass! Whoever drops the 4th card of the rank leads any new rank!",
        signatureExample = "Holding three Queens (Q♣, Q♥, Q♠), you lead Q♣ knowing you'll control the Snorem—then drop your final 3♦ on the very next lead to win the pot!",
        scoringExample = "First player to play their last card sweeps the entire Play-Chips pot!",
        strategyTip = "Lead ranks where you hold 2 or 3 copies first—not only do you shed multiple cards fast, you also keep winning the 4th-card ('Snorem!') lead!",
        commonMistakes = listOf("Leading a singleton rank early when you hold a pair or trio that could keep you in control of the lead!", "Forgetting you must pass and pay 1 chip if you don't hold a matching rank.")
    ),
    "war-battle" to PresetTutorialBlueprint(
        setupDetail = "52-card pack divided evenly (26 cards each face-down) for 2 players (or split evenly for 3–4 players). Choose Classic War (1 down + 1 up) or Quadruple War (4 down + 1 up) in House Rules!",
        turnExample = "Both players flip Kings! 'I DECLARE WAR!' Each player lays 1 face-down card (or 4 in Quadruple War) and flips 1 face-up card—your Ace beats their 9 and you sweep the entire stack!",
        signatureRuleTitle = "Simultaneous High-Card Flips & High-Stakes War Ties!",
        signatureRuleDetail = "Flip top cards simultaneously (Ace high, 2 low)—higher rank wins both cards! Whenever flipped cards tie in rank, a WAR erupts: lay face-down wager cards (1, 3, or 4 by House Rule!) plus 1 face-up decider card—winner takes EVERYTHING!",
        signatureExample = "A double tie in Quadruple War puts 22 cards on the line in a single flip—swinging the entire Match in one heartbeat!",
        scoringExample = "First player to capture all 52 cards (or force an opponent out of cards during a War) wins!",
        strategyTip = "Try switching the 'War Tie Face-Down Cards' House Rule to 4 (Quadruple War) for fast, explosive 5-minute matches with huge pile swings!",
        commonMistakes = listOf("Forgetting Aces are HIGH (beating Kings) in standard War!", "Running out of cards mid-War—your very last card acts as your face-up decider card!")
    ),
    "spy-swap-quartets" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 or 3 players. Deal six face-down 4-card packets in front of each player (four each with 3 players) plus 4 face-up trading cards in the center—NO turns, play simultaneously!",
        turnExample = "You pick up Packet #2 (holding 9♠, 9♥, 9♦, 4♣), spot 9♣ sitting in the center, swap 4♣ for 9♣ to complete your 4-of-a-kind Nines, flip Packet #2 face-up, and dive into Packet #3!",
        signatureRuleTitle = "Peek ONLY 1 Packet at a Time & Trade 1-for-1 Until All 6 Are Quartets!",
        signatureRuleDetail = "Real-time simultaneous play! Pick up ONE of your six 4-card packets at a time, swap 1-for-1 with the 4 face-up center cards (keeping 4 cards in your packet!), set it down, and move to another packet until ALL SIX hold 4-of-a-kind!",
        signatureExample = "You complete your 6th and final quartet (four Kings!) and shout 'Complete!' half a second before your opponent grabs the last Queen!",
        scoringExample = "First player to complete all SIX 4-of-a-kind packets wins the Deal immediately!",
        strategyTip = "Assign each of your 6 packets a mental target rank from left to right (e.g., '3s, 7s, 9s, Jacks, Queens, Kings') so you spot useful center cards instantly without re-checking every pile!",
        commonMistakes = listOf("Holding two of your packets open at the same time (you may ONLY inspect ONE 4-card packet at a time!).", "Dumping a rank into the center that you forgot you were collecting in Packet #5!")
    ),
    "gops-goofspiel" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–3 players (a 4th player needs a suit from a second pack): place the 13 Diamonds (A=1..K=13) face-down as the Prize Deck, and deal each player ONE complete 13-card suit (Spades, Hearts, or Clubs)!",
        turnExample = "The King of Diamonds (13 pts!) flips up! Instead of automatically burning your King to tie your rival's King, you slyly throw your 2—conceding K♦ cheaply so your King dominates Q♦ and J♦ uncontested!",
        signatureRuleTitle = "Zero-Luck Identical Hands & Simultaneous Sealed-Bid Auctions!",
        signatureRuleDetail = "Flip 1 Diamond prize card each round. Everyone secretly selects 1 card from their suit and reveals simultaneously—highest UNIQUE bid wins the prize! Ties roll the prize over onto the next round (or swap hands in Conway's SWOPS!).",
        signatureExample = "Two ties in a row pile 24 Diamond points onto Round 9—you drop the Queen you have saved and sweep all three Diamonds in one masterstroke!",
        scoringExample = "Sum of captured Diamond values (A=1, 2–10=face, J=11, Q=12, K=13); highest total out of 91 wins!",
        strategyTip = "Don't blindly mirror the prize rank (bidding 10 on 10♦, K on K♦)—predictable players get exploited by an opponent who simply bids +1 higher on mid-prizes and dumps their 2 on your King!",
        commonMistakes = listOf("Burning high cards on low 2♦–4♦ prizes early and running out of ammunition when J♦–K♦ appear!", "Forgetting which high cards your opponent has ALREADY spent—every spent card is public information!")
    ),
    "whisky-poker" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players. Deal 5 cards each PLUS one 5-card face-down 'Widow' in the center (Dealer gets first look to swap blind or flip the Widow face-up!).",
        turnExample = "The open Widow holds A♥-K♥-8♣-5♦-2♠ and you hold Q♥-J♥-10♥-4♣-3♦! On consecutive turns you trade 4♣ for A♥ and 3♦ for K♥—locking in a Royal Flush—and Knock on the turn after that!",
        signatureRuleTitle = "Swap 1 Card, Swap ALL 5 Cards, or Knock for One Final Lap!",
        signatureRuleDetail = "Once the 5-card Widow sits face-up, each turn choose one action: (1) Swap 1 card from hand with 1 Widow card, (2) Swap your ENTIRE 5-card hand with the Widow, (3) Pass, or (4) Knock to give every other seat 1 final turn before showdown!",
        signatureExample = "You hold three Jacks when Seat 2 swaps their whole hand for the Widow, leaving the fourth Jack face-up—you scoop it to complete Quads and Knock on your next turn!",
        scoringExample = "After 1 final lap following a Knock, the highest standard 5-card Poker hand sweeps the Deal pot!",
        strategyTip = "Knock early whenever you lock in Two Pair or Trips while the Widow looks scattered—waiting for a Full House gives opponents free turns to assemble Flushes from your discards!",
        commonMistakes = listOf("Swapping your entire 5-card hand without noticing you're handing a near-complete Flush straight to the next player!", "Knocking on the exact turn you swap (Knocking uses your entire turn—you can't swap AND knock together!).")
    ),
    "totit" to PresetTutorialBlueprint(
        setupDetail = "Two packs cut down to 60 cards: Ace to 9 in three suits and the Jack, Queen and King of Spades. Eighteen cards on the table, 7 each, or 11 each for two players.",
        turnExample = "You play a red 4 and both a red and a black 4 lie there. You have to take the one that differs from yours.",
        signatureRuleTitle = "Ace, Jack, Queen and King Are One Rank",
        signatureRuleDetail = "The Ace and the three court cards all match each other, so an Ace takes a King. For the count at the end, though, only the same card twice makes a pair.",
        signatureExample = "You took the King of Spades with an Ace earlier and now capture the second King with a Jack: that pair scores a point.",
        scoringExample = "Among your cards are both 6s of Hearts and both Queens of Spades: two points.",
        strategyTip = "Remember what you have won. The twin of a card in your pile is worth more than any other capture.",
        commonMistakes = listOf("Leaving a card on the table whose twin a rival already owns.", "Hoping for a capture by rank on your first turn.")
    ),
    "haggle-sackson" to PresetTutorialBlueprint(
        setupDetail = "54-card pack with 2 Jokers (two packs from 6 players, three from 11). Everybody gets 10 cards and two scraps of the secret rule sheet. The suits stand for colors: ♦ orange, ♠ blue, ♥ red, ♣ yellow, and Jokers are white.",
        turnExample = "Your scrap says that orange cards only count up to the number of blue ones. You offer a neighbor two oranges for two blues, and they may accept or refuse.",
        signatureRuleTitle = "Trade Cards and Rules",
        signatureRuleDetail = "On your turn offer up to four cards of one color for as many of another, or offer to swap one of your rules for one of theirs. After six rounds the whole rule sheet is laid open and every hand is scored by all of it.",
        signatureExample = "You swap rules with two players and learn that seven cards of one color make a hand worthless. You had five oranges and were about to buy two more.",
        scoringExample = "A white card counts 5, an orange 4, a red 3, a blue 2 and a yellow 1. The other rules double, cap or wipe out parts of a hand. Most points wins.",
        strategyTip = "Trade rules first and cards later. Every scrap is dealt more than once, so you can check what you are told.",
        commonMistakes = listOf("Collecting one color before you know the rule about seven of a kind.", "Keeping more than thirteen cards: the extra ones are lost at random.")
    ),
    "lora-balkan" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7 to Ace) dealt 8 cards each to 4 players. Everyone deals seven times.",
        turnExample = "Lora has been opened with a 10. Each suit starts at its 10 and goes Jack, Queen, King, Ace, 7, 8, 9.",
        signatureRuleTitle = "The Lora Layout",
        signatureRuleDetail = "Whoever opens the layout chooses the rank from which all four suits begin. Suits only grow upwards and run round from the Ace to the 7, so the starting rank decides which of your cards will be stuck.",
        signatureExample = "You hold a Queen and the King and Ace above it. Open with the Queen and three of your cards can follow each other.",
        scoringExample = "You go out in Lora while your rivals hold 2, 3 and 5 cards: you lose 8 bad points, they add 2, 3 and 5.",
        strategyTip = "Name No Hearts when you could take all eight of them: it turns a disaster into 8 points off.",
        commonMistakes = listOf("Remembering only at the end that low totals win here.", "Opening Lora with a rank that leaves your long suit blocked.")
    ),
    "rentz-romanian" to PresetTutorialBlueprint(
        setupDetail = "Eight cards each. The pack is cut to fit: 24 cards for 3 players, 32 for 4, 40 for 5 and 48 for 6.",
        turnExample = "The declarer calls Totals and wins a trick with the King of Hearts, a Queen and a Diamond: -200, -40, -30 and -50 in one go.",
        signatureRuleTitle = "Totals",
        signatureRuleDetail = "Totals puts the four penalty contracts into one Deal: the King of Hearts, every Queen, every Diamond and every trick count at the same time. It is usually worth more than everything won in Rentz.",
        signatureExample = "Holding low cards in all suits, you name Totals while the others hold the Queens. Everybody else pays.",
        scoringExample = "Finishing first in Rentz pays 400 points, enough to wipe out the King of Hearts twice.",
        strategyTip = "Name Totals early with a harmless hand. Kept until your last declaration, it lands on whatever you are dealt.",
        commonMistakes = listOf("Leading the Ten of Clubs into a higher Club when it is worth 200.", "In Rentz, playing an Ace at once instead of when the extra turn helps you.")
    ),
    "canadian-salad" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt out evenly to 3 to 8 players; a few low cards are left out when it does not divide.",
        turnExample = "Deal 3 is No Queens. You hold the Ace, King and 5 of Clubs: play the high ones early, before somebody is ready to drop a Queen on them.",
        signatureRuleTitle = "The Salad",
        signatureRuleDetail = "In the last Deal every penalty counts at once: each trick 10, each Heart 10, each Queen 25, the King of Spades 100 and the last trick 100. A quiet lead can disappear in a single Deal.",
        signatureExample = "With four players the Salad hands out 560 points, as much as the first five Deals together.",
        scoringExample = "You win a trick with the Queen of Hearts in the Salad: 10 for the trick, 10 for the Heart and 25 for the Queen make 45.",
        strategyTip = "Empty a short suit early. It gives you somewhere to throw the King of Spades and the Queens.",
        commonMistakes = listOf("Holding Spades higher than the King with nothing small beside them in Deal 4.", "Saving Aces for the last trick.")
    ),
    "bismarck-swedish" to PresetTutorialBlueprint(
        setupDetail = "52-card pack. Three players get 16 cards each and four cards are left for the dealer; four players sit in partnerships with 12 cards each. Everyone deals four times.",
        turnExample = "You are the dealer with three players and win 10 tricks in No Trumps: that is 2 above your quota of 8, so you score 2.",
        signatureRuleTitle = "The Same Four Contracts for Everyone",
        signatureRuleDetail = "Every dealer plays No Trumps, Misère, Spades as trumps and Trumps of their choice once each. With four players the dealer hands three cards on to the partner, two of which travel to one opponent and one of those to the other, and the turned card decides trumps instead of Spades.",
        signatureExample = "In Misère you want to stay below the quota of 4: a dealer who wins only one trick scores 3.",
        scoringExample = "Dealer 9 tricks, others 4 and 3: the scores are +1, 0 and -1.",
        strategyTip = "Throw away a whole short suit rather than four scattered low cards, so that you can trump early.",
        commonMistakes = listOf("Keeping middling cards in Misère.", "Forgetting that the others only need four tricks each.")
    ),
    "fifty-one-commerce" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards to each of 2–8 players PLUS 5 cards face-up in a shared center row!",
        turnExample = "You hold A♠-K♠-Q♠-10♠-4♦ (41 in Spades) and spot J♠ sitting in the 5-card center row—you trade 4♦ for J♠ and immediately announce '51!' to win on the spot!",
        signatureRuleTitle = "Swap 1 Card—or ALL 5 Cards—to Chase a 51-Point Single-Suit Flush!",
        signatureRuleDetail = "Each turn choose one action: (1) Swap 1 card from hand with 1 center-row card, (2) Swap your ENTIRE 5-card hand with all 5 center cards, or (3) Pass/Knock when confident! Count ONLY your single best suit (A=11, K/Q/J/10=10, 2–9=face)!",
        signatureExample = "Seeing three high Hearts appear in the center row, you boldly trade ALL 5 cards in one move to jump from 22 straight up to 44!",
        scoringExample = "Highest single-suit 5-card total wins the Deal—hitting exact 51 (A-K-Q-J-10 suited) ends the Deal immediately!",
        strategyTip = "Avoid discarding high cards of the suit your neighbor has been scooping from the center row—watch what suits disappear!",
        commonMistakes = listOf("Adding cards from TWO different suits together (ONLY cards of ONE suit count toward 51!).", "Forgetting that Aces count 11 while Kings, Queens, Jacks, and Tens all count 10!")
    ),
    "screw-your-neighbor" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3–12 players: deal just ONE face-down card to every seat and give everyone 4 Play-Chips (lives)!",
        turnExample = "You peek at a scary 3♣ and demand a swap with your left neighbor—they grin and flip a KING face-up, blocking your trade and leaving you stranded with the 3!",
        signatureRuleTitle = "One Card, One Decision: Stick or Swap Left—Kings Block All Trades!",
        signatureRuleDetail = "Moving clockwise from left of Dealer, each player peeks at their 1 card (Ace low, King high!) and either Sticks OR forces a swap with the next seat (unless that seat exposes a King!). The Dealer acts last and may swap blindly with the Stock!",
        signatureExample = "Holding a modest 6♦, you notice two neighbors already stuck happily—you swap left and luck into a Queen, dodging elimination!",
        scoringExample = "Everyone flips simultaneously: the lowest card(s) lose 1 life chip! Last player with chips left sweeps the pot!",
        strategyTip = "Remember Aces are LOW (value 1) in classic Screw Your Neighbor—NEVER stick with an Ace thinking it's high!",
        commonMistakes = listOf("Confusing Ace for the highest card (Ace = 1 is the WORST card in the deck—swap it immediately!).", "Trying to swap with a neighbor who flips a King (Kings are immune to swaps!).")
    ),
    "dam-cameroon" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (52 + 2 wild Jokers!) for 2 or 4 players: deal 10 cards each, stack the rest face-down as Stock, and play COUNTER-CLOCKWISE—grow your hand to 12 cards by declaring 'no discard' on Stock draws so you can hold three 4-of-a-kind quartets!",
        turnExample = "Starting from 10 cards, you kept two Stock draws without discarding to reach 12 cards: four 8s, three Kings, three 5s, a Joker, and 3♣. Seat 2 discards K♦—you take K♦, drop 3♣, and complete all three 4-of-a-kind quartets (four 8s, four Kings, and three 5s + Joker)!",
        signatureRuleTitle = "Counter-Clockwise Exchange: Build Three 4-of-a-Kind Quartets with Wild Jokers!",
        signatureRuleDetail = "On your turn (moving counter-clockwise!): either take the previous player's discard and discard 1 card (keeping your hand size), OR draw the top Stock card and either discard 1 card or declare 'not discarding' to grow your hand from 10 up to 12 cards. Jokers substitute for ANY rank—first player to hold THREE 4-of-a-kind quartets (12 cards) wins the Deal (+1 pt)!",
        signatureExample = "Holding 11 cards (four 8s, four Kings, and three 5s), you draw the wild Joker from Stock and declare 'no discard'—reaching 12 cards and completing your 3rd quartet on the spot for +1 toward the 12-point Match!",
        scoringExample = "Winner of each Deal scores +1 point; first player to 12 points wins the Match!",
        strategyTip = "Track which ranks opponents pick up from the discard pile so you don't accidentally feed them the 4th card of their final quartet!",
        commonMistakes = listOf("Trying to build suit runs (Dam scores ONLY three 4-of-a-kind sets—not sequences!).", "Forgetting to declare 'not discarding' on at least two Stock draws to grow your 10-card hand to 12 cards!")
    ),
    "pishe-pasha" to PresetTutorialBlueprint(
        setupDetail = "52-card pack split evenly into two 26-card face-down Stock piles for 2 players—leave center space for four shared A→K Foundations!",
        turnExample = "You flip A♠ onto the center foundation, then 2♠ right on top, then flip 7♥ which is ±1 from your rival's 6♣ discard—loading 7♥ onto THEIR pile to shrink your own deck!",
        signatureRuleTitle = "Build Center Foundations A→K, Offload ±1 onto Your Rival & Call 'Stop!'",
        signatureRuleDetail = "Flip your top Stock card (or play from your face-up Discard): any card that fits a center A→K suit Foundation MUST go there immediately! Otherwise you may offload a card ±1 rank (any suit!) onto your rival's Discard pile—or place it on your own Discard pile to end your turn!",
        signatureExample = "Your rival flips a fresh Stock card while forgetting their top Discard 4♦ fits the 3♦ center foundation—you shout 'Stop!' to end their turn immediately!",
        scoringExample = "First player to empty BOTH their Stock and Discard piles wins +1 point for every card left in the opponent's piles!",
        strategyTip = "Always offload high cards (Kings, Queens, Jacks) onto your opponent's discard pile whenever ±1 matches appear—getting stuck with Kings late slows you down!",
        commonMistakes = listOf("Flipping a new Stock card before checking whether your own top Discard fits a center Foundation (invites an instant 'Stop!' call!).", "Shuffling your Discard pile when turning it over into a new Stock (NEVER shuffle—flip it over as an intact block!).")
    ),
    "cinquillo-spanish" to PresetTutorialBlueprint(
        setupDetail = "40-card Spanish/Latin pack (Coins, Cups, Swords, Clubs: 1–7 and 10–12) dealt evenly to 2–8 players—holder of the 5 of Coins (5♦) ALWAYS goes first!",
        turnExample = "Seat 1 opens with 5 of Coins. You hold 6 of Coins and 5 of Cups—you play 6 of Coins first to keep your own 4 of Coins protected while blocking Cups!",
        signatureRuleTitle = "5 of Coins Opens—Build Up to King & Down to Ace on a 40-Card Ladder!",
        signatureRuleDetail = "On your turn, either open a new suit with its 5 OR extend any open suit up (+1: 6→7→10→11→12) or down (-1: 4→3→2→1)! If you have zero legal plays, you must Pass (paying 1 chip into the pot in chip play)!",
        signatureExample = "Holding 5 of Swords plus 12 (King) of Swords, you hold back the 5 of Swords until rivals burn their other suits—forcing three consecutive Passes!",
        scoringExample = "First player to play their last card wins the Deal and collects the Play-Chips pot (+1 chip per leftover opponent card)!",
        strategyTip = "Play cards from suits where you hold extreme ends (Aces or Kings) FIRST so you unlock your own path before opening suits that help opponents!",
        commonMistakes = listOf("Forgetting there are NO 8s or 9s in a 40-card Spanish pack (the 10/Sota connects directly above the 7!).", "Opening a brand-new 5 when you don't hold any neighboring 4s or 6s in that suit!")
    ),
    "rang-milanti" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt evenly face-down to 2–8 players—ONLY SUITS MATTER (ignore numbers completely)!",
        turnExample = "The center pile shows 9♠. You flip 3♠—SPADES MATCH SPADES! You cheer, scoop the entire 7-card center pile into your stack, and immediately flip another card!",
        signatureRuleTitle = "Match the Top SUIT to Scoop the Whole Pile & Flip Again!",
        signatureRuleDetail = "Moving anti-clockwise, each player flips the top card of their face-down deck onto one shared center pile. If your card matches the SUIT (♠, ♥, ♦, ♣) of the card directly beneath it, collect the ENTIRE pile and immediately take a bonus turn!",
        signatureExample = "You chain two Heart matches in a row, scooping 14 cards in ten seconds to jump into the lead!",
        scoringExample = "When decks run out (or one player captures all cards), the player with the tallest captured stack wins!",
        strategyTip = "Count which suit hasn't appeared for several flips—when a big stack builds up, the next flip could scoop 10+ cards in one swoop!",
        commonMistakes = listOf("Trying to match numbers instead of suits (7♥ on 7♣ does NOT capture—only matching SUITS capture in Rang Milanti!).", "Forgetting to take your immediate bonus flip right after scooping the center pile!")
    ),
    "money-floos" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 players: extract all 12 Court cards first—each player places 2 Kings, 2 Queens, and 2 Jacks face-up in their 'Money Bank', and gets 20 face-down numeral cards (A–10)!",
        turnExample = "Your opponent flips 8♣ and you flip 8♥ right on top—SNAP! You scoop all 9 cards in the pile! Later, when your stack runs empty, you spend 1 banked King to buy 5 numeral cards back!",
        signatureRuleTitle = "Snap Matching Numerals—and Spend Banked Court Cards to Buy Back Cards!",
        signatureRuleDetail = "Flip numeral cards rapidly onto one shared center pile: match the top rank (or, with the house rule, drop 7♦ 'Al-Koumi') to snap-capture the entire pile AND any Court cards tucked underneath! If your numeral stack runs dry, spend a banked King, Queen, or Jack to buy fresh numeral cards from the floor or your opponent!",
        signatureExample = "You buy 5 cards from the floor by tucking your King underneath the center pile—then match a 4 two turns later to win YOUR OWN KING right back!",
        scoringExample = "Play until one player captures EVERY numeral card AND EVERY banked Court card—leaving their rival completely broke!",
        strategyTip = "Watch the top card like a hawk—if you miss a match and your opponent flips the next card before you grab, the pile stays alive!",
        commonMistakes = listOf("Shuffling the Court cards into the 20-card flipping stack (Kings, Queens, and Jacks stay separate in your Money Bank!).", "Trying to grab a non-matching pile—a false grab hands the entire center pile straight to your opponent!")
    ),
    "csapd-le-csacsi" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3–8 players: deal 4 cards to every seat—everyone plays simultaneously!",
        turnExample = "You hold 3 Hearts and 1 Spade; you pass the Spade right, receive 9♥ from your left—ALL HEARTS! You slam your cards down shouting 'Csapd le!' as everyone scrambles!",
        signatureRuleTitle = "Pass 1 Card Right Every Beat—Build a Single-Suit Flush & Shout 'Csapd le!'",
        signatureRuleDetail = "On every rhythmic beat, everyone simultaneously picks 1 unwanted card and passes it face-down to their right! The first player to hold ALL cards of ONE SUIT drops their hand flat on the table shouting 'Csapd le!'—everyone else must slam down immediately, and the LAST player is the Donkey!",
        signatureExample = "Holding 3 Clubs, you flash a quick shoulder fake to see who's jumpy—then smoothly complete your 4-Club flush on the next pass and drop before Seat 4 even looks up!",
        scoringExample = "Last player to drop earns 1 Donkey mark (or letter of C-S-A-C-S-I); lowest marks at session end wins!",
        strategyTip = "Pick your target suit on Turn 1 based on whichever suit you hold the most of—changing suits mid-round almost always makes you finish last!",
        commonMistakes = listOf("Collecting 4-of-a-kind by rank instead of matching SUIT (in Csapd le Csacsi, you're hunting an ALL-ONE-SUIT flush!).", "Passing before picking up—always pass smoothly in sync so everyone keeps the exact same hand size!")
    ),
    "aluette-signals" to PresetTutorialBlueprint(
        setupDetail = "48-card Spanish-suited pack (Coins, Cups, Swords, Batons) for 4 players in 2v2 partnerships: deal 9 cards each (12 cards left unseen)—NO trumps and NO need to follow suit!",
        turnExample = "You hold 'Monsieur' (3 of Coins, the #1 card!) and secretly flash your partner the eyebrow cue—your partner leads junk to lure out 'Madame' (3 of Cups), letting you crush the trick!",
        signatureRuleTitle = "The Luettes and Their Signals",
        signatureRuleDetail = "The four Luettes and the four Doubles outrank every Ace. A signal shows your partner which of them you hold, but it may be a bluff, and an opponent sometimes catches it.",
        signatureExample = "You have 3 tricks and an opponent has 3 as well, but you had yours first. The rest are shared out, so the Deal is yours.",
        scoringExample = "Most tricks: 1 point for your side. A Mordienne: 2. First to 5 wins.",
        strategyTip = "Watch your OPPONENTS' faces just as closely as your partner's—intercepting a rival's cue lets you save your Luette for the decisive trick!",
        commonMistakes = listOf("Thinking you must follow suit (in Aluette, you may play ANY card on ANY trick!).", "Forgetting that the 3s and 2s of Coins and Cups (the four 'Luettes') outrank Kings, Cavaliers, and Aces!")
    ),
    "elewenjewe" to PresetTutorialBlueprint(
        setupDetail = "54-card pack with two Joker \"Ipalemo\" cards for 2 to 5 players: the King, Queen, Jack and 9 of Diamonds start on the table and everybody gets 4 cards at a time.",
        turnExample = "The palette holds 3♠, 7♥, and Q♦. You drop 10♣ to scoop 3+7 cleanly—then next turn drop a Joker ('Ipalemo!') to sweep EVERY remaining card on the table!",
        signatureRuleTitle = "Strict Distinct-Rank Scoops, Protected 'Esun' Builds & 'Ipalemo' Joker Sweeps!",
        signatureRuleDetail = "Play 1 card to scoop an equal rank OR a distinct-rank sum (A=1..10; K/Q/J match rank only!). Under strict Yorùbá rules, you can't include duplicate ranks in a multi-card scoop (e.g., 7+3=10 is legal, 4+4+2=10 is illegal 'Dodo'!). Optionally lock protected 'Esun' builds you're committed to scoop before the wave ends!",
        signatureExample = "Holding 2, 5, and 10 while 3 and 5 sit on the table, you lock {2+3+5} as an 'Esun' build and scoop all 4 cards with your 10 on your next turn!",
        scoringExample = "Every scooped card counts 1 point; highest cumulative total across four rounds wins. Professionals play three rounds without Jokers, which you can choose in the House Rules.",
        strategyTip = "Remember which high ranks you've already scooped (especially when playing without 'Isiwo' stack-peeking!) so you never leave an easy Esun build for your opponent to hijack!",
        commonMistakes = listOf("Trying to scoop duplicate ranks inside a sum under Yorùbá rules (e.g., 4+4+2 with a 10 is illegal 'Dodo'!).", "Building an 'Esun' pile without keeping the matching capturing card in your hand to scoop it before the wave ends!")
    ),
    "casita-robada" to PresetTutorialBlueprint(
        setupDetail = "52-card pack (or 40-card Spanish/Italian pack in Casita Robada & Rubamazzo!) for 2–4 players: deal 4 cards each per wave and 4 face-up cards in the center!",
        turnExample = "Seat 2 has a giant 16-card Bundle with a 9♠ showing on top! You smile, play your 9♥ right on top of their pile, and STEAL ALL 17 CARDS into your own Bundle!",
        signatureRuleTitle = "Match Center Cards—or Match a Rival's Top Card to STEAL Their Whole Bundle!",
        signatureRuleDetail = "Every captured card goes FACE UP onto your personal Bundle so everyone sees your top card! On your turn play 1 card: match a center card to capture it, OR match the top card of ANY opponent's Bundle to steal their ENTIRE stack (putting your played card face-up on top!), OR trail a card to the center!",
        signatureExample = "On the very last turn of the final wave, you hold the matching King to steal Seat 1's 22-card Bundle and jump from last place to victory!",
        scoringExample = "After the final wave, remaining center cards go to the last capturer; player with the MOST cards in their Bundle wins!",
        strategyTip = "If you hold TWO cards of the same rank (say two 6s), use one 6 to build your bundle—and keep the second 6 ready to steal your bundle right back if someone swipes it!",
        commonMistakes = listOf("Flipping your captured Bundle face-down (your Bundle MUST stay face-up so everyone can see its stealable top card!).", "Trying to add two cards together like Scopa (Casita Robada / Stealing Bundles uses pure 1-to-1 rank matching so kids 4+ can play instantly!).")
    ),
    "devyatka-ukrainian-nine" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) dealt evenly to 2–6 players (each contributes 1 ante chip to the center pot). Whoever holds the Nine of Diamonds (9♦) places it in the center to start the Deal!",
        turnExample = "9♦ is down; you play 8♦ on its left (or 10♦ on its right, or open a new row with 9♠!). Later, holding 10♣ while you also hold K♣ and A♣, you open 10♣ early to clear your high Clubs!",
        signatureRuleTitle = "36-Card Nine-Anchored Layout: Block Rivals & Force Pass Chips!",
        signatureRuleDetail = "Each suit forms a horizontal row anchored on its 9, extending downward (8→7→6) and upward (10→J→Q→K→A). Whenever you have NO legal adjacent card (or unplayed 9), you must pay 1 chip to the center pot and Pass!",
        signatureExample = "You hold 8♠ and 6♠ (missing 7♠), while holding J♥ and Q♥: play J♥ first and hold back 8♠ so whoever is stuck with the 7 of Spades has to pay pass chips!",
        scoringExample = "First player to empty their Hand sweeps the entire Play-Chips pot (plus optional +1 chip for each card left in opponents' Hands)!",
        strategyTip = "Open suits where you hold extreme end cards (6s, Kings, Aces) as fast as possible, while delaying suits where you hold the 8 or 10 and zero outer cards!",
        commonMistakes = listOf("Unlocking an 8 or 10 in a suit where you have NO other cards—handing your opponents free plays while you get stuck passing later!", "Forgetting that 9♦ ALWAYS opens the Deal before any other 9 can be played!")
    ),
    "pianytsia-ukrainian" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) split equally face-down among 2–4 players (18 cards each in a 2-player duel). Nobody looks at their stack—just flip your top card cleanly on every beat!",
        turnExample = "Your opponent flips A♠ grinning—and you flip 6♦! Because the humble 6 slays the Ace in Ukrainian Pianytsia, YOU scoop both cards onto the bottom of your deck!",
        signatureRuleTitle = "Rapid 36-Card Flips, Tie-Breaker 'Spory' & The Six Slays the Ace!",
        signatureRuleDetail = "Everyone flips their top card simultaneously: highest rank (A > K > Q > J > 10 > 9 > 8 > 7 > 6) sweeps all flipped cards—EXCEPT whenever a 6 meets an Ace, the 6 BEATS the Ace! Tied highest cards trigger a 'Spir' (War): 1 card face-down, 1 card face-up for the whole pile!",
        signatureExample = "A 10♥ ties a 10♣: both players lay 1 card face-down and flip a 3rd card—your Q♠ beats their 9♦ and wins all 6 cards at once!",
        scoringExample = "Collect all 36 cards (or be the last player with cards remaining) to win the Match!",
        strategyTip = "Won cards go beneath your deck in random order, so don't try to arrange them—just watch how many Aces and 6s are still in your opponents' stacks!",
        commonMistakes = listOf("Thinking Ace beats 6—in Ukrainian Pianytsia, 6 ALWAYS beats Ace (but loses to 7 through King)!", "Forgetting that in a 3- or 4-player flip the 6 wins as soon as an Ace is on the table, even against a King!")
    )
)
