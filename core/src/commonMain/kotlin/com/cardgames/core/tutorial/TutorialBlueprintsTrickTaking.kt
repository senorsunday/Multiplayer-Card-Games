package com.cardgames.core.tutorial

internal fun trickTakingTutorialBlueprints(): Map<String, PresetTutorialBlueprint> = mapOf(
    "spades" to PresetTutorialBlueprint(
        setupDetail = "All 52 cards are dealt (13 each) to 4 players in 2 across-the-table partnerships. Every player bids how many tricks they expect to win (0 = Nil) before Trick 1.",
        turnExample = "West leads 9♥. You hold K♥, 4♥, and 3♠. You must follow Hearts (playing K♥ to try winning or 4♥ to duck).",
        signatureRuleTitle = "Spades Are Always Trump + Nil & Bags",
        signatureRuleDetail = "Spades beat every other suit, but you cannot lead a Spade until someone has 'broken' Spades by trumping when void. Taking 10 cumulative overtricks ('bags') costs -100 points!",
        signatureExample = "Your team bids 6 combined and wins 7 tricks: you score 61 (60 + 1 bag). Watch your bag counter so you don't hit 10 bags!",
        scoringExample = "Making a combined bid of 7 scores 70 pts; failing scores -70. A successful Nil adds +100 (+200 for Blind Nil).",
        strategyTip = "Bid honestly with your partner—count high Aces/Kings and extra Spades, and protect a partner who bids Nil by winning dangerous tricks yourself.",
        commonMistakes = listOf("Leading a Spade before Spades have been broken.", "Underbidding every hand and accidentally triggering the -100 ten-bag penalty.")
    ),
    "hearts" to PresetTutorialBlueprint(
        setupDetail = "Deal 13 cards each to 4 players. Before Trick 1, pass 3 unwanted cards (rotating Left → Right → Across → Keep).",
        turnExample = "The holder of 2♣ always leads Trick 1. No Hearts or the Queen of Spades may be dumped on Trick 1.",
        signatureRuleTitle = "Avoid Penalty Cards—or Shoot the Moon!",
        signatureRuleDetail = "Every Heart counts +1 penalty point and the Queen of Spades (Q♠) counts +13! Unless one bold player captures ALL 14 penalty cards (26 pts) to 'Shoot the Moon', giving +26 to everyone else!",
        signatureExample = "You hold K♠ and A♠ with no Q♠: pass A♠ or K♠ before Trick 1 so you don't get stuck catching Q♠!",
        scoringExample = "Taking 4 Hearts + Q♠ adds 17 penalty points to your score. Lowest score when anyone reaches 100 wins.",
        strategyTip = "Void a short suit during the 3-card pass so you can immediately dump Q♠ or high Hearts onto whoever wins an early trick.",
        commonMistakes = listOf("Forgetting to watch for an opponent trying to Shoot the Moon until they already hold 10 Hearts.", "Keeping unprotected K♠ or A♠.")
    ),
    "oh-hell" to PresetTutorialBlueprint(
        setupDetail = "Hand sizes fall and rise across Deals (e.g., 7 → 1 → 7). After dealing, flip one card face-up to set the trump suit for the Deal.",
        turnExample = "In a 5-card Deal with ♦ as trump, bid your exact trick target (say 2), then play 5 standard follow-suit tricks.",
        signatureRuleTitle = "Exact Bidding & Screw the Dealer",
        signatureRuleDetail = "You ONLY score if you win the EXACT number of tricks you bid—one over or one under scores 0! Under Screw the Dealer, the Dealer cannot make total bids equal total tricks.",
        signatureExample = "On a 5-trick Deal, the first three players bid 2, 1, and 1 (sum 4). The Dealer is forbidden from bidding 1 and must pick 0 or 2+!",
        scoringExample = "Bidding 2 and winning exactly 2 scores 10 + 2 = 12 pts. Bidding 2 and winning 3 scores 0 pts!",
        strategyTip = "Track everyone else's bids: if the table is 'overbid' (total bids > tricks), play aggressively early; if 'underbid', duck low cards to dodge unwanted extra tricks.",
        commonMistakes = listOf("Accidentally winning one extra trick at the end when you already met your exact bid.", "Overvaluing medium trumps on small 1–3 card Deals.")
    ),
    "briscola" to PresetTutorialBlueprint(
        setupDetail = "Using a 40-card Latin pack (Coins, Cups, Swords, Batons), deal 3 cards to each player and turn 1 card face-up under the stock as the Briscola (trump) suit.",
        turnExample = "Opponent leads 4 of Cups. Even if you hold Cups, you may legally throw a high point card in another suit or trump with a low Briscola!",
        signatureRuleTitle = "Free Play & Ace-Three Point Order",
        signatureRuleDetail = "You NEVER have to follow suit in Briscola! And the Three (10 pts) ranks second-highest right below the Ace (11 pts), beating Kings (4), Knights (3), and Knaves (2).",
        signatureExample = "You lead a worthless 2 of Swords and your opponent takes it with the 5 of Swords—cheap for you, since neither card is worth points. Save your Ace and Three for tricks you know you can win!",
        scoringExample = "Total points in the 40-card pack = 120. First side to capture 61+ points wins the Deal.",
        strategyTip = "Lead small non-point 'liscio' cards (2, 4, 5, 6, 7) to bait opponents into risking points or spending trumps before you drop your Aces and Threes.",
        commonMistakes = listOf("Thinking a King beats a Three—in Briscola, 3 outranks K, Kn, and J!", "Throwing an Ace or Three when you aren't guaranteed to win the trick.")
    ),
    "euchre" to PresetTutorialBlueprint(
        setupDetail = "Uses the 24-card Stripped pack (9–A). Deal 5 cards each to 4 players in 2 partnerships, flipping the top kitty card to propose trump.",
        turnExample = "Hearts is turned up. If you 'Order It Up', the Dealer swaps the turn-up Heart into their hand and discards 1 card.",
        signatureRuleTitle = "Right & Left Bowers + Going Alone",
        signatureRuleDetail = "The Jack of Trump (Right Bower) is the highest card, and the other Jack of the SAME COLOR (Left Bower) becomes the 2nd-highest trump! With a powerhouse hand, declare 'Alone' for 4 points on a 5-trick sweep.",
        signatureExample = "When Spades are trump, J♠ > J♣ > A♠ > K♠ > Q♠ > 10♠ > 9♠. J♣ counts as a Spade for follow-suit!",
        scoringExample = "Makers win 3–4 tricks = 1 pt; all 5 ('March') = 2 pts (4 pts Alone). Getting 'Euchred' (<3 tricks) gives defenders 2 pts!",
        strategyTip = "Don't pass a strong hand hoping to trap—Euchre rewards bold trump calls when you hold a Bower plus an off-suit Ace.",
        commonMistakes = listOf("Forgetting the Left Bower belongs to the TRUMP suit, not its printed suit.", "Forgetting that you sit the hand out when your partner goes Alone.")
    ),
    "whist" to PresetTutorialBlueprint(
        setupDetail = "Deal all 52 cards (13 each) to 4 players in 2 fixed partnerships. The Dealer's very last card is turned face-up to set the trump suit.",
        turnExample = "Eldest hand (left of Dealer) leads any card; everyone follows suit strictly if able. Highest card of led suit—or highest trump—takes the trick.",
        signatureRuleTitle = "Pure Partnership Trick-Taking (No Bidding)",
        signatureRuleDetail = "With zero bidding, every Deal is a pure 13-trick race to win 'the odd trick' (7 or more tricks = 'books' above 6).",
        signatureExample = "North-South win 9 tricks (3 above 6 'book'). They score 3 points toward the 5-point game!",
        scoringExample = "Every trick won above 6 scores 1 point for the winning partnership (first to 5 or 7 wins the rubber).",
        strategyTip = "Remember Hoyle's classic maxim: 'Second hand plays low, third hand plays high'—and lead your partner's strong suit!",
        commonMistakes = listOf("Wasting trumps on tricks your partner is already winning.", "Forgetting which suit was turned up as trump.")
    ),
    "tressette" to PresetTutorialBlueprint(
        setupDetail = "Deal 10 cards each from the 40-card Latin pack to 4 players in 2 partnerships (no trump suit!).",
        turnExample = "Lead a 3 of Coins—in Tressette, 3 is the highest card in every suit! Everyone must follow Coins if able.",
        signatureRuleTitle = "No Trumps & 3-2-Ace Ranking",
        signatureRuleDetail = "There are NO trumps at all, and cards rank 3 > 2 > A > K > Kn > J > 7 > 6 > 5 > 4! Only Aces (1 pt) and 3/2/K/Kn/J (1/3 pt each) score, plus 1 pt for the last trick (11 pts total).",
        signatureExample = "Capturing 1 Ace + 6 figures (3, 2, K, Kn, J) = 1 + 2 = 3 full points toward the 21-point game!",
        scoringExample = "11 points exist per Deal (10 in cards + 1 for the last trick). First team to 21 (or 31) wins.",
        strategyTip = "Protect your Threes and Twos by drawing out opponent Aces, and keep track of how many cards remain in your long suit to win the valuable final trick.",
        commonMistakes = listOf("Playing an Ace thinking it beats a 3 or 2—3 and 2 ALWAYS outrank Aces in Tressette!", "Trying to trump when void (there is no trump suit).")
    ),
    "skat" to PresetTutorialBlueprint(
        setupDetail = "Uses 32 cards (7–A) for 3 active players: deal 10 cards each plus 2 face-down cards in the center ('the Skat').",
        turnExample = "Players auction numeric game values (18, 20, 22, 23...). The highest bidder picks up the 2-card Skat (or plays 'Hand'), buries 2 cards, and declares a Trump suit, Grand, or Null.",
        signatureRuleTitle = "Four Permanent Jacks (Matadors) & 1-vs-2 Play",
        signatureRuleDetail = "In Suit and Grand contracts, the four Jacks are ALWAYS the top four trumps in strict order: J♣ > J♠ > J♥ > J♦! The declarer battles both defenders alone.",
        signatureExample = "You declare Grand with J♣ and J♠: only the 4 Jacks are trumps! You need 61 of 120 card points to win.",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2 (120 total). Declarer wins at 61+ (90+ = Schneider); failing loses DOUBLE the game value!",
        strategyTip = "Bury high non-trump Tens into your 2-card Skat discard so those 10 points are safely locked in your score pile from Trick 1.",
        commonMistakes = listOf("Overbidding above your actual game value (if your revalued game is below your bid, you automatically lose double!).", "Forgetting Tens rank directly below Aces.")
    ),
    "belote" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 4 players in 2 teams. Deal 5 cards each, flip 1 proposal card, bid to take or pass trump, then deal the remaining 3 cards each.",
        turnExample = "With Hearts as trump, you must follow suit; if void and an opponent is winning, you MUST trump—and must overtrump whenever able!",
        signatureRuleTitle = "Trump Jack (20) & Nine (14) + Belote-Rebelote",
        signatureRuleDetail = "In the trump suit ONLY, the Jack (20 pts) and Nine (14 pts) leap to the very top above the Ace (11) and Ten (10)! Holding Trump K+Q scores +20 when announced as 'Belote' & 'Rebelote'.",
        signatureExample = "Spades are trump: J♠ (20) > 9♠ (14) > A♠ (11) > 10♠ (10) > K♠ (4) > Q♠ (3).",
        scoringExample = "152 card points + 10 for the last trick = 162 total. Takers must score strictly more than half (82+); failing ('Dedans') gives all 162 to defenders!",
        strategyTip = "Count the 8 trumps immediately—pulling opponent trumps early with J♠ and 9♠ makes your side-suit Aces unbeatable.",
        commonMistakes = listOf("Forgetting to overtrump when trumping in.", "Treating the Trump 9 like a low card—it's the 2nd strongest card in the entire deck!")
    ),
    "pinochle" to PresetTutorialBlueprint(
        setupDetail = "Uses the 48-card Doubled pack (two copies each of 9–A in all 4 suits) dealt 12 cards each to 4 players in 2 partnerships.",
        turnExample = "After bidding for trump, lay down face-up Melds for points, pick them back up, then play 12 strict follow-suit/must-head tricks!",
        signatureRuleTitle = "Meld Phase + Must-Head-the-Trick",
        signatureRuleDetail = "Before Trick 1, score Melds like Pinochle (Q♠+J♦ = 40), Flush/Run (A-10-K-Q-J of trump = 150), Marriages (20/40), and Arounds (40–100). During tricks, identical cards played FIRST win!",
        signatureExample = "You meld Q♠ + J♦ (40) and K♥ + Q♥ of trump (40) = 80 meld points before a single trick is played!",
        scoringExample = "Counters in tricks: A=11 (or 10), 10=10, K=4 (or 10), Q=3, J=2 (+10 last trick). Reach your bid (meld + trick points) or get set!",
        strategyTip = "Always bid with BOTH meld potential AND trick-taking power—huge melds mean nothing if you miss your bid by 10 points!",
        commonMistakes = listOf("Thinking the second copy of an Ace beats the first—in Pinochle, the FIRST played copy wins ties!", "Forgetting you must beat the current winning card if able.")
    ),
    "french-tarot" to PresetTutorialBlueprint(
        setupDetail = "78-card Tarot pack (21 Trumps + Excuse + 56 suit cards). For 4 players, deal 18 cards each plus a 6-card face-down Chien (Kitty).",
        turnExample = "The Taker wins the auction (Prise/Garde), folds the 6-card Chien into their hand, discards 6 non-King/non-Oudler cards, and plays 18 tricks 1-vs-3.",
        signatureRuleTitle = "The Three Oudlers & The Excuse",
        signatureRuleDetail = "Capturing Oudlers (Trump 1 Petit, Trump 21 World, and The Excuse) slashes the Taker's target out of 91 points: 0 Oudlers=56, 1=51, 2=41, 3=36! The Excuse can be played anytime without losing it.",
        signatureExample = "You hold Trump 21 and The Excuse (2 Oudlers): you only need 41 of 91 points to win against all three defenders!",
        scoringExample = "Oudlers & Kings = 4.5 pts, Queens = 3.5, Knights = 2.5, Jacks = 1.5, all other cards = 0.5 (91 total).",
        strategyTip = "If you hold the tiny Trump 1 (Petit), guard it carefully—defenders will hunt it with higher trumps to steal your Oudler!",
        commonMistakes = listOf("Forgetting you must OVERTRUMP whenever forced to play a Trump.", "Playing the Excuse on the very last trick (unless sweeping a Slam, it's lost!).")
    ),
    "swiss-jass" to PresetTutorialBlueprint(
        setupDetail = "36-card Swiss Jass pack (Roses, Shields, Acorns, Bells; ranks 6–A) dealt 9 cards each to 4 players in 2 partnerships.",
        turnExample = "Forehand chooses the trump suit—or says 'Schiebe!' to pass the trump choice across the table to their Partner.",
        signatureRuleTitle = "Puur (Trump Under = 20), Nell (9 = 14) & Weis Melds",
        signatureRuleDetail = "Trump Under (Jack) is the mighty 'Puur' (20 pts) and Trump 9 is the 'Nell' (14 pts). Before Trick 1, declare in-hand 'Weis' sequences (3-card=20, 4-card=50, 4 Jacks=200)!",
        signatureExample = "Roses are trump: Rose Under (20) > Rose 9 (14) > Ace (11) > King (4) > Ober (3) > 10 (10).",
        scoringExample = "152 card points + 5 for the last trick = 157 per Deal. First team to 2,500 points wins!",
        strategyTip = "Never hesitate to 'Schiebe' when your hand lacks Puur/Nell—giving your partner trump control turns mediocre hands into big scorers.",
        commonMistakes = listOf("Undertrumping illegally when you hold another suit.", "Forgetting that in Jass, 10s rank BELOW Kings and Obers in trick strength even though they're worth 10 points!")
    ),
    "schafkopf" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (German or French suits) dealt 8 cards each to 4 players.",
        turnExample = "Caller says 'I play with the Ace of Acorns!'—the hidden holder of that Ace silently becomes their Partner until the Ace appears in play.",
        signatureRuleTitle = "14 Permanent Trumps (Obers, Unters & Hearts)",
        signatureRuleDetail = "All 4 Obers (Queens), all 4 Unters (Jacks), and all remaining Hearts form a 14-card permanent trump suit in standard Rufspiel! Or bid a daring Solo or Wenz (Unters-only trump).",
        signatureExample = "Ober of Acorns > Ober of Leaves > Ober of Hearts > Ober of Bells > Unter of Acorns ... > Heart Ace > Heart 10.",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2 (120 total). Calling side needs 61+ to win (91+ = Schneider).",
        strategyTip = "As the secret partner, signal your identity subtly by feeding Aces and Tens into your caller's winning tricks!",
        commonMistakes = listOf("Forgetting that Hearts (including Ace & 10 of Hearts) are trumps in standard Schafkopf.", "Calling a suit whose Ace you already hold (illegal!).")
    ),
    "baloot" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 4 players in 2 teams. Deal 5 cards each, flip 1 center card, bid 'Hokom' (trump) or 'Sun' (no-trump), then deal the last 3 cards.",
        turnExample = "You hold three Aces and two Tens: bid 'Sun' to overrule Hokom and play a high-stakes no-trump contract worth 26 game points!",
        signatureRuleTitle = "Hokom vs. Sun + Projects (Masharee')",
        signatureRuleDetail = "Sun (no-trump) always outbids Hokom (trump) and scores 26 game points per Deal vs. 16 for Hokom. Declare in-hand Projects (Sira 3-run, 50 4-run, 100 5-run/4-of-a-kind, 400 4-Aces in Sun)!",
        signatureExample = "In Hokom, Trump J=20 & 9=14; in Sun, A=11 & 10=10 with no trumps at all!",
        scoringExample = "Raw card points divide by 10 (Hokom) or 5 (Sun) into Match points—first partnership to 152 Match points wins!",
        strategyTip = "Bid Sun aggressively whenever you control multiple suits—even a close Sun win advances you 14–26 points toward 152!",
        commonMistakes = listOf("Mixing up Hokom (J/9 high) and Sun (A/10 high) rank order.", "Failing to overtrump during Hokom contracts.")
    ),
    "call-break" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players, all on their own.",
        turnExample = "You called 3 and already have 3 tricks. Take more if they are free, but each one is worth only a tenth.",
        signatureRuleTitle = "Tenths",
        signatureRuleDetail = "On paper a call of 4 with one extra trick is written 4.1. The table shows the same score in tenths, as 41, so that nothing gets lost in rounding.",
        signatureExample = "You call 5 and win 7: 52. A rival calls 5 and wins 4: -50.",
        scoringExample = "Calls of 4, 3, 4 and 2, all made exactly, add 40, 30, 40 and 20.",
        strategyTip = "Count the Ace and King of each side suit and your Spades beyond the third. That is a safe call.",
        commonMistakes = listOf("Calling every King as a trick: the Ace is often held back for it.", "Spending big Spades for extra tricks worth one point each.")
    ),
    "twenty-nine" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 4 players in 2 teams. Deal 4 cards first, bid 16–28 (or 29), hide 1 trump-suit card face-down, then deal the remaining 4 cards.",
        turnExample = "A player void in the led suit asks 'Reveal Trump!'—the bidder flips their hidden trump card face-up for everyone to see!",
        signatureRuleTitle = "Secret Hidden Trump + J-9-A-10 Hierarchy",
        signatureRuleDetail = "Nobody except the bidder knows the trump suit until a void player asks to expose it! Cards rank J (3 pts) > 9 (2 pts) > A (1 pt) > 10 (1 pt) > K > Q > 8 > 7.",
        signatureExample = "Capturing 2 Jacks (6) + 2 Nines (4) + 1 Ace (1) = 11 points in just two tricks!",
        scoringExample = "28 card points exist in the deck (+4 Marriage bonus for Trump K+Q). Meeting your bid scores +1 Match point; failing scores -1.",
        strategyTip = "If you are the bidder, avoid leading your own hidden trump suit early so opponents waste their Jacks and Nines before trump is exposed!",
        commonMistakes = listOf("Playing an Ace thinking it beats a 9 or Jack—in 28/29, J and 9 rule every suit!", "Forgetting to declare Marriage after trump is revealed.")
    ),
    "five-hundred" to PresetTutorialBlueprint(
        setupDetail = "Uses 43 cards for 4 players (4–A plus High Joker; or 54-card pack). Deal 10 cards each plus a 3-card face-down Kitty.",
        turnExample = "Bid 6 Spades (40) → 7 Clubs (160) → 8 No-Trump (320) or Misère (250). Winner absorbs the 3-card Kitty and discards 3 cards.",
        signatureRuleTitle = "High Joker + Bowers + Misère",
        signatureRuleDetail = "The High Joker beats EVERYTHING, followed by Right Bower (Trump J) and Left Bower (same-color J). Suit rank matters in bidding: No-Trump > ♥ > ♦ > ♣ > ♠!",
        signatureExample = "Bidding 7 Hearts (200) outbids 7 Clubs (160). Making 7+ tricks adds +200 toward +500!",
        scoringExample = "First team to +500 wins (or if opponents fall to -500!). Slamming all 10 tricks scores at least 250.",
        strategyTip = "Use the 3-card Kitty to void a weak suit completely so you can ruff opponents' Aces right away.",
        commonMistakes = listOf("Forgetting the Joker belongs to the trump suit (or nominated suit in No-Trump).", "Bidding Misère while holding an unprotected high card.")
    ),
    "sheng-ji" to PresetTutorialBlueprint(
        setupDetail = "Shuffle TWO 54-card decks together (108 cards) for 4 players in 2 teams. Deal 25 cards each plus an 8-card Kitty ('Di Pai').",
        turnExample = "Lead a pair of Kings—everyone must follow with a pair in that suit if they hold one! Even stronger: lead two adjacent pairs ('Tractor') like 7♠7♠-8♠8♠.",
        signatureRuleTitle = "Rotating Trump Level & Multi-Card Tractors",
        signatureRuleDetail = "Defenders' current Level rank (starting at 2, climbing to Ace) plus all 4 Jokers are permanent trumps! Capture 5s (5 pts), 10s (10 pts), and Kings (10 pts) out of 200 total points.",
        signatureExample = "At Level 5, both Big Jokers > Small Jokers > 5s of trump suit > off-suit 5s > trump Ace... Winning the final trick multiplies points buried in the 8-card Kitty!",
        scoringExample = "Attackers need 80+ of 200 points to take over the deck (120+ levels up; <40 lets defenders jump +2 levels!).",
        strategyTip = "Coordinate with your partner to 'feed' 10s and Kings whenever your partner plays a winning Pair or Tractor.",
        commonMistakes = listOf("Leaving valuable 10s and Kings unprotected in the 8-card Kitty where attackers can capture them on the last trick!", "Forgetting that current-level cards count as TRUMPS, not their printed suit.")
    ),
    "crown-57" to PresetTutorialBlueprint(
        setupDetail = "57-card 4-color pack (1–14 in Crimson, Cobalt, Emerald, Amber + 1 High Wild Crown). Deal 13 cards each to 4 players in 2 teams + 5-card Nest.",
        turnExample = "Bid from 70 up to 200. High bidder takes the 5-card Nest, buries 5 cards, names the trump color. The player left of the Dealer leads Trick 1.",
        signatureRuleTitle = "The 20-Point Wild Crown & Point Counters",
        signatureRuleDetail = "Only 1s (15 pts), 14s (10 pts), 10s (10 pts), 5s (5 pts), and the Wild Crown (20 pts) score points—180 in all. The side that wins 7 or more tricks adds 20 more. The Wild Crown beats EVERY card!",
        signatureExample = "You hold the Wild Crown + Crimson 14, 13, 12: call Crimson trump and ambush opponents' 15-point Ones!",
        scoringExample = "Make your bid to keep every point you captured; get set and your entire bid is deducted. First team to 500 wins!",
        strategyTip = "Avoid burying point cards in the Nest unless you're confident of winning the final trick (whose winner claims the Nest points!).",
        commonMistakes = listOf("Forgetting the Wild Crown must be played as a trump when trump is led.", "Underestimating how fast 5s, 10s, and 14s add up to swing a bid.")
    ),
    "schnapsen" to PresetTutorialBlueprint(
        setupDetail = "20/24-card Stripped pack for 2 players. Deal 5 cards each, flip 1 trump card face-up under the stock.",
        turnExample = "While the stock is open, play ANY card (no follow-suit required!) and draw back up to 5 cards after each trick.",
        signatureRuleTitle = "Open Stock vs. Closed Stock + 20/40 Marriages",
        signatureRuleDetail = "Once the stock empties—or a player 'closes' it early—rules snap to STRICT follow-suit and mandatory overtrump! Declare K+Q of trump for 40 pts or plain K+Q for 20 pts when leading.",
        signatureExample = "You reach 66 points while your opponent has only 24 points: you win 2 Match points (3 if opponent has 0 tricks!).",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2. First to 66 wins the Deal; first to 7 Match points wins the Bummerl!",
        strategyTip = "Swap the lowest trump (Jack) for the face-up trump card before closing the stock, and count every Ace and Ten played.",
        commonMistakes = listOf("Forgetting to switch to strict follow-suit & overtrump once the last stock card is drawn!", "Closing the stock too early without a guaranteed path to 66.")
    ),
    "contract-bridge" to PresetTutorialBlueprint(
        setupDetail = "Deal all 52 cards (13 each) to 4 players in 2 partnerships (N-S vs. E-W). Conduct an auction from 1♣ through 7NT (each level pledges 6 + level tricks).",
        turnExample = "South wins a 4♠ contract (needing 10 tricks). West leads; North ('Dummy') lays all 13 cards face-up for South to play both hands!",
        signatureRuleTitle = "Auction Precision, Dummy Hand & Vulnerability",
        signatureRuleDetail = "You only earn huge Game (300/500) and Slam (500–1500) bonuses if you BID them in the auction! Being 'Vulnerable' raises both bonuses and undertrick penalties.",
        signatureExample = "Bidding and making 4♠ non-vulnerable scores 120 trick pts + 300 Game bonus = 420 pts; making 10 tricks in a 2♠ bid only scores 170!",
        scoringExample = "Minors (♣/♦) = 20/trick, Majors (♥/♠) = 30/trick, NT = 40 first + 30 each extra. Going down loses 50–100+ per undertrick.",
        strategyTip = "Count High Card Points (A=4, K=3, Q=2, J=1): 25+ combined team HCP usually warrants bidding a Game (3NT, 4♥, or 4♠)!",
        commonMistakes = listOf("Forgetting to plan your play across BOTH your hand and Dummy before calling the first card from Dummy.", "Drawing trumps too late and getting ruffed.")
    ),
    "doppelkopf" to PresetTutorialBlueprint(
        setupDetail = "48-card Doubled pack (two copies each of 9–A) dealt 12 cards each to 4 players. The two players holding the Queens of Clubs are secretly teammates ('Re') against the other two ('Kontra')!",
        turnExample = "You hold one Q♣ and play it on Trick 3—instantly revealing to the other Q♣ holder that you are their Re partner!",
        signatureRuleTitle = "Hidden Teams + Dulle (10♥) & Fox Capture",
        signatureRuleDetail = "Trumps are 10♥ (Dulle) > all Queens > all Jacks > all Diamonds! Ties go to the FIRST card played. Capturing an opponent's Ace of Diamonds ('Fox') earns a bonus point!",
        signatureExample = "A trick containing two Aces and two Tens totals 42 points—scoring a rare 'Doppelkopf' (+1 bonus) for the winner!",
        scoringExample = "240 total card points; Re needs 121+ to win (Kontra wins at 120). Announcing 'Re' or 'Kontra' early adds 2 points to what the Deal is worth.",
        strategyTip = "Pay attention to who 'smears' (dumps 10s and Aces) into which tricks—it often reveals hidden partnerships before the second Q♣ even drops!",
        commonMistakes = listOf("Forgetting that the Ten of Hearts (Dulle) is the highest trump in the entire deck!", "Holding both Q♣ without remembering you can declare a Wedding ('Hochzeit') to find a partner.")
    ),
    "klaverjas" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 8 cards each to 4 players in 2 teams. One suit is picked at random, and each player in turn may make it trump or pass.",
        turnExample = "Hearts is trump. You lead J♥ (Jas, 20 pts) and capture East's 9♥ (Nel, 14 pts) plus a King—38 points in one trick!",
        signatureRuleTitle = "Jas (20), Nel (14), Roem & Going Nat",
        signatureRuleDetail = "Playing a 3-card run (+20), 4-card run (+50), 4-of-a-kind (+100), or Trump K+Q ('Stuk', +20) IN THE SAME TRICK awards instant 'Roem' points! Failing to win >50% of total points when calling trump makes your team 'Nat' (0 pts—all points go to rivals!).",
        signatureExample = "162 base points + 20 Roem = 182 total. Calling team needs 92+ or they go Nat and score 0!",
        scoringExample = "Matches run 16 Deals (one boom); highest total after 16 Deals wins.",
        strategyTip = "Never call a shaky trump suit—going Nat hands your opponents all 162+ points in one devastating swing.",
        commonMistakes = listOf("Forgetting to announce 'Roem' on a trick containing a 3-card sequence in the same suit.", "Undertrumping illegally under Rotterdam rules.")
    ),
    "konigrufen-tarock" to PresetTutorialBlueprint(
        setupDetail = "54-card Central European Tarock pack (22 Trumps + 32 suit cards). Deal 12 cards each to 4 players plus a 6-card Talon.",
        turnExample = "Win the auction (Rufer/Dreier), call 'King of Hearts!' to summon your secret partner, and take 3 cards from the Talon.",
        signatureRuleTitle = "22 Tarocks, Sküs-Mond-Pagat & Pagat Ultimo",
        signatureRuleDetail = "Sküs (22), Mond (21), and Pagat (1) are the three 'Trull' honors (5 pts each). Declaring 'Pagat Ultimo' pledges to win the 12th and final trick with the tiny Pagat (I)!",
        signatureExample = "If you call a King that turns out to be sitting in your own Talon or hand, you play a surprise 1-vs-3 game!",
        scoringExample = "70 total card points (counted in 3-card packets minus 2); 36+ wins the contract, plus bonuses for Trull, Pagat Ultimo, and Valat (all tricks).",
        strategyTip = "Hold your high Tarocks (18–22) to protect your partner's Pagat if they signal an Ultimo attempt.",
        commonMistakes = listOf("Confusing Central European Sküs (highest trump!) with French Tarot's Excuse.", "Forgetting you must play a Tarock whenever void in the led suit.")
    ),
    "preferans" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 3 active players. Deal 10 cards each plus a 2-card Widow ('Prikup').",
        turnExample = "Bid 6♠, 6♣, 6♦, 6♥, 6NT, or Misère (win 0 tricks). Winner swaps 2 cards with the Widow, and defenders choose whether to Whist (defend) or Pass.",
        signatureRuleTitle = "Suit Escalation, Misère & Pool/Mountain Scoring",
        signatureRuleDetail = "Suits escalate strictly: ♠ < ♣ < ♦ < ♥ < NT! Making a contract fills your Pool; failing adds painful penalty points to your Mountain, settled in Whists against every rival.",
        signatureExample = "You bid 7♥ and win 7 tricks: your Pool advances cleanly! On Misère, both defenders lay cards open after Trick 1 to try forcing you to take even ONE trick.",
        scoringExample = "Pool points count positive, Mountain counts negative, and Whists settle pairwise between all three seats.",
        strategyTip = "Only bid Misère when your long suits have safe low 'exit' cards (7, 8, 9)—one single unguarded Ace or Ten can ruin a Misère!",
        commonMistakes = listOf("Forgetting ♠ is the LOWEST suit in Preferans (opposite of Bridge!).", "Whisting recklessly on a weak defensive hand.")
    ),
    "pitch-setback" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 6 cards each to 2–6 players, everyone for themselves. Bid 2, 3, or 4 points or pass; the Dealer has to take 2 when nobody bids.",
        turnExample = "You bid 3 and lead A♥—that very first card 'pitches' Hearts as the trump suit for the whole Deal!",
        signatureRuleTitle = "High, Low, Jack & Game (All Fours)",
        signatureRuleDetail = "Exactly 4 points exist per Deal: High (highest trump played), Low (lowest trump played—goes to whoever was dealt it), Jack (capturing Jack of Trump), and Game (most card points: 10=10, A=4, K=3, Q=2, J=1).",
        signatureExample = "You win High (A♥), Low (2♥), and Game (24 pts) = 3 points, making your 3-bid! Missing sets you back -3!",
        scoringExample = "First player to 11 points (or 7 in short games) wins—and 'bidder goes out first' if two players cross 11 on the same Deal!",
        strategyTip = "Never underestimate the 10s—each 10 is worth 10 Game points (more than Ace+King+Queen combined!), so guarding 10s often decides the Game point.",
        commonMistakes = listOf("Forgetting that in Pitch you may legally trump even when holding the led suit.", "Overbidding 4 without holding the Jack of Trump.")
    ),
    "bid-whist" to PresetTutorialBlueprint(
        setupDetail = "54-card pack (with Big & Little Joker) dealt 12 cards each to 4 players in 2 teams, leaving a 6-card Kitty in the center.",
        turnExample = "Win the auction with '5 Uptown', scoop the 6-card Kitty into your hand, discard 6 cards, and declare Spades trump!",
        signatureRuleTitle = "Uptown, Downtown & No-Trump",
        signatureRuleDetail = "Call 'Uptown' (Ace high), 'Downtown' (Ace/Deuce low—turning 2s, 3s, and 4s into trick monsters!), or 'No-Trump' (scores DOUBLE!). Big Joker > Little Joker > Trump suit.",
        signatureExample = "You bid 5 Downtown No-Trump with low cards across all four suits—winning 11 tricks (5 books above 6) scores 5 × 2 = +10 points!",
        scoringExample = "Make your bid and each book above 6 scores 1 point; miss it and your bid is deducted (both ×2 in No-Trump). First team to +7 (or setting opponents to -7) wins!",
        strategyTip = "Keep an eye out for Downtown hands—newcomers often pass incredible low hands that could crush a Downtown contract!",
        commonMistakes = listOf("Forgetting Jokers are excluded or powerless during No-Trump bids (house rule check!).", "Leaving high off-suit losers in your hand instead of discarding them to the 6-card Kitty.")
    ),
    "ninety-nine-trick" to PresetTutorialBlueprint(
        setupDetail = "36-card Stripped pack (6–A) dealt 12 cards each to 3 players. No kitty, no widow!",
        turnExample = "To bid 5 tricks secretly, discard 1 Club (3) + 1 Heart (2) + 1 Diamond (0) face-down—now play 9 tricks with your remaining 9 cards!",
        signatureRuleTitle = "Secret Suit-Coded 3-Card Bidding",
        signatureRuleDetail = "Your 3 face-down discards encode your exact trick bid: ♣=3, ♥=2, ♠=1, ♦=0 (allowing bids from 0 to 9). At Deal end, everyone flips their 3 bid cards simultaneously!",
        signatureExample = "Only YOU hit your exact bid of 4 tricks: you score 4 + 30 sole-winner bonus = 34 pts! (20 bonus if two succeed, 10 if all three.)",
        scoringExample = "The first to 100 points wins the Match. One player may show their bid for 30 more points, or play with an open hand for 60; if they miss it, both opponents get that bonus instead!",
        strategyTip = "Balance your bid against the strength of the 9 cards you KEEP—don't discard your only Club stopper just to make a bid of 3!",
        commonMistakes = listOf("Mixing up the suit values (remember: alphabetical-ish ♣=3, ♥=2, ♠=1, ♦=0).", "Playing too aggressively when you're already at your hidden bid target.")
    ),
    "kaiser" to PresetTutorialBlueprint(
        setupDetail = "32 cards: 7 to Ace, with the 5 of Hearts and the 3 of Spades in place of the 7s of those suits. Eight cards each to 4 players in partnerships.",
        turnExample = "Your partner is winning the trick and you cannot follow: throw them the 5 of Hearts.",
        signatureRuleTitle = "The Five and the Three",
        signatureRuleDetail = "Two cards decide most Deals. Win the 5 of Hearts with a sure trick and drop the 3 of Spades on one the other side is taking.",
        signatureExample = "Your side wins six tricks with the 5 of Hearts and the 3 of Spades: 6 + 5 - 3 = 8.",
        scoringExample = "You bid 8 in No Trump and take 9: 18 points. With 7 you would lose 16.",
        strategyTip = "The dealer hears three bids before their own. Stretch a little when you are dealer, not when you speak first.",
        commonMistakes = listOf("Leading low Spades while the 3 is still about to be thrown on your trick.", "Standing at 48 and hoping to finish while the others bid.")
    ),
    "piquet" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 2 players. Deal 12 cards each, leaving an 8-card Talon split 5 + 3.",
        turnExample = "Elder exchanges 1–5 cards with the Talon, Younger exchanges 1–3, then both compare Point (longest suit), Sequence (longest run), and Sets (3/4 of 10–A) before playing 12 no-trump tricks!",
        signatureRuleTitle = "Declarations, Carte Blanche, Pique & Repique",
        signatureRuleDetail = "Zero court cards (J/Q/K) scores +10 Carte Blanche. Reaching 30 points BEFORE your opponent scores 1 point adds +30 (Pique) in play—or +60 (Repique) during declarations alone!",
        signatureExample = "Your 5-card Heart suit beats your rival's 4-card Club suit (Point +5), and your 4-card Sequence Q-J-10-9 adds +4!",
        scoringExample = "1 pt per lead/won trick, +10 for winning 7+ tricks (+40 Capot for all 12). Best total across a 6-Deal Partie wins!",
        strategyTip = "Discard to build one massive suit—winning BOTH Point and Sequence in the same suit is the fastest road to a 60-point Repique!",
        commonMistakes = listOf("Forgetting you MUST exchange at least 1 card from the Talon.", "Neglecting guard cards in side suits and getting swept for a 40-point Capot.")
    ),
    "bezique" to PresetTutorialBlueprint(
        setupDetail = "Two 32-card packs combined (64 cards: 7–A × 2) for 2 players. Deal 8 cards each, flip 1 trump card beneath the stock.",
        turnExample = "Play any card (no follow-suit while stock remains!), win the trick, declare ONE meld face-up on the table, and draw back up to 8 cards.",
        signatureRuleTitle = "Bézique (40), Double Bézique (500) & Brisques",
        signatureRuleDetail = "Each trick winner can lay down 1 meld (Marriage 20/40, Bézique Q♠+J♦ 40, 4 Jacks–Aces 40–100, Royal Sequence 250, Double Bézique 500!). Every Ace & 10 won ('Brisque') adds +10!",
        signatureExample = "You already melded Q♠ + J♦ (40). Keep both on the table—if you draw the SECOND Q♠ and J♦, combine all four for a colossal 500-point Double Bézique!",
        scoringExample = "First player to 1,000 points wins. Once the stock runs out, strict follow-suit & overtrump apply for the last 8 tricks!",
        strategyTip = "Reuse melded cards! Cards laid on the table can still be promoted into higher-tier melds (like turning a Royal Marriage into a 250-point Sequence).",
        commonMistakes = listOf("Playing away your first Q♠ or J♦ too early when a 500-point Double Bézique is still live.", "Forgetting strict follow-suit kicks in for the final 8 tricks.")
    ),
    "tute" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (2–7, Knave, Knight, King, Ace) for 2–4 players. Deal 8 (or 10) cards each and turn up trump.",
        turnExample = "Must follow suit AND beat the highest card in suit if able; if void, you must trump (and overtrump!).",
        signatureRuleTitle = "Singing Cantes (40 / 20) & Instant 'Tute!'",
        signatureRuleDetail = "After winning a trick, you may 'sing' ('cantar') King + Knight of trump for +40 ('las cuarenta') or a plain suit for +20! Holding all 4 Kings or all 4 Knights lets you shout 'Tute!' to win immediately!",
        signatureExample = "You win Trick 2 and reveal King + Knight of Cups (trump): you instantly add +40 points to your pile!",
        scoringExample = "Ace=11, Three=10, King=4, Knight=3, Knave=2 (+10 last trick = 130 base points + Cantes).",
        strategyTip = "Hold onto your King+Knight pairs until you win a trick—you can only sing a Cante immediately after capturing a trick!",
        commonMistakes = listOf("Forgetting you must head/beat the trick in suit when able.", "Singing a plain 20 before singing a trump 40 (in classic rules, 40 must be sung first!).")
    ),
    "sueca" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin/stripped pack (omitting 8s, 9s, 10s) dealt 10 cards each to 4 players in 2 silent partnerships. The Dealer's bottom card sets trump.",
        turnExample = "Strict follow-suit across 10 brisk tricks—zero bidding, zero table-talk, pure card counting!",
        signatureRuleTitle = "Ace (11) & Seven (10) + Jack Beats Queen",
        signatureRuleDetail = "In Sueca, the 7 ('Bisca' = 10 pts) ranks 2nd right below the Ace (11 pts), and the Jack/Knave (3 pts) outranks the Queen (2 pts): A > 7 > K > J > Q > 6 > 5 > 4 > 3 > 2!",
        signatureExample = "Your partner leads a King of Clubs (4 pts); opponents can't beat it, so you safely 'feed' your 7 of Clubs (+10 pts) into your partner's trick!",
        scoringExample = "120 total points: 61–90 wins 1 game point, 91–119 wins 2 points, and sweeping all 10 tricks ('Bandeira') wins the whole 4-point Match immediately!",
        strategyTip = "Remember which player turned up the trump card—they definitely hold that exact card in their hand!",
        commonMistakes = listOf("Playing a Queen thinking it beats a Jack—in Portuguese Sueca, J (3 pts) beats Q (2 pts)!", "Throwing a 7 carelessly when opponents might trump in.")
    ),
    "napoleon-nap" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 players. One single clockwise round of bidding: Pass, 2, 3, 4, Misère (0 tricks), or Nap (all 5 tricks)!",
        turnExample = "You win the bid at '4' and lead A♦—Diamonds immediately become the trump suit for all 5 tricks!",
        signatureRuleTitle = "First Lead Names Trump + Nap & Misère",
        signatureRuleDetail = "There is no turned-up trump: whichever suit the highest bidder leads on Trick 1 IS trump! In Misère (no trump), the bidder must lose all 5 tricks.",
        signatureExample = "Calling 'Nap' (5 tricks) and sweeping all 5 wins 10 chips from EVERY opponent—losing pays 5 chips to each!",
        scoringExample = "Bidding 2/3/4 wins or loses 2/3/4 chips per opponent; Misère pays ±3; Nap pays +10 / -5.",
        strategyTip = "Never bid 4 unless you control at least three sure winners in one suit plus a side-suit Ace—the remaining 3–5 defenders are all teaming up against you!",
        commonMistakes = listOf("Accidentally leading the wrong suit on Trick 1 (which locks that suit as trump!).", "Forgetting Misère has NO trump suit.")
    ),
    "sheepshead" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 5 players (best!). Deal 6 cards each plus a 2-card face-down Blind in the center.",
        turnExample = "You 'Pick' the 2-card Blind, bury 2 non-trump point cards, and silently team up with whoever holds the Jack of Diamonds!",
        signatureRuleTitle = "14 Permanent Trumps (Q > J > ♦) + Secret Partner",
        signatureRuleDetail = "All 4 Queens (♣♠♥♦) > all 4 Jacks (♣♠♥♦) > A♦, 10♦, K♦, 9♦, 8♦, 7♦ are ALWAYS trumps! The Picker + secret J♦ Partner need 61 of 120 points against the 3 defenders.",
        signatureExample = "Leading Q♣ pulls out enemy trumps; once the J♦ drops on Trick 3, everyone finally knows who is on which team!",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2 (120 total). 61+ wins; 91+ doubles (Schneider); winning all 6 tricks triples (Schwarz)!",
        strategyTip = "Bury high off-suit Aces and Tens into your 2-card Blind discard—those points count for your team from the start AND void a suit for trumping!",
        commonMistakes = listOf("Forgetting that Queens outrank Jacks and ALL Diamonds are trumps.", "Picking the Blind with fewer than 3–4 solid trumps.")
    ),
    "double-deck-pinochle" to PresetTutorialBlueprint(
        setupDetail = "80-card Double-Deck Pinochle pack (four copies each of 10, J, Q, K, A; zero 9s!) dealt 20 cards each to 4 players in 2 teams.",
        turnExample = "Bid starts at 50; after winning the bid, pass 4 cards with your Partner, lay down huge melds, then play 20 tricks!",
        signatureRuleTitle = "Massive Multi-Copy Melds (Double Run = 150)",
        signatureRuleDetail = "With four copies of every card 10–A, giant melds happen regularly: Double Run = 150, Double Pinochle (2×Q♠+2×J♦) = 30, 8 Aces = 100! First played copy wins any tie.",
        signatureExample = "Passing 4 cards to your Partner completes their Double Run (+150 meld), locking in a huge bid before Trick 1!",
        scoringExample = "50 trick points exist (A/10/K = 1 pt each + 2 last trick). Team must capture at least 20 trick points ('save meld') and meet their bid!",
        strategyTip = "Pass cards that complete your partner's trump run or double-around—even one right card can add 50–100 instant meld points!",
        commonMistakes = listOf("Winning 19 trick points and losing your ENTIRE 150-point meld because you missed the 20-point 'save meld' threshold!", "Forgetting identical cards favor the FIRST player.")
    ),
    "tarneeb" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players in 2 fixed partnerships. Auction starts at 7 tricks and climbs up to 13.",
        turnExample = "Your team wins the bid at 9 and declares Diamonds as Tarneeb (trump). Follow suit across 13 tricks to win 9+!",
        signatureRuleTitle = "7–13 Auction & Kaboot Sweep",
        signatureRuleDetail = "Only the bidding team's tricks count toward making their contract—if they make 9+, they score all tricks won; if they fall short, they LOSE their bid AND defenders score all tricks they took!",
        signatureExample = "Bidding 9 and winning 10 scores +10 for your team (0 for defenders). Winning only 8 scores -9 for you and +5 for defenders!",
        scoringExample = "First partnership to 31 (or 61) points wins. Bidding and taking all 13 tricks scores a celebrated Kaboot bonus!",
        strategyTip = "Estimate your partner for roughly 2–3 tricks when deciding whether to push a 7-bid up to 8 or 9.",
        commonMistakes = listOf("Overbidding to 10 without long trump control—getting set swings the scoreboard by 14+ points at once!", "Forgetting Aces are high with standard Whist ranking.")
    ),
    "ulti" to PresetTutorialBlueprint(
        setupDetail = "32-card pack for 3 players: 10 cards each and two more for the first bidder, who starts by laying two away.",
        turnExample = "You hold the Seven and four other trumps and bid Ulti: the Seven has to stay in your hand until the last trick, and win it.",
        signatureRuleTitle = "Ulti",
        signatureRuleDetail = "Ulti means winning the very last trick with the Seven of trumps. Bid beforehand it adds 4 to the contract, or costs 8. Done without a bid it still earns 2, and a Seven that is beaten in the last trick costs 4.",
        signatureExample = "A rival still holds a trump when you lead the Seven to the last trick: your Ulti is lost.",
        scoringExample = "You make Ulti with a simple game in Hearts: 10 from each opponent, 20 in all.",
        strategyTip = "Betli means losing every trick and Durchmars winning every one. Both are played without trumps, and the Ten falls back to its place between the 9 and the Jack.",
        commonMistakes = listOf("Forgetting that the cards you laid away count for the opponents.", "Bidding Ulti with too few trumps to pull all the others.")
    ),
    "sergeant-major-358" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 16 cards each to 3 players, leaving a 4-card face-down Kitty. Dealer's target = 8 tricks, Left = 5 tricks, Right = 3 tricks!",
        turnExample = "As Dealer (needing 8), name your best suit as trump, scoop the 4-card Kitty, discard 4 weak cards, and play 16 tricks!",
        signatureRuleTitle = "Rotating Quotas (8 / 5 / 3) & Next-Deal Card Tax",
        signatureRuleDetail = "Every Deal has 16 tricks (8 + 5 + 3 = 16). Before the NEXT Deal, anyone who beat their quota hands unwanted low cards to deficit players—who MUST return their HIGHEST card in those suits!",
        signatureExample = "You needed 5 tricks and won 7 (+2 surplus); Seat 2 needed 3 and won 1 (-2 deficit). Next Deal, you give Seat 2 two junk cards and seize their two best cards in those suits!",
        scoringExample = "Track running +/- relative to your quota each Deal (or play until someone holds a set target).",
        strategyTip = "When taxing an opponent next Deal, hand them a low card in a suit where YOU don't hold the Ace—forcing them to hand you that Ace if they have it!",
        commonMistakes = listOf("Forgetting which seat has which quota (8–5–3 rotates clockwise every Deal!).", "Discarding trumps into the Kitty by mistake.")
    ),
    "all-fours" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 6 cards each to 2–4 players, flipping the next card face-up as proposed trump. Eldest may 'Stand' or 'Beg' (Dealer either gives 1 Gift point or deals 3 more cards and flips a new trump).",
        turnExample = "You hold K♥ (trump), J♥, and 10♣. Follow the led suit OR legally play a trump at any time to protect or capture the Jack of Trumps!",
        signatureRuleTitle = "High, Low, Jack, and Game (The Four Points)",
        signatureRuleDetail = "Each Deal awards up to 4 single points: High (highest trump dealt), Low (lowest trump dealt), Jack (whoever WINS the trick containing the Jack of Trumps), and Game (most card points using 10=10, A=4, K=3, Q=2, J=1).",
        signatureExample = "You were dealt the 2♥ (Low = +1), captured the J♥ in a trick (+1), and collected two 10s + an Ace (24 Game pts = +1)—scoring 3 of the 4 points!",
        scoringExample = "First player or team to 7 points (or 14 in Trinidadian tournament rules) wins the Match!",
        strategyTip = "Tens are worth 10 Game points—more than double an Ace (4)! Protect your Tens and hunt the Jack of Trumps with higher trumps.",
        commonMistakes = listOf("Letting your J of Trumps get captured by an opponent's Queen/King/Ace of Trumps.", "Forgetting that in classic All Fours you may legally trump EVEN when you hold the led suit!")
    ),
    "marjapussi" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6 to Ace) dealt 9 cards each to 4 players in partnerships. Bidding starts at 50. The bidder's partner passes three cards, the bidder may raise the contract and passes three back.",
        turnExample = "You won the first trick and hold the King of Hearts. Ask your partner for the Queen: if they have it, Hearts are trumps and you have 100 points.",
        signatureRuleTitle = "Pairs Make Trumps",
        signatureRuleDetail = "Play starts without trumps. Each pair that is declared makes its suit trumps from the next trick on, so trumps can change several times in one Deal. Only the side that led and won the trick may declare.",
        signatureExample = "Your side declared Spades for 40 and later Hearts for 100: now Hearts are trumps and the Spades are plain cards again.",
        scoringExample = "You bid 150 and make 165: you score 150. With 145 you lose 150.",
        strategyTip = "Send your partner Aces and halves of pairs. Two halves that meet are worth more than any Ten.",
        commonMistakes = listOf("Counting on the points above your bid: they are lost.", "Forgetting that the asker gives up their own declaration for this trick.")
    ),
    "manille" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 8 cards each to 4 players in 2v2 partnerships (or 2 players with tabletop piles). Dealer chooses the trump suit—or declares 'En Face' (No-Trump) for double points!",
        turnExample = "Clubs are trump. Opponent leads A♣; you beat it with the 10♣ (the Manille!), winning the trick and banking 9 card points (5+4) in one stroke!",
        signatureRuleTitle = "Tens Outrank Aces (10 > A > K > Q > J > 9 > 8 > 7)",
        signatureRuleDetail = "The Ten ('Manille') is the highest card in EVERY suit (5 pts), followed by Ace (4), King (3), Queen (2), and Jack (1)—totaling exactly 60 points across the 32-card pack.",
        signatureExample = "Your team captures 42 of the 60 points in a Trump Deal: 42 − 30 = +12 Match points (or +24 in No-Trump!).",
        scoringExample = "Only points ABOVE 30 score toward the Match target (100 points unless you change it); No-Trump doubles the score.",
        strategyTip = "Lead your off-suit Tens before an opponent runs out of that suit—only a trump can beat a Ten there—and save your trump Manille to crush an opponent's Ace of trumps!",
        commonMistakes = listOf("Playing an Ace thinking it beats the Ten (Ten is ALWAYS #1 in Manille!).", "Forgetting you must beat an opponent's currently winning card if you have a higher card of the led suit.")
    ),
    "whist-solo" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. The last card is turned up for trumps.",
        turnExample = "You propose with seven likely tricks and another player accepts: together you need eight.",
        signatureRuleTitle = "The Seven Bids",
        signatureRuleDetail = "Proposal and Acceptance need 8 tricks together, Solo 5 alone, Misère none, Abundance 9 with trumps of your own choice and Declared Abundance all 13 without trumps. In Open Misère the cards lie open after the first trick.",
        signatureExample = "You bid Misère with low cards in every suit. The first trick you are forced to win ends the Deal.",
        scoringExample = "You make Solo with 6 tricks: 10 + 2 from each of the three others, 36 in all.",
        strategyTip = "Solo asks for only five tricks out of 13. A strong trump suit and two Aces are enough.",
        commonMistakes = listOf("Bidding Misère with a suit in which your lowest card is a 7.", "Proposing without any trump honours.")
    ),
    "hokm" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 4 players in 2v2 teams. The Ruler ('Hakem') receives 5 cards first and declares the trump suit ('Hokm') before everyone receives their remaining 8 cards (13 total).",
        turnExample = "You are Hakem and see A♠, K♠, J♠, 9♠, and A♥ in your first 5 cards—call Spades as Hokm immediately, then sweep tricks to reach 7 first!",
        signatureRuleTitle = "5-Card Trump Call & Double/Triple 'Kot' Sweeps",
        signatureRuleDetail = "Naming trump off only 5 cards creates bold gambles—and sweeping the first 7 tricks in a row (7–0) scores a 'Kot' worth 2 Deals (or 3 Deals for a 'Hakem Kot' if you sweep the Hakem's team!).",
        signatureExample = "Defenders win Tricks 1 through 7 straight against the Hakem's trump choice: they score a massive 3-point Hakem Kot toward the 7-Deal Match!",
        scoringExample = "First team to 7 tricks wins the Deal (+1 pt, +2 for Kot, +3 for Hakem Kot); first team to 7 Match points wins!",
        strategyTip = "If you aren't Hakem and win early tricks, push hard for a 7–0 Hakem Kot—and if you ARE Hakem down 0–5, fight desperately for just ONE trick to block the Kot!",
        commonMistakes = listOf("Calling a weak 2-card suit as Hokm hoping to draw more trumps.", "Forgetting you must follow the led suit strictly before trumping in.")
    ),
    "mighty" to PresetTutorialBlueprint(
        setupDetail = "53-card pack (52 + 1 Joker) dealt 10 cards each to 5 players with a 3-card Kitty. Auction starts at 13 (out of 20 point cards: all 10s, Js, Qs, Ks, As); Declarer takes the Kitty, discards 3, and names a Friend card!",
        turnExample = "You won the bid at 15 Hearts and called 'Ace of Clubs Friend'. When Seat 4 plays A♣ on Trick 3, everyone realizes Seat 4 is your partner—now it's 2v3!",
        signatureRuleTitle = "The Unbeatable Mighty (A♠), Joker Call & Hidden Friend",
        signatureRuleDetail = "A♠ (or A♦ when Spades are trump) is the Mighty—it beats EVERYTHING, even the Joker! The Joker wins any trick (except Trick 1 or 10) unless the Mighty drops or a Joker-Call card (3♣/3♠) strips its power!",
        signatureExample = "Opponent leads the Joker naming Spades; you calmly drop the Mighty (A♠) and sweep the trick plus 3 point cards!",
        scoringExample = "Capture at least your bid in 10–A point cards (20 total) so Declarer earns +2× base and Friend earns +1× from the 3 defenders!",
        strategyTip = "Never waste the Mighty on a 0-point trick—hold it to crush the opponent's Joker or rescue a massive 4-point trick!",
        commonMistakes = listOf("Leading the Joker on Trick 1 or Trick 10 (it has zero power on the opening and final tricks!).", "Forgetting that if Spades are trump, Mighty shifts to A♦, and if Clubs are trump, Joker-Call shifts from 3♣ to 3♠.")
    ),
    "sixty-six" to PresetTutorialBlueprint(
        setupDetail = "24-card pack (9, J, Q, K, 10, A) dealt 6 cards each to 2 players; flip 1 card face-up beneath the remaining 11-card Stock to set Trump.",
        turnExample = "Stock is still open: you hold the 9 of Trumps, win a trick, swap your 9 directly for the face-up A of Trumps, then lead Q of Trumps declaring a 40-point Royal Marriage!",
        signatureRuleTitle = "Open Stock Free-Play → Closed Stock Strict Endgame + 66 Finish",
        signatureRuleDetail = "While the stock is open, you do NOT need to follow suit—just draw 1 card after each trick. The instant the stock empties OR a player 'Closes' it, you must strictly follow suit and beat the led card!",
        signatureExample = "You reach 66 points while your opponent has only 24 points (under 33!): you immediately declare '66!' and score 2 Match points toward 7!",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2 (+10 last trick) + 20/40 Marriages. Win = +1 pt, Rival <33 = +2 pts, Rival 0 tricks = +3 pts!",
        strategyTip = "Track the remaining high trumps—closing the stock early when you hold A-10-K of trumps locks your opponent out of their Aces!",
        commonMistakes = listOf("Forgetting the switch to strict follow-suit & over-play once the stock empties or is closed.", "Closing the stock without a reliable path to 66 (failing hands your opponent 2–3 Match points!).")
    ),
    "ecarte" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 5 cards each to 2 players; flip the 11th card face-up to set Trump (if it's a King, Dealer immediately scores +1!).",
        turnExample = "You hold K♥ (trump!), Q♥, J♠, 10♠, 8♣—you refuse to Propose, declare 'I mark the King (+1)!', and sweep all 5 tricks for a 2-point Vole!",
        signatureRuleTitle = "King-High Order (K-Q-J-A-10-9-8-7) & The Propose Exchange",
        signatureRuleDetail = "Before Trick 1, Non-Dealer may 'Propose' discarding weak cards to draw replacements. Whoever turns the first exchange down—Dealer by refusing it, or Non-Dealer by playing on without proposing—gives the opponent 2 points instead of 1 by losing the Deal!",
        signatureExample = "You hold K♠ (trump), A♠, 9♦, 8♦, 7♣. Remember A♠ is LOWER than J♠—so propose an exchange to hunt stronger cards!",
        scoringExample = "First to 5 Match points wins: 3–4 tricks = +1 (+2 if Dealer refused exchange), 5 tricks (Vole) = +2, King of Trumps = +1!",
        strategyTip = "Learn the classic 'Jeux de Règle' (hands strong enough to play without proposing, like 3 trumps or 2 trumps + 2 Kings)—refusing rashly risks losing 2 points!",
        commonMistakes = listOf("Playing an Ace thinking it beats a King, Queen, or Jack (K-Q-J all outrank Ace in Écarté!).", "Forgetting to declare the King of Trumps BEFORE playing your first card to claim its +1 bonus.")
    ),
    "ombre" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack dealt 9 cards each to 3 players with 13 cards left as Stock. Players bid to become 'El Hombre' (The Man), name Trump, and exchange unwanted cards from the Stock.",
        turnExample = "Hearts are trump! Your A♠ (Spadille) is ALWAYS the #1 trump, 7♥ (Manille) is #2, and A♣ (Basto) is #3—giving you all three Matadors!",
        signatureRuleTitle = "The Three Unbeatable Matadors (Spadille, Manille, Basto)",
        signatureRuleDetail = "Regardless of which suit is trump, Spadille (A♠) is ALWAYS #1 trump, Manille (2 of black trumps or 7 of red trumps) is #2, and Basto (A♣) is #3! Matadors don't even have to follow a lower trump lead!",
        signatureExample = "El Hombre wins 5 of the 9 tricks against the two defenders and sweeps the entire Play-Chips pool!",
        scoringExample = "Win 5+ tricks (or 4-3-2) to claim the pool; tie 4-4-1 ('Puesta') or lose ('Codille') and pay into the pool!",
        strategyTip = "Remember low cards rank INVERSELY in red suits (Ace highest down to 7, except that the 7 of a red trump suit is Manille!), whereas black suits rank K-Q-J-7-6-5-4-3-2!",
        commonMistakes = listOf("Forgetting that A♠ and A♣ are ALWAYS trumps no matter which suit was named!", "Leading away from a weak suit before drawing out the defenders' Matadors.")
    ),
    "german-whist" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 2 players; place the remaining 26 cards face-down as Stock and flip the top card face-up to set Trump (and become Prize #1!).",
        turnExample = "Top stock card is 3♣ (junk!). Your opponent leads 8♦—duck cleanly with 4♦ so THEY are forced to take 3♣ while you draw the mystery card underneath!",
        signatureRuleTitle = "Two-Phase Game: Draft for Stock Cards → Open 13-Trick Endgame",
        signatureRuleDetail = "Phase 1 (13 tricks) scores ZERO points directly—each trick winner takes the revealed top stock card while the loser draws the hidden card beneath it. Phase 2 (13 tricks) scores every trick above 6!",
        signatureExample = "After winning 6 Aces/Kings/Trumps in Phase 1, you enter Phase 2 knowing EVERY card your opponent drafted—winning 9 of 13 tricks for +3 Match points!",
        scoringExample = "Phase 2 tricks won minus 6 = Match points (e.g., 10 tricks scores +4); add up the Deals, or set a target of 5 or 10.",
        strategyTip = "Fight hard in Phase 1 ONLY for high cards (A, K, Q) and Trumps—gladly dump weak Phase 1 tricks whenever a low non-trump sits on top of the stock!",
        commonMistakes = listOf("Wasting your Aces in Phase 1 just to win worthless 2s, 3s, and 4s off the stock!", "Forgetting which high cards your opponent visibly won during Phase 1.")
    ),
    "bisca" to PresetTutorialBlueprint(
        setupDetail = "40-card Latin pack (omitting 8s, 9s, 10s) dealt 3 cards each (or 9 in Bisca Lambida) to 2–4 players, placing 1 face-up trump card beneath the Stock.",
        turnExample = "Opponent leads 7♣ (a 10-point Bisca!). Even though you hold 4♣, Bisca is FREE PLAY—drop a low trump like 2♥ to capture their 7♣ for 10 instant points!",
        signatureRuleTitle = "10-Point Sevens ('Biscas') & Free-Play Captures",
        signatureRuleDetail = "Just like Sueca, Sevens are worth 10 points (ranking right below Aces at 11 pts!), and while cards remain in the Stock you never have to follow suit!",
        signatureExample = "You capture 3 Aces (33) + 3 Sevens (30) + 2 Kings (8) = 71 points → crossing 61 wins the Deal!",
        scoringExample = "A=11, 7=10, K=4, J=3, Q=2 (120 total). 61–90 pts = 1 Match pt, 91–119 = 2 pts, 120 sweep = 4 pts!",
        strategyTip = "Don't lead a bare 7 (Bisca) into a fresh trick where your opponent can trivially snipe it with an Ace or low trump—smear your 7s onto tricks your partner already controls!",
        commonMistakes = listOf("Thinking 3s are worth 10 points like Italian Briscola (in Portuguese/Brazilian Bisca, SEVENS are the 10-point Biscas!).", "Forgetting to save a high trump to guard the final Stock draw.")
    ),
    "coinche" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt all 8 cards each to 4 players in 2v2 teams. Pairs auction in increments of 10 (starting at 80) naming a suit, All-Trump, or No-Trump—and rivals may shout 'Coinche!' to double!",
        turnExample = "Your team bids 110 Spades. Opponent shouts 'Coinche!'—you hold J♠ (20), 9♠ (14), A♠ (11), plus K♠+Q♠ Belote (+20) and make 126 points, scoring a gigantic doubled windfall!",
        signatureRuleTitle = "Auction Bidding (80–160, All-Trump, No-Trump) & 'Coinche!' Doubling",
        signatureRuleDetail = "Trump order is J(20)-9(14)-A(11)-10(10)-K(4)-Q(3). Bid exact team points—and remember forced overtrumping applies unless your partner is already winning the trick!",
        signatureExample = "You bid '100 No-Trump': Aces are worth 19 points each (no trumps at all!), turning a 4-Ace hand into a clean victory!",
        scoringExample = "Make your bid to score bid + points (the bid counts ×2 after a Coinche, ×4 after a Surcoinche); fail and the defenders bank 160 + your bid! First to 1,000 wins.",
        strategyTip = "Never bid over 100 without either the Trump Jack+9 pair or multiple side Aces—getting Coinched on a thin bid can swing 500+ points!",
        commonMistakes = listOf("Forgetting to declare Belote/Rebelote (Trump K+Q = +20) which counts toward making your contract!", "Coinching an opponent's 80 or 90 bid without at least 3 sure defensive tricks.")
    ),
    "tysiac-1000" to PresetTutorialBlueprint(
        setupDetail = "24-card pack (9, J, Q, K, 10, A) dealt 7 cards each to 3 players with a 3-card 'Musik' kitty in the center. Bid from 100 up in steps of 5 or 10!",
        turnExample = "You win the bid at 130, pick up the 3-card Musik, gift 1 weak card to each opponent (keeping 8 cards), then declare ♥ Marriage (+100) to lock in your bid!",
        signatureRuleTitle = "Dynamic Marriage Trumps & The 800/900 'Barrel'",
        signatureRuleDetail = "No trump exists until a trick winner leads a King+Queen Marriage (♥100, ♦80, ♣60, ♠40). Once you hit 800 (or 900) points, you're 'on the Barrel'—ONLY winning your own auction can push you to 1,000!",
        signatureExample = "Sitting at 840 on the Barrel, you bid 160 with A-10-K-Q of Hearts: you score 100 Marriage + 72 card points = 172 → 1,000+ Victory!",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2 (120 total) + Marriages. Meet your bid to gain it; fall short and SUBTRACT your entire bid!",
        strategyTip = "Do NOT bid above 120 without at least one confirmed Marriage in hand—the entire deck only holds 120 card points!",
        commonMistakes = listOf("Bidding 130+ without holding a King+Queen Marriage (impossible to make from card points alone!).", "Gifting a valuable Ace or Ten out of the Musik to an opponent.")
    ),
    "teen-do-paanch" to PresetTutorialBlueprint(
        setupDetail = "30-card pack (8–A in all 4 suits plus 7♠ and 7♥) dealt 10 cards each to 3 players! Seat quotas rotate clockwise every Deal: Trump-Caller needs 5 tricks, Second needs 3, Dealer needs 2.",
        turnExample = "You are the 5-trick Caller: look at your first 5 cards (A♠, K♠, Q♠, 10♠, A♥), call Spades as trump, then receive your final 5 cards and push for 6+ tricks!",
        signatureRuleTitle = "Quotas and Debts",
        signatureRuleDetail = "For each trick above your quota you draw a card unseen from the hand of a player who fell short, at the start of the next Deal, and give back any card you like.",
        signatureExample = "You needed 3 tricks and won 5, the dealer needed 2 and won none. In the next Deal you draw two cards from the dealer's hand, one at a time, and give back a low card for each.",
        scoringExample = "Track running +/- above/below your quota across multi-Deal rounds (highest net surplus wins!).",
        strategyTip = "If you have the 2-trick Dealer seat, don't waste Aces fighting early—snatch 2 easy tricks and try to steal a 3rd to pull a card from the 5-trick Caller!",
        commonMistakes = listOf("Forgetting 7♦ and 7♣ are NOT in the deck (only 7♠ and 7♥ are included!).", "Playing passively when you have a +1 surplus—pushing to +2 pulls TWO cards next Deal!")
    ),
    "mendikot" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players in 2 across-the-table partnerships. There are no trumps until somebody cannot follow suit.",
        turnExample = "Opponent leads A♦; your partner is void and trumps in with 4♣—you smear your precious 10♦ ('Mendi'!) safely onto your partner's winning trick!",
        signatureRuleTitle = "Hunt the Four Tens ('Mendis') & Hidden Trump Activation",
        signatureRuleDetail = "Ordinary tricks only break a 2–2 tie in Tens! Capturing 3 Tens wins the Deal (+1), capturing ALL FOUR Tens scores a prized 'Mendikot' (+2), and winning all 13 tricks is a 52-Card Whitewash!",
        signatureExample = "Your team only won 5 of the 13 tricks—but those 5 tricks contained 10♠, 10♥, and 10♦ (3 Tens!), so YOU still win the Deal!",
        scoringExample = "3 Tens = Deal Win (+1), 4 Tens = Mendikot (+2), 2–2 Tens tie = team with 7+ tricks wins (+1)!",
        strategyTip = "Never play a Ten into an unguarded trick—hold your Tens to smear onto tricks your partner is already winning with an Ace or Trump!",
        commonMistakes = listOf("Playing a 10 early on Trick 1 when someone behind you still holds the Ace or King of that suit!", "Chasing empty tricks while letting opponents smuggle away three Tens.")
    ),
    "omi-sri-lanka" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 4 cards first to 4 players in 2v2 teams. The Trump-Caller declares trump off only 4 cards, then everyone gets 4 more cards (8 tricks total).",
        turnExample = "You didn't call trump, yet your team wins 5 of the 8 tricks—upsetting the Trump-Caller scores DOUBLE tokens (2 instead of 1)!",
        signatureRuleTitle = "4-Card Trump Commitment, Double Upset Tokens & 4–4 Carryover",
        signatureRuleDetail = "Naming trump off just 4 cards creates huge upsets: making your own trump scores +1 token, upsetting the rival's trump scores +2 tokens, sweeping 8–0 ('Kapothi') scores +3, and a 4–4 tie adds +1 carryover token to the next Deal!",
        signatureExample = "Deal 1 ends 4–4 (+1 carryover!). In Deal 2, defenders beat the Trump-Caller 5–3—sweeping 2 + 1 carryover = 3 tokens toward 10!",
        scoringExample = "First partnership to collect 10 tokens wins the Match!",
        strategyTip = "Because 32-card hands have only 8 cards per suit, count EVERY trump played—once 6 trumps are gone, your side-suit Aces and Kings walk home!",
        commonMistakes = listOf("Calling trump on a 2-card suit without at least one Ace/King stopper.", "Forgetting that a 4–4 tie doesn't award tokens immediately—it supercharges the NEXT Deal!")
    ),
    "judgement-kachuful" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3–7 players across an ascending/descending pyramid (1 card up to N cards and back down to 1). Trump rotates strictly: Ka(♠) → Chu(♦) → Fu(♣) → Lal(♥)!",
        turnExample = "In a 5-card Diamond-trump Deal, prior players bid 2, 1, and 1 (sum = 4). As Dealer, you are FORBIDDEN from bidding 1—choose 0 or 2!",
        signatureRuleTitle = "Ka-Chu-Fu-Lal Trump Cycle & 'Hook the Dealer' Bid Ban",
        signatureRuleDetail = "Remember the Gujarati acronym Ka-Chu-Fu-Lal (♠-♦-♣-♥) for each round's trump suit! The Dealer's bid can NEVER make total bids equal total tricks—guaranteeing tension every single Deal!",
        signatureExample = "You bid 3 and win EXACTLY 3 tricks → 10 + 3 = 13 pts! Winning 4 tricks (1 over) or 2 tricks (1 under) scores ZERO!",
        scoringExample = "Exact bid = 10 + bid (Zero bid = 10 pts); missing by any margin scores 0. Highest pyramid total wins!",
        strategyTip = "When bids sum OVER total tricks, duck early and let opponents fight; when bids sum UNDER total tricks, dump your dangerous medium Kings/Queens before getting forced to win an unwanted extra trick!",
        commonMistakes = listOf("Forgetting the current round's trump suit in the ♠→♦→♣→♥ cycle.", "Winning a surprise 1st trick when you bid Zero because you kept a dangerous high card in a short suit.")
    ),
    "klawerjas-sa" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 8 cards each to 4 players in 2v2 partnerships. Trump Jack ('Boertjie'=20) and Trump 9 ('Nel'=14) sit atop the trump hierarchy!",
        turnExample = "Hearts are trump! You hold J♥ (Boertjie=20), 9♥ (Nel=14), and 10♠-J♠-Q♠ (a 20-point Roem sequence!)—declare Roem on Trick 1 and cruise past 82 points!",
        signatureRuleTitle = "Boertjie (20), Nel (14), Stuk (20) & 'Nat' Set Penalties",
        signatureRuleDetail = "Trump order is J(20)-9(14)-A(11)-10(10)-K(4)-Q(3)-8-7. Declare 'Roem' melds (3-card run=20, 4-card=50, Stuk Trump K+Q=20) on Trick 1—if callers fall short of half the Deal's total, they go 'Nat'!",
        signatureExample = "Total Deal points = 162 + 20 Roem = 182. Calling team scores only 88 (under 92!) → 'Nat!' Defenders bank all 182 points!",
        scoringExample = "First partnership to 500 (or 1,000) points wins the Cape Club Match!",
        strategyTip = "Always pull opposing trumps early when you hold the Boertjie and Nel so opponents can't ruff your side Aces and Tens!",
        commonMistakes = listOf("Forgetting forced overtrumping when void in the led suit.", "Forgetting to declare your Roem sequence or Stuk before Trick 2 begins!")
    ),
    "belote-algerian" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 5 cards each to 4 players (2v2) + 1 face-up center card. Round 1 bids take the center suit; Round 2 lets anyone name any other suit!",
        turnExample = "You take the face-up J♦ (20 pts!) in Round 1, receive 2 more cards (3 for everyone else), declare Belote/Rebelote (K♦+Q♦ = +20), and sweep all 8 tricks for a 252-point Capot!",
        signatureRuleTitle = "Two-Round Take-or-Choose Auction & 252-Point Capot",
        signatureRuleDetail = "Trump Jack (20) and Nine (14) reign supreme out of 162 base points (including +10 Last Trick). Callers must score strictly more than defenders (82+) or go 'Dedans'—handing all 162 points to defenders!",
        signatureExample = "Your team takes Spades, scores 96 card pts + 20 Belote = 116; defenders score 66 → both teams add their points toward 1,000!",
        scoringExample = "Made contract = each team logs its points; Dedans = defenders take all 162 (+only Belote/Rebelote stays safe!); Capot = 252!",
        strategyTip = "Never take a marginal Round 1 card without either the Jack or Nine of Trumps—going Dedans swings 162 points straight to your rivals!",
        commonMistakes = listOf("Playing Trump King or Queen without calling 'Belote!' and 'Rebelote!' (forfeiting 20 free points!).", "Forgetting you must overtrump an opponent's trump if able.")
    ),
    "thunee" to PresetTutorialBlueprint(
        setupDetail = "24-card pack (9 to Ace) for 4 players in partnerships: four cards each, trumps, then two more.",
        turnExample = "You call 20 and make trumps. The other side now needs only 85 points to win the Deal.",
        signatureRuleTitle = "Thunee",
        signatureRuleDetail = "After the last two cards anyone may say Thunee and promise to win all six tricks. The first card led is trumps. Success is worth 4 balls, failure gives 4 to the others, and 8 if your own partner took the trick.",
        signatureExample = "You hold the Jack, 9, Ace and 10 of Clubs and two more Jacks: say Thunee and lead the Jack of Clubs.",
        scoringExample = "The others count 98 points and a Jodhi in trumps for 40: 138 is more than 105, so they win the ball.",
        strategyTip = "King and Queen of one suit are a Jodhi: 20, or 40 in trumps. Win the first or the third trick to be allowed to call it.",
        commonMistakes = listOf("Calling high for trumps and handing the others a cheap 105.", "Trumping your partner's trick during their Thunee.")
    ),
    "konkian-ghana-spar" to PresetTutorialBlueprint(
        setupDetail = "35 cards from 6 up, without the Ace of Spades. Five each for 2 to 6 players.",
        turnExample = "Two tricks are left and you lead. Your Ace of Clubs wins now, and the 6 of Hearts you keep may win the last trick for 3 points.",
        signatureRuleTitle = "Dry Cards",
        signatureRuleDetail = "Between tricks the player on lead may show a 6 or 7 and promise to win the last trick with it. If that happens its value doubles.",
        signatureExample = "You show the 6 of Diamonds and win the last trick with it: 3 doubled makes 6 points.",
        scoringExample = "You win the last two tricks with a 7 and a 6: 2 + 3 = 5 points.",
        strategyTip = "High cards are only there to win the lead. Keep the suit in which nobody can follow any more for the end.",
        commonMistakes = listOf("Wasting Aces on the first tricks.", "Showing a dry card before the higher cards of its suit are gone.")
    ),
    "estimation-egypt" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 solo players across 18 Deals. Players bid for Trump (minimum 4 tricks, or Sans/No-Trump), then everyone predicts their exact trick count!",
        turnExample = "Seat 1 wins Trump at 5 Spades; Seat 2 bids 4, Seat 3 bids 3 (total = 12). Seat 4 CANNOT bid 1 (total can't equal 13!)—Seat 4 calls 2 instead, which makes this an Over round with 14 tricks called!",
        signatureRuleTitle = "Non-13 Total Bid Rule & High-Stakes 'Dash' (0-Trick) Calls",
        signatureRuleDetail = "Total bids can NEVER equal 13, creating thrilling Over (14+) or Under (≤12) rounds! Declaring 'Dash' (0 tricks) before the auction scores +23 to +33 if clean, or -23 to -33 if you accidentally win even 1 trick!",
        signatureExample = "You bid 4 and win exactly 4 tricks → 10 + 4 = +14 pts! Winning 5 tricks (1 over) costs 1 pt, and 10 more if you named trump!",
        scoringExample = "Exact bid = 10 + bid (+10 solo-winner bonus if you're the ONLY player to make your bid!); highest total after 18 Deals wins!",
        strategyTip = "Watch whether the round is Over (14+ total bids) or Under (≤12 total bids)—in Under rounds, dump your middle Jacks/Queens early before getting forced to eat extra late tricks!",
        commonMistakes = listOf("Forgetting the last bidder is prohibited from making bids add up to 13.", "Winning a careless 1st trick after declaring Dash!")
    ),
    "kout-bo-6" to PresetTutorialBlueprint(
        setupDetail = "54-card pack with both Jokers dealt 9 cards each to 6 players. Teammates sit alternately.",
        turnExample = "You hold the red Joker, the Ace and three more Hearts. Bid seven and name Hearts.",
        signatureRuleTitle = "The Jokers",
        signatureRuleDetail = "The red Joker is the highest card, then the Ace of trumps, then the black Joker. A Joker may not be led until the four top trumps are gone, except in a bid of nine, or the red one in a bid of eight.",
        signatureExample = "You hold back the black Joker until the Ace of trumps has fallen. After that only the red one can beat it.",
        scoringExample = "You bid 7 and your team takes 6 tricks: the rivals score 14.",
        strategyTip = "Bid one more than you can win alone: two partners usually bring at least two tricks.",
        commonMistakes = listOf("Being left with a Joker you cannot lead.", "Passing last with an empty table: then you have to take five.")
    ),
    "shelem-persian" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 12 cards each to 4 players (2v2 teams) with 4 cards placed face-down as the Center Kitty. Bid in increments of 5 starting at 100 (up to 165)!",
        turnExample = "You win the bid at 125, pick up the 4-card Kitty (finding A♠ and 10♥!), bury 4 zero-point junk cards, and lead A♥ to declare Hearts as Trump!",
        signatureRuleTitle = "165-Point Deck (Tricks=5, A/10=10, 5=5) & 330-Point Shelems",
        signatureRuleDetail = "Points add up to 165: 12 tricks × 5 pts (60) + 4 Aces × 10 (40) + 4 Tens × 10 (40) + 4 Fives × 5 (20) + 5 for the buried Kitty = 165! Sweeping all 165 points scores a 330-point 'Shelem'!",
        signatureExample = "Your team bid 120 and captures 135 points → +135 toward 1,165! Falling short at 115 costs -120!",
        scoringExample = "First partnership to 1,165 points wins (falling short subtracts your bid, and twice the bid if the defenders take more points than you).",
        strategyTip = "The cards you bury count for your side, so a bare Ten or Five is safe there. Use the other discards to empty a side suit so that you can trump it.",
        commonMistakes = listOf("Forgetting Fives are worth 5 points each (treating 5s like junk cards!).", "Forgetting that your opening lead on Trick 1 automatically declares the Trump suit!")
    ),
    "batak-turkish" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players. When everybody passes, the first player has to play four.",
        turnExample = "The Jack of Hearts is winning and you hold the Queen and the 4: you have to play the Queen.",
        signatureRuleTitle = "Sinking",
        signatureRuleDetail = "Batak means sunk. The bidder who falls short loses the whole bid, and a defender without a trick loses just as much. A high bid is therefore dangerous for everybody.",
        signatureExample = "You bid 8 and win 7 tricks: -8. A defender who won nothing loses 8 as well.",
        scoringExample = "You bid 7 and win 9: only the 7 count.",
        strategyTip = "As a defender take your first trick early. After that you can play for more.",
        commonMistakes = listOf("Playing low on purpose when you hold a higher card: it is not allowed.", "Bidding for the points of extra tricks, which do not count.")
    ),
    "leekha-levant" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players; pass 3 unwanted cards to your right before Trick 1. No trumps—and 36 penalty points lurk in every Deal!",
        turnExample = "Seat 1 leads A♣; you are void in Clubs and hold Q♠ (Leekha=+13) and 10♦ (Caro=+10). By Leekha's Must-Dump law, you MUST immediately drop Q♠ or 10♦ onto Seat 1's trick!",
        signatureRuleTitle = "Two Giant Landmines (Q♠ = 13, 10♦ = 10) & Mandatory Dumping",
        signatureRuleDetail = "Every Heart = +1, 10♦ ('Caro') = +10, and Q♠ ('Leekha') = +13 (36 total!). Whenever you cannot follow suit and hold Q♠ or 10♦, you are FORCED to dump one immediately!",
        signatureExample = "You dodge Q♠ and 10♦ all Deal and only eat 2 Hearts (+2 pts), while Seat 3 absorbs Q♠ + 10♦ + 5 Hearts (+28 pts!)—pushing Seat 3 over 101!",
        scoringExample = "Lowest cumulative score wins; the instant any player reaches 101 penalty points, the Match ends!",
        strategyTip = "Keep low Spade guards (under Q♠) AND low Diamond guards (under 10♦) during the 3-card pass—holding a bare J♦/K♦/A♦ is a magnet for the +10 Caro!",
        commonMistakes = listOf("Forgetting about the 10♦ ('Caro' = +10!) because you're only watching out for Q♠ like in American Hearts!", "Passing away all your low Diamonds and getting trapped holding A♦-K♦.")
    ),
    "cacho-brisca-puerto-rico" to PresetTutorialBlueprint(
        setupDetail = "40-card Spanish pack (A–7, Sota=10, Caballo=11, Rey=12) dealt 3 cards each to 2–4 players, flipping 1 trump card ('La Vida') face-up beneath the Stock.",
        turnExample = "La Vida beneath the Stock is the Ace of Cups (11 pts!). You draw the 7 of Cups—swap your 7 directly for the Ace of Cups and bank 11 guaranteed points!",
        signatureRuleTitle = "3-Card Free Play, 'La Vida' Swaps & Caribbean Partner Signals",
        signatureRuleDetail = "No need to follow suit—play any of your 3 cards and draw back to 3 after every trick! Swap the 7 of Trumps for a high 'La Vida' card (A/3/K/Knight/Sota), or the 2 of Trumps for a low 'La Vida'!",
        signatureExample = "Your partner wins Trick 5 with a low trump; you smear the 3 of Coins (+10 pts!) safely onto their trick to surge past 61 points!",
        scoringExample = "A=11, 3=10, K=4, Knight=3, Sota=2 (120 total); capture 61+ points to win the Deal (60–60 ties carry over!).",
        strategyTip = "Don't burn a high trump on a 0-point trick—save your trumps to snipe opposing Aces (11) and Threes (10)!",
        commonMistakes = listOf("Forgetting the 3 ranks #2 right behind the Ace (worth 10 full points!).", "Forgetting to swap your 7 of Trumps for a high 'La Vida' before the Stock empties.")
    ),
    "tute-cabrero" to PresetTutorialBlueprint(
        setupDetail = "40-card Spanish pack dealt completely to 3–5 solo players, flipping the last card face-up to set Trump.",
        turnExample = "Halfway through the Deal, Seat 1 has already racked up 75 points—you instantly pivot to dumping your remaining Aces onto Seat 1 so YOU finish with the single LOWEST score (12 pts) and escape!",
        signatureRuleTitle = "Survive ONLY at the Very Top or Very Bottom — Middle Loses!",
        signatureRuleDetail = "Play strict Tute (must beat the led card, or trump when void) plus 20/40 Cantes (King+Knight). At Deal end, ONLY the highest score and lowest score survive—every middle player takes a penalty point!",
        signatureExample = "Scores finish: Seat 1 = 78 (Top: safe!), Seat 2 = 28 (Middle: -1 strike!), Seat 3 = 18 (Middle: -1 strike!), Seat 4 = 6 (Bottom: safe!)!",
        scoringExample = "If anyone wins 0 tricks, ONLY 0-trick players win; otherwise highest & lowest survive while middle seats take strikes!",
        strategyTip = "Commit early to EITHER going all-out high (declaring 40/20 Cantes!) OR going ultra-low—drifting in the middle with 30–40 points is fatal!",
        commonMistakes = listOf("Declaring a 20-point Cante when you can't reach 1st place—pushing yourself right into the losing middle!", "Failing to pivot low after losing two early Aces.")
    ),
    "booray-bourre" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players. Everyone antes into the Play-Chips pot, receives 5 cards, and the dealer's 5th card flips face-up to set Trump!",
        turnExample = "Hearts are trump. You hold K♥ + A♠ + 3 junk cards—you Stay in, discard the 3 junk cards, draw 3 fresh cards from the Stock, and lead your highest trump!",
        signatureRuleTitle = "Fold-or-Draw Tension, Mandatory Heading & Getting 'Boorayed!'",
        signatureRuleDetail = "Before Trick 1, weak hands may Fold (losing only the ante). Active players draw replacements, MUST beat the highest card played when following suit, and MUST trump when void! Whoever is certain of three tricks must lead their highest trump.",
        signatureExample = "Seat 3 stays in with 2 trumps, loses all 5 tricks, and gets 'BOORAYED!'—forced to match the entire 40-chip pot into the next Deal!",
        scoringExample = "Most tricks wins the Play-Chips pot; every active player who takes 0 tricks matches the whole pot for the next Deal!",
        strategyTip = "Fold weak hands with zero high trumps early—saving yourself from getting Boorayed into a giant pot is the #1 winning habit in Booray!",
        commonMistakes = listOf("Staying in on a marginal 1-trump hand when the pot is already huge.", "Forgetting you MUST beat the highest card already played in the trick whenever you legally can!")
    ),
    "forty-five" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each (3 then 2, or 2 then 3) to 2–6 players (classic 2v2 partnerships), turning 1 card face-up for Trump.",
        turnExample = "Diamonds are trump, and the 9♦ is turned up. You hold the Ace of Diamonds—before Trick 1 you 'Rob' the 9♦ into your hand and bury a junk Club!",
        signatureRuleTitle = "5-J-A♥ Trump Ladder, Inverted Black Pips & Robbing the Trump",
        signatureRuleDetail = "Top trumps are ALWAYS: 5 of Trumps > Jack of Trumps > Ace of Hearts > Ace of Trumps! In non-trump suits, red pip cards rank HIGH (10→2) while black pip cards rank LOW (2→10)—and 5/J/A♥ may legally renege when a lower trump is led!",
        signatureExample = "Seat 1 leads Q♦ (trump); you hold 5♦ and 4♣—you legally renege 4♣ to save your mighty 5♦ for Trick 4!",
        scoringExample = "Win 3–4 tricks = +5 pts, sweep all 5 tricks = +10 pts (first team to 45 wins the Match!).",
        strategyTip = "Enable the Trump & Rank Learner Overlay while you internalize the inverted black-pip order (in Clubs & Spades, the 2 beats the 10!).",
        commonMistakes = listOf("Playing a 10♠ thinking it beats 4♠ (in black suits, LOWER pip cards beat higher pip cards: 2 beats 10!).", "Forgetting the Ace of Hearts is ALWAYS the 3rd-highest trump even when Spades or Clubs are trump!")
    ),
    "spoil-five" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 solo players after everyone antes into the pot; turn 1 card face-up to set Trump.",
        turnExample = "You win Tricks 1, 2, and 3 with 5♠, J♠, and A♥! You can bank the pot right now—OR shout 'JINK!' to gamble on taking Tricks 4 & 5 for a bonus chip from every rival!",
        signatureRuleTitle = "3 Tricks Wins, 'Jink!' Sweeps All 5 — Or 'Spoil' the Pot!",
        signatureRuleDetail = "Uses the classic Irish 5 > J > A♥ > A of Trump ladder (with Robbing the Trump and reneging allowed for the top 3 trumps!). If nobody reaches 3 tricks (e.g., 2-2-1 or 2-1-1-1), the hand is SPOILED and the pot rolls over!",
        signatureExample = "Seat 1 takes 2 tricks, Seat 2 takes 2 tricks, and you snipe Trick 5 to SPOIL the Deal—rolling a juicy pot into the next hand!",
        scoringExample = "First to 3 tricks claims the pot (or risks Jink for pot + 1 chip per rival); a Spoiled Deal rolls the entire pot over!",
        strategyTip = "Once you cannot win 3 tricks yourself, team up mentally with the rest of the table to stop the 2-trick leader and Spoil the pot!",
        commonMistakes = listOf("Calling Jink after winning 3 tricks without two ironclad final winners (failing Jink forfeits your whole pot!).", "Forgetting black pip cards rank 2-high down to 10-low.")
    ),
    "cinch-double-pedro" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 4 players (2v2 partnerships). Deal 9 cards each (three 3-card packets) before a single-round auction up to 14 points!",
        turnExample = "You bid 8 and name Spades trump! Everyone discards ALL non-trumps and draws back up to 6 cards—you hold A♠, K♠, 5♠ (Right Pedro), and 5♣ (Left Pedro)!",
        signatureRuleTitle = "Right & Left Pedros (5 pts Each!) & Discard-to-6 Trump Showdowns",
        signatureRuleDetail = "14 points are in play every Deal: High (1), Low (1), Jack (1), 10 of Trumps (1), Right Pedro = 5 of Trumps (5 pts!), and Left Pedro = 5 of the SAME COLOR (5 pts!). Trumps rank A-K-Q-J-10-9-8-7-6-Right5-Left5-4-3-2!",
        signatureExample = "Your partner leads 5♣ (Left Pedro!)—you 'Cinch' the trick with Q♠ so opponents can't steal those 5 massive points!",
        scoringExample = "If bidders make their bid, the higher-scoring side nets the difference toward 51; if set, defenders score 14 + the shortfall!",
        strategyTip = "Never lead a bare Pedro blindly—wait until your partner can 'cinch' it with a high trump or higher trumps have been drawn out!",
        commonMistakes = listOf("Forgetting the off-color 5 (Left Pedro) IS a trump ranking directly below the 5 of Trumps!", "Bidding 10+ without high trump protection to capture or guard both 5-point Pedros.")
    ),
    "california-jack" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 players. Deal 6 cards each, then flip the ENTIRE remaining 40-card Stock FACE UP in the center—the top card's suit is Trump!",
        turnExample = "The visible top card of the face-up Stock is the Ace of Trumps (worth High = 1 pt!). You smash Trick 3 with a high card to WIN the trick and claim that visible Ace straight into your hand!",
        signatureRuleTitle = "Face-Up Stock Control — Win for Treasures, Duck for Junk!",
        signatureRuleDetail = "After every trick, the trick WINNER must draw the visible top card of the Stock, and the LOSER draws the hidden card underneath! So half the strategy is intentionally LOSING a trick when a weak card sits on top!",
        signatureExample = "A worthless 3♣ sits on top of the face-up Stock—you duck with your 4♦ so your rival is stuck drawing 3♣ while you draw the surprise card beneath!",
        scoringExample = "1 pt each for High (A trump), Low (2 trump), Jack of trump, and Game (10=10, A=4, K=3, Q=2, J=1); first to 10 points wins!",
        strategyTip = "Always glance at the visible Stock card BEFORE deciding whether to win or duck the current trick—fighting hard for a 10 or Trump Jack wins matches!",
        commonMistakes = listOf("Automatically winning every trick and handing your rival better cards while you draw low off-suit junk!", "Forgetting that 10s count a huge 10 card-points toward the 'Game' point.")
    ),
    "shasta-sam" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2 players. Deal 6 cards each, turn 1 card face-up for Trump, and keep the remaining Stock FACE DOWN.",
        turnExample = "Spades are trump; you lead K♥ to win Trick 4 (capturing your rival's 10♥ for 13 Game points!) and draw first from the face-down Stock.",
        signatureRuleTitle = "Blind-Stock 2-Player All Fours — High, Low, Jack & Game to 10!",
        signatureRuleDetail = "Unlike California Jack's open Stock, Shasta Sam keeps the replenishment Stock face down so you never know what you'll draw—making card counting and saving trumps for the final 6-card endgame essential!",
        signatureExample = "You capture A♠ (High), 2♠ (Low), and win the Game count (48 vs 32) = +3 points in one Deal toward 10!",
        scoringExample = "High (1), Low (1), Jack of Trump (1), Game (1: 10=10, A=4, K=3, Q=2, J=1); ties to 10 resolve strictly High → Low → Jack → Game!",
        strategyTip = "Track whether the 2 of Trumps (Low) and Jack of Trumps have appeared yet—protecting your Jack of Trumps with a higher trump is worth an entire Game point!",
        commonMistakes = listOf("Leading an unprotected Jack of Trumps straight into your opponent's Ace or King!", "Forgetting ties at 10 points award victory in High → Low → Jack → Game order.")
    ),
    "pepper-bid-euchre" to PresetTutorialBlueprint(
        setupDetail = "24-card Stripped Euchre pack (9–A) dealt completely (6 cards each!) to 4 players (2v2 partnerships) with zero kitty.",
        turnExample = "You hold Right Bower (J♥), Left Bower (J♦), A♥, K♥, and A♠—you bid 'Little Pepper' (all 6 tricks!) and name Hearts trump!",
        signatureRuleTitle = "6-Card Full-Deck Bidding, No-Trump & Little/Big Pepper Calls!",
        signatureRuleDetail = "Bid 1–5 tricks, 'Little Pepper' (6 tricks), or double-stakes 'Big Pepper' (6 tricks)! High bidder names any Trump suit (with Right & Left Bowers) OR No-Trump (Aces high, zero Bowers)!",
        signatureExample = "Your team bids 4 and takes 5 tricks: 4 points for you and 1 for the other side. In the next Deal they bid 5 and take only 4 tricks: they lose 5 points!",
        scoringExample = "A made bid scores the bid itself, however many tricks you take beyond it: Little Pepper is worth 7 and Big Pepper 14. Miss it and you lose the same! First to 42 wins!",
        strategyTip = "With all 24 cards dealt, count EVERY single trump (7 trumps total: Right Bower, Left Bower, A, K, Q, 10, 9)—and remember No-Trump removes Bowers completely!",
        commonMistakes = listOf("Forgetting the Left Bower (same-color Jack) belongs to the TRUMP suit, not its printed suit!", "Bidding Little Pepper with an unprotected side loser when rivals can lead your weak suit.")
    ),
    "spades-with-jokers" to PresetTutorialBlueprint(
        setupDetail = "54-card pack with 2♣ and 2♥ REMOVED (leaving 52 cards: 13 each to 4 players in 2v2 teams). Top trumps: Big Joker > Little Joker > 2♦ > 2♠ > A♠!",
        turnExample = "Seat 1 leads A♠ thinking it's unbeatable—you smile and crush it with the 2 of Diamonds (3rd-highest trump in the deck!) to lock in your team's bid!",
        signatureRuleTitle = "Joker-Joker-Deuce-Deuce — The 4 Supreme Trumps Above A♠!",
        signatureRuleDetail = "The four kings of the deck are Big Joker (#1), Little Joker (#2), 2♦ (#3), and 2♠ (#4)—all counting as Spades! Follow suit strictly, break Spades before leading them, and watch out for 10-bag (-100) penalties!",
        signatureExample = "Your team bids 7 books (holding Big Joker + 2♦ + A♠), takes 7 cleanly (+70 pts, 0 bags!) while setting opponents on their 7-bid (-70 pts)!",
        scoringExample = "10 pts per bid book + 1 per overtrick bag (-100 at 10 bags); Nil = +100/-100; first team to 500 wins!",
        strategyTip = "Remember 2♦ is a SPADE in this variant—if you're void in Diamonds and Diamonds are led, don't accidentally forget 2♦ is actually a trump, not a Diamond!",
        commonMistakes = listOf("Treating 2♦ as a low Diamond instead of the 3rd-highest Spade trump!", "Forgetting that Big Joker > Little Joker > 2♦ > 2♠ ALL beat the Ace of Spades!")
    ),
    "peep-nap" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 players PLUS 1 face-down Widow card in the center. Everyone antes into the Pool!",
        turnExample = "You hold A♥, K♥, J♥, 10♥, and 4♣. You drop 1 chip into the Pool to secretly PEEP at the Widow—it's Q♥! You instantly bid NAP (all 5 tricks!), claim Q♥, discard 4♣, and sweep the entire Pool!",
        signatureRuleTitle = "Pay 1 Chip to 'Peep' the Widow & Sweep the Napoleon Pool!",
        signatureRuleDetail = "Before bidding or passing, any player may pay 1 chip into the Pool to privately peek at the face-down Widow. The winning bidder takes the Widow into their hand, discards 1 card, and leads their chosen Trump on Trick 1!",
        signatureExample = "Three players pay 1 chip each to peep—you outbid them at 4 tricks, grab the Ace in the Widow, and collect from every opponent!",
        scoringExample = "Making bid collects from all rivals (no extra credit for overtricks); winning a 5-trick Nap sweeps the Pool (failing Nap doubles the Pool!).",
        strategyTip = "Only pay to peep when your 5-card hand is ONE card away from a strong 4-trick or Nap bid—wasting peep chips on weak hands bleeds your stack!",
        commonMistakes = listOf("Forgetting the winning bidder MUST lead Trump on Trick 1 to declare the trump suit!", "Peeping with a hopeless hand just out of curiosity.")
    ),
    "sir-garnet" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 5 cards each to 2–6 players PLUS one extra 5-card face-down dummy hand ('Sir Garnet') beside the dealer!",
        turnExample = "You hold A♠, K♠, A♥, 6♦, 3♣. On your turn you claim 'Sir Garnet!', combine all 10 cards, keep your best 5 (A♠-K♠-Q♠-J♠-A♥), discard the other 5, and lead Trump for a 5-trick Nap sweep!",
        signatureRuleTitle = "Pick Up the 5-Card 'Sir Garnet' Hand — Forced Nap at Double Stakes!",
        signatureRuleDetail = "Instead of making a normal 2–4 bid, any player may pick up the 5-card Sir Garnet hand, choose their best 5 cards out of 10, and commit to winning ALL 5 TRICKS (Nap)! Succeed for a massive payout—fail and pay DOUBLE to every player!",
        signatureExample = "Your 10-card combo yields 4 top Spades + an Ace of Clubs; you draw trumps immediately and collect Nap from every opponent!",
        scoringExample = "Normal Nap pays big from every rival; failing a Sir Garnet Nap costs DOUBLE the normal penalty to every player!",
        strategyTip = "Only claim Sir Garnet when your initial 5 cards already contain at least 2–3 strong winners in one suit—picking it up with 5 random rags is a dangerous double-penalty gamble!",
        commonMistakes = listOf("Claiming Sir Garnet hoping to bid 3 or 4 (taking the extra hand ALWAYS forces a 5-trick Nap bid!).", "Forgetting to lead a Trump card on Trick 1.")
    ),
    "linger-longer" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 3–8 players (two packs for 7 or 8). Deal as many cards to each player as there are seats (e.g., 5 players = 5 cards each), flashing the dealer's last card face-up to set Trump!",
        turnExample = "You win Trick 2 with the King of Trumps—immediately draw 1 fresh card from the Stock so your hand stays at 5 cards while everyone else shrinks to 4!",
        signatureRuleTitle = "Reverse Shedding — Win Tricks to Stay Alive, Empty Hand = Eliminated!",
        signatureRuleDetail = "Unlike shedding games, running out of cards KNOCKS YOU OUT! Every trick winner draws 1 replenishment card from the Stock; the moment any player's hand hits 0 cards, they drop out until only 1 survivor remains!",
        signatureExample = "By Trick 9, three opponents have run out of cards and dropped out—you win Trick 10 with A♥ and linger as the last player holding cards!",
        scoringExample = "You are the last with cards and hold three of them: 3 points.",
        strategyTip = "Win tricks early while the Stock still has plenty of cards—building a 2-card cushion over rivals lets you cruise through the endgame!",
        commonMistakes = listOf("Trying to get rid of your cards out of habit: here an empty hand means you are out.", "Spending trumps while everybody still has plenty of cards.")
    ),
    "rolling-stone" to PresetTutorialBlueprint(
        setupDetail = "Stripped pack scaled to player count (32 cards 7–A for 4 players, 40 cards 5–A for 5, 48 cards 3–A for 6); deal 8 cards each with NO trumps!",
        turnExample = "You lead the 9♦ knowing Seat 3 is out of Diamonds—Seat 3 cannot follow suit and MUST pick up all cards played so far straight into their hand!",
        signatureRuleTitle = "Void Suit = Pick Up the Entire Trick ('Enflé')!",
        signatureRuleDetail = "There are NO trumps! If everyone follows suit, the trick is discarded to the waste pile and the highest card leads next. The moment ANY player cannot follow suit, play halts—that player absorbs every played card into their hand and leads next!",
        signatureExample = "Seat 2 is down to 1 card; you lead Clubs (a suit Seat 2 ran out of!)—Seat 2 scoops up 3 cards and you shed your final card on the very next trick to win!",
        scoringExample = "First player to empty their hand wins the Deal immediately!",
        strategyTip = "Remember which suits opponents already ran dry on—leading an opponent's void suit keeps them picking up cards while you stay in control!",
        commonMistakes = listOf("Winning a trick with a high card when you're about to strand yourself leading a suit everyone still holds!", "Forgetting which suits your neighbors were forced to pick up earlier in the Deal.")
    ),
    "knockout-whist" to PresetTutorialBlueprint(
        setupDetail = "52-card pack for 2–7 players. Round 1 deals 7 cards each (flipping the next card for Trump); each subsequent Deal shrinks by 1 card (7 → 6 → 5 → 4 → 3 → 2 → 1)!",
        turnExample = "You win 3 tricks in the 6-card Deal—most of anyone! You advance to the 5-card Deal AND choose Hearts as the new Trump suit while Seat 4 (0 tricks!) uses their 'Dog's Life'!",
        signatureRuleTitle = "Win at Least 1 Trick or Drop Out — Plus 1 Heroic 'Dog's Life' Save!",
        signatureRuleDetail = "Standard Whist trick-taking (follow suit; trump beats plain suits). Anyone who fails to win a single trick is eliminated—except on their FIRST shutout they earn a 1-card 'Dog's Life' bonus round to win 1 trick and rejoin the Match!",
        signatureExample = "Down on your Dog's Life with only 1 card (K♠), you wait until Spades are led on Trick 3 of the 5-card Deal, slam K♠ to steal the trick, and roar right back into the 4-card round!",
        scoringExample = "Last survivor standing (or winner of the final 1-card Deal) wins the Match!",
        strategyTip = "If you're safe with 1 trick already locked up, don't burn high winners needlessly unless you're fighting for most tricks to name next round's Trump!",
        commonMistakes = listOf("Forgetting to declare your Dog's Life card on a trick you can actually win (wait for the right suit or trump lead!).", "Forgetting that whoever wins the MOST tricks in a Deal chooses Trump for the next Deal!")
    ),
    "toepen" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) dealt 4 cards each to 3–8 players—NO trumps! Remember the inverted rank ladder: 10 > 9 > 8 > 7 > A > K > Q > J!",
        turnExample = "You hold 10♠, 9♠, K♣, J♦! You knock ('Toep!') on Trick 2 to raise the stakes from 1 to 2—Seat 3 folds immediately for 1 penalty point, while Seat 2 stays in and loses to your 10♠ on Trick 4!",
        signatureRuleTitle = "Inverted Ranks (10 High, J Low!), Only Trick 4 Counts & Bold Knocking!",
        signatureRuleDetail = "Follow suit if able (NO trumps!). Tricks 1–3 ONLY decide who leads next—ONLY winning Trick 4 wins the Deal! At any point before Trick 4 finishes, you may Knock ('Toep!') to add +1 to the stakes; anyone unwilling to pay folds immediately!",
        signatureExample = "Holding only J♣ on Trick 4, you Knock on Trick 3 anyway—bluffing the table into folding because they think you're sitting on the invincible 10♣!",
        scoringExample = "Losers take penalty points equal to the final stake (1 base + 1 per Knock). The Match ends as soon as somebody reaches 15 points, and the lowest total wins!",
        strategyTip = "Track which 10s have already dropped—leading a suit whose 10 is gone on Trick 4 turns your humble 9 into an unbeatable monster!",
        commonMistakes = listOf("Playing an Ace thinking it's the highest card (in Toepen, 10 > 9 > 8 > 7 ALL beat Ace, King, Queen, and Jack!).", "Knocking twice in a row (you cannot re-knock until another player knocks back!).")
    ),
    "buck-euchre" to PresetTutorialBlueprint(
        setupDetail = "24-card pack (9 to Ace) dealt 5 cards each to 3 or 4 players. The next card is turned up.",
        turnExample = "Hearts were made trumps and you hold the Jack of Diamonds, which is the second-highest trump: stay in, that trick is yours.",
        signatureRuleTitle = "Dirty Clubs",
        signatureRuleDetail = "When the turned card is a Club, Clubs are trumps at once, there is no maker and nobody may drop out. Hopeless hands have to be played and usually cost 5 points.",
        signatureExample = "A Club is turned up and you hold three red 9s and 10s. You cannot leave: only a lucky trick saves you from the 5.",
        scoringExample = "You made trumps and won four tricks: 4 points. With two you would lose 5.",
        strategyTip = "As a defender one sure trick is enough. Drop out when you have none.",
        commonMistakes = listOf("Staying in with a lone King that the Ace can take.", "Forgetting that nobody is your partner.")
    ),
    "calypso" to PresetTutorialBlueprint(
        setupDetail = "Four 52-card decks shuffled together (208 cards!) for 4 players in 2v2 partnerships. Deal 13 cards each (4 Deals per Match); EVERY player has their OWN permanent personal trump suit!",
        turnExample = "Your personal trump is Spades and your partner's is Hearts. You ruff a Diamond lead with 9♠—capturing K♠ and 7♠ from the trick directly into your personal A–K Spades Calypso stack!",
        signatureRuleTitle = "Personal Trump Suits, First-Card-Wins Ties & 13-Card Calypsos!",
        signatureRuleDetail = "Follow suit if able; if void, play your PERSONAL trump! When two players ruff with different personal trumps, the HIGHEST trump wins; equal trumps and identical cards go to the FIRST one played! Every won card in YOUR trump suit builds toward a complete A–K 'Calypso'!",
        signatureExample = "On Deal 3 you complete your 2nd full A–K Spades Calypso (+750 pts!) while feeding 4 Hearts to your partner's Calypso!",
        scoringExample = "1st Calypso = +500, 2nd = +750, 3rd and 4th = +1,000 each, +20 per card in an unfinished Calypso, +10 for every other card you win!",
        strategyTip = "Slough your PARTNER'S trump suit onto tricks your partner is already winning—feeding them missing ranks speeds up their +500/+750 Calypso!",
        commonMistakes = listOf("Playing an identical copy of a card already on the trick expecting to beat it (in 4-deck Calypso, the FIRST identical card played ALWAYS wins!).", "Expecting your personal trump to win every trick: another seat's HIGHER personal trump beats it, and so does an equal one that was played first!")
    ),
    "cucumber-agurk" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 7 cards each to 2–7 players—SUITS DO NOT MATTER! Rank order is 2 (lowest) up to Ace (highest, worth 14 penalty points!).",
        turnExample = "Seat 1 leads Q♦. You hold K♣, 8♥, and 3♠. You play K♣ to beat the Queen (clearing a scary high card early!)—Seat 3 cannot beat King and dumps their lowest card (4♠)!",
        signatureRuleTitle = "Beat or Tie the High Card—or Dump Your Lowest—and NEVER Win Trick 7!",
        signatureRuleDetail = "Follow one golden rule on Tricks 1–7: either play a card EQUAL TO OR HIGHER than the highest card currently on the table, OR dump the SINGLE LOWEST card in your hand! Only Trick 7 scores: whoever wins Trick 7 eats that card's rank in penalty points!",
        signatureExample = "You kept a 3 for the last trick. The player with the Jack wins it, takes 11 points and has 22: a cucumber, and back to the highest score still in play.",
        scoringExample = "The last trick is won with a King: 13 points. Another player who also played a King takes 13 off.",
        strategyTip = "Burn your dangerous Queens, Kings, and Aces on Tricks 1–4 while everyone still has plenty of cards—getting stuck with an Ace on Trick 7 is catastrophic!",
        commonMistakes = listOf("Trying to discard a mid-ranked card like a 9 when you can't beat a King (if you can't tie or beat the high card, you MUST play your absolute LOWEST card!).", "Forgetting that TIED highest cards go to the LAST player who matched the high rank!")
    ),
    "reverse-hearts" to PresetTutorialBlueprint(
        setupDetail = "52-card pack dealt 13 cards each to 4 players (trimming low 2s for 3/5/6 players). Pass 3 cards before Trick 1—only now you're passing AWAY junk and keeping high winners!",
        turnExample = "You capture the Queen of Spades for 13 points and six Hearts for 6 more: 19 points in one Deal.",
        signatureRuleTitle = "Positive Hearts (+1), Positive Queen of Spades (+13) & Omnibus 10♦/J♦!",
        signatureRuleDetail = "Every Heart you capture is worth 1 point, the Queen of Spades 13 and the Jack of Diamonds 10. If you are the only player who takes no points at all, that is the Reverse Moon and worth 26.",
        signatureExample = "You are dealt nothing but low cards. Lose every trick, let the others share the points, and the Reverse Moon gives you 26.",
        scoringExample = "Hearts = +1 each, Q♠ = +13, optional Omnibus J♦/10♦ = +10; highest score to 100 wins!",
        strategyTip = "Decide early: either fight for the Queen of Spades or stay out of every scoring trick.",
        commonMistakes = listOf("Passing away high Spades and Hearts out of habit: here they are your best cards.", "Taking a single Heart by accident while going for the Reverse Moon.")
    ),
    "polish-bezique" to PresetTutorialBlueprint(
        setupDetail = "64-card double Skat pack (two 7–A decks) dealt 8 cards each to 2 players; flip the 17th card face-up beneath the Stock to establish Trump!",
        turnExample = "J♦ already lies in your trick pile. You win Trick 3 with A♠—capturing your opponent's Q♠!—and declare Bézique (+40 pts!) right from your captured tricks!",
        signatureRuleTitle = "Capture FIRST, Meld SECOND—Only Won Trick Cards Can Meld!",
        signatureRuleDetail = "Unlike standard Bézique where you meld cards straight from your hand, in Polish Bézique you may ONLY declare Marriages (20/40), Sequences (250), Four-of-a-Kind (40–100), and Bézique (40/500) using cards you have WON IN TRICKS! Draw 1 card after each trick until the Stock empties, then strict follow-suit kicks in!",
        signatureExample = "By winning both Queens of Spades and both Jacks of Diamonds in tricks, you declare Double Bézique (+500 points!) and cruise past 1,500!",
        scoringExample = "Royal Marriage = 40, Common Marriage = 20, Trump Sequence (A-10-K-Q-J) = 250, Bézique = 40, Double Bézique = 500, Four Aces = 100; Brisques (Aces/10s) = 10 pts each!",
        strategyTip = "Fight aggressively for tricks containing Q♠, J♦, or trump face cards—leaving them in your hand does ZERO good until you actually capture them into your trick pile!",
        commonMistakes = listOf("Trying to declare a Marriage or Bézique directly from your hand (in Polish Bézique, you MUST win those cards in tricks first!).", "Forgetting that once the Stock runs empty, you MUST follow suit and beat the led card whenever possible!")
    ),
    "rubicon-bezique" to PresetTutorialBlueprint(
        setupDetail = "128-card quadruple Skat pack (four 7–A decks!) dealt 9 cards each to 2 players—there is NO turned-up trump card! The FIRST player to declare a Marriage sets Trump for the entire Deal!",
        turnExample = "On Trick 4 you win the trick and lay down K♥-Q♥ to score a Royal Marriage (+40) AND lock Hearts as Trump—while holding three Q♠s and three J♦s toward a massive Triple Bézique!",
        signatureRuleTitle = "4-Deck Quadruple Bézique (4,500 pts!) & The Brutal 1,000-Point Rubicon!",
        signatureRuleDetail = "Win a trick to declare combos (Triple Bézique = 1,500, Quadruple Bézique = 4,500, Trump Sequence = 250, plain Sequence = 150, Carte Blanche = 50 for zero court cards!). Play a single epic 128-card Deal—if the loser finishes under 1,000 points, they are 'Rubiconed' and their score ADDS to the winner's total plus +1,000!",
        signatureExample = "Down 850 to 1,400 late in the Stock, you urgently complete Four Kings (+80) and capture 12 Brisques (+120) to cross 1,050 and ESCAPE being Rubiconed!",
        scoringExample = "Single-deal scoring: winner takes difference + 500 game bonus (or if loser < 1,000: winner adds BOTH scores + 1,000 Rubicon bonus!); Brisques only count to break ties or escape the Rubicon!",
        strategyTip = "Track every Q♠ and J♦ played—even if you can't reach 4,500 Quadruple Bézique yourself, capturing just ONE Q♠ or J♦ in a trick kills your opponent's dream!",
        commonMistakes = listOf("Holding back a Marriage too long and letting your rival choose Trump first!", "Forgetting to check for 'Carte Blanche' (+50 pts) before playing Trick 1 when dealt 9 cards with zero Jacks, Queens, or Kings!")
    ),
    "mate-capellen" to PresetTutorialBlueprint(
        setupDetail = "20 cards from a 32-card pack: the A, 10, K, Q and 7 of every suit. Both players get 10, so you can work out exactly what your opponent holds. A Match is 4 games, and each hand is played twice with the cards swapped.",
        turnExample = "Your opponent leads the Q♠. You have no Spades but you do hold the Q♥, so you must answer with a Queen.",
        signatureRuleTitle = "Give Mate",
        signatureRuleDetail = "Follow suit if you can, otherwise follow with the same rank. A higher card of the suit wins; on a matching rank the higher suit wins (♣ > ♠ > ♥ > ♦). The winner leads next. Lead a card that can be answered in neither suit nor rank and you have given mate.",
        signatureExample = "On move 6 you lead the 10♦. Your opponent has no Diamond and no Ten left: mate, worth 10 × 6 = 60 points.",
        scoringExample = "Mate scores the value of the mating card (A=11, 10=10, 7=7, K=4, Q=3) times the number of the move. If you set a card aside before the first lead, you count one move more, or 22 on the tenth move. Without a mate nobody scores.",
        strategyTip = "Write off the suits your opponent runs out of. A lead in one of them mates as soon as the matching ranks are gone too.",
        commonMistakes = listOf("Giving mate early with a cheap card when a later move would multiply it.", "Forgetting that a matching rank also saves your opponent.")
    ),
    "kalabrias" to PresetTutorialBlueprint(
        setupDetail = "32-card Skat/Piquet pack (7–A) for 2 players (9 cards each, 13th card turned up for trump bidding) or 4 players in 2v2 partnerships (8 cards each). Two rounds of calling decide Trump before final cards are dealt!",
        turnExample = "Hearts is accepted as Trump. You hold 7♥ and swap it for the turned-up J♥ (the 20-point Jass!), declare a 4-card 'Fifty' (A♠-K♠-Q♠-J♠) before Trick 2, and follow suit with strict trumping and overtrumping!",
        signatureRuleTitle = "Jass (20) & Menel (14), 20/50 Sequences, Bela & Mid-Hand 501 Claim!",
        signatureRuleDetail = "In Trump, J (Jass=20) and 9 (Menel=14) outrank A (11), 10 (10), K (4), Q (3), 8, 7! Only the player with the single BEST sequence scores all their sequences (3-card=20, 4-card=50)—EXCEPT 'Bela' (Trump K+Q=+20), which always scores when declared on play! Once you reach 501 mid-hand, claim victory immediately!",
        signatureExample = "You hold K♥+Q♥ in Trump: say 'Bela!' on playing K♥ and 'from the Bela!' on Q♥ to lock in +20 bonus points regardless of who won the sequence comparison!",
        scoringExample = "162 card points total (including +10 'Shtoch' for the final trick) plus melds. If the Trump maker fails to outscore their opponent, the defender takes EVERY point in the Deal ('Bête')!",
        strategyTip = "Remember that a non-trump sequence scores ZERO unless you win at least one trick—and if you cross 501 mid-hand, claim right after winning a trick before your opponent can trap you in Bête!",
        commonMistakes = listOf("Forgetting that the 9 of Trump ('Menel', 14 pts) beats the Ace and Ten of Trump!", "Failing to call 'Bela' when playing the King or Queen of Trump—undeclared Bela scores 0!")
    ),
    "deberts-kharkiv" to PresetTutorialBlueprint(
        setupDetail = "32-card pack (7–A) for 2, 3, or 4 players (2v2 teams): deal 6 cards each + 1 face-up trump candidate. After 2 rounds of bidding ('Play' or 'Pass'), complete hands to 9 (2P) or 8 (4P)—with 3-card Terz (+20) and 4-card Poltina/Bertz (+50) declarations!",
        turnExample = "You bid Spades as Trump holding J♠ (20) and 9♠ (14). You lead J♠ to pull rivals' trumps, announce 'Bela' on K♠+Q♠ (+20), and secure the last trick ('Posled', +10) so you comfortably beat the defender's points!",
        signatureRuleTitle = "Kharkiv 'Bite' (Forfeit), Mandatory Overtrumping & 3-Bolt (-100) Penalty!",
        signatureRuleDetail = "You MUST follow suit, MUST play trump when void, and MUST beat a higher trump on the table whenever able! If the Trump bidder fails to finish STRICTLY ahead of the opponent's points, they suffer a 'Bite'—every point in the Deal goes to the defender! Taking zero tricks marks a 'Bolt' (3 Bolts = -100)!",
        signatureExample = "At 81–81 ('Hanging Bite' / Visiachyi Bait), the Trump caller's points freeze on the board until the NEXT Deal's winner sweeps both!",
        scoringExample = "162 card pts (J=20, 9=14 in trump; A=11, 10=10, K=4, Q=3, plain J=2, Last Trick Posled=10) + Terz (20), Poltina (50), Bela (20). First to 301, 501, or 1,001 wins!",
        strategyTip = "Never call Trump lightly in Kharkiv Deberts without at least Jass or Menel—suffering a 'Bite' hands your opponent a 162+ point swing in a single Deal!",
        commonMistakes = listOf("Undertrumping when you hold a higher trump in hand—overtrumping is strictly mandatory in Deberts!", "Forgetting to declare your Terz or Poltina during the opening tricks before combinations lock!")
    ),
    "bura-thirty-one" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) for 2–3 players: deal 3 cards each and flip 1 card crosswise under the Stock to set Trump. Your captured tricks stay FACE DOWN—you must count your own points strictly in your head!",
        turnExample = "You hold A♣, 10♣, and 7♣ ('Molodka'!). You lead ALL THREE Clubs at once—forcing your opponent to beat all 3 cards simultaneously or dump 3 cards face-down!",
        signatureRuleTitle = "Multi-Card Same-Suit Leads, Instant 'Bura' & Secret 31-Point Count!",
        signatureRuleDetail = "Lead 1, 2, or 3 cards of ONE suit at once; opponents must play the same number of cards and beat EVERY led card to capture the trick (otherwise they throw cards face-down!). Holding 3 Trumps ('Bura!') wins the Deal on the spot, and 3 Aces take over the lead!",
        signatureExample = "Your two tricks hold an Ace, a Ten, a King, a Queen and a Jack: 30 points, one short. You win one more King (+4 = 34) and call '31!' to claim the Deal cleanly!",
        scoringExample = "A=11, 10=10, K=4, Q=3, J=2 (6–9 = 0). Calling 31+ accurately wins the Deal; calling early with ≤30 points hands your opponent a double penalty!",
        strategyTip = "Track ONLY the point cards you actually saw face-up in tricks you WON—never guess the value of face-down discards your opponent buried!",
        commonMistakes = listOf("Calling '31' at 29 or 30 points by miscounting face cards (K=4, Q=3, J=2—not 10!).", "Forgetting that a single unbeaten card in a 2- or 3-card volley hands the entire trick to the leader!")
    ),
    "kozel-ukrainian" to PresetTutorialBlueprint(
        setupDetail = "36-card pack (6–A) for 2–4 players (4 players form 2v2 opposite-seat teams!). Deal 4 cards each, turn 1 card face-up under the Talon for Trump, and battle for 61+ of the 120 Ace-Ten points!",
        turnExample = "Hearts are trump. You lead K♦ and 10♦ together (14 pts). Seat 2 can't beat both and throws 2 cards face-down; your partner throws 2 safe cards face-down; Seat 4 fails to beat both—your team scoops all 8 cards!",
        signatureRuleTitle = "4-Card Multi-Volleys, Face-Down Discards & Dodging 12 'Kozel' Marks!",
        signatureRuleDetail = "Like Bura, you may lead 1, 2, 3, or 4 cards of the SAME suit at once with zero follow-suit restriction—to steal a trick, a player must beat EVERY led card with higher same-suit or Trump cards! Anyone who can't (or won't) win throws matching-count cards face-down without revealing them!",
        signatureExample = "Finishing a Deal with 42 captured points (<60) gives your team +2 penalty marks; finishing with ≤30 gives +4 marks; zero tricks ('Eggs') gives +6 marks!",
        scoringExample = "Total deck = 120 pts (A=11, 10=10, K=4, Q=3, J=2). Crossing 61 wins the Deal; first side to reach 12 cumulative penalty marks loses the Match as the 'Kozel'!",
        strategyTip = "Save your high trumps to crush an opponent's 2- or 3-card point volley—stealing a single 8-card trick loaded with Aces and Tens can swing 40+ points at once!",
        commonMistakes = listOf("Throwing high point cards face-up when you can't beat the lead (always dump zero-point 6s, 7s, 8s, 9s face-down!).", "Forgetting to refill back to 4 cards from the Talon in turn order after every trick!")
    ),
    "tysiacha-lviv" to PresetTutorialBlueprint(
        setupDetail = "24-card pack (9–A) for 3 players: deal 7 cards each plus 3 face-down cards to the center 'Prykup' (Talon). Players auction starting at 100 in steps of 5 to win the Prykup and name their contract!",
        turnExample = "You win the auction at 120, pick up the 3-card Prykup (giving you 10 cards), gift 1 card to each opponent, win Trick 1 with an Ace, then lead Q♥ declaring the 100-point Heart Marriage (setting ♥ as Trump!), and claim your contract!",
        signatureRuleTitle = "Mid-Deal Trump-Switching Marriages & Lviv's Indefinite 900-Point Barrel!",
        signatureRuleDetail = "No trump exists until a player holding K+Q of a suit leads either card and declares a Marriage (♥=100, ♦=80, ♣=60, ♠=40)—immediately switching Trump to that suit! In Lviv rules, reaching 900 puts you 'On the Barrel' indefinitely (multiple players may sit on it at once!), where Marriages give ZERO bonus—you must earn 100+ raw card points to break 1,000!",
        signatureExample = "Sitting at 900 on the Lviv Barrel, you hold K♥+Q♥—remembering Marriages score 0 on the Barrel, you bid conservatively at 100 and rely on winning Aces and Tens in tricks!",
        scoringExample = "120 card pts (A=11, 10=10, K=4, Q=3, J=2) + Marriages. Making your bid adds your bid; failing subtracts your full bid! First to cross 1,000 wins!",
        strategyTip = "When sitting on the Lviv 900 Barrel, guard your Aces and 10s fiercely—even a defender's raw card points can push you past 1,000 if the bidder falls short!",
        commonMistakes = listOf("Bidding 140+ while sitting on the Lviv 900 Barrel forgetting that Marriages do NOT count toward your score on the Barrel!", "Trying to declare a Marriage on Trick 1 before you've won a trick (in classic Tysiacha, you must win at least one trick first unless house rules allow Trick-1 calls!).")
    )
)
