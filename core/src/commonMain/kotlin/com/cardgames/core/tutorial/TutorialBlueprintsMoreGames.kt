package com.cardgames.core.tutorial

/** Walkthroughs of the games in [com.cardgames.core.families.MoreGamesPresets]. */
internal fun moreGamesTutorialBlueprints(): Map<String, PresetTutorialBlueprint> = mapOf(
    "kein-stich" to PresetTutorialBlueprint(
        setupDetail = "32 cards from the 7 to the Ace, 8 for each of the 4 players. The five deals always come in the same order.",
        turnExample = "Hearts are the thing to avoid. Clubs are led and you have none, so you throw your Ace of Hearts on a trick somebody else is winning.",
        signatureRuleTitle = "The March",
        signatureRuleDetail = "If one player wins all eight tricks of a deal, they get 50 points and everybody else loses 30, whatever the deal was about.",
        signatureExample = "You have won the first six tricks by accident. Keep going: the last two turn a disaster into 50 points.",
        scoringExample = "You took three tricks in the first deal and one Queen in the third: 15 and 10 points off.",
        strategyTip = "Get rid of high cards early in a deal, while somebody else can still be made to win the trick.",
        commonMistakes = listOf("Holding on to a lone King of Hearts until it is led out.", "Forgetting that Jacks can be played at any time in the Dominoes deal.")
    ),
    "rosbiratschka" to PresetTutorialBlueprint(
        setupDetail = "32 cards for four players. Three play without Sevens and Eights, five and six add the Sixes. All cards are dealt out.",
        turnExample = "The count stands at 48 and you hold a Nine, a Queen and an Ace. The Nine adds nothing, so the next player may have to bring the count past 50.",
        signatureRuleTitle = "Taking Everything",
        signatureRuleDetail = "Whoever takes all the tricks, all the Hearts or all the Jacks of a deal writes 8 points in their favor instead of any penalty.",
        signatureExample = "You have three of the four Jacks. Going for the last one turns 6 or 12 penalty points into 8 points for you.",
        scoringExample = "You took two Hearts and one player took none: the Hearts cost you 4 points instead of 2.",
        strategyTip = "Keep a Nine, Eight or Seven for the end of the adding deal. They let you pass the trouble on.",
        commonMistakes = listOf("Taking a single trick when everybody else could still be made to take one.", "Playing high cards in the adding deal just below 25, 50 or 100.")
    ),
    "lorum" to PresetTutorialBlueprint(
        setupDetail = "32 cards from the 7 to the Ace, 8 for each of the 4 players. One dealer deals all seven games, then the deal moves on.",
        turnExample = "In the Fast Train a Nine was played. You may play any Ten, or pass and keep it. If everybody passes, the player of the Nine starts a new train.",
        signatureRuleTitle = "The Clean Players Collect",
        signatureRuleDetail = "In the penalty games nobody pays the bank. What the others lose is shared by the players who took nothing. If all four took something, it goes into the pot.",
        signatureExample = "Hearts: two players took four each. The other two get four points apiece.",
        scoringExample = "In the Lórum layout you go out while the others hold 2, 3 and 1 cards: you get 6 points and the whole pot.",
        strategyTip = "In the layout, start from a rank you hold more than once. The next cards of your long suits then come into play early.",
        commonMistakes = listOf("Passing in the Fast Train when an Ace is needed: after the Ace comes the Seven.", "Forgetting that a turn without a playable card in Lórum costs a point for the pot.")
    ),
    "poker-squares" to PresetTutorialBlueprint(
        setupDetail = "One pack. Everybody has an empty square of five rows and five columns. The same 25 cards are called for all.",
        turnExample = "The 9 of Hearts is called. You have two Hearts in the second row and a Nine in the fourth column, so the place where they cross helps both lines.",
        signatureRuleTitle = "Placed Is Placed",
        signatureRuleDetail = "A card can never be moved again, and every card belongs to one row and one column at the same time.",
        signatureExample = "Four Hearts stand in a row. The fifth place waits for a Heart, but the column needs an Eight. The 8 of Hearts would be perfect.",
        scoringExample = "One line with a flush, two lines with two pairs and three lines with a single pair: 20, 10 and 6 make 36 points with the American values.",
        strategyTip = "Collect one suit in each row and equal ranks in the columns. Then most cards have a natural place.",
        commonMistakes = listOf("Spreading cards evenly over the square and ending with ten half-finished hands.", "Waiting for one perfect card in too many places.")
    ),
    "cribbage-squares" to PresetTutorialBlueprint(
        setupDetail = "One pack. Everybody has an empty square of four rows and four columns. Sixteen cards are called, and the seventeenth is the starter.",
        turnExample = "A Five is called. Two of your lines hold a Ten and a King, so the place where they cross makes a fifteen in both directions.",
        signatureRuleTitle = "Cards Must Touch",
        signatureRuleDetail = "After the first card, every new one has to lie next to a card already in the square. Corners count as touching.",
        signatureExample = "Your first card lies in the corner. The second can only go to one of the three places around it.",
        scoringExample = "A row of 5, 5, 10 and Jack with a King as starter: six fifteens make 12 and the pair of Fives 2, 14 in all.",
        strategyTip = "Collect Fives and tens in crossing lines, and keep one line for a run.",
        commonMistakes = listOf("Putting the first card in a corner, which leaves few places for the second.", "Forgetting that a flush needs all four cards of a line.")
    ),
    "commerce" to PresetTutorialBlueprint(
        setupDetail = "One pack, three cards each for 3 to 10 players, and three cards for the table, the widow. Before anybody looks, the dealer may swap the whole hand for the unseen widow.",
        turnExample = "You hold the 8 and 9 of Clubs and a King. The 10 of Clubs lies on the table: swap the King for it and you have a suited sequence.",
        signatureRuleTitle = "All Three Only Once",
        signatureRuleDetail = "You may swap one or two cards as often as you like. Swapping all three at once ends your trading for this deal.",
        signatureExample = "The widow shows three Queens after somebody gave one up. Take all three: you can't trade again, but you won't want to.",
        scoringExample = "The two weakest hands have no pair and count 23 and 19 points. The 19 loses a life.",
        strategyTip = "Watch what the player after you collects. The cards you put down are theirs to take.",
        commonMistakes = listOf("Knocking with a bare pair when many players still have a turn.", "Swapping all three cards in the first round without need.")
    ),
    "my-ship-sails" to PresetTutorialBlueprint(
        setupDetail = "One pack, seven cards each. The other cards are not used.",
        turnExample = "You hold four Spades, two Hearts and a Club. The Club goes to your neighbor, and somebody's spare card comes to you.",
        signatureRuleTitle = "Everybody Passes at Once",
        signatureRuleDetail = "All players choose a card, then all cards move one place to the left together. You never know what comes until you have let something go.",
        signatureExample = "You have six Spades. Your neighbor on the right keeps sending Hearts, so somebody else must be holding your Spade.",
        scoringExample = "You are the first with seven cards of one suit: one won deal. Five of them win the match.",
        strategyTip = "Notice which suit your right-hand neighbor never passes. That suit is hard to get.",
        commonMistakes = listOf("Changing suits late in the deal.", "Keeping high cards of another suit although only the suit counts.")
    ),
    "stop-the-bus" to PresetTutorialBlueprint(
        setupDetail = "One pack, three cards each and three lives. The rest is the stock, and its top card starts the discards.",
        turnExample = "You hold the 5 and 6 of Hearts and a Queen, and the discard is the 7 of Hearts. Take it, throw the Queen, and you have a running flush.",
        signatureRuleTitle = "Stopping the Bus",
        signatureRuleDetail = "At the start of your turn you may stop the bus instead of drawing. You keep your hand and everybody else has one more turn.",
        signatureExample = "You hold a run after three rounds. Nobody seems to have much, so stop now, before they do.",
        scoringExample = "The hands show a flush, a run, a pair of Kings and an Ace high. The Ace high loses a life.",
        strategyTip = "You don't need the best hand, only not the worst. With many players a good pair is often enough to stop.",
        commonMistakes = listOf("Collecting for three of a kind while somebody else stops the bus.", "Throwing away the card the next player has just been waiting for.")
    ),
    "yellow-dwarf" to PresetTutorialBlueprint(
        setupDetail = "One pack for 3 to 8 players, from 15 cards each with three players to 6 with eight. A few cards stay out. Everybody pays 15 counters to the five boxes.",
        turnExample = "You start with a 5 and go on: 6, 7, 8. You have no Nine, so you stop \"without Nine\", and the next player who has one carries on.",
        signatureRuleTitle = "The Honours and Their Boxes",
        signatureRuleDetail = "The 10 of Diamonds, Jack of Clubs, Queen of Spades, King of Hearts and 7 of Diamonds take their boxes when played. If one is still in your hand at the end, you double its box.",
        signatureExample = "The Dwarf's box holds 20. You hold the 7 of Diamonds and a Six: start with the Six and take the box with your next card.",
        scoringExample = "You go out. The others hold a King, a Four and an Ace: 10, 4 and 1 make 15 counters for you.",
        strategyTip = "Start with the longest chain you have, and look for one that ends in a King, because a King lets you start again.",
        commonMistakes = listOf("Keeping an honour back for a better moment that never comes.", "Starting high with a hand full of low cards.")
    ),
    "poch" to PresetTutorialBlueprint(
        setupDetail = "32 cards from the 7 to the Ace. Everybody puts one chip into each of the nine pools. All cards are dealt except the last, which is turned up and sets the pay suit.",
        turnExample = "Diamonds are the pay suit. You hold the King and Queen of Diamonds: you collect the King, the Queen and the marriage pool.",
        signatureRuleTitle = "Poching",
        signatureRuleDetail = "Bet that you hold the best set of equal cards. Four beat three, three beat two, and of two equal pairs the one with the pay suit wins. Without a pair you cannot bet.",
        signatureExample = "You hold three Nines and bet two. One player folds, the other stays with two Aces: your three Nines win the bets and the Poch pool.",
        scoringExample = "You go out first. The centre pool holds 4 and the others have 2, 1 and 3 cards left: you get 10 chips.",
        strategyTip = "In the last part, lead an Ace or a card whose successor is out of play. You then keep the lead.",
        commonMistakes = listOf("Paying to stay in with a low pair against two raises.", "Forgetting that the turned card is out of the game, so its suit stops one step below it.")
    ),
    "noddy" to PresetTutorialBlueprint(
        setupDetail = "One pack, two players, three cards each. The next card is turned up and belongs to both hands.",
        turnExample = "The count is 11 and you play a Four: fifteen for 2 points.",
        signatureRuleTitle = "Counted Before They Are Played",
        signatureRuleDetail = "Unlike in Cribbage, the hands are scored first and played afterwards, so your opponent already knows how much you hold.",
        signatureExample = "You counted 6 points for the hand with a Three turned up. Your opponent will suspect a pair or a run and play around it.",
        scoringExample = "7, 8 and 9 with a 10 turned up: fifteen for 2, a run of four for 4, and twenty-five from 7, 8 and 10 for 3 more.",
        strategyTip = "Near 31 points, the hand that counts first often wins. Take every point in the play when you deal.",
        commonMistakes = listOf("Leaving the count at 21 for an opponent with a ten.", "Expecting runs to pay a point a card: a run of three is worth only 2 here.")
    ),
    "raja-mantri" to PresetTutorialBlueprint(
        setupDetail = "One role card for each player: Raja, Mantri, Sipahi and Chor, with a Rani for the fifth player and a villager for the sixth.",
        turnExample = "You are the Sipahi. Two players both say they are the Mantri. One of them must be the thief.",
        signatureRuleTitle = "Say What You Like",
        signatureRuleDetail = "The hidden players tell the table who they are, and nothing forces them to tell the truth. A Mantri may even pretend to be the thief just to confuse the Sipahi.",
        signatureExample = "You are the Chor and speak first. Claim to be the Mantri before the real one can.",
        scoringExample = "The Sipahi guesses wrong: the Chor writes 500 and the Sipahi nothing. The Raja has 1000 and the Mantri 800 either way.",
        strategyTip = "As Chor, vary your story. A thief who always claims the same role is soon found.",
        commonMistakes = listOf("Pointing at whoever was the thief last time.", "Hesitating as Chor before you answer.")
    ),
    "irish-snap" to PresetTutorialBlueprint(
        setupDetail = "One pack dealt out face down, as evenly as possible. Nobody looks at their cards.",
        turnExample = "The player before you said Six. You flip your card and call Seven, and it is the 7 of Clubs: everybody slaps.",
        signatureRuleTitle = "The Count Never Stops",
        signatureRuleDetail = "The numbers run from Ace to King and start again, whatever cards appear. After somebody has taken the pile, the count begins again at Ace.",
        signatureExample = "The count is at Jack and a Jack appears. The last of five hands takes 24 cards.",
        scoringExample = "You are the only one with cards left: you lose the deal.",
        strategyTip = "Watch the card and not the player, and say the next number in your head.",
        commonMistakes = listOf("Slapping because the card repeats the one before it, as in other Snap games.", "Relaxing after your last card has gone.")
    ),
    "cirulla" to PresetTutorialBlueprint(
        setupDetail = "The 40-card Italian pack, three cards each and four on the table. If the table makes 15 or 30, the dealer takes it and starts with one or two sweeps.",
        turnExample = "You play a Six. You may take a Six, a Four with a Two, or a Knight, because the Knight is worth nine and nine and six make fifteen.",
        signatureRuleTitle = "Capture by Fifteen",
        signatureRuleDetail = "Besides equal cards and sums, you may take any cards that make fifteen together with the one you play.",
        signatureExample = "A King and a Knave lie on the table, worth 10 and 8. Your Five takes the King and your Seven the Knave.",
        scoringExample = "Two sweeps, most cards, most Coins and the Ace, 2, 3 and 4 of Coins: 2, 1, 1 and 4 make 8 points.",
        strategyTip = "Leave more than fourteen on the table when you can. Then no single card clears it, unless it is an Ace.",
        commonMistakes = listOf("Forgetting to show a hand worth three sweeps before playing from it.", "Leaving no Ace on the table when the Aces are still out.")
    ),
    "diloti" to PresetTutorialBlueprint(
        setupDetail = "One pack, six cards each and four on the table, for two players or two pairs of partners. When the hands are empty, six more are dealt.",
        turnExample = "A Three lies on the table and you hold a Five and an Eight. Play the Five on the Three and declare eight. Next turn the Eight takes both.",
        signatureRuleTitle = "Raising a Declaration",
        signatureRuleDetail = "An opponent may add a card to your pile and change its total, if they hold the card for the new one. A pile made of several groups can't be raised.",
        signatureExample = "You declared 7. Your opponent adds a Two and declares 9. If you have a Nine, you can take it all the same.",
        scoringExample = "You have 28 cards, two Aces and the 10 of Diamonds, and scored one xeri: 4, 2, 2 and 10 make 18.",
        strategyTip = "Declare with a total your partner is likely to hold too, and double it into a group to protect it.",
        commonMistakes = listOf("Declaring and then finding that the only card for it is needed elsewhere.", "Leaving a single card on the table: any equal card makes a xeri.")
    ),
    "porrazo" to PresetTutorialBlueprint(
        setupDetail = "One pack. Three cards each at a time, and once four cards for the table, which already score for the dealer when low cards lie in their own place.",
        turnExample = "The table shows 5, 6, 7 and Jack. Your Five takes the Five and also the Six and Seven above it.",
        signatureRuleTitle = "Blow and Counterblow",
        signatureRuleDetail = "Matching the card just played by the player before you is a porrazo. If the next player has that rank too, they strike back: your points are gone and theirs count triple.",
        signatureExample = "You hit a King for 4 points. Your opponent plays the third King: you lose the 4 and they get 12.",
        scoringExample = "You clear the table with a Queen for 3 and win 30 cards against 22: 8 more points.",
        strategyTip = "Play a card of which the other three have already gone. Nobody can strike it.",
        commonMistakes = listOf("Laying down a rank you have never seen while your opponent still has three cards.", "Passing up an Ace on an empty table: as the first card it scores a point.")
    ),
    "kitti" to PresetTutorialBlueprint(
        setupDetail = "One pack, nine cards each for 2 to 5 players. Arrange them into three sets of three, the strongest first.",
        turnExample = "You hold three Sevens, a run and a poor rest. Show the Sevens first, the run second and the rest last.",
        signatureRuleTitle = "Two Out of Three",
        signatureRuleDetail = "Only the number of sets won counts. The winner of two sets takes the deal, and if three players win one each, nobody does.",
        signatureExample = "You lost the first set. Your second beats everybody, so the third decides the whole deal.",
        scoringExample = "The last two deals were undecided, so this one is worth 3. You win all three sets, which doubles it: 6 points.",
        strategyTip = "Two good sets are better than one great one. Break up a straight flush if it leaves you with nothing else.",
        commonMistakes = listOf("Putting all strength into the first set.", "Overlooking a run of Ace, 2 and 3, the second-best run.")
    ),
    "forty-one" to PresetTutorialBlueprint(
        setupDetail = "One pack, 13 cards each for 4 players in two pairs. Hearts are always trumps.",
        turnExample = "You hold the Ace and King of Hearts, the Ace of Spades and nothing else of value. Bid 3, or 4 if you feel lucky.",
        signatureRuleTitle = "Your Partner Must Be Above Zero",
        signatureRuleDetail = "Reaching 41 wins only if your partner has more than nothing. Otherwise the match goes on.",
        signatureExample = "You have 43 points and your partner minus 2. Next deal, help your partner make a small bid first.",
        scoringExample = "You bid 4 and win 5 tricks: 4 points. Your partner bid 7 and won 6: 14 points off.",
        strategyTip = "When your own bid is safe, let your partner's winners through instead of beating them.",
        commonMistakes = listOf("Bidding to impress: a failed bid costs as much as a made one earns.", "Bidding so low that the total stays under eleven and a good hand is thrown in.")
    ),
    "albastini" to PresetTutorialBlueprint(
        setupDetail = "36 cards: a full pack without the 2s, 8s, 9s and 10s. Five cards each, and one turned up for trumps under the stock.",
        turnExample = "Your opponent leads the Seven of Clubs, worth 10. You may play anything, so the Ace of Clubs or any trump wins it.",
        signatureRuleTitle = "Otea: Betting on Trumps",
        signatureRuleDetail = "Before the trump card is turned, each opponent of the dealer may show a card of a suit nobody has shown. If that suit is turned, the shown card is swapped for the turned one.",
        signatureExample = "You show the 3 of Spades. The Ace of Spades is turned up: it is yours, and your Three goes under the stock.",
        scoringExample = "You took 71 points and your opponent 49: one point. Had they stayed under 10, it would be two.",
        strategyTip = "Show a worthless card. If you guess right you gain a trump, and if not you have lost nothing.",
        commonMistakes = listOf("Leading Sevens while the Ace of the suit is still out.", "Spending a high trump on a trick without points.")
    )
)
