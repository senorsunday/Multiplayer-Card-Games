# Game catalog and house rules

The app has 329 games in ten families. This page explains how they are grouped, which cards they use and how to change their rules. For the rules of a single game, open the **[game guides](games/README.md)**, which list all games from A to Z.

## The ten families

| Family | Games | What you do | Well-known examples |
| :--- | ---: | :--- | :--- |
| [Trick-Taking](games/trick-taking.md) | 93 | Everybody plays one card and the best card takes them all. Win tricks, avoid them, or win exactly as many as you said. | Hearts, Spades, Skat, Belote |
| [Poker & Vying](games/poker-vying.md) | 39 | Bet play chips on your hand, or on your nerve. | Texas Hold'em, Truco, Blackjack, Teen Patti |
| [Shedding & Climbing](games/shedding-climbing.md) | 38 | Get rid of your cards first. | Crazy Eights, Big Two, President, Durak |
| [Rummy & Melding](games/rummy-melding.md) | 37 | Draw and discard until your cards form sets and runs. | Gin Rummy, Canasta, Indian Rummy |
| [Fishing & Capturing](games/fishing-capturing.md) | 23 | Take cards from the table with cards from your hand. | Scopa, Casino, Hanafuda Koi-Koi |
| [Real-Time & Reflex](games/real-time-reflex.md) | 19 | No turns: the fastest hand wins. | Speed, Egyptian Ratscrew, Nertz |
| [Bluffing, Deduction & Social](games/bluffing-deduction-social.md) | 18 | Lie well, or catch the liar. | Cheat, Old Maid, Go Fish |
| [Layout, Connecting & Adding](games/layout-connecting-adding.md) | 16 | Build rows on the table or keep a running count. | Cribbage, Sevens, Ninety-Nine |
| [Memory, Grid & Exchange](games/memory-grid-exchange.md) | 14 | Remember hidden cards and swap for better ones. | Golf, 31, Cuckoo |
| [Compendium / Multi-Contract](games/compendium.md) | 13 | Every Deal has a different goal. | Barbu, King |

## Find a game

![The Browse screen, with filters on the left and game cards on the right](assets/screenshots/browse.png)

On the **Browse** screen you can search by name, including other names a game goes by, and combine these filters:

- **Players, duration and difficulty.** Difficulty runs from Easy to Expert.
- **Region.** Where the game comes from.
- **Suggested minimum age.** From 4+ to 18+.
- **Balance.** Four sliders for how much luck, strategy, speed and bluffing decide the winner.

The small chart on each game shows the same four ratings. Luck is at the top, followed clockwise by strategy, speed and bluffing.

```mermaid
quadrantChart
    title Luck and strategy in eight games
    x-axis Less luck --> More luck
    y-axis Less strategy --> More strategy
    "Skat": [0.3, 0.8]
    "Hearts": [0.4, 0.6]
    "Texas Hold'em": [0.6, 0.7]
    "Cribbage": [0.5, 0.6]
    "Blackjack": [0.7, 0.4]
    "Cheat": [0.3, 0.4]
    "Cuckoo": [0.8, 0.2]
    "War": [0.96, 0.04]
```

## The cards

Every game is dealt from the pack it is really played with.

| Pack | Suits or symbols | Used by, for example |
| :--- | :--- | :--- |
| French, 52 or 54 cards | ![spades, hearts, diamonds, clubs, joker](assets/decks/french-jokers.svg) | Hearts, Texas Hold'em, Gin Rummy |
| Short French or German, 24, 32 or 36 cards | ![acorns, leaves, hearts, bells](assets/decks/german.svg) | Euchre, Skat, Durak |
| Swiss, 36 cards | ![roses, shields, acorns, bells](assets/decks/swiss.svg) | Swiss Jass |
| Italian or Spanish, 40 or 48 cards | ![coins, cups, swords, batons](assets/decks/latin.svg) | Scopa, Briscola, Truco |
| Pinochle, 48 or 80 cards | ![spades, hearts, diamonds, clubs](assets/decks/french.svg) | Pinochle |
| Tarot, 78 cards, and Tarock, 54 | ![spades, hearts, diamonds, clubs, trump, excuse](assets/decks/tarot.svg) | French Tarot, Königrufen |
| Hanafuda, 48 flower cards | ![bright, animal, ribbon, chaff](assets/decks/hanafuda.svg) | Hanafuda Koi-Koi, Go-Stop |
| Kabufuda, 40 cards | ![kabu](assets/decks/kabufuda.svg) | Oicho-Kabu |
| Mahjong cards, 136 | ![circles, bamboo, characters, wind, dragon](assets/decks/mahjong.svg) | Mahjong-Card Rummy |
| Five suits, 65 cards | ![spades, hearts, diamonds, clubs, stars](assets/decks/five-suits.svg) | Zetema, Five-Star Rummy |
| Five symbols, 54 cards | ![circles, triangles, crosses, squares, stars](assets/decks/five-symbols.svg) | West African shape games |
| Four colors, 57 or 108 cards | ![circles, triangles, squares, diamonds, crown](assets/decks/four-colors.svg) | Crown 57, Color Shift |
| Characters, 15 or 16 cards | ![role](assets/decks/characters.svg) | Court Intrigue, Royal Courier |

Many packs can be shown in more than one style, such as a four-color or high-contrast French pack. The style only changes what you see, so players at the same table can each pick their own.

## House rules

A game starts with its usual rules. Where players around the world disagree, the variants are **house rules** that you can switch in the lobby before the first Deal. Each [game guide](games/README.md) lists its own under **House rules**.

```mermaid
flowchart LR
    game["Pick a game"] --> rules["Change house rules<br/>in the lobby"]
    rules --> check{"Can it be dealt<br/>and finished?"}
    check -- "no" --> stop["The lobby says why<br/>and won't start"]
    stop --> rules
    check -- "yes, but unbalanced" --> warn["The lobby explains<br/>what changes"]
    check -- "yes" --> play["Play"]
    warn --> play
```

Some options are not tied to one game:

| Option | What it does | Offered in |
| :--- | :--- | :--- |
| Turn Timer | Gives each turn 10, 15, 30 or 60 seconds. | Games played in turns |
| Open Hands | Shows every hand face up, which helps beginners learn. | Games where players hold cards. In Poker and other bluffing games it is only good for teaching |
| Redeal Hopeless Hands | Deals again if a hand has no Ace, picture card or Joker. | Some games with a pack in which that is bad luck |
| Extra decks, other decks, custom suits, reversed ranks | Changes the pack itself. | A few games that don't depend on one exact pack, such as Go Fish and Cheat |

### Match rules

About 195 games that add up their Deals also offer these, under **Match Rules** in the lobby:

| Rule | What it does | Offered in |
| :--- | :--- | :--- |
| Deal Limit | Ends the Match after 4, 8, 12 or 20 Deals. The leader wins, and a tie plays another Deal. | Every game with match rules |
| Golden Deal | Every third or fifth Deal counts double. | Games whose points can be doubled without changing how a Deal is decided |
| Catch-Up Bonus | The player or side in last place scores half as much again, or takes half the penalty points. | Games with large enough scores to share out |
| Mercy Rule | Ends the Match once the leader is far enough ahead. | Races to a target, except those where the low score wins |

All four are off to begin with. Games that settle a Match in their own way, such as by lives, chips or a fixed list of contracts, leave them out.

The balance chart in the lobby changes with your choices, so you can see whether a rule adds luck or takes it away.

In the Android app you can share your rules as a code or a QR code.

## Build your own game

The **Game Builder** on the home screen makes a new game out of rules that games in the catalog already play. Pick one of four kinds and set its rules:

| Kind | What you do | Some of the rules you can combine |
| :--- | :--- | :--- |
| Custom Trick Game | The best card takes the trick. | How trumps are found, passing cards, partners, bowers, exact bids, penalty cards |
| Custom Matching Game | Match the top card by suit or rank. | A rank for each power, such as wild, draw two, skip, reverse or swap hands |
| Custom Climbing Game | Beat the last play or pass. | Runs, pairs in a row, full houses, bombs, Revolution, wild Jokers |
| Custom Rummy | Collect sets and runs. | A wild rank, only sets or only runs, the closing limit, laying off, bonuses |

The info button beside a rule explains it and names the game it is taken from. **Start The Test** lets AI Players play twelve Deals among themselves and tells you whether the rules work together. Two powers can't share a rank, except that a wild card may also do something to the next player.

Your games are saved on your device as you change them. They are played like every other game: against AI Players, with friends or on a TV, with the same lobby and house rules. **Share** gives you a code that others paste into their own Game Builder.

## Where the words come from

The game guides are generated from the text in the app, and a test fails when the two differ. To correct a guide, change the text in the app as described in the [development guide](development.md#game-guides).
