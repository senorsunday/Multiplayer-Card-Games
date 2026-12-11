package com.cardgames.core.catalog

import com.cardgames.core.model.GameHistoryAndLore

internal fun pokerSheddingRummyHistories(): Map<String, GameHistoryAndLore> = mapOf(
    // --- Poker & Vying (21) ---
    "texas-holdem" to GameHistoryAndLore(
        originPeriod = "Early 1900s",
        originRegion = "Robstown, Texas (United States)",
        history = "The Texas State Legislature officially recognizes Robstown, Texas as the birthplace of Texas Hold'em in the early 1900s. Introduced to Las Vegas in 1963–1967 by Texas road gamblers including Crandell Addington, Doyle Brunson, and Amarillo Slim, it became the Main Event of the World Series of Poker in 1970 and triggered the 2000s global poker boom.",
        funFacts = listOf(
            "In 1998, hole-card cameras invented for television ('Late Night Poker' and later WPT/WSOP) turned Hold'em into a global spectator sport by letting viewers see players' bluffs in real time.",
            "With 2 private hole cards and 5 shared board cards, there are 1,326 possible starting hands—169 strategically distinct types."
        ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PARLETT_OXFORD, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "omaha" to GameHistoryAndLore(
        originPeriod = "Late 1970s – 1982",
        originRegion = "Midwest & Las Vegas (United States)",
        history = "Omaha evolved from earlier multi-hole-card community games ('Nine Cards', 'Twice Three', 'Greek Hold'em') and was standardized in 1982 when poker executive Robert Turner introduced four-hole-card 'exact two from hand + three from board' play at the Golden Nugget in Las Vegas.",
        funFacts = listOf(
                "Omaha was popularized in Las Vegas in 1982 when poker promoter Robert Turner introduced it to the Golden Nugget—originally calling it 'Nugget Hold'em' before the Midwest nickname 'Omaha' stuck.",
                "Pot-Limit Omaha (PLO) became Europe's favorite high-stakes cash game in the 2000s, famed for huge action and dramatic swings."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "five-card-draw" to GameHistoryAndLore(
        originPeriod = "c. 1830s–1860s",
        originRegion = "Mississippi River & United States",
        history = "Poker emerged along the Mississippi River in New Orleans in the 1820s from the French vying game Poque and English Brag (sharing roots with Renaissance Primero and Persian As Nas). Adding the 52-card deck and the one-round draw replacement during the mid-19th century created Five-Card Draw—America's classic kitchen-table Poker for over a century.",
        funFacts = listOf(
            "The iconic 'Jacks or Better to open' rule was added in the late 19th century to prevent endless limp pots with weak starting hands.",
            "During the 1830s, early steamboat Poker was played with only a 20-card stripped deck (10 through Ace) for 4 players—with no drawing at all!"
        ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PARLETT_OXFORD, HistoricalSources.GUARDIAN_CARDS)
    ),
    "seven-card-stud" to GameHistoryAndLore(
        originPeriod = "Early–Mid 20th Century",
        originRegion = "United States",
        history = "Expanding 19th-century Five-Card Stud with an extra hidden card at start and finish, Seven-Card Stud reigned as the most popular cash-game and casino Poker in the United States—especially on the East Coast—throughout the mid-20th century until Hold'em overtook it in the late 1990s.",
        funFacts = listOf(
                "Before Texas Hold'em boomed on television in the 2000s, Seven-Card Stud was the reigning king of American casinos and home poker tables for over fifty years!",
                "Its roots trace back to Five-Card Stud played by soldiers during the American Civil War, evolving into seven cards in the early 20th century."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "short-deck-6-plus" to GameHistoryAndLore(
        originPeriod = "c. 2014–2015",
        originRegion = "Macau & Hong Kong (East Asia)",
        history = "Short-Deck (6+ Hold'em) originated in high-stakes cash games in Macau and Manila around 2014–2015, stripping the 2s through 5s to create a 36-card action deck. High-stakes pros Paul Phua and Tom Dwan popularized it worldwide, leading to official WSOP and Triton Poker events.",
        funFacts = listOf(
                "Short Deck (6+ Hold'em) surged out of Macau and Manila high-stakes poker rooms in the mid-2010s before entering the World Series of Poker in 2019.",
                "Stripping out the 2s through 5s echoes historic European 36-card packs while turbocharging poker into a non-stop action format."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "teen-patti" to GameHistoryAndLore(
        originPeriod = "18th–19th Century",
        originRegion = "India & South Asia (from British 3-Card Brag)",
        history = "Teen Patti ('Three Cards', also called Flash) is South Asia's most iconic social vying game, especially played across India and Nepal during Diwali celebrations. It descends from 18th-century British Three-Card Brag, which itself shares ancestry with modern Poker.",
        funFacts = listOf(
                "Literally 'Three Cards' in Hindi, Teen Patti is India's iconic festival card game—especially played across households on Diwali night as a symbol of good fortune and prosperity.",
                "It evolved from the 18th-century British game Three-Card Brag during the colonial era and became deeply woven into Bollywood films and Indian family culture."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "badugi" to GameHistoryAndLore(
        originPeriod = "Late 1980s",
        originRegion = "South Korea",
        history = "Badugi originated in South Korea in the late 1980s before spreading to Canadian and Las Vegas mixed-game poker rooms in the 2000s (and earning its own WSOP bracelet event in 2023). The name derives from the Korean word 'baduk/badugi', referring to a black-and-white spotted pattern.",
        funFacts = listOf(
                "Badugi originated in South Korea in the late 20th century—its Korean name 'Badugi' means a spotted black-and-white dog, playfully describing a rainbow hand of four different suits!",
                "From Korean poker rooms it spread to Las Vegas mixed-game tables and earned its own World Series of Poker bracelet event in 2023."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_POKER_HISTORY)
    ),
    "truco" to GameHistoryAndLore(
        originPeriod = "18th–19th Century",
        originRegion = "Valencia (Spain) → Argentina, Uruguay & Brazil",
        history = "Truco descends from the Valencian and Balearic game Truc (related to old English Put) and crossed the Atlantic to become a defining national pastime of Argentina, Uruguay, Venezuela, and Brazil—played with 40-card Spanish-suited decks.",
        funFacts = listOf(
                "Truco (from Spanish/Catalan 'truc', meaning trick or ruse) is the passionate national pastime of Argentina, Uruguay, and southern Brazil—played with 40-card Spanish decks and poetic 'Envido' and 'Flor' verses.",
                "In Rioplatense culture, secret partner eye-winks and lip signals ('señas') are not cheating—they are a celebrated art form of the game!"
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PAGAT_MAIN)
    ),
    "blackjack" to GameHistoryAndLore(
        originPeriod = "17th–18th Century (Europe) → Early 20th Century (USA)",
        originRegion = "Spain & France → United States",
        history = "Known in 17th-century Spain as Veintiuna (referenced by Miguel de Cervantes in 'Rinconete y Cortadillo', c. 1601) and in 18th-century France as Vingt-et-Un, Twenty-One migrated to North America, where gambling houses offered a 10-to-1 bonus for an Ace of Spades paired with a black Jack—giving 'Blackjack' its enduring name.",
        funFacts = listOf(
            "In 1962 mathematician Edward O. Thorp published 'Beat the Dealer', using an IBM 704 computer to prove that card counting could mathematically tilt Blackjack odds in the player's favor.",
            "In WWI British trenches, the game's popular British cousin was affectionately nicknamed 'Pontoon'—a phonetic twist on French 'Vingt-et-Un'."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.GUARDIAN_CARDS, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "oicho-kabu" to GameHistoryAndLore(
        originPeriod = "17th–19th Century (Edo Period)",
        originRegion = "Japan",
        history = "Oicho-Kabu is Japan's classic modulo-10 comparing game played with 40-card Kabufuda packs (or stripped Hanafuda packs), evolving from Portuguese cards introduced in the 16th century alongside Baccarat-style counting games.",
        funFacts = listOf(
            "The Japanese word 'Yakuza' originates directly from the worst possible 3-card hand in Oicho-Kabu: 8 (ya) – 9 (ku) – 3 (za), which sums to 20 = 0 points ('Buta')!",
            "The name 'Oicho-Kabu' comes from old Japanese counting words for 8 ('oicho') and 9 ('kabu'), the two highest target totals."
        ),
        sources = listOf(HistoricalSources.TECHRADAR_HANAFUDA, HistoricalSources.PAGAT_MAIN, HistoricalSources.IPCS)
    ),
    "mus" to GameHistoryAndLore(
        originPeriod = "18th Century (documented 1745)",
        originRegion = "Basque Country & Navarre (Spain / France)",
        history = "First documented in Manuel de Larramendi's 1745 Basque dictionary, Mus is the premier partnership vying card game of the Basque Country, Spain, and Basque diaspora communities worldwide—played with a 40-card Spanish pack and scored using physical stones ('amarrakos').",
        funFacts = listOf(
            "Like Argentine Truco, Mus has an official vocabulary of legal facial signals ('señas') between partners—biting your lip for two Kings, winking for Aces, or raising eyebrows for 31!",
            "Any player can shout 'Órdago!' (from Basque 'hor dago'—'there it is!') to wager the ENTIRE match on a single phase."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "chinese-poker" to GameHistoryAndLore(
        originPeriod = "Mid–Late 20th Century",
        originRegion = "East & Southeast Asia (China, Philippines, Vietnam)",
        history = "Known as Shisanzhang ('13 Cards') in China, Pusoy in the Philippines, and Mậu Binh in Vietnam, Chinese Poker splits 13 dealt cards into three ranked Poker hands (Back 5, Middle 5, Front 3). It surged across international tournament circles in the 1990s and inspired Open-Face Chinese Poker in Finland and Russia.",
        funFacts = listOf(
                "Known in Cantonese as 'Sap Sam Cheung' ('Thirteen Cards') and across Southeast Asia as 'Pusoy' or 'Capsa Susun', Chinese Poker became a favorite high-roller side game at the World Series of Poker in the 1990s.",
                "Its ancestor connects 19th-century Chinese multi-hand comparing games with Western 5-card poker rankings."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_POKER_HISTORY)
    ),
    "crazy-pineapple" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "United States & Australia",
        history = "Pineapple and Crazy Pineapple emerged in home games and Australian/American card rooms as a lively three-hole-card bridge between Texas Hold'em and Omaha—giving players three starting cards before forcing a painful discard of one card pre-flop (Pineapple) or right after seeing the Flop (Crazy Pineapple).",
        funFacts = listOf(
                "Pineapple and Crazy Pineapple blossomed in American home games and cruise-ship poker rooms in the 1970s and 1980s as lively three-card twists on Texas Hold'em.",
                "The playful tropical name helped make it a staple of 'Dealer's Choice' neighborhood poker nights across North America."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "razz" to GameHistoryAndLore(
        originPeriod = "Early 20th Century",
        originRegion = "United States",
        history = "Razz (Seven-Card Stud Ace-to-Five Lowball) became a staple of classic Las Vegas mixed games and the 'R' in the famous H.O.R.S.E. championship rotation, rewarding players who dodge high cards and pairs across seven streets.",
        funFacts = listOf(
            "In Razz, straights and flushes do NOT hurt you—making A-2-3-4-5 (the 'Wheel' or 'Bicycle'), even all in one suit, the strongest hand in the game!",
            "Because low cards are good, the player dealt the HIGHEST door card on 3rd Street is forced to pay the opening bring-in bet."
        ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "baccarat-punto-banco" to GameHistoryAndLore(
        originPeriod = "15th Century (Italy) → 19th Century (France)",
        originRegion = "Italy & France → Havana & Global",
        history = "Baccarat ('zero' in Italian dialect, referring to face cards and tens counting zero) reached France from Italy around 1490 under King Charles VIII and flourished in 19th-century French salons as Chemin de Fer and Baccarat Banque. Modern Punto Banco crystallized in 1950s Havana before becoming the highest-volume table card game in Macau.",
        funFacts = listOf(
            "In Ian Fleming's 1953 debut James Bond novel 'Casino Royale', Bond's famous high-stakes duel with Le Chiffre was played at Chemin de Fer Baccarat—not Texas Hold'em!",
            "Unlike Blackjack, you can never 'bust' in Baccarat: going over 9 simply wraps around modulo 10."
        ),
        sources = listOf(HistoricalSources.BRITANNICA_BACCARAT, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "schwimmen-blitz" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Germany & Austria",
        history = "Schwimmen ('Swimming', also called Knack, Blitz, or Hosn Obe) is a beloved German-speaking member of the 17th-century European Commerce and Thirty-One exchange family, played with a 32-card pack and famous for its nail-biting 'swimming' zero-life rule.",
        funFacts = listOf(
            "When you lose your last life token, you aren't out yet—you are 'swimming' (living on borrowed time with zero tokens) until one more loss finally sinks you!",
            "Holding three Aces scores 33 ('Feuer' / Fire)—the only hand that beats a 31-point single-suit Blitz."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "plo5-courchevel" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "France & Europe",
        history = "Named after the famous French Alpine ski resort of Courchevel, 5-Card Omaha / Courchevel adds a fifth hole card (10 distinct two-card combos per hand!) and—in Courchevel—flips the first card of the Flop face-up BEFORE pre-flop betting even begins.",
        funFacts = listOf(
            "Because seeing the first Flop card pre-flop transforms hand equities immediately, Courchevel became a cult favorite in Parisian and London poker clubs.",
            "Every player holding 5 cards means 8 seats is the strict physical cap on a 52-card deck (40 hole cards + 5 board + 3 burn = 48)."
        ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "deuce-to-seven-triple-draw" to GameHistoryAndLore(
        originPeriod = "Mid–Late 20th Century",
        originRegion = "United States (Kansas City / Las Vegas)",
        history = "Deuce-to-Seven ('Kansas City Lowball') flips Poker's standard hand rankings upside-down with zero exceptions: Aces are always high, and straights and flushes count against you. Adding three draw rounds created 2-7 Triple Draw, widely hailed by mixed-game pros as one of the highest-skill Poker variants.",
        funFacts = listOf(
                "Deuce-to-Seven (Kansas City) Lowball is revered by World Series of Poker legends like Doyle Brunson and Phil Ivey as one of the purest skill tests in all of poker.",
                "It represents the direct historical descendant of 19th-century American Draw Poker—flipped upside down so making the worst traditional hand wins."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "five-card-stud" to GameHistoryAndLore(
        originPeriod = "Mid-19th Century (c. 1860s)",
        originRegion = "United States",
        history = "Five-Card Stud gained widespread fame during the American Civil War and frontier era, introducing exposed face-up cards so players could deduce opponents' ranges from visible information rather than pure hidden draws.",
        funFacts = listOf(
            "In the 1965 classic film 'The Cincinnati Kid', Steve McQueen and Edward G. Robinson battle through a legendary Five-Card Stud final hand.",
            "With only 1 hidden card per player, a single pair of Aces on board is often a monster hand at Showdown!"
        ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PARLETT_OXFORD)
    ),
    "seka-three-card" to GameHistoryAndLore(
        originPeriod = "20th Century",
        originRegion = "Eastern Europe, Russia & Central Asia",
        history = "Seka (also known as Sika) is a fast, dramatic 36-card three-card vying game cherished across Russia, Kazakhstan, Ukraine, and Central Asia, combining Thirty-One's same-suit point sums with Teen Patti-style blind/dark betting.",
        funFacts = listOf(
            "When two players tie for the best hand at Showdown, they declare 'Svara!'—the pot stays in the middle and tied players (plus anyone buying in) battle again for an even bigger pot!",
            "In many regional house rules, the 7 of Spades acts as a 'Joker' wild card worth 11 points."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "red-dog-acey-deucey" to GameHistoryAndLore(
        originPeriod = "Early 20th Century",
        originRegion = "United States (U.S. Navy & Card Rooms)",
        history = "Also known as Acey-Deucey, In-Between, or Yablon, Red Dog became a hugely popular quick-fire group game aboard U.S. Navy ships during World War II and later entered casinos with fixed spread-payout tables.",
        funFacts = listOf(
            "When two face-up posts are separated by only 1 rank (like a 7 and a 9), hitting the exact 8 between them pays 5-to-1—while hitting a matching third card on a pair pays 11-to-1!",
            "Mathematically, raising your bet in Red Dog is strictly profitable whenever the spread between your two posts is 7 or wider."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),

    // --- Shedding & Climbing (18) ---
    "crazy-eights" to GameHistoryAndLore(
        originPeriod = "1930s–1940s",
        originRegion = "United States (from German Mau-Mau)",
        history = "Crazy Eights evolved in the 1930s United States from Central European Eights/Mau-Mau (originally called 'Eights' before adopting 'Crazy Eights' in the 1940s—a military slang term of the era). Its wild-8 suit-changing mechanic spawned an entire global family of action-shedding games.",
        funFacts = listOf(
            "Crazy Eights is the direct ancestor of both British Switch and modern 4-color 108-card commercial shedding decks.",
            "In classic 1930s rules, Eights were the ONLY special card—Draw-2s, Skips, and Reverses were added later by generations of kitchen-table House Rules."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "color-shift" to GameHistoryAndLore(
        originPeriod = "1971 Tradition",
        originRegion = "Ohio, United States → Global",
        history = "Color Shift honors the globally beloved 108-card four-color action-shedding format invented in 1971 in Reading, Ohio, which translated Crazy Eights' action House Rules onto dedicated color-coded Skip, Reverse, Draw-Two, and Wild Draw-Four cards.",
        funFacts = listOf(
                "Four-color action shedding games grew out of the 1940s German-American family game Crazy Eights and surged worldwide after Merle Robbins invented Uno in a barber shop in Reading, Ohio in 1971!",
                "Today, vibrant four-color action packs are among the most universally recognized family tabletop formats on Earth."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "big-two" to GameHistoryAndLore(
        originPeriod = "1980s",
        originRegion = "Hong Kong, Guangdong & Taiwan (East Asia)",
        history = "Big Two (Chor Dai Di / Da Lao Er in Cantonese/Mandarin, Pusoy Dos in the Philippines) exploded across Hong Kong, Taiwan, Singapore, and Southeast Asia in the 1980s, fusing Chinese climbing-game trick clearing with 5-card Poker hand combinations!",
        funFacts = listOf(
                "Born in Shanghai and Hong Kong in the late 20th century—where it is called 'Chor Dai Di' ('Big Two')—it became the signature card game of Hong Kong, Taiwan, Singapore, and overseas Chinese communities.",
                "Even its unusual diamond-club-heart-spade suit hierarchy reflects Hong Kong and Cantonese gaming traditions."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "president" to GameHistoryAndLore(
        originPeriod = "1970s",
        originRegion = "Japan (Daifugō / Daihinmin) → Global",
        history = "Originating in Japan in the 1970s as Daifugō ('Grand Millionaire') and Daihinmin ('Great Pauper'), President spread worldwide across high schools and universities, famous for its social-hierarchy card taxation between Deals and wild regional House Rules.",
        funFacts = listOf(
            "Japanese Daifugō features dozens of celebrated local rules—most famously 'Kakumei' (Revolution), where playing four-of-a-kind permanently flips the entire deck so 3s beat 2s!",
            "Other beloved Japanese rules include '8-giri' (8 clears the table immediately) and 'Shibari' (suit-locking consecutive plays)."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "tien-len" to GameHistoryAndLore(
        originPeriod = "Mid–Late 20th Century",
        originRegion = "Vietnam",
        history = "Tiến Lên ('Go Forward' / 'Thirteen') is widely celebrated as the national card game of Vietnam, closely related to Big Two and President and played across generations especially during Tết (Lunar New Year).",
        funFacts = listOf(
                "Meaning 'Go Forward' in Vietnamese, Tiến Lên (often called 'Thirteen') is widely celebrated as Vietnam's unofficial national card game—a fixture of Tết Lunar New Year reunions.",
                "Following the Vietnamese diaspora of the late 20th century, Tiến Lên spread rapidly across American, Australian, and French high schools and college campuses."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "dou-dizhu" to GameHistoryAndLore(
        originPeriod = "Late 20th Century (1980s–1990s)",
        originRegion = "Hubei Province, China",
        history = "Dou Dizhu ('Fighting the Landlord') originated in Hubei Province and surged across all of China in the 1990s–2000s via online game portals into one of the most-played card games on Earth—with hundreds of millions of players and official national tournaments.",
        funFacts = listOf(
                "Literally 'Fighting the Landlord', Dou Dizhu originated in Hubei province in central China during the 1980s and grew into China's #1 most played card game—with hundreds of millions of players and televised national tournaments!",
                "Its lively three-player 'one Landlord vs. two Peasants' drama mirrors folk storytelling traditions from rural China."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "durak" to GameHistoryAndLore(
        originPeriod = "Late 18th / Early 19th Century",
        originRegion = "Russia & Eastern Europe",
        history = "Durak ('The Fool') emerged in late-18th-century Russia as a folk pastime before rising to become the single most universally played card game across Russia and the post-Soviet states, played with a 36-card stripped deck (6–A).",
        funFacts = listOf(
                "Meaning 'Fool' in Russian, Durak emerged in early-19th-century Russia and became the most popular card game across the entire former Soviet Union—played everywhere from Moscow parks to Trans-Siberian train compartments!",
                "Unlike Western games that crown a winner, Durak humorously crowns the lone last loser—who carries the playful title of 'Durak' (Fool) into the next deal."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "four-seasons-climbing" to GameHistoryAndLore(
        originPeriod = "1991 Tradition",
        originRegion = "Switzerland & East Asia (from Chinese Zheng Shangyou)",
        history = "Inspired by traditional Nanjing/East Asian partnership climbing games and refined in 1991 into a 56-card four-player partnership classic, Four-Seasons Climbing adds four iconic special cards (Start-1, Partner Relay, Wild Phoenix, and High Dragon) plus pre-deal 1-card passing to each seat.",
        funFacts = listOf(
                "Climbing card games—where players beat prior combos until everyone passes—originated in China (like Zheng Shangyou) and became East Asia's dominant modern card-game genre.",
                "Their distinctive 'bomb' combos and shifting control rhythm inspired dozens of celebrated regional classics from Tokyo to Ho Chi Minh City."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "palace-castle" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "Northern Europe & Global Backpacker Circuit",
        history = "Known across continents as Palace, Castle, Karma, Shed, or Shithead, this 3-tier shedding game (hand + 3 face-up + 3 blind face-down cards) evolved from Scandinavian Vändtia and spread worldwide in the 1980s–1990s among travelers and hostels.",
        funFacts = listOf(
            "Because your final 3 cards must be played completely blind, even a dominant leader can be forced to pick up a 20-card discard pile on the very last turn!",
            "Across almost every variant worldwide, 2s reset the pile and 10s burn the entire stack out of play."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "yaniv" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "Israel (globalized via backpackers)",
        history = "Yaniv (a popular Hebrew given name—and reportedly named after a traveler who spread the rules) originated in Israel and became a beloved international hostel and café game across South America, India, Nepal, and Europe.",
        funFacts = listOf(
                "Named after an Israeli backpacker who helped popularize it in the late 20th century, Yaniv became the quintessential Israeli travel and army-service card game—spreading to hostels across South America, India, and Southeast Asia!",
                "Its dramatic counter-call 'Assaf!' is named after a legendary rival player in Israeli travel lore who first sprung the ambush."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "switch-last-card" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "United Kingdom, Ireland, Australia & New Zealand",
        history = "Switch (also called Last Card in New Zealand and Black Jack in parts of Britain) is the Commonwealth's action-packed branch of the Crazy Eights / Mau-Mau family, layering Black Jacks/Kings (+5), Twos (+2), Eights (Skip), and Aces (Wild/Reverse) onto a standard 52-card pack.",
        funFacts = listOf(
            "In British 'Black Jack' Switch rules, a Black Jack forces the next player to draw 5 cards—unless they cancel it instantly with a Red Jack!",
            "Because almost every town in the UK, Ireland, and New Zealand has its own power-card map, Switch is the ultimate showcase for customizable House Rules."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "mau-mau" to GameHistoryAndLore(
        originPeriod = "1930s",
        originRegion = "Germany & Central Europe",
        history = "Germany's most ubiquitous family shedding game, Mau-Mau emerged in the 1930s alongside American Crazy Eights and spread across Poland (Makao), Czechia (Prší), Hungary (Makaó), and the Netherlands (Pesten) using a 32-card Skat pack.",
        funFacts = listOf(
            "In traditional German rules, forgetting to say 'Mau' when playing your second-to-last card costs two penalty cards—and finishing with a Wild Jack lets you shout 'Mau-Mau!' for double points.",
            "The Czech version 'Prší' ('It's Raining') uses the exact same 32-card German-suited pack with 7=+2, Ace=Skip, and Ober=Wild."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "mao" to GameHistoryAndLore(
        originPeriod = "Mid–Late 20th Century",
        originRegion = "Europe & North America (University Campuses)",
        history = "Mao is a cult-classic metagame variant of Mau-Mau popularized across European and North American universities in the 1960s–1980s: newcomers are told 'the only rule I can tell you is this one' and must deduce hidden rules solely from penalty cards.",
        funFacts = listOf(
                "Mao is a famous underground campus cult game that spread across European and American universities in the 1970s and 1980s, where new players must deduce secret rules strictly by trial and penalty.",
                "Its name plays on the German card game Mau-Mau (and sometimes humorously nods to authoritarian rule-making), turning every table into a secret society."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "guan-dan" to GameHistoryAndLore(
        originPeriod = "c. 1970s → 2020s National Boom",
        originRegion = "Huai'an, Jiangsu Province (China)",
        history = "Created around 1970 by four villagers in Huai'an, Jiangsu Province by fusing older Chinese climbing games (Paodekuai and Baifen), Guan Dan ('Throwing Eggs') became a nationwide Chinese phenomenon in the 2020s—earning official rules from China's General Administration of Sport in 2022 and showcase status at the 2023 National Mind Sports Games.",
        funFacts = listOf(
            "In 2016, Huai'an seated 2,992 Guan Dan players simultaneously to set a Guinness World Record for the largest live card-game tournament!",
            "Its two Heart cards of the current level rank act as wildcards, allowing explosive 4-to-8-card Bombs and Straight-Flush Bombs ('Throwing Eggs')."
        ),
        sources = listOf(HistoricalSources.SCMP_GUANDAN, HistoricalSources.PAGAT_MAIN)
    ),
    "west-african-shapes" to GameHistoryAndLore(
        originPeriod = "1935 (UK) → Mid-20th Century (West Africa)",
        originRegion = "Nigeria, Ghana & West Africa",
        history = "Originally designed in 1935 in England by William Henry Storey with a distinctive 54-card five-symbol deck (Circles, Triangles, Crosses, Squares, Stars plus five Wild 20s), this matching-shedding format took deep cultural root in Nigeria and West Africa, where it evolved its celebrated Pick-2, Pick-3, Hold-On, Suspension, and General Market House Rules.",
        funFacts = listOf(
                "West African shape-and-number shedding games—inspired by the beloved Nigerian classic 'Whot!' originally created by William Henry Storey in 1935 Britain—became Nigeria's national family card game!",
                "With its iconic five symbols (Circles, Triangles, Crosses, Squares, and Stars), Whot-style play is a nostalgic childhood rite of passage across Lagos, Abuja, and Accra."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.WOPC)
    ),
    "kenyan-kadi" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "Kenya & East Africa",
        history = "Kadi (Swahili for 'Cards') is Kenya's hugely popular, fiercely strategic national shedding game—played across schools, universities, matatu stages, and homes with a 54-card pack including both Jokers.",
        funFacts = listOf(
                "Kadi (from Swahili for 'Cards') is Kenya's beloved fast-paced shedding game—a fixture of Nairobi matatu lounges, university hostels, and East African family holidays.",
                "Its signature final warning shout—'Niko Kadi!' ('I'm on my last card!')—is recognized instantly by card players across Kenya and Tanzania."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "skitgubbe" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Sweden & Scandinavia",
        history = "Skitgubbe (along with its close cousin Vändtia, the direct ancestor of Palace/Castle) is a cherished Swedish two-phase card game combining a 1-vs-1 trick-collection opening phase with a ruthless Durak-like trick-beating shedding finale.",
        funFacts = listOf(
            "In Phase 1 you actually WANT to win bad cards—Wait: no, you fight to collect high trumps and strong cards from the stock to prepare for Phase 2's brutal survival battle!",
            "Just like Russian Durak, Skitgubbe crowns no champion—only the sole unlucky loser left holding cards at the end."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "capsa-banting" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "Indonesia",
        history = "Capsa Banting ('Slamming Thirteen'—from Hokkien 'cap sa', meaning 13) is Indonesia's high-energy regional cousin of Hong Kong Big Two, famed for players dramatically slamming winning combos onto the table.",
        funFacts = listOf(
                "Known across Indonesia as 'Capsa Banting' (literally 'Slam Thirteen'—referring to how eagerly players slam winning combos onto the table!), it adapted Cantonese Big Two into an Indonesian neighborhood staple.",
                "Its lively street-table energy makes it one of Southeast Asia's most social four-player card games."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),

    // --- Rummy & Melding (16) ---
    "gin-rummy" to GameHistoryAndLore(
        originPeriod = "1909",
        originRegion = "Brooklyn, New York (United States)",
        history = "Gin Rummy has one of the best-documented origin stories in card history: it was invented in 1909 at the Knickerbocker Whist Club in New York by Elwood T. Baker and his son C. Graham Baker as a faster, sharper two-player cousin of Knock Rummy. Hollywood stars turned it into a massive craze during the 1940s.",
        funFacts = listOf(
            "The name 'Gin' was a playful pun on 'Rum' (Rummy)—Graham Baker suggested naming their new game after another spirit!",
            "A 1947 U.S. survey found that more Americans learned Gin Rummy during World War II than several other major card games combined."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.GUARDIAN_CARDS, HistoricalSources.PAGAT_RUMMY)
    ),
    "classic-rummy-500" to GameHistoryAndLore(
        originPeriod = "Early 20th Century",
        originRegion = "United States (from Mexican Conquián)",
        history = "Straight Rummy and Rummy 500 (500 Rum / Pinochle Rummy) grew directly out of Mexican Conquián in the early 1900s, introducing the iconic 'deep discard-pile pickup' where players can scoop buried discards as long as they immediately meld the deepest card taken.",
        funFacts = listOf(
            "In Rummy 500, cards left in your hand subtract from your melded score when someone goes out—so hoarding high Aces and Kings hoping for a big meld can backfire spectacularly!",
            "David Parlett notes that Rummy is less a single game than a vast family tree with hundreds of living household variations."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_RUMMY, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "tonk" to GameHistoryAndLore(
        originPeriod = "1930s–1940s",
        originRegion = "United States",
        history = "Tonk (also called Tunk) emerged in the 1930s–1940s American South and Midwest as a lightning-fast 5-card relative of Knock Rummy, becoming especially famous backstage among jazz and blues musicians!",
        funFacts = listOf(
                "Tonk (also spelled 'Tunk') blossomed in the American South in the early 20th century—even inspiring Duke Ellington's 1940 jazz composition 'Tonk'!",
                "Famous among traveling blues and jazz musicians of the 1930s and 1940s, Tonk remains a fast, fiercely competitive staple of barbershops and community clubs."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "canasta" to GameHistoryAndLore(
        originPeriod = "1939",
        originRegion = "Montevideo, Uruguay",
        history = "Canasta ('Basket' in Spanish) was invented in 1939 at the Jockey Club in Montevideo, Uruguay by attorney Segundo Sánchez Santos and his Bridge partner, architect Alberto Serrato, who wanted a partnership game as engaging as Bridge yet quicker to play. Reaching New York in 1948, it sparked the biggest card-game craze of the 1950s.",
        funFacts = listOf(
            "In 1950–1951, Canasta briefly outsold Contract Bridge in playing-card sales across the United States and Britain!",
            "The game's signature 7-card set ('Canasta') scores +500 if pure/natural (Red) and +300 if mixed with wilds (Black)."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.GUARDIAN_CARDS, HistoricalSources.PAGAT_RUMMY)
    ),
    "indian-rummy" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "India & South Asia",
        history = "Indian Rummy (13-Card Rummy / Paplu) evolved from Celebes Rummy and Gin Rummy into India's most widely played melding game, distinguished by its mandatory 'Pure Sequence' (natural run with zero wilds) and cut-card dynamic Joker.",
        funFacts = listOf(
            "The Supreme Court of India famously ruled in 1968 (State of Andhra Pradesh v. K. Satyanarayana) that 13-card Rummy is predominantly a 'game of skill' rather than mere chance!",
            "Because a random card is cut face-up at Deal start to designate that rank as wild across all suits, every Deal reshapes which cards are valuable."
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "contract-rummy" to GameHistoryAndLore(
        originPeriod = "1930s",
        originRegion = "United States & International",
        history = "Contract Rummy (also known as Shanghai Rummy, Progressive Rummy, or Liverpool Rummy) was popularized in the 1930s (with early rules published by Ely Culbertson), organizing a Match into escalating rounds where every Deal requires a tougher fixed contract of Sets and Runs.",
        funFacts = listOf(
            "Its multi-round progressive-contract structure directly inspired both Caribbean Kalooki and modern commercial phase-melding card games.",
            "In Shanghai Rummy rules, players can 'buy' unwanted discards out of turn by taking a penalty card from the stock."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_RUMMY)
    ),
    "mahjong-card-rummy" to GameHistoryAndLore(
        originPeriod = "19th Century (Qing Dynasty) → 20th Century",
        originRegion = "Lower Yangtze Region, China",
        history = "Mahjong crystallized in mid-19th-century China out of centuries-old Chinese money-suited paper playing cards (Madiao and Khanhoo—three suits of Coins/Circles, Strings/Bamboos, and Myriads/Characters!). Card-pack editions of Mahjong (136 or 144 cards) bring the full Pung/Chow/Wind/Dragon meld game back to its paper-card roots.",
        funFacts = listOf(
            "Historians including David Parlett note that European and American Rummy games likely share deep evolutionary roots with Chinese draw-and-meld card games like Khanhoo and Mahjong!",
            "A full 136-card Mahjong card pack contains 4 copies each of 1–9 in three suits (108 cards), 4 Winds × 4 (16), and 3 Dragons × 4 (12)."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.BRITANNICA_CARD_GAME, HistoricalSources.IPCS)
    ),
    "chinchon" to GameHistoryAndLore(
        originPeriod = "Late 19th / Early 20th Century",
        originRegion = "Spain, Argentina & Uruguay",
        history = "Chinchón (known as Conga in Uruguay and La Conga in parts of Argentina) is the beloved Spanish-deck 7-card cousin of Gin Rummy, played across Spain and the River Plate region with 40- or 48-card Latin-suited packs.",
        funFacts = listOf(
            "Melding all 7 cards in a single unbroken same-suit straight is called a 'Chinchón'—which in most traditional tables wins the ENTIRE Match on the spot regardless of points!",
            "Closing a hand with zero deadwood subtracts 10 points (-10) from your cumulative penalty total."
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "buraco" to GameHistoryAndLore(
        originPeriod = "1940s–1950s",
        originRegion = "Uruguay & Brazil → Italy (Burraco)",
        history = "Born in Uruguay and Brazil in the 1940s as a streamlined Canasta cousin emphasizing suited runs as well as sets, Buraco crossed the Atlantic to Italy in the 1980s (as Burraco), where it exploded into one of Italy's largest tournament card games with its own national federation (FIBur).",
        funFacts = listOf(
            "Its signature twist is the 'Morto' (or 'Pozzetto' in Italy): two face-down 11-card reserve pots—you cannot win a Deal until you empty your first hand, pick up a Morto, build a 7-card Canastra, and empty that hand too!",
            "In Brazil and Italy, Clean 7-card Canastras (zero wilds) score +200 while Dirty Canastras score +100."
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "kalooki" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "Jamaica, Caribbean & United Kingdom",
        history = "Kalooki (also spelled Kaluki) became the iconic social Contract Rummy of Jamaica, the wider Caribbean, and British-Caribbean communities, evolving from progressive Contract Rummy with strict rules forbidding two wild cards from standing adjacent in a run.",
        funFacts = listOf(
            "Going out in a single turn without having laid down any prior melds—a 'Super Kalooki'—doubles every opponent's penalty points!",
            "Popular variants include 9-Card Kalooki (the classic Jamaican standard) and 13-Card 'Super Kalooki'."
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "five-star-rummy" to GameHistoryAndLore(
        originPeriod = "1938 (5-Suit Packs) & 1996 Tradition",
        originRegion = "United States & United Kingdom",
        history = "Five-suit playing cards first sparked a brief 1938 transatlantic sensation (adding green 'Eagles' in the U.S. and 'Royals/Crowns' in the U.K. for Five-Suit Bridge). Five-Star Progressive Rummy pairs a 65-card five-suit pack (adding Stars ★) with an 11-round progressive wild-rank ladder from 3 cards up to 13 cards.",
        funFacts = listOf(
            "In 1938, Viennese physician Dr. Walter Marseille helped spark the famous five-suit Bridge craze—and King George VI even bought two five-suit packs at the British Industries Fair!",
            "Having a 5th suit makes 3-of-a-kind sets easier to complete while keeping same-suit runs tight and strategic."
        ),
        sources = listOf(HistoricalSources.GUARDIAN_CARDS, HistoricalSources.PAGAT_RUMMY, HistoricalSources.IPCS)
    ),
    "michigan-rummy" to GameHistoryAndLore(
        originPeriod = "Early 20th Century",
        originRegion = "Midwestern United States",
        history = "Despite its name, Michigan Rummy (also known as Michigan, Boodle, or commercial Tripoley) is actually a sequence-shedding Stops game descended from 18th-century British Pope Joan and Newmarket—adding a Play-Chips betting mat with 5 'boodle' pay cards.",
        funFacts = listOf(
                "Michigan Rummy (also sold commercially as 'Tripoli' and 'Rummoli' in Canada) became a Midwest and Canadian holiday classic in the early 20th century, played around circular felt mats piled with pennies or chips.",
                "It uniquely fuses 19th-century European Pope Joan and Newmarket stops with American Rummy traditions."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "scala-40" to GameHistoryAndLore(
        originPeriod = "Post-WWI (1920s)",
        originRegion = "Italy",
        history = "Scala 40 ('Sequence of 40') emerged in Italy after World War I as an elegant double-deck (108-card) cousin of Hungarian/German Rommé and French Rami, becoming a staple of Italian cafés and family gatherings.",
        funFacts = listOf(
                "Scala 40 (literally 'Run of 40') emerged in Italy after World War I as an Italian adaptation of American Rummy and quickly became Italy's #1 family melding game.",
                "Played across Italian beaches, cafés, and Christmas tables for over a century, it even spawned regional cousins like Machiavelli and Burraco."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "hand-and-foot" to GameHistoryAndLore(
        originPeriod = "1970s–1980s",
        originRegion = "North America",
        history = "Hand and Foot evolved in North America during the 1970s from Canasta and Uruguayan Buraco, scaling up to 4–6 full decks so every player starts with TWO 11-card piles: a 'Hand' played first, followed immediately by a secret face-down 'Foot'.",
        funFacts = listOf(
            "A full 6-player Hand and Foot table shuffles 6 or 7 complete 54-card packs together—over 320 cards in one giant shoe!",
            "Unlike classic Canasta, players cannot go out until they have completed BOTH a Clean (Red) 7-card Book and a Dirty (Black) 7-card Book."
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "continental-rummy" to GameHistoryAndLore(
        originPeriod = "1930s–1950s",
        originRegion = "Global (Europe, Latin America & North America)",
        history = "Continental Rummy (widely called 'May I?' in North America and Carioca in Chile) is the classic multi-deck progressive Contract Rummy whose polite out-of-turn 'May I?' discard-claiming rule keeps every player glued to every single discard.",
        funFacts = listOf(
            "If you call 'May I?' for a card discarded to another player and they decline it, you claim the discard PLUS one extra penalty card from the stock—often exploding your hand to 18+ cards!",
            "Across Chile and Argentina, its beloved 108-card cousin Carioca adds exotic final-round contracts like 'Escalera Real' (a full 13-card run)."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_RUMMY)
    ),
    "conquian" to GameHistoryAndLore(
        originPeriod = "Mid-19th Century (documented 1857)",
        originRegion = "Mexico & American Southwest",
        history = "Documented in Mexico City as early as 1857 (and described in 1887 in Texas by R.F. Foster), Conquián (from Spanish '¿con quién?'—'with whom?') is universally recognized by card historians as the direct ancestor of the entire modern Rummy family!",
        funFacts = listOf(
            "Unlike modern Rummy, Conquián has a ruthless 'forcing' rule: if you discard a card that legally fits onto your opponent's table melds, you can FORCE them to pick it up and discard something else!",
            "Played with a 40-card Spanish deck (omitting 8s, 9s, 10s), a 7 connects directly to a Knave (Sota) in runs."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.WOPC, HistoricalSources.PAGAT_RUMMY)
    ),
    "omaha-hi-lo" to GameHistoryAndLore(
        originPeriod = "1980s (Las Vegas, following Omaha's 1982 debut)",
        originRegion = "United States (Nevada)",
        history = "Omaha Hi-Lo Eight-or-Better ('Omaha/8') grew out of Omaha Hold'em after Robert Turner introduced 4-card Omaha at the Golden Nugget in Las Vegas in 1982, quickly becoming a staple of the World Series of Poker and mixed H.O.R.S.E. tournaments.",
        funFacts = listOf(
                "Omaha Hi-Lo (known in casinos as 'Omaha 8-or-Better' or simply 'O8') exploded in California card rooms and Las Vegas tournaments in the late 1980s.",
                "Because splitting pots rewards disciplined starting-hand selection, it became a cornerstone of the World Series of Poker's H.O.R.S.E. championship."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "three-card-brag" to GameHistoryAndLore(
        originPeriod = "16th–18th century (first published rules in Hoyle's 1751 Treatise)",
        originRegion = "United Kingdom",
        history = "Three-Card Brag evolved from Tudor England's 'Primero' and 'Post and Pair', becoming 18th-century Britain's premier vying and bluffing game—and the direct ancestor of both American Poker and South Asia's Teen Patti!",
        funFacts = listOf(
            "In Three-Card Brag, three Threes (a 'Prial of Threes') outranks even three Aces—echoing 16th-century Primero's special status for the Three!",
            "A 'Blind' player bets only half as much as a 'Seen' player and cannot be forced to show until they choose to look or pay to See."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.HOYLE_1742)
    ),
    "guts-poker" to GameHistoryAndLore(
        originPeriod = "Mid-20th century",
        originRegion = "North America",
        history = "Guts is a famously dramatic American home-game vying showdown—often played as a fast 2-card or 3-card dealer's-choice round—famous for its exponential pot-matching rule when multiple confident players refuse to drop.",
        funFacts = listOf(
                "Guts became a notorious high-adrenaline staple of American military barracks, frat houses, and frontier-style home poker nights in the mid-20th century.",
                "Its name comes straight from the nerve required to stay 'In'—where a single misjudged showdown can force you to match the entire pot."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "zheng-shangyou" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (from Chinese Climbing family)",
        originRegion = "China",
        history = "Zheng Shangyou (爭上游, 'Striving for the Upstream', also widely played as Pao De Kuai / 'Run Fast') is one of China's foundational 52-card climbing games and a direct parent of modern Dou Dizhu and Guan Dan.",
        funFacts = listOf(
                "Literally 'Striving to Go Upstream' in Mandarin—a classic Chinese idiom for aiming high—Zheng Shangyou is the historical Chinese grandfather of modern climbing games like Dou Dizhu and Big Two!",
                "Popularized across China in the mid-20th century, its core climb-and-pass mechanic reshaped card gaming across all of East Asia."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "agonia-greek" to GameHistoryAndLore(
        originPeriod = "20th century (Greek branch of the Crazy Eights / Mau-Mau family)",
        originRegion = "Greece & Cyprus",
        history = "Agonia (Αγωνία, literally 'Suspense' or 'Agony') is Greece and Cyprus's signature family shedding card game, combining classic suit/rank matching with crisp tactical action cards (7, 8, 9, and Ace) and cumulative penalty scoring to 50.",
        funFacts = listOf(
                "Meaning 'Agony' or 'Suspense' in Greek, Agonia is Greece's most popular Crazy Eights / Mau-Mau cousin—played at tavernas, ferry crossings, and family holidays across the Aegean.",
                "Its dramatic name playfully captures the nerve-wracking moment when a player sits on one card waiting to dodge a sudden draw penalty."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "pusoy-dos" to GameHistoryAndLore(
        originPeriod = "Late 20th century (Filipino adaptation of Cantonese Big Two)",
        originRegion = "Philippines",
        history = "Pusoy Dos (meaning 'Poker Two' in Tagalog/Filipino) adapted Cantonese Big Two (Cho Dai Di) into the Philippines' most universally played social climbing game, featuring its own signature Filipino suit ranking where Diamonds outrank all other suits.",
        funFacts = listOf(
            "Unlike Hong Kong Big Two (where Spades are highest), classic Pusoy Dos ranks suits Clubs < Spades < Hearts < Diamonds—making the 2 of Diamonds (2♦) the undisputed king of the deck!",
            "Players can win a 5-card Straight starting from A-2-3-4-5 or 2-3-4-5-6 depending on regional house rules."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "samba-canasta" to GameHistoryAndLore(
        originPeriod = "1951 (South America & United States, during the Canasta craze)",
        originRegion = "Uruguay, Argentina & United States",
        history = "Born at the height of the 1949–1951 Canasta boom (which began in Montevideo, Uruguay), Samba added a third 54-card deck (162 cards!) and introduced 7-card natural same-suit sequences ('Sambas') worth an exhilarating 1,500 points.",
        funFacts = listOf(
                "Born during the worldwide 1950 Canasta craze—named after the lively Brazilian Samba dance to match Canasta's Uruguayan roots—Samba added three decks and 7-card suit runs to Canasta!",
                "During the early 1950s, Samba and Bolivia rivaled Contract Bridge in American and South American parlor clubs."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_RUMMY)
    ),
    "oklahoma-gin" to GameHistoryAndLore(
        originPeriod = "1940s–1950s (American Gin Rummy club era)",
        originRegion = "United States",
        history = "Oklahoma Gin became the gold-standard tournament and club variation of Elwood Baker's 1909 Gin Rummy by making the initial flipped upcard dynamically determine each Deal's Knock limit and double-scoring Spade Deals.",
        funFacts = listOf(
                "Oklahoma Gin swept American country clubs and Hollywood studios in the 1940s, becoming the preferred high-action tournament variant of classic Gin Rummy.",
                "Despite its name, card historians note it was popularized across New York and California gin clubs rather than Oklahoma—echoing a playful American trend of naming card variants after states."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_RUMMY)
    ),
    "machiavelli-rummy" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (World War II / post-war Italy)",
        originRegion = "Italy",
        history = "Named after Renaissance Florentine strategist Niccolò Machiavelli, this beloved Italian double-deck rummy game pioneered free table-meld rearrangement—the same spatial puzzle mechanic later popularized worldwide by tile rummy games!",
        funFacts = listOf(
                "Named after Renaissance Florentine political thinker Niccolò Machiavelli—celebrating its cunning, scheming table rearrangements!—this Italian classic evolved from Scala 40 during World War II.",
                "Its ingenious 'rearrange any meld on the table' mechanic also inspired the worldwide tile game Rummikub."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "seven-card-stud-hi-lo" to GameHistoryAndLore(
        originPeriod = "1970s–1980s (classic American Poker rooms & WSOP)",
        originRegion = "United States",
        history = "Seven-Card Stud Hi-Lo Eight-or-Better ('Stud/8') pairs traditional Seven-Card Stud's exposed-card memory battle with split-pot lowball strategy, forming the 'E' in the world-famous H.O.R.S.E. championship rotation.",
        funFacts = listOf(
                "Seven-Card Stud Hi-Lo (Eight-or-Better) became a beloved fixture of Atlantic City and Las Vegas mixed-game tables in the 1980s and serves as the final 'E' in championship H.O.R.S.E. poker.",
                "Because players see four of every opponent's cards face up, it is prized by veteran card players as one of poker's richest memory puzzles."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "island-stud" to GameHistoryAndLore(
        originPeriod = "1980s (Aruba & Caribbean resorts)",
        originRegion = "Caribbean & Latin America",
        history = "Popularized across Aruba and Caribbean resorts in the late 1980s (reportedly adapted from a 5-card Stud home game), Island Five-Card Stud pairs classic 5-card Poker hand rankings with a crisp single-decision Raise-or-Fold showdown against a qualifying Ace-King Dealer.",
        funFacts = listOf(
            "Mathematically, the classic optimal strategy rule is simple: always Raise with any Pair or better, always Fold less than A-K, and Raise A-K when your third card matches or beats the Dealer's upcard!",
            "A Royal Flush pays an eye-popping 100-to-1 bonus on the Raise wager!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "in-between-yablon" to GameHistoryAndLore(
        originPeriod = "20th century (evolved from 19th-century Red Dog / Acey-Deucey)",
        originRegion = "North America",
        history = "In-Between (also called Yablon, Maverick, or Sheets) is the lively home-game pot-betting sibling of Red Dog, famous for letting bold players shout 'Pot!' on wide spreads—while risking a dreaded double-bet fine whenever the 3rd card hits a post.",
        funFacts = listOf(
                "Known as 'Acey-Deucey' among U.S. Navy sailors, 'Red Dog' in casinos, and 'Yablon' in 19th-century European parlors, In-Between is a direct cousin of the historic French game Pharoah (Faro).",
                "Its breezy 'bet whether the next card falls in between' suspense made it a favorite shipboard and home-game icebreaker for over a century."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "bouillotte" to GameHistoryAndLore(
        originPeriod = "Late 18th century (French Revolution & First Empire)",
        originRegion = "France",
        history = "Bouillotte (literally 'boiling kettle', evolved from 16th-century Brelan) became the signature gambling and salon vying game of Revolutionary and Napoleonic France—and an influential European cousin of American Poker!",
        funFacts = listOf(
                "Bouillotte was the sensational Parisian gambling craze of the French Revolution and Napoleonic era—so fashionable that 18th-century French cabinetmakers crafted special round marble-topped 'bouillotte tables' and brass lamps just for playing it!",
                "Historians recognize Bouillotte (alongside French Poque and Persian As-Nas) as a vital European ancestor of modern Poker."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "daifugo-tycoon" to GameHistoryAndLore(
        originPeriod = "1970s (Japan, related to Chinese Zheng Shangyou & Western President)",
        originRegion = "Japan",
        history = "Daifugō ('Grand Millionaire')—also known as Daihinmin ('Grand Pauper') or Tycoon—is Japan's most widely played social climbing card game, famous for hundreds of inventive regional rules led by the 4-of-a-kind 'Revolution' (Kakumei)!",
        funFacts = listOf(
                "Known in Japan as 'Daifugō' ('Grand Millionaire') or 'Daihinmin' ('Grand Pauper'), this wildly popular climbing game swept Japanese schools in the 1970s and later inspired Western 'President' and 'Scum'.",
                "Japanese players invented dozens of colorful regional house rules—like '8-Cut' (Hachi-giri) and 'Revolution' (Kakumei)—so every Japanese prefecture plays its own signature flavor."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "ocho-loco" to GameHistoryAndLore(
        originPeriod = "20th century (Spanish & Latin American Crazy Eights tradition)",
        originRegion = "Latin America & Spain",
        history = "Ocho Loco ('Crazy Eight') is the vibrant Latin American and Spanish evolution of 1930s Crazy Eights, layering stackable +2 Twos, Skip Jacks, and Reverse Aces over a standard 52-card pack (or 48-card Spanish pack).",
        funFacts = listOf(
            "Across Mexico, Colombia, and Argentina, players must announce '¡Última Carta!' when dropping to 1 card—or draw 2 penalty cards if caught!",
            "Ocho Loco directly inspired the commercial 4-color action shedding wave of the 1970s while remaining playable with any ordinary deck."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "macau-polish" to GameHistoryAndLore(
        originPeriod = "Mid-20th century",
        originRegion = "Poland & Central Europe",
        history = "Makao is Poland's beloved everyday action-shedding game—a turbo-charged relative of German Mau-Mau—known for its dramatic 'War Kings' (K♥ sends +5 forward, K♠ sends +5 BACKWARD!) and Jack rank demands.",
        funFacts = listOf(
                "Named after the historic port of Macau, Polish Makao became Poland's #1 family and youth shedding game in the 20th century—played on school trips, beaches, and family holidays nationwide.",
                "Shouting 'Makao!' on your next-to-last card (and 'Po Makale!' on victory) is a nostalgic shared memory for generations of Polish players."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "scum-warlords" to GameHistoryAndLore(
        originPeriod = "1970s–1980s (North American college & club adaptation of Daifugō)",
        originRegion = "North America",
        history = "Warlords & Scumbags (also known as President or Capitalism) took Japanese Daifugō's hierarchical climbing engine across North American campuses, adding instant 4-of-a-kind pile clears ('Bombs') and rank-matching skips.",
        funFacts = listOf(
                "Adapted from Japanese Daifugō into English-speaking high schools and college dorms during the 1980s, President / Scum became a staple of campus lounges worldwide.",
                "Its social-ladder seating hierarchy—from President down to Vice-Scum and Scum—turns consecutive deals into a hilarious miniature comedy of status."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "hollywood-gin" to GameHistoryAndLore(
        originPeriod = "1940s (Hollywood film studios & Beverly Hills card clubs)",
        originRegion = "United States (California)",
        history = "Hollywood Gin was popularized by golden-age Hollywood actors, directors, and writers in the 1940s who wanted longer, higher-drama Gin Rummy sessions—creating a clever 3-column scorecard where every Deal feeds up to three games simultaneously!",
        funFacts = listOf(
                "Hollywood Gin was invented in 1940s Beverly Hills and Hollywood film-studio lounges—where movie stars, directors, and writers like Groucho Marx and Lucille Ball played marathon Gin matches between takes!",
                "Its iconic three-column score sheet let players run three overlapping games simultaneously for nonstop Hollywood drama."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_RUMMY)
    ),
    "remigio-spanish" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Spanish double-deck Rummy tradition)",
        originRegion = "Spain",
        history = "Remigio is Spain's premier double-deck (108-card) social Rummy game, closely linked to Chinchón and Gin Rummy, distinguished by its dramatic 'all-at-once' showdown where players hide their melds in hand until they can lay down all 10 cards together!",
        funFacts = listOf(
                "Remigio—a humorous Spanish folk adaptation of the English word 'Rummy' (turning it into the Spanish first name Remigio!)—is Spain's classic 10-card family melding game.",
                "Played across Spain for decades with two standard decks, it holds the same warm holiday-table place that Scala 40 enjoys in Italy."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "bolivia-canasta" to GameHistoryAndLore(
        originPeriod = "1951–1952 (peak of the South American Canasta craze)",
        originRegion = "South America & United States",
        history = "Created right after Samba during the early-1950s Canasta boom, Bolivia expanded triple-deck (162-card) Canasta with Escaleras (7-card natural sequences) AND the breathtaking 2,500-point 'Bolivia'—a 7-card Canasta built ENTIRELY out of wild Twos and Jokers!",
        funFacts = listOf(
                "Created during the explosive 1950s South American Canasta boom—named after Bolivia alongside its cousins Uruguay, Samba, and Argentine Canasta—Bolivia elevated Canasta into a grand three-deck spectacle.",
                "Its wild-card 'Bolivia' meld became the crown jewel of mid-century American and Latin American afternoon card clubs."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_RUMMY)
    ),
    "andar-bahar" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Southern India / Bengaluru & Karnataka)",
        originRegion = "South Asia (India)",
        history = "Andar Bahar (Hindi for 'Inside / Outside', also known as Katti in Karnataka and Mangatha in Tamil Nadu) is South India's timeless single-deck prediction game—played with rapid alternating deals until the rank of the middle 'Joker' card appears.",
        funFacts = listOf(
            "The side that receives the first dealt card holds a slight mathematical edge (~51.5% vs. 48.5%), which is why traditional tables balance payouts across both sides!",
            "A complete round averages only ~13 cards dealt and finishes in seconds, making it a staple festive social game across India."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "dhumbal-jhyap" to GameHistoryAndLore(
        originPeriod = "20th century (Himalayan South Asia)",
        originRegion = "Nepal & Northern India",
        history = "Dhumbal (also called Jhyap or Yaniv's Himalayan cousin!) is Nepal's ultra-popular 5-card shedding and low-hand showdown game, played everywhere from Kathmandu tea shops to trekking lodges across the Himalayas.",
        funFacts = listOf(
                "Known across Nepal as 'Dhumbal' or 'Jhyap'—and celebrated alongside Call Break during Nepal's Dashain and Tihar festivals—it shares close folk-game kinship with Israeli Yaniv and Indian Dhumbal.",
                "The joyful call 'Jhyap!' (meaning a clean strike or sudden finish) brings lively laughter to Himalayan tea-house tables."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "matatu-uganda" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (East African Crazy Eights / Switch family)",
        originRegion = "Uganda & East Africa",
        history = "Matatu (named after East Africa's iconic shared minibuses!) is Uganda's national 7-card shedding card game, distinguished by its face-up 'Kikopo' Cutter trump card that can dramatically halt a round early via the 7 of the Cutter suit.",
        funFacts = listOf(
                "Named after Uganda's iconic minibuses ('matatus')—capturing the fast, bustling rhythm of Kampala city life!—Matatu is Uganda's beloved national card game.",
                "Played with spirited local style across Ugandan homes and campuses, Matatu blends Crazy Eights action with a uniquely East African point-cut showdown."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "inter-cameroon" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Central & West African shedding tradition)",
        originRegion = "Cameroon & Central Africa",
        history = "Inter (also called 151 or Cent Cinquante-et-Un) is Cameroon and Central Africa's favorite social shedding card game, combining stackable +2 Sevens, Skip Aces, and Wild Jacks with an elimination threshold at 151 penalty points.",
        funFacts = listOf(
                "Inter (also known as 'Interrogatoire' or 'Check Games' in Francophone West and Central Africa) is a hugely popular modern Cameroonian card game played from Douala to Yaoundé.",
                "Its fast French-inspired table banter and dramatic wild-card chains make it a staple of Cameroonian youth culture."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "tuta-moroccan" to GameHistoryAndLore(
        originPeriod = "20th century (Moroccan 40-card Spanish-deck shedding classic)",
        originRegion = "Morocco (North Africa & Mediterranean)",
        history = "Hez2 (Moroccan Arabic for 'Pick Up Two!', also played as Carta or Ronda-family café games) is Morocco's universally loved 40-card Spanish-deck shedding game, pairing brisk matching play with stackable Twos, Skip Aces, and Wild Sevens.",
        funFacts = listOf(
            "Played with the traditional 40-card Moroccan/Spanish deck (Coins, Cups, Swords, Batons—no 8s or 9s), 7s take over the classic Wild Eight suit-changing role!",
            "Chaining three Twos in a row ('Hez 6!') is a signature café highlight across Casablanca, Marrakech, and Fez."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "chahar-barg-persian" to GameHistoryAndLore(
        originPeriod = "20th century (Iranian branch of the Mau-Mau / Crazy Eights family)",
        originRegion = "Iran",
        history = "Haft Khaj ('Seven of Clubs') is Iran's lively 52-card action shedding classic—a beloved family staple alongside Hokm and Pasur—giving special powers to 7s (+2), 8s (play again), Aces (skip), 10s (reverse), and Jacks (wild suit call).",
        funFacts = listOf(
                "Literally 'Four Cards' in Persian (also called 'Pasoor' or 'Haft-o-Chahar'—11), Chahar Barg is one of Iran's most cherished traditional two-player games, played over tea since the Qajar era!",
                "Like Egyptian Basra and Italian Scopa, Persian Pasoor preserves centuries of Silk Road and Mediterranean card-game heritage."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "marriage-nepali" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Himalayan evolution of 21-card Indian Rummy)",
        originRegion = "Nepal & Northern India",
        history = "Marriage is Nepal's celebrated 21-card triple-deck (156-card) Rummy epic—the undisputed centerpiece of Dashain and Tihar festival card nights—introducing a hidden 'Tiplu' wildcard indicator and 'Maal' treasure points.",
        funFacts = listOf(
                "Nepali Marriage is a beloved 21-card, three-deck rummy masterpiece played across Nepal and northern India—especially during the five-day Tihar festival of lights!",
                "Its name comes from holding the three consecutive 'Marriage' cards (the Tiplu wild card plus its lower and upper neighbors), celebrated as the luckiest combination at the table."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "hand-rummy-levant" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Levantine evolution of Rummy & Konkan)",
        originRegion = "Jordan, Lebanon, Syria & Palestine",
        history = "Hand (also known as Konkan) is the Levant's premier 108-card 14-card Rummy game—staple of Amman and Beirut cafés alongside Trix and Tarneeb—where players hold their entire 14-card hand secret until laying it down in a single triumphant sweep!",
        funFacts = listOf(
                "Simply called 'Hand' (borrowed from English) across Jordan, Lebanon, Syria, Palestine, and Egypt, this 14-card rummy classic is a cornerstone of Levantine café life alongside Trix.",
                "In Amman and Beirut cafés, players even play 'Hand Partnership' and 'Hand Saudi' with intricate scoring sheets that run late into the night."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "tranca-brazil" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Brazilian sibling of Buraco & Canasta)",
        originRegion = "Brazil",
        history = "Tranca (Portuguese for 'Lock' or 'Bolt') is Brazil's hugely popular 104-card 2v2 Rummy-Canasta classic, taking its name from the signature Black Three ('Três Preto') that locks ('tranca') the discard pile against sweeping!",
        funFacts = listOf(
                "Meaning 'Lock' or 'Bolt' in Portuguese—named for how a discarded 3 locks the discard pile!—Tranca is one of Brazil's most popular family and beachside card games.",
                "Closely related to Buraco and Canasta, Tranca has been a fixture of Brazilian Sunday family gatherings since the mid-20th century."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "pife-cacheta" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Brazilian 9-card Rummy classic)",
        originRegion = "Brazil",
        history = "Cacheta (also widely played across Brazil as Pife or Pif-Paf) is Brazil's fast-paced double-deck 9-card Rummy classic—famous for its flipped 'Vira' card that dynamically designates the next rank up of the same color as Wild!",
        funFacts = listOf(
                "Known as 'Pife' (or 'Pif-Paf') and 'Cacheta' across Brazil, this brisk 9-card rummy classic has been a Brazilian household staple for generations.",
                "Unlike slower multi-meld Canasta games, Pife's fast nine-card rhythm made it a favorite of Brazilian cafés, campgrounds, and family porches."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "manila-holdem" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Australian & Asia-Pacific stripped-deck Hold'em)",
        originRegion = "Australia & Global",
        history = "Manila Hold 'Em (often simply called 'Manila') became a staple of Australian casinos and home games decades before modern Short-Deck Hold'em—stripping all 2s through 6s to form a 32-card pack where players MUST use both hole cards!",
        funFacts = listOf(
                "Manila originated in Australia in the mid-20th century (despite its Philippine capital name!) and became a classic casino and pub poker game across Melbourne, Sydney, and Darwin.",
                "Played with a stripped 32-card pack (7 through Ace), it was an early pioneer of the short-deck community-card poker boom decades before Macau's 6+ Hold'em."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_POKER_HISTORY)
    ),
    "cincinnati-liz" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (American home-game community Poker classic)",
        originRegion = "United States (Midwest & Cincinnati)",
        history = "Cincinnati Liz (a wild-card variation of classic Cincinnati Poker) deals every player 5 private cards plus 5 face-down community cards revealed one at a time—with the 3rd (middle) community card turning its rank WILD for the entire table!",
        funFacts = listOf(
                "Cincinnati (and its colorful wild-card variant 'Lamebrain Pete' or 'Cincinnati Liz') became a beloved staple of mid-20th-century American 'Dealer's Choice' basement poker nights.",
                "Named after Cincinnati—home of the United States Playing Card Company—it helped popularize community-card poker long before Texas Hold'em dominated TV."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_POKER_HISTORY)
    ),
    "anaconda-poker" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (American home-game Dealer's Choice favorite)",
        originRegion = "United States",
        history = "Anaconda (affectionately nicknamed 'Pass the Trash' or 'Screw Your Neighbor Poker') is one of America's most beloved Dealer's Choice Poker games—combining 3 rounds of card-passing with dramatic 'roll-your-own' Stud reveals!",
        funFacts = listOf(
                "Nicknamed 'Anaconda' (or 'Pass the Trash') because the progressive card-passing and rolling reveals slowly squeeze the life out of weak hands like a giant constrictor!",
                "It became a cult favorite of American home-game Dealer's Choice nights from the 1960s onward."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_POKER_HISTORY)
    ),
    "bull-poker" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (American High-Low Stud home-game classic)",
        originRegion = "United States",
        history = "Bull Poker is a clever 7-card High-Low Stud game documented in Bicycle's Official Rules where every player begins with 3 face-down cards locked in permanent order—creating a dramatic reverse-Stud endgame as down cards flip one by one!",
        funFacts = listOf(
                "Known across China as 'Niu Niu' ('Bull-Bull' or 'Fight the Bull'), this fast five-card comparing game is immensely popular across Guangdong, Hong Kong, and Southeast Asian Lunar New Year tables.",
                "Its exuberant name celebrates landing a 'Bull-Bull' (two clean tens), traditionally regarded as a lucky omen during holiday gatherings."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_POKER_HISTORY)
    ),
    "go-boom" to GameHistoryAndLore(
        originPeriod = "20th century (classic American family trick-shedding game)",
        originRegion = "United States",
        history = "Go Boom bridges Crazy Eights and traditional trick-taking: players hold 7 cards and play tricks where matching EITHER the led suit OR the led rank is legal—drawing from the Stock until a playable card appears!",
        funFacts = listOf(
                "Go Boom is a classic 20th-century American children's and family card game documented in Bicycle Cards and Albert Morehead's classic Hoyle anthologies.",
                "Combining trick-taking follow-suit rules with Crazy Eights shedding, it has served generations of families as a cheerful bridge between Go Fish and adult trick games."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "page-one" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (popularized in America & Japan as 'Page One')",
        originRegion = "United States & Japan",
        history = "Page One is a brisk 4-card trick-shedding classic using a 53-card pack (standard 52 plus 1 unbeatable Joker) that became hugely popular both in Bicycle's rulebooks and across Japan!",
        funFacts = listOf(
                "Page One originated in Japan—where it is called 'Pēji Wan'—after American servicemen introduced Western trick-taking games in the late 1940s, blending them into a uniquely Japanese shedding game!",
                "Its playful English name comes from Japanese players calling out 'Page One!' when down to a single card, much like shouting 'Uno!'."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "hollywood-eights" to GameHistoryAndLore(
        originPeriod = "1940s–1950s (Hollywood multi-column scoring applied to Crazy Eights)",
        originRegion = "United States",
        history = "Hollywood Eights pairs the timeless rules of Crazy Eights with the 1940s Hollywood club scoring system made famous by Hollywood Gin—running three simultaneous 100-point games on one score sheet!",
        funFacts = listOf(
                "Crazy Eights itself was originally called 'Eights' or 'Swedish Rummy' in the 1930s before U.S. military slang ('Section 8' for eccentric behavior) gave us the famous name 'Crazy Eights' in the 1940s!",
                "Adding special power cards like 2s, Jacks, and Queens grew organically in North American neighborhood and family variants over the next half-century."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_PENGUIN)
    ),
    "arlington-rummy" to GameHistoryAndLore(
        originPeriod = "20th century (American multi-deck Rummy documented by Bicycle Cards)",
        originRegion = "United States",
        history = "Arlington is a distinctive 105-card (two 52-card decks + 1 Joker) 7-hand Rummy game published by Bicycle Cards—notable for having ZERO discard pile and letting players legally steal wild 2s and Jokers right out of opponents' melds!",
        funFacts = listOf(
                "Arlington Rummy is a classic mid-20th-century American home-game variant of Gin and Knock Rummy featured by card authorities like Sid Sackson and John Scarne.",
                "Like Oklahoma Gin and Hollywood Gin, it reflects the golden era of 1940s–50s American card-club creativity."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_RUMMY)
    ),
    "knock-rummy" to GameHistoryAndLore(
        originPeriod = "Early 1900s (also called Poker Rum; direct ancestor of Gin Rummy)",
        originRegion = "United States",
        history = "Knock Rummy (originally known as Poker Rum) swept New York clubs in the 1900s as the direct bridge between Classic Rummy and Elwood Baker's Gin Rummy—introducing concealed hands and the thrill of Knocking on ANY turn!",
        funFacts = listOf(
                "Knock Rummy (also called 'Poker Rum') was the direct 1900s stepping stone between original Rum and Elwood Baker's 1909 invention of Gin Rummy in Brooklyn, New York!",
                "Because players can knock on any turn without waiting to drop under 10 deadwood, it preserves the raw early-20th-century saloon energy of original Rum."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_RUMMY)
    ),
    "queen-city-rum" to GameHistoryAndLore(
        originPeriod = "20th century (named after Cincinnati, 'The Queen City'—home of Bicycle Cards!)",
        originRegion = "Cincinnati, Ohio, United States",
        history = "Queen City Rum takes its name from Cincinnati—the 'Queen City' where the United States Playing Card Company founded Bicycle Cards in 1885—flipping Rummy scoring upside down so the winner collects the point value of THEIR OWN melded hand from every opponent!",
        funFacts = listOf(
                "Named after Cincinnati—historically nicknamed 'The Queen City of the West' and headquarters of Bicycle Playing Cards!—Queen City Rum was documented in classic mid-century American Hoyle guides.",
                "Its blend of Rummy melding and low-hand scoring showcases the rich regional variety of 20th-century Midwest card rooms."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_RUMMY)
    ),
    "sviten-special" to GameHistoryAndLore(
        originPeriod = "2000s (born at Stockholm's legendary Sviten poker club; played in Quebec as Drawmaha)",
        originRegion = "Sweden & Canada",
        history = "Sviten Special (originating at Stockholm's famous Sviten club and popularized worldwide as Drawmaha) brilliantly fuses 5-Card Draw with 5-Card Omaha: after the Flop, every player gets ONE draw round to upgrade their 5 hole cards—splitting the showdown pot between the best 5-Card Draw hand AND the best Omaha hand!",
        funFacts = listOf(
                "Invented in Stockholm, Sweden in the 2000s at the legendary underground poker club 'Sviten' (Swedish for 'The Suite'), Sviten Special became Scandinavia's most famous original poker game!",
                "Now featured at major European poker festivals from Stockholm to Dublin, it marries Pot-Limit Omaha with Five-Card Draw in one unforgettable split-pot hybrid."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "follow-the-queen" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (classic American kitchen-table Dealer's Choice Stud)",
        originRegion = "United States",
        history = "Follow the Queen is arguably America's most famous wild-card 7-Card Stud game—featured across Pagat.com and classic Hoyle rulebooks—where Queens are always wild AND every new face-up Queen shifts the extra wild rank to the very next face-up card dealt!",
        funFacts = listOf(
                "Follow the Queen is one of the most iconic 'Dealer's Choice' wild-card games of 20th-century American kitchen-table poker nights.",
                "Its unpredictable shifting wild card—changing every time a fresh Queen lands face up—made it a legend of friendly Friday-night poker circles."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.BICYCLE_CARDS)
    ),
    "baseball-poker" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (classic American baseball-themed 7-Card Stud)",
        originRegion = "United States",
        history = "Baseball is America's timeless baseball-themed 7-Card Stud variant documented on Pagat.com and Bicycle Cards: 3s ('3 strikes') and 9s ('9 innings') are wild, drawing a face-up 3 forces you to match the pot or fold, and every face-up 4 ('4 balls = take a base!') awards a bonus card!",
        funFacts = listOf(
                "Created in early-20th-century America as a joyful tribute to 'America's Pastime', Baseball Poker maps baseball's sacred numbers straight onto the deck: 3s for three strikes, 9s for nine innings, and 4s for four balls (a walk)!",
                "It remains one of the most creative cultural crossovers between American sports folklore and traditional parlor poker."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.BICYCLE_CARDS)
    ),
    "iron-cross-poker" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (classic structured-board community Poker variant)",
        originRegion = "United States & Global",
        history = "Iron Cross (featured on Pagat.com's Community Card Poker variant pages) deals 5 community cards in a '+' cross shape (top, bottom, left, right, and center pivot)—challenging players to combine their hole cards with EITHER the horizontal row OR the vertical column, never both!",
        funFacts = listOf(
                "Iron Cross (and its sibling 'Fiery Cross') became a classic 1960s–70s American home-game community-card variant, named for its unmistakable five-card plus-sign layout in the center of the table.",
                "Its horizontal-or-vertical board paths paved the way for dozens of creative home-poker geometry games."
            ),
        sources = listOf(HistoricalSources.PAGAT_POKER_HISTORY, HistoricalSources.PAGAT_MAIN)
    ),
    "swoop" to GameHistoryAndLore(
        originPeriod = "Late 20th / early 21st century (modern North American multi-deck Palace classic)",
        originRegion = "United States & Canada",
        history = "Swoop is consistently ranked as the #2 most-visited card game on Pagat.com—an addictive multi-deck cousin of Palace/Shithead where players shed EQUAL-OR-LOWER sets, 'Swoop' the discard pile clear with 10s, Jokers, or four-of-a-kind, and brave 4 blind Mystery cards at the finish!",
        funFacts = listOf(
                "Swoop became a viral Midwest American and Canadian family favorite in the late 20th century—closely descended from Swedish 'Vändtia' and English 'Palace' (Shithead).",
                "Its cheerful family-friendly name celebrates the thrilling moment of 'swooping' four matching cards off the center pile in one clean strike."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN)
    ),
    "one-card-korean" to GameHistoryAndLore(
        originPeriod = "Late 20th century (South Korea's ubiquitous 54-card Mau-Mau / Crazy Eights classic)",
        originRegion = "South Korea",
        history = "One Card (Won-Kadeu) is South Korea's universally played 54-card schoolyard and café shedding game—evolving Crazy Eights into a high-octane battle of escalating Ace/2/Joker attack chains, Shield 3s, Repeat-Turn Kings, and 20-card hand-bust elimination!",
        funFacts = listOf(
                "Known in Korea as 'Wonkadeu' (from English 'One Card'), this vibrant shedding game has been the go-to school-break and family-trip pastime across South Korea since the 1980s!",
                "Shouting 'One Card!' on your final card—and racing to touch the table if someone forgets—is a classic Korean childhood memory."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN)
    ),
    "tong-its" to GameHistoryAndLore(
        originPeriod = "1980s–1990s (originated in Pangasinan, Luzon; became the Philippines' modern national Rummy sensation)",
        originRegion = "Philippines",
        history = "Tong-Its (named after American Tonk) emerged in Pangasinan in northern Luzon during the late 20th century and swept the entire Philippines—combining 12-card Rummy melding with face-down 4-of-a-kind 'Secret Sets', bold 'Draw' low-hand showdowns, and 'Sunog' (burned) penalties!",
        funFacts = listOf(
                "Tong-Its exploded across Luzon and the entire Philippines in the 1990s—evolving from American Tonk into one of the Philippines' most beloved neighborhood and fiesta card games!",
                "Its uniquely Filipino 'Fight!', 'Draw!', and 'Burned' ('Sunog!') callouts make it a centerpiece of Filipino social gatherings worldwide."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "three-thirteen" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (classic American progressive-wild family Rummy)",
        originRegion = "United States & Canada",
        history = "Three Thirteen (closely related to Five Crowns and Continental Rummy) is a beloved 11-round North American family Rummy marathon where Round 1 deals 3 cards with 3s wild, Round 2 deals 4 cards with 4s wild, all the way up to Round 11's epic 13-card finale with Kings wild!",
        funFacts = listOf(
                "Three Thirteen (also known as 'Progressive Rummy' or 'Five Crowns' in commercial 5-suit form) became a North American family-reunion staple in the late 20th century.",
                "Its 11-round escalation—from 3 cards with 3s wild all the way up to 13 cards with Kings wild—makes a complete evening match feel like a grand countdown."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "seven-bridge" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Japan's classic Mahjong-influenced 7-card Rummy)",
        originRegion = "Japan",
        history = "Seven Bridge (Sebun Burijji) is Japan's most famous traditional Western-deck Rummy game—fusing classic 7-card melding with Mahjong-style 'Chî' (sequence claim) and 'Pon' (set claim) discard grabs plus unique solo-meldable Sevens!",
        funFacts = listOf(
                "Seven Bridge ('Sebun Burijji') is Japan's most beloved family rummy game—despite the word 'Bridge' in its name, it is pure rummy adapted in post-war Japan and taught to nearly every Japanese schoolchild!",
                "Alongside Daifugō and Old Maid ('Babanuki'), Seven Bridge is a staple of Japanese New Year ('Oshōgatsu') family card nights."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "hoola-korean" to GameHistoryAndLore(
        originPeriod = "Late 20th century (South Korean adaptation of Japanese Seven Bridge)",
        originRegion = "South Korea",
        history = "Hoola (Hulla) is South Korea's fast-paced 7-card evolution of Seven Bridge—famous for its electric 'Thank You!' out-of-turn meld claims, solo-meldable Sevens, bold 'Stop!' low-count calls, and instant Four-Sevens sweeps!",
        funFacts = listOf(
                "Hoola ('Hulla') is one of South Korea's most popular traditional rummy games, enjoyed by generations of Korean university students and families alongside Go-Stop and Mighty.",
                "Its lively 'Thank You!' callout when snatching a needed card from the discard pile has become an iconic piece of Korean card-table slang."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PAGAT_MAIN)
    ),
    "biriba-greek" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Greek & Cypriot evolution of Italian Burraco / South American Buraco)",
        originRegion = "Greece & Cyprus",
        history = "Biriba is Greece and Cyprus's cherished 108-card 2v2 partnership Rummy classic—descending from Italian Burraco and Uruguayan Canasta—adding a flipped 'Kózi' bonus suit that supercharges 7-card Clean Biribas and 13-card Full Biribas!",
        funFacts = listOf(
                "Biriba (adapted from Italian 'Burraco', which itself descended from South American Canasta!) swept Greece and Cyprus in the late 20th century to become Greece's #1 café and club partnership game.",
                "Greek islands and Athens neighborhoods host bustling evening Biriba leagues where teams play over iced frappé coffee well past midnight."
            ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "le-truc" to GameHistoryAndLore(
        originPeriod = "17th–19th century (classic French 3-trick vying ancestor of South American Truco; featured in Sid Sackson's A Gamut of Games)",
        originRegion = "France (Occitania & Southern France)",
        history = "Le Truc (also called Truc or Yucker in historic southern France and celebrated in Sid Sackson's A Gamut of Games) is the crisp 32-card French vying ancestor of South American Truco—a nerve-wracking 3-card, best-of-3-tricks bluffing duel played with NO trumps and a bizarre inverted rank order!",
        funFacts = listOf(
                "Le Truc is the ancient Occitan and Gascon ancestor of South American Truco—played for centuries in southwestern France and Aragon before Spanish and French emigrants carried it across the Atlantic!",
                "Preserved today in the Pyrénées and southwestern French villages, Le Truc is a living bridge between Renaissance European vying games and modern Argentine Truco."
            ),
        sources = listOf(HistoricalSources.SACKSON_GAMUT_OF_GAMES, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "sampen" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Southeast Asian double-deck matching shedder documented in Sid Sackson's Card Games Around the World)",
        originRegion = "Southeast Asia (Indonesia / Java & Malay Archipelago)",
        history = "Sampen (collected in Sid Sackson's Card Games Around the World) is a breezy, family-friendly Southeast Asian double-deck shedding game where players race to empty their hands by matching exact duplicate cards (same rank AND same suit!)—turning a 104-card pack into a lively table-wide memory and tempo race!",
        funFacts = listOf(
            "Because two identical 52-card decks are shuffled together, EVERY card in the deck has an exact twin—spotting when your twin hits the table lets you shed immediately!",
            "Accessible to players as young as 4 yet brisk enough for big 6-to-8-player family tables, Sampen captures the charm of traditional Javanese parlor games."
        ),
        sources = listOf(HistoricalSources.SACKSON_CARD_GAMES_WORLD, HistoricalSources.PARLETT_PENGUIN)
    ),
    "khanhoo" to GameHistoryAndLore(
        originPeriod = "17th–19th century (classic Chinese multi-suit draw-and-meld game; great-grandparent of both Rummy & Mahjong; documented by William Henry Wilkinson & Sid Sackson)",
        originRegion = "China (East Asia)",
        history = "Khanhoo (Kanhu — literally 'Watching the Pot') is one of the most historically pivotal card games on Earth: documented in 1891 by British sinologist Sir William Henry Wilkinson and introduced to generations of Western players in Sid Sackson's Card Games Around the World, it is the direct Chinese draw-and-meld ancestor of BOTH modern Rummy AND Mahjong!",
        funFacts = listOf(
            "Played with a 15-card hand from a classic Chinese money-suited pack (Coins, Strings, Myriads—mapped cleanly onto our 136-card Mahjong/Money-Suit deck!), players assemble 3-card Sequences, Triplets, and legendary 'Royal' combinations!",
            "Its special 'Old Thousand', 'Red Flower', and 'White Flower' high-value bonus cards directly inspired the Dragons and Flowers of modern Mahjong!"
        ),
        sources = listOf(HistoricalSources.SACKSON_CARD_GAMES_WORLD, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_RUMMY)
    ),
    "kowah" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Javanese Peranakan Checki-derived draw-and-meld classic; featured in Sid Sackson's Card Games Around the World)",
        originRegion = "Indonesia (Java, Southeast Asia)",
        history = "Kowah (featured in Sid Sackson's Card Games Around the World) is a beloved Javanese double-deck Rummy classic descended from traditional Peranakan Chinese-Indonesian Checki—dealing 8-card hands from a 104-card pack where players hunt exact identical-card pairs and 3-card melds to declare 'Kowah!'",
        funFacts = listOf(
            "Unlike Western Rummy where every card is unique, Kowah's double-deck 104-card engine makes EXACT duplicate twins (like two 7♥s!) prized building blocks alongside traditional sets and runs!",
            "Going out cleanly with a full 9-card completed hand ('Kowah!') earns bonus points from every seated rival—with extra multipliers for identical-suit hands!"
        ),
        sources = listOf(HistoricalSources.SACKSON_CARD_GAMES_WORLD, HistoricalSources.PAGAT_RUMMY)
    ),
    "zetema" to GameHistoryAndLore(
        originPeriod = "1871 (Victorian British 65-card five-suit Rummy/tableau classic; rescued in Sid Sackson's A Gamut of Games)",
        originRegion = "United Kingdom",
        history = "Zetema (Greek for 'The Quest', first published in Victorian England in 1871 and lovingly revived in Sid Sackson's A Gamut of Games) is one of history's most original card games—combining a 52-card pack plus an extra 13-card 5th suit (65 cards total!) in an intricate race of Marriage, Flush, Sequence, and Four-of-a-Kind melds!",
        funFacts = listOf(
            "Long before Canasta or Gin Rummy existed, 1871 Zetema featured a 65-card five-suit pack (adding a 5th suit—originally extra Spades, mapped cleanly onto our 65-card Five-Suit Eagle deck!) where laying down 'Zetema' (all five cards of one rank!) scores massive bonus points!",
            "Sid Sackson praised Zetema in A Gamut of Games as a forgotten Victorian gem—combining crisp 6-card hand management with open-table capture and melding decisions!"
        ),
        sources = listOf(HistoricalSources.SACKSON_GAMUT_OF_GAMES, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_RUMMY)
    ),
    "perevodnoy-durak-kyiv" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Transfer variant of classic Durak, including the Kyiv mid-bout transfer rules documented on Pagat.com)",
        originRegion = "Ukraine (Kyiv & Nationwide) & Eastern Europe",
        history = "Perevodnoy Durak (Перевідний дурень — 'Transfer Fool') is Ukraine's favorite fast-moving evolution of Podkidnoy Durak. Pagat.com specifically preserves a celebrated Kyiv variant collected in 2005 in which even subsequent throw-in cards during an ongoing defense can be redirected clockwise onto the next player!",
        funFacts = listOf(
            "In Ukrainian households, youth camps, and overnight trains, Perevodnoy Durak is widely preferred over basic Podkidnoy because a single chain of matching ranks can ricochet all the way around the table back onto the original attacker!",
            "The colorful 'Proyiznyi' ('transit pass') house rule—flashing a matching-rank trump card like a train ticket to wave an attack past you without spending it—is one of Eastern European card culture's wittiest inventions."
        ),
        sources = listOf(HistoricalSources.PAGAT_PEREVODNOY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "sto-odyn-bridge" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Ukraine & Central/Eastern Europe's 36-card Mau-Mau / Czech-Bridge cousin)",
        originRegion = "Ukraine & Central/Eastern Europe",
        history = "Known across Ukraine as Sto Odyn (Сто один — 'One Hundred One'), Czech Durak, or colloquially 'Bridge' (despite being a shedding game!), this brisk 36-card cousin of German Mau-Mau and Polish Makao became an essential fixture of Ukrainian family holidays, school breaks, and Black Sea beach vacations.",
        funFacts = listOf(
            "In Ukrainian table slang, landing on EXACTLY 101 points to wipe your entire score back to zero is celebrated like a miracle comeback—earning the game its unforgettable name!",
            "Across Central and Eastern Europe, every city has cherished local flavor for the special 36-card ranks—especially whether the dreaded King of Spades forces +4 or +5 cards and whether finishing on the Queen of Spades subtracts a heroic -40 points."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "ochko-twenty-one" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Eastern European 36-card banking cousin of French Vingt-et-Un and Blackjack)",
        originRegion = "Ukraine & Eastern Europe",
        history = "Ochko (Очко — literally 'The Point', or simply 'Twenty-One') adapted 18th-century French Vingt-et-Un to the ubiquitous 36-card Eastern European Atlas deck (6 through Ace). Because 2s through 5s are absent, Eastern European players substituted classic Ace-Ten court values (Jack=2, Queen=3, King=4) to keep reaching 21 brisk and balanced.",
        funFacts = listOf(
            "Using Jack=2, Queen=3, and King=4 (borrowed directly from Central European Ace-Ten trick games!) gives Ochko a completely different probability curve from 52-card casino Blackjack.",
            "In Ukrainian and Eastern European folklore, being dealt Two Aces—totaling 22 by face value—is paradoxically crowned 'Zolote Ochko' ('Golden Point'), an instant unbeatable hand!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    )
)
