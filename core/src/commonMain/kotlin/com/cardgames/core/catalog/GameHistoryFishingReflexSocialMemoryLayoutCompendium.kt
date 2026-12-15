package com.cardgames.core.catalog

import com.cardgames.core.model.GameHistoryAndLore

internal fun fishingReflexSocialMemoryLayoutCompendiumHistories(): Map<String, GameHistoryAndLore> = mapOf(
    // --- Fishing & Capturing (12) ---
    "hanafuda-koi-koi" to GameHistoryAndLore(
        originPeriod = "17th–19th Century (Edo/Meiji Japan)",
        originRegion = "Japan",
        history = "Hanafuda ('Flower Cards') evolved in Edo-period Japan after the Tokugawa Shogunate banned foreign Portuguese-style playing cards. By replacing numbers with 12 seasonal botanical months (4 cards each = 48), craftsmen bypassed gambling bans while blending traditional court shell-matching (Kai-awase). Koi-Koi ('Come on!') became Japan's signature 2-player push-your-luck Hanafuda game.",
        funFacts = listOf(
            "Nintendo was founded in Kyoto in 1889 by craftsman Fusajiro Yamauchi specifically to manufacture handmade Hanafuda cards painted on mulberry bark—and still sells them today!",
            "Shouting 'Koi-Koi!' after scoring a Yaku risks ALL your points for a chance at an even bigger combo—a push-your-luck thrill immortalized in the 2009 anime film 'Summer Wars'."
        ),
        sources = listOf(HistoricalSources.DICEBREAKER_HANAFUDA, HistoricalSources.TECHRADAR_HANAFUDA, HistoricalSources.PAGAT_FISHING)
    ),
    "scopa" to GameHistoryAndLore(
        originPeriod = "18th Century (documented c. 1750s)",
        originRegion = "Naples & Italy",
        history = "Scopa ('Broom') is Italy's most beloved traditional fishing game, evolving in 18th-century Naples from earlier Spanish-Italian capturing games like Primiera and Scarto. Sweeping every remaining card off the table with a single match—a 'Scopa!'—scores an iconic bonus point.",
        funFacts = listOf(
            "The 7 of Coins ('Settebello'—the Beautiful Seven) is the most prized card in the entire 40-card pack, worth a full Match point all by itself!",
            "Scopa's 'Primiera' point uses a unique card-value scale where Sevens (21) outrank Sixes (18) and Aces (16)—a fossil preserved from the Renaissance game Primero."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_FISHING, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "go-stop-hwatu" to GameHistoryAndLore(
        originPeriod = "Late 19th Century (Hwatu) → Mid-20th Century (Go-Stop)",
        originRegion = "South Korea",
        history = "Hwatu ('Battle of Flowers') arrived in Korea in the late 19th century as a regional adaptation of 48-card Japanese Hanafuda, and in the mid-20th century Koreans created Go-Stop (and 2-player Matgo)—adding dramatic 'Go' score multipliers, 3-card 'Bomb' plays, and 'Ppeok' stacks to become South Korea's iconic holiday card game.",
        funFacts = listOf(
            "Calling 'Go' once adds +1 point, twice adds +2, and calling 'Go' a third time DOUBLES your entire score—fourth 'Go' quadruples it—if an opponent doesn't stop you first!",
            "In Korean Hwatu decks, November (Paulownia) and December (Willow/Rain) are swapped compared to Japanese Hanafuda."
        ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.IPCS, HistoricalSources.PAGAT_MAIN)
    ),
    "scopone" to GameHistoryAndLore(
        originPeriod = "18th–19th Century",
        originRegion = "Italy",
        history = "Scopone ('Big Scopa')—especially its prestigious 'Scopone Scientifico' variant where all 40 cards are dealt (10 each) with zero table cards at start—is Italy's cerebral 2-vs-2 partnership version of Scopa, cherished by Italian mathematicians and card clubs.",
        funFacts = listOf(
            "Because all 40 cards are in players' hands from Turn 1 in Scopone Scientifico, skilled partners can count every single remaining card in the deck by the midpoint of the Deal!",
            "In 1972, classic Italian cinema celebrated the game in Luigi Comencini's film 'Lo scopone scientifico' starring Bette Davis and Alberto Sordi."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_FISHING)
    ),
    "casino" to GameHistoryAndLore(
        originPeriod = "Late 18th Century (first printed 1792)",
        originRegion = "England (from Italian Callabra/Scopa)",
        history = "First published in London in 1792 (often spelled 'Cassino'), Casino is the oldest and most famous English-language fishing game—introducing the strategic 'Building' mechanic where you combine a hand card with table cards to reserve a sum for capture on your next turn.",
        funFacts = listOf(
            "Its two legendary scoring cards have famous nicknames: the 10 of Diamonds is 'Big Casino' (2 points) and the 2 of Spades is 'Little Casino' (1 point)!",
            "Casino became especially beloved in South Africa and Zimbabwe, where high-skill partnership 'African Casino' evolved unique capture rules."
        ),
        sources = listOf(HistoricalSources.BRITANNICA_CASINO, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_FISHING)
    ),
    "basra" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Egypt, Levant & Middle East",
        history = "Basra (also called Al-Kom or Ash-Shaib) is Egypt and the Arab world's fastest, most electrifying 52-card fishing game—sharing ancestry with Turkish Pişti and Italian Scopa while elevating single-card sweeps into massive +10/+20 point swings.",
        funFacts = listOf(
                "Basra (also spelled 'Bastra' in Egypt and 'Ashra' in parts of the Levant) is one of the most iconic coffeehouse card games of Egypt, Lebanon, and the Arab world.",
                "Its name comes from the historic Iraqi port city of Basra—echoing centuries of Mediterranean and Middle Eastern trade that connected Italian Scopa with Arab fishing games."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PAGAT_SITEMAP)
    ),
    "escoba" to GameHistoryAndLore(
        originPeriod = "19th Century",
        originRegion = "Spain, Argentina & Uruguay",
        history = "Escoba ('Escoba de 15'—Broom of Fifteen) is Spain and Argentina's joyful 40-card cousin of Italian Scopa where EVERY capture must combine your played card with table cards to sum to EXACTLY 15!",
        funFacts = listOf(
            "The 7 of Coins ('El Guindis' or 'El Velo') is worth a full point on its own, mirroring Italian Scopa's Settebello.",
            "If the four opening table cards dealt by the dealer happen to sum to 15 (or 30), the dealer immediately sweeps them as a 'Mano' Escoba before Turn 1!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_FISHING)
    ),
    "sakura-hanafuda" to GameHistoryAndLore(
        originPeriod = "Late 19th / Early 20th Century",
        originRegion = "Hawaii (Japanese-American Plantation Communities)",
        history = "Sakura (also called Higobana) was brought to Hawaii by Japanese plantation immigrants from Kumamoto and Hiroshima in the late 1800s and blossomed into Hawaii's signature multi-player Hanafuda game—complete with Hawaiian English card nicknames and a wild 'Gaji' (Lightning) card.",
        funFacts = listOf(
                "Sakura (meaning 'Cherry Blossom') evolved among Japanese-American communities in Hawaii in the early 20th century as immigrant families adapted mainland Hanafuda into a welcoming social game.",
                "Hawaiian Sakura tournaments and community-center card nights remain a vibrant part of local Japanese-Hawaiian heritage today."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.IPCS)
    ),
    "royal-casino" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "United Kingdom & North America",
        history = "Royal Casino upgraded 1792 Classic Casino by giving court cards numeric values—Jack=11, Queen=12, King=13, Ace=1 or 14—unlocking deep multi-card builds up to 14 rather than forcing face cards to only pair one-for-one.",
        funFacts = listOf(
            "Because Kings equal 13, you can build a 6 + 7 on the table to capture with a King, turning formerly rigid face cards into dynamic strategic tools!",
            "Royal Casino is widely favored by veteran Casino clubs for raising the skill ceiling without adding extra scoring rules."
        ),
        sources = listOf(HistoricalSources.BRITANNICA_CASINO, HistoricalSources.PAGAT_FISHING)
    ),
    "pasur" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Iran (Persia)",
        history = "Pasur (also known as Chahar-Barg, 'Four Cards', or Haft-Khaj, 'Seven of Clubs') is Iran's cherished 52-card fishing game, combining sum-to-11 captures with Jack sweeps and 5-point 'Sur' sweeps.",
        funFacts = listOf(
            "Collecting at least 7 Clubs awards a massive 7 points out of the 20 base points in the Deal—making Clubs the fiercest battleground on the table!",
            "Unlike Egyptian Basra, a Jack in Pasur sweeps all numeric cards and Aces, but CANNOT capture Kings or Queens."
        ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PAGAT_MAIN)
    ),
    "ronda" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Morocco & North Africa",
        history = "Ronda is Morocco's undisputed national card game—heard slapping across café tables from Tangier to Marrakesh with 40-card Spanish-suited decks (Cartas Españolas). Its fast 3-card hands combine in-hand declarations with dramatic chain captures.",
        funFacts = listOf(
                "Ronda is Morocco's national café card game, played with traditional 40-card Spanish-suited 'Carta' decks (Coins, Cups, Swords, Clubs) across Casablanca, Fez, and Marrakech.",
                "Its lively shouted declarations—'Ronda!', 'Tringa!', 'Missa!', and 'Este!'—echo Spanish and Maghreb linguistic heritage dating back centuries."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PAGAT_MAIN)
    ),
    "pisti" to GameHistoryAndLore(
        originPeriod = "20th Century",
        originRegion = "Turkey",
        history = "Pişti ('Cooked'—also known as Pisht or Pişpirik) is Turkey's beloved fast-paced café fishing game, streamlined to a single central stack where players watch for lonely single cards ripe for a 10-point Pişti!",
        funFacts = listOf(
                "Pişti (pronounced 'peesh-tee', literally 'cooked' or 'baked' in Turkish) is Turkey's favorite quick tea-house game, played alongside backgammon ('tavla') in coffeehouses nationwide.",
                "Its ancestor 'Basra' traveled across the Ottoman Mediterranean, evolving into Pişti's snappy four-card format that generations of Turkish children learn from their grandparents."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PAGAT_MAIN)
    ),

    // --- Real-Time & Reflex (10) ---
    "egyptian-ratscrew" to GameHistoryAndLore(
        originPeriod = "1970s–1980s",
        originRegion = "United States (from British Beggar-My-Neighbour & Slapjack)",
        history = "Egyptian Ratscrew (ERS) fused the 19th-century British battle game Beggar-My-Neighbour (with face-card penalty chains) and the real-time reflex game Slapjack into an electric American high-school and summer-camp phenomenon.",
        funFacts = listOf(
            "Because players can slap back in even after losing all their cards, ERS allows legendary zero-card comebacks!",
            "House Rules vary wildly by school—adding Sandwiches (7-K-7), Marriages (K-Q), Add-to-10, and Top-Bottom slaps."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "speed" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "North America & Global",
        history = "Speed (and its sibling Spit) turned Patience/Solitaire's ±1 ascending-or-descending stacking rule into a breathless 2-player real-time reflex sprint with zero turns.",
        funFacts = listOf(
                "Speed (closely related to classic 'Spit') became a worldwide schoolyard and summer-camp phenomenon in the late 20th century because anyone can learn it in thirty seconds.",
                "Because players race simultaneously without turns, Speed is famous for wearing out paper decks faster than almost any other two-player card game!"
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "nertz" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century (1940s–1950s)",
        originRegion = "United States & Canada",
        history = "Also known as Racing Demon (in the UK), Pounce, or Peanuts, Nertz turns Klondike/Canfield Solitaire into a riotous multiplayer real-time race where every player brings their own distinct-backed 52-card deck to build shared center Ace-to-King foundations.",
        funFacts = listOf(
            "In Victorian Britain, the same simultaneous game was played as 'Racing Demon'—documented in late-19th-century patience manuals!",
            "Every card left in your 13-card Nertz pile costs -2 points, so sometimes slowing down to empty your pile beats rushing center cards."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "spoons" to GameHistoryAndLore(
        originPeriod = "Early–Mid 20th Century",
        originRegion = "North America & Europe (Pig / Donkey / Tongue)",
        history = "Spoons (also called Pig, Donkey, or Nose) is a classic multiplayer card-passing reflex game combining simultaneous draw-and-pass with a musical-chairs scramble for N-1 center tokens.",
        funFacts = listOf(
                "Spoons (called 'Tongue' or 'Pig' when played without silverware) grew out of American youth-camp and family-reunion culture as a tabletop twist on Musical Chairs.",
                "Using real kitchen spoons turned a quiet card-passing race into one of the loudest, most memorable party games of 20th-century North America."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "commodity-pit" to GameHistoryAndLore(
        originPeriod = "1903–1904",
        originRegion = "Chicago & Massachusetts (United States)",
        history = "Inspired by the chaotic open-outcry trading floor of the Chicago Board of Trade (wheat, corn, oats, flax), this simultaneous blind-bundle trading game was patented in 1903–1904 and became an enduring party classic for 3 to 12+ players.",
        funFacts = listOf(
                "Inspired by the historic open-outcry grain and commodities trading pits of the Chicago Board of Trade, this style of simultaneous trading game was popularized by Parker Brothers' 'Pit' in 1904.",
                "The chaotic shouting of 'Two! Two! Three!' faithfully recreates the real hand-signals and floor-broker energy of 19th-century stock and wheat exchanges."
            ),
        sources = listOf(HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PARLETT_PENGUIN)
    ),
    "snap" to GameHistoryAndLore(
        originPeriod = "Mid-19th Century (c. 1860s)",
        originRegion = "United Kingdom",
        history = "Snap originated in Victorian Britain in the 1860s (initially marketed with illustrated picture cards before transitioning seamlessly to standard 52-card decks), becoming one of the world's first and most universal children's and party reflex games.",
        funFacts = listOf(
            "In British English, shouting 'Snap!' entered everyday speech whenever two people accidentally say the exact same thing or wear the same outfit!",
            "With our Host-Dealt timestamp arbiter, tied millisecond slaps are resolved fairly across local or internet P2P tables."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "lightning-deck-race" to GameHistoryAndLore(
        originPeriod = "1960 Tradition",
        originRegion = "Pennsylvania (United States)",
        history = "Born in 1960 in Pennsylvania Dutch country from traditional Nertz/Racing Demon, the 4-color 1-to-10 simultaneous Blitz race simplified Solitaire suits into four bright colors so families could play frantic 10-card Blitz-pile sprints together.",
        funFacts = listOf(
                "Simultaneous multi-player solitaire races—known across North America as Nertz, Pounce, or Dutch Blitz—have been family-reunion classics since the mid-20th century.",
                "Traditional groups deliberately bring decks with wildly different back patterns so everyone can reclaim their own cards after each frantic round."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "slapjack" to GameHistoryAndLore(
        originPeriod = "19th Century",
        originRegion = "United States & United Kingdom",
        history = "Slapjack is one of the oldest and purest real-time reflex card games in English, documented in 19th-century American family game manuals and still serving as the gateway game to Snap and Egyptian Ratscrew.",
        funFacts = listOf(
                "Slapjack has been a beloved children's starter game across Britain and North America since the 19th century, often the very first card game kids play after Go Fish.",
                "Its enduring popularity helped inspire later reflex classics like Egyptian Ratscrew and modern tabletop reaction games."
            ),
        sources = listOf(HistoricalSources.BRITANNICA_CARD_GAME, HistoricalSources.PAGAT_MAIN)
    ),
    "california-speed" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "United States",
        history = "California Speed streamlined classic Speed by removing hand management completely: two players simply lay out 8 face-up table piles and race simultaneously to cover ANY matching rank pairs until one player runs out of cards.",
        funFacts = listOf(
                "California Speed emerged in late-20th-century American schools and summer camps as an even faster, zero-hand-limit cousin of traditional Speed.",
                "Unlike standard Speed, players spread eight face-up piles across the table—turning kitchen floors and picnic tables into sprawling reflex arenas."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "four-of-a-kind-dash" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "United States & Commonwealth",
        history = "Widely known at summer camps and family tables as 'James Bond', this real-time swapping sprint deals each player six face-down 4-card piles and challenges them to rapidly trade one pile at a time with a 4-card center pool until all six piles become 4-of-a-kind sets.",
        funFacts = listOf(
                "Known in Britain as 'Donkey' and across Europe as 'Esel' or 'Burro', silent-signal four-of-a-kind races have entertained European and American families for over a century.",
                "Players across different regions invented their own comical silent winning signals—from touching a finger to the nose to resting a thumb on the table edge."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),

    // --- Bluffing, Deduction & Social (10) ---
    "cheat" to GameHistoryAndLore(
        originPeriod = "Late 19th / Early 20th Century",
        originRegion = "Global (UK, North America & Europe)",
        history = "Known across regions as Cheat, I Doubt It, Bullshit, Verish-Ne-Verish (Russia), and Bluff, this classic face-down claim-and-challenge shedding game thrives wherever 3 to 16+ players gather with a deck of cards.",
        funFacts = listOf(
                "Known as 'Cheat' in Britain, 'I Doubt It' in polite Victorian parlors, and 'Bullshit' in American college dorms, this bluffing classic dates back to the 19th century.",
                "Its universal appeal comes from reading human body language—proving that a single standard deck can deliver pure social-deduction drama."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "liars-deck" to GameHistoryAndLore(
        originPeriod = "Modern 21st Century Variant",
        originRegion = "Global",
        history = "Liar's Deck condenses classic Cheat into a razor-sharp stripped-deck survival game where every round assigns a single target rank and players risk elimination tokens whenever they bluff or falsely accuse.",
        funFacts = listOf(
            "Using a compact 24-card stripped deck makes probability counting razor-sharp—if you hold three Queens yourself, you KNOW your rival's 'two Queens' claim is mathematically impossible!",
            "The stripped-deck survival tension inspired viral digital tabletop adaptations in the 2020s."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "court-intrigue" to GameHistoryAndLore(
        originPeriod = "2012 Micro-Deck Tradition",
        originRegion = "Global",
        history = "Court Intrigue honors the modern 15-card (5 roles × 3 copies) micro-deck bluffing genre popularized in 2012, where every player holds two hidden influence cards and may freely claim ANY role's power unless challenged!",
        funFacts = listOf(
            "Because only 15 cards exist in the entire deck, a single bold claim on Turn 1 often sets off a domino chain of counter-bluffs and challenges.",
            "Our MIT-original 15-card Court deck uses five clean roles—Magistrate, Shadow, Captain, Envoy, and Countess—playable in 5 minutes."
        ),
        sources = listOf(HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PARLETT_PENGUIN)
    ),
    "royal-courier" to GameHistoryAndLore(
        originPeriod = "2012 Japanese Micro-Game Tradition",
        originRegion = "Japan → Global",
        history = "Royal Courier pays tribute to the celebrated 2012 Japanese 16-card micro-deduction movement (draw 1, hold 2, play 1), proving that an entire evening of tense deduction and elimination fits inside just 16 ranked cards!",
        funFacts = listOf(
                "Inspired by the Renaissance court-intrigue microgame renaissance of the 2010s, 16-card deduction formats showed how a tiny pocket deck can create rich bluffing.",
                "Mapping court characters onto standard French playing cards brings that modern parlor-deduction spirit to any ordinary 52-card pack."
            ),
        sources = listOf(HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PARLETT_PENGUIN)
    ),
    "kemps" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "North America & Europe (Kent / Signal)",
        history = "Kemps (also called Kent, Signal, or Cash) is a beloved 4-to-8 player partnership secret-signal game where teams pre-arrange covert gestures (scratching an ear, tapping a chin, or using our in-app Signal button) to cue their partner the moment they assemble four-of-a-kind.",
        funFacts = listOf(
            "Rivals who catch your secret cue can yell 'Stop Kemps!' (or 'Counter-Kemps!') to steal the point right out from under you!",
            "Like Basque Mus and Argentine Truco, Kemps turns partner communication into a legitimate, hilarious game mechanic."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "old-maid-babanuki" to GameHistoryAndLore(
        originPeriod = "18th–19th Century (Europe) → Meiji Japan (Babanuki)",
        originRegion = "Germany (Schwarzer Peter) & UK → Japan",
        history = "Old Maid descends from Victorian Britain and German 'Schwarzer Peter' (Black Peter)—originally an 18th-century adult tavern drinking game where the lone unmatched card bought the next round! In Japan it became 'Babanuki', one of the country's most universally known family card games.",
        funFacts = listOf(
            "In Japan, Babanuki is so beloved that an annual celebrity 'BABA-nuki Championship' airs on national TV, turning blind card-drawing into intense poker-face theater!",
            "Encyclopædia Britannica notes that Old Maid is a classic example of an old European gambling/drinking game that evolved into a family staple."
        ),
        sources = listOf(HistoricalSources.BRITANNICA_CARD_GAME, HistoricalSources.IPCS, HistoricalSources.PARLETT_OXFORD)
    ),
    "liars-poker-escalation" to GameHistoryAndLore(
        originPeriod = "Mid–Late 20th Century",
        originRegion = "United States (Wall Street & Card Rooms)",
        history = "Inspired by both Peruvian Liar's Dice (Perudo) and Wall Street dollar-bill serial-number 'Liar's Poker' made famous in Michael Lewis's 1989 bestseller, Card Liar's Poker challenges players to bid escalating Poker hands formed across ALL players' combined hidden cards!",
        funFacts = listOf(
                "Liar's Poker became legendary on Wall Street trading floors in the 1980s—famously chronicled in Michael Lewis's 1989 bestseller 'Liar's Poker'—where bond traders originally played using dollar-bill serial numbers!",
                "Playing the escalation-bluffing format with a standard card deck carries that same high-nerve bidding tradition into casual game nights."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "bhabhi-thulla" to GameHistoryAndLore(
        originPeriod = "20th Century",
        originRegion = "India & Pakistan (Punjab / South Asia)",
        history = "Bhabhi (also called Thulla, Get Away, or Donkey) is one of South Asia's most exhilarating social survival card games, famous across Punjab, India, and Pakistan for turning an off-suit discard ('Thulla!') into a chaotic trick-pickup ambush.",
        funFacts = listOf(
                "Meaning 'Sister-in-Law' in Punjabi and Hindi, Bhabhi is one of the most popular social card games across Punjab, northern India, Pakistan, and the global South Asian diaspora.",
                "Its playful nickname celebrates lighthearted family teasing—whoever is left holding the last cards earns the humorous title of 'Bhabhi' until the next round!"
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "go-fish" to GameHistoryAndLore(
        originPeriod = "19th Century",
        originRegion = "United Kingdom & North America",
        history = "Go Fish is the playful, streamlined descendant of the 19th-century Victorian deduction game Authors/Quartets, replacing specific card titles with simple rank requests and adding a central drawing 'pond' whenever an opponent replies 'Go Fish!'",
        funFacts = listOf(
            "Despite its reputation as a children's game, competitive Go Fish rewards razor-sharp memory of every single rank requested and denied around the table.",
            "In our Private Shuffling mode, every 'Go Fish' transfer happens peer-to-peer without exposing hands to anyone else."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "quartets" to GameHistoryAndLore(
        originPeriod = "1851 (UK Happy Families) / 1861 (US Authors)",
        originRegion = "United Kingdom & United States",
        history = "Quartets originated in Victorian England as 'Happy Families' (published by John Jaques & Son in 1851 with illustrations by Sir John Tenniel, famous illustrator of Alice in Wonderland!) and in 1861 Salem, Massachusetts as 'Authors'. Played with a standard 52-card deck, it challenges players to ask for exact missing suits.",
        funFacts = listOf(
                "Quartets (German 'Quartett', Dutch 'Kwartetten', English 'Happy Families') began in 1851 Victorian England when John Jaques illustrated Mr. Bun the Baker and his family.",
                "Across Europe, illustrated Quartets decks featuring locomotives, cars, and world capitals became cherished childhood collectibles for generations."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.WOPC, HistoricalSources.PAGAT_MAIN)
    ),

    // --- Memory, Grid & Exchange (6) ---
    "golf-grid" to GameHistoryAndLore(
        originPeriod = "Early–Mid 20th Century",
        originRegion = "North America",
        history = "Golf (played in 4-, 6-, and 9-card hidden table grids across 9 or 18 'holes'/Deals) emerged in 20th-century North America as a clever low-score twist on draw-and-discard games, mirroring the sport of golf where lower totals win.",
        funFacts = listOf(
                "Golf emerged in early-20th-century North America and Britain, borrowing its 9-hole and 18-hole match structure—and 'lowest score wins' philosophy—directly from the sport of golf.",
                "Its blend of memory and press-your-luck scoring made it a longtime favorite on family road trips and campground picnic tables."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "cabo-cambio" to GameHistoryAndLore(
        originPeriod = "Late 20th / Early 21st Century",
        originRegion = "Global (Latin America, Europe & Australia)",
        history = "Known across hostels and campuses as Cabo, Cambio, Cactus, Tamalou, or Pablo, this electric 4-card face-down memory game evolved from 4-Card Golf by turning mid-to-high cards (7–K) into peek and blind-swap spy powers—and adding out-of-turn matching snaps!",
        funFacts = listOf(
                "Known across hostels and backpacker trails worldwide as Cambio, Cabo, Tamalou (in France), or Pablo, this memory-swap game spread organically by word of mouth among travelers in the 2000s.",
                "Its folk-game status means almost every hostel or college campus has its own colorful name and local power-card legend."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "thirty-one" to GameHistoryAndLore(
        originPeriod = "15th–16th Century (France: Trente-et-Un)",
        originRegion = "France & Western Europe → Global",
        history = "Thirty-One (also called Scat, Blitz, or Ride the Bus) is one of Europe's oldest documented card games—mentioned in French and English texts as early as the 1440s–1570s (including John Taylor's 1621 poem 'Taylor's Motto'!). It evolved into modern 3-card single-suit Thirty-One with Knocking and life tokens.",
        funFacts = listOf(
            "Card historians regard medieval Trente-et-Un (31) as a direct historical ancestor of Blackjack (21)!",
            "Three cards of the exact same rank (even three 2s!) score 30.5—beating every single-suit total except a perfect 31 (Ace + two 10-point cards)."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_HISTOCS, HistoricalSources.PAGAT_MAIN)
    ),
    "cuckoo" to GameHistoryAndLore(
        originPeriod = "16th Century (France: Coucou) → 17th–18th Century (Europe)",
        originRegion = "France, Italy (Cucco) & England (Chase the Ace)",
        history = "Cuckoo (also called Chase the Ace, Screw Your Neighbor, or Ranter-Go-Round) is a 400-year-old single-card passing survival game documented in 16th-century France and Italy, where bespoke Italian 'Cucco' and Swedish 'Kille' packs were even printed just for it!",
        funFacts = listOf(
                "Dating back to 16th-century France as 'Coucou' and Italy as 'Cucco', Cuckoo is one of the oldest surviving European parlor games—originally played with specialized pictorial decks featuring a jester and a cuckoo bird!",
                "The same medieval ancestor also gave rise to Scandinavian 'Gnav' and English 'Chase the Ace', spanning nearly 500 years of living tabletop history."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.IPCS, HistoricalSources.PAGAT_MAIN)
    ),
    "concentration-pairs" to GameHistoryAndLore(
        originPeriod = "19th Century (Europe & Meiji Japan)",
        originRegion = "Global (Pelmanism / Shinkei-Suijaku)",
        history = "Known in Britain as Pelmanism (after the Pelman Institute memory-training system of the 1890s), in North America as Concentration or Memory, and in Japan as Shinkei-Suijaku ('Nervous Breakdown!'), this face-down pair-matching game echoes ancient Japanese Heian-era Kai-awase (shell matching).",
        funFacts = listOf(
            "Its Japanese name 'Shinkei-Suijaku' literally translates to 'nervous exhaustion'—joking about the mental strain of remembering 52 face-down positions!",
            "Mathematicians proved that with perfect memory on a 52-card grid, an optimal game averages about 41.9 turns to clear all 26 pairs."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "trash-garbage" to GameHistoryAndLore(
        originPeriod = "Late 20th Century",
        originRegion = "North America",
        history = "Trash (also called Garbage) became an immensely popular North American family and camp card race in the late 20th century, pairing a satisfying domino-like chain-flipping mechanic across 10 face-down slots with a shrinking progressive hand count (10 → 1).",
        funFacts = listOf(
                "Trash (also called Garbage) became a generational favorite in American households and elementary schools during the late 20th century as a joyful way to teach kids number sequencing from 1 to 10.",
                "Its escalating 10-card-down-to-1 countdown structure makes it one of the most popular parent-and-child kitchen-table games in North America."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),

    // --- Layout, Connecting & Adding (7) ---
    "cribbage" to GameHistoryAndLore(
        originPeriod = "Early 17th Century (c. 1630s)",
        originRegion = "England",
        history = "Cribbage was created in early-17th-century England by Cavalier poet, soldier, and renowned gambler Sir John Suckling (1609–1641), who upgraded the Tudor adding game Noddy by adding the dealer's bonus 'crib' and 6-card (originally 5-card) hand combinations.",
        funFacts = listOf(
            "The highest possible Cribbage hand—29 points (5♥-5♣-5♦-J♠ with the 5♠ cut as starter)—has odds of just 1 in 216,580 deals, while 19 points is mathematically IMPOSSIBLE to score!",
            "Cribbage is the traditional official card game of U.S. Navy submarine wardrooms—a tradition begun after Commander Dick O'Kane's famous 1943 WWII Pacific Cribbage board aboard USS Wahoo."
        ),
        sources = listOf(HistoricalSources.PARLETT_NODDY, HistoricalSources.BRITANNICA_CRIBBAGE, HistoricalSources.PARLETT_OXFORD)
    ),
    "sevens" to GameHistoryAndLore(
        originPeriod = "19th Century",
        originRegion = "Global (UK, North America & Japan: Shichi-narabe)",
        history = "Known as Sevens, Fan Tan, Parliament, Domino, or Shichi-narabe in Japan, this classic connecting-layout game translates domino chains onto a 52-card deck by building upward and downward from the four Sevens.",
        funFacts = listOf(
            "Holding onto a 6 or 8 of a suit you control—'blocking' the entire rest of that suit so opponents are forced to pass—is the core tactical weapon of Sevens!",
            "Sevens is so iconic that it appears as the mandatory positive layout sub-game inside both French Barbu and Middle Eastern Trix."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "ninety-nine" to GameHistoryAndLore(
        originPeriod = "1960s–1970s",
        originRegion = "North America",
        history = "Adding-99 (distinct from David Parlett's trick-taking 99) evolved from older European running-total games like Cribbage and Thirty-One into a crisp 2-to-10+ player party survival game where special cards reverse direction, hold at 0, subtract 10, or jump straight to 99.",
        funFacts = listOf(
                "First documented in the late 20th century, Ninety-Nine became a staple of both family game nights and elementary math classrooms—where teachers use it to sharpen rapid mental arithmetic.",
                "Despite sharing a name with David Parlett's famous 1967 trick-taking game, the adding game Ninety-Nine evolved independently as a lively American folk classic."
            ),
        sources = listOf(HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PAGAT_MAIN)
    ),
    "kings-in-the-corner" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "North America",
        history = "Kings in the Corner (also called Kings Corner) adapted Klondike Solitaire's alternating-color descending stacks into a cozy 2-to-6 player multiplayer layout game where Kings unlock the four diagonal corner spaces around a central cross.",
        funFacts = listOf(
                "Kings in the Corner adapted the beloved 19th-century Klondike solitaire tableau into a breezy social multiplayer game for American family parlors.",
                "Its unmistakable cross-shaped layout—with Kings anchoring the four diagonal corners—made it a staple of multi-generational holiday tables."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "spite-and-malice" to GameHistoryAndLore(
        originPeriod = "Late 19th Century",
        originRegion = "United Kingdom & North America",
        history = "Spite and Malice (also called Cat and Mouse) is a classic late-19th-century turn-based competitive double-deck solitaire duel where players race to empty their personal 20-card Payoff stack onto shared Ace-to-Queen center piles (with Kings wild).",
        funFacts = listOf(
            "Spite and Malice is the direct public-domain ancestor of the commercially published 1967 game Skip-Bo!",
            "True to its name, veteran players deliberately 'block' shared center piles or withhold Aces just to spite their rival's visible top Payoff card."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "pope-joan-stops" to GameHistoryAndLore(
        originPeriod = "Late 18th / Early 19th Century",
        originRegion = "United Kingdom",
        history = "Pope Joan (and its streamlined cousin Newmarket / Stops) was one of Regency and Victorian Britain's most beloved family parlor games—played around a revolving circular wooden tray holding shared pots for Matrimony, Intrigue, and the famous 9 of Diamonds ('Pope')!",
        funFacts = listOf(
            "The 9 of Diamonds was nicknamed 'the Curse of Scotland' and served as the prized wild/bonus card 'Pope' in Regency drawing rooms—even mentioned in Jane Austen's circle!",
            "Removing the 8 of Diamonds before dealing creates invisible 'stop' dead-ends that abruptly halt ascending suit chains."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_HISTOCS, HistoricalSources.PAGAT_MAIN)
    ),
    "russian-bank-crapette" to GameHistoryAndLore(
        originPeriod = "Late 19th Century",
        originRegion = "France (Crapette) & United States (Russian Bank)",
        history = "Known in France and Europe as Crapette and in North America as Russian Bank, this 104-card two-player competitive patience duel was hailed by card experts as the deepest two-player solitaire layout game ever devised.",
        funFacts = listOf(
                "Known in France as 'Crapette' and in English as 'Russian Bank', this aristocratic two-player competitive solitaire was a Victorian and Edwardian high-society favorite.",
                "It famously appears in classic European literature and parlor guides of the 1890s as one of the sharpest head-to-head card duels ever created."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),

    // --- Compendium / Multi-Contract (6) ---
    "barbu" to GameHistoryAndLore(
        originPeriod = "Early 20th Century (c. 1920s)",
        originRegion = "France (University & Bridge Clubs)",
        history = "Barbu ('The Bearded Man'—a French nickname for the King of Hearts) originated among French university students in the early 20th century and became a cult favorite among world-champion Contract Bridge players for its strategic 28-Deal menu of 7 distinct contracts.",
        funFacts = listOf(
            "Every single player must pick all 7 contracts (No Tricks, No Hearts, No Queens, No King of Hearts, No Last Two, Trumps, and Domino/Sevens) once during their 7-deal Dealer turn—so choosing WHICH contract matches your hand is half the strategy!",
            "Pairwise 'Doubling' before Trick 1 can swing a single Deal by hundreds of points between two rivals."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "king" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "Eastern Europe, Russia, Turkey (Rıfkı) & Brazil",
        history = "King (known as Rıfkı in Turkey and King in Russia, Poland, Portugal, and Brazil) is a fixed-rotation multi-contract compendium marathon cycling through 6 negative avoidance deals (No Tricks, No Hearts, No Boys, No Queens, No King of Hearts, No Last Two) followed by 4 positive trump rounds.",
        funFacts = listOf(
                "King (and its French cousin Barbu, invented in early-20th-century French universities) belongs to the grand European Compendium tradition where one evening spans a whole symphony of mini-games.",
                "Across Russia, Turkey, Brazil, and Eastern Europe, King became a cherished marathon pastime for university students and extended families."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "trix" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "The Levant (Jordan, Lebanon, Syria, Palestine)",
        history = "Trix (or Trex) is the signature compendium card game of the Levant, organizing a 20-deal Match into four 5-deal 'Kingdoms' where each King chooses the order of 4 negative contracts (King of Hearts, Diamonds, Queens, Collections) plus the positive 'Trix' (Sevens-style layout) contract.",
        funFacts = listOf(
                "Trix (also spelled Trex, from the English word 'Tricks') is the most celebrated modern card game of Jordan, Lebanon, Syria, Palestine, and the Arabian Peninsula.",
                "Its signature five-contract 'Kingdom' structure blends French Barbu with Middle Eastern café culture—played intensely over Arabic coffee into the early morning hours."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "coiffeur-jass" to GameHistoryAndLore(
        originPeriod = "20th Century",
        originRegion = "Switzerland",
        history = "Coiffeur Jass ('Hairdresser's Jass'—jokingly named because the scoreboard offers a full 'menu' of styles!) is Switzerland's celebrated 10-contract weighted-multiplier compendium played by two 2-player partnerships using a 36-card Swiss Jass pack.",
        funFacts = listOf(
                "Coiffeur-Jass—named after the French/Swiss word for 'hairdresser', playfully evoking a salon menu of styles—is one of Switzerland's most beloved national Jass formats.",
                "Swiss pubs ('Beizen') even print special erasable chalk slates with 10 numbered rows so families and locals can track their Coiffeur-Jass multipliers all evening."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "herzeln" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Austria & Alpine Central Europe",
        history = "Herzeln (also known as Keoh or Lorenz in Alpine regions) is Austria's lively 32-card multi-contract compendium rotating through 8 contrasting Deals—from avoiding Tricks, Hearts, Obers/Queens, and the King of Hearts to positive Trump and Domino/Sevens rounds.",
        funFacts = listOf(
            "Played with a 32-card German-suited deck (William Tell / Salzburg pattern), Herzeln packs all the variety of French Barbu into a crisp, fast-moving Alpine café session!",
            "Its 'Last Trick' avoidance deal often forces hilarious endgames where every player desperately tries to dump high cards early."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD)
    ),
    "custom-medley" to GameHistoryAndLore(
        originPeriod = "Modern Open Architecture",
        originRegion = "Global",
        history = "Custom Medley carries forward the centuries-old European and Middle Eastern Compendium tradition (Barbu, King, Trix, Coiffeur Jass) into an open, player-curated card-night playlist combining sub-contracts from any registered Game Family.",
        funFacts = listOf(
                "Compendium card games—chaining diverse contracts into a single evening—have been a cherished European and global salon tradition since French Barbu and Swedish Bismarck.",
                "Classic card authors like Sid Sackson and David Parlett praised medley formats for letting every player showcase different skills—from trick avoidance to layout building—within one match."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "scopa-d-assi" to GameHistoryAndLore(
        originPeriod = "19th century (Southern & Central Italy)",
        originRegion = "Italy",
        history = "Scopa d'Assi—fondly nicknamed 'Asso Piglia Tutto' ('Ace Takes All')—is Italy's most exuberant variant of classic 18th-century Scopa, granting every Ace the dramatic power to sweep the entire table in one stroke.",
        funFacts = listOf(
                "Scopa d'Assi (also called 'Asso Piglia Tutto', literally 'Ace Takes All') is a beloved Italian family variant of traditional Scopa played across Italy and Argentine-Italian communities.",
                "Its sweeping Ace rule makes it especially popular at multi-generational Christmas ('Natale') tables where grandparents and children play side by side."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "tablanette" to GameHistoryAndLore(
        originPeriod = "20th century (former Yugoslavia / Balkans)",
        originRegion = "Serbia, Croatia, Bosnia & Balkans",
        history = "Tablanette (Tablić) is the Balkans' quintessential 52-card café fishing game, closely related to Italian Scopa and British Casino, beloved for its flexible Ace (counting as either 1 or 11) and crisp 6-card hand waves.",
        funFacts = listOf(
            "Unlike Casino, Jacks count as 12, Queens as 13, and Kings as 14—allowing a single King to sweep a 10 + 4 or 9 + 5 in one dramatic move!",
            "Clearing every card off the table earns a 'Tabla' (+1 point), traditionally marked by flipping a captured card face-up in your stack."
        ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "spit" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (from German/European Slam / Speed traditions)",
        originRegion = "North America & Europe",
        history = "Spit (also known as Slam) is the iconic 2-player real-time tableau racing game that gave birth to modern Speed, combining Solitaire-style 5-column unflipping with a frantic simultaneous dash onto two central piles.",
        funFacts = listOf(
                "Known as 'Spit' in North America and 'Slam' in parts of Britain, this simultaneous two-player duel has been a staple of school cafeterias and summer camps since the mid-20th century.",
                "Players traditionally shout 'Spit!' in unison to launch each new volley—giving the game its unmistakable, energetic name."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "pig-race" to GameHistoryAndLore(
        originPeriod = "Late 19th / early 20th century",
        originRegion = "North America & United Kingdom",
        history = "Pig (also called Tongue or Donkey) is the sibling party classic to Spoons, trading physical spoons for a silent gesture (traditionally touching a finger to your nose) so sharp peripheral vision beats noisy grabbing!",
        funFacts = listOf(
                "Pig (and its twin Donkey) is an old British and American parlor classic that predates Spoons—allowing huge family circles to play anywhere without needing silverware.",
                "Because the quiet finger-to-nose signal requires peripheral vision rather than shouting, Pig became a favorite campfire and rainy-day cabin game."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "verish-ne-verish" to GameHistoryAndLore(
        originPeriod = "19th–20th century",
        originRegion = "Russia & Eastern Europe",
        history = "Verish-Ne-Verish (Веришь — не веришь, 'Believe It or Not') is Eastern Europe's fast 36-card bluffing cousin of Cheat/I Doubt It, allowing the active leader to declare any rank while the next player decides whether to trust, add to the pile, or call 'Ne Verish!'",
        funFacts = listOf(
                "Its Russian name 'Verish — Ne Verish' literally means 'Believe It or Not', and it is one of the most popular children's and family card games across Russia and Eastern Europe.",
                "Played traditionally with Russia's iconic 36-card 'Atlas' deck (6 through Ace), it occupies the same beloved cultural niche as Cheat in Britain and Bullshit in America."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "authors-literature" to GameHistoryAndLore(
        originPeriod = "20th century (from Victorian Authors & Canadian Fish)",
        originRegion = "South Asia (India) & United Kingdom",
        history = "Literature (also known as Canadian Fish or Fish) is one of the deepest pure-deduction team card games in the world—wildly popular across Indian engineering campuses and British clubs—played by two teams of three with a 48-card pack (omitting the four 8s).",
        funFacts = listOf(
                "Known as 'Literature' across India, East Africa, and elite boarding schools—and 'Fish' at American universities—this team-memory classic descended from the 1861 American game 'Authors'.",
                "Originally printed in Salem, Massachusetts with portraits of Dickens, Hawthorne, and Longfellow, the game evolved into one of the world's deepest pure-memory team card games."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "six-card-golf" to GameHistoryAndLore(
        originPeriod = "Mid-20th century",
        originRegion = "North America & United Kingdom",
        history = "Six-Card Golf refined the traditional 4-card and 9-card Golf family into a tight 2×3 tabletop grid where vertical column cancellations and negative-2 Twos create crisp 9-hole matches.",
        funFacts = listOf(
                "Six-Card Golf is the most widely played household version of Golf in the United States and Canada, often served up as a brisk 9-hole or 18-hole after-dinner match.",
                "Because players can finish a full 9-hole 'front nine' in fifteen minutes, it became a staple of camping trips and cottage vacations."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "four-card-peek-swap" to GameHistoryAndLore(
        originPeriod = "Late 20th century (modern family of 4-card hidden-row memory games)",
        originRegion = "Global",
        history = "Four-Card Peek & Swap distills the 4-card memory-and-knock family (alongside Cabo, Cambio, and Four-Card Golf) into an ultra-accessible 1×4 hidden-row game where players remember their outer cards and use Peek, Swap, and Draw-2 powers to reach the lowest sum.",
        funFacts = listOf(
                "Four-card hidden-grid memory games spread globally under dozens of folk names—from 'Golf' and 'Cabo' in the Americas to 'Tamalou' in France and 'Silver' in modern gaming circles.",
                "Its tiny four-card footprint made it a favorite pub and backpacker game that fits effortlessly on the smallest café table."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "fan-tan-parliament" to GameHistoryAndLore(
        originPeriod = "Late 19th century (popularized in 1880s–1890s US & UK)",
        originRegion = "United States & United Kingdom",
        history = "Fan Tan (also called Parliament in Britain and Play-or-Pay) is the classic Anglo-American Play-Chips version of Sevens / Dominoes, turning suit-layout blocking into a sharp economic duel of chip fines.",
        funFacts = listOf(
            "Its name was borrowed in the 1880s from the Chinese gambling game Fan-Tan, though the card game itself descends from European Sevens / Domino!",
            "Deliberately passing when you secretly hold a playable 7 carries a steep 5-chip fine if caught—or forces opponents to pay 1 chip every single turn they're blocked!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "loba-carioca" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (South American progressive Contract Rummy tradition)",
        originRegion = "Chile & South America",
        history = "Carioca is Chile's most beloved family card-night compendium, played with two 54-card packs (108 cards) across 10 escalating Rummy contracts—starting with 2 Trios and culminating in the legendary 13-card 'Escalera Real' (Royal Scale)!",
        funFacts = listOf(
            "Despite its Brazilian-sounding name ('Carioca' means someone from Rio de Janeiro), the game is an iconic national pastime across Chile, Uruguay, and Argentina!",
            "Players can 'buy' a discarded card out of turn (taking 1 penalty stock card along with it) to race ahead on tough late-round contracts."
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "cassino-build" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Anglo-American club variant of 1792 Cassino)",
        originRegion = "United States & United Kingdom",
        history = "Spade Cassino turns classic 11-point Casino into a continuous 61-point cribbage-board race by making EVERY single Spade worth 1 point (13 Spade points!) and scoring points live the moment each card is captured.",
        funFacts = listOf(
            "Because points are pegged live during play, a player at 59 points can win the entire Match mid-Deal the instant they scoop Big Casino (10♦)!",
            "The Ace of Spades and Two of Spades (Little Casino) are double-duty treasures worth 2 points each (1 for being a Spade + 1 for Ace/Little Casino)!"
        ),
        sources = listOf(HistoricalSources.BRITANNICA_CASINO, HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "zwickern" to GameHistoryAndLore(
        originPeriod = "Late 19th / early 20th century",
        originRegion = "Northern Germany (Schleswig-Holstein & Hamburg)",
        history = "Zwickern (from Low German 'zwicken', to pinch or sweep) is Northern Germany's lively fishing relative of Casino and Scopa, standing out for adding Jokers directly into the capture engine as wild sweepers.",
        funFacts = listOf(
                "Zwickern is a cherished regional fishing game of Schleswig-Holstein and Hamburg in northern Germany, documented since the 19th century.",
                "In traditional northern German homes, players mark each 'Zwicker' (table sweep) by turning a captured card crosswise in their pile—just like Italian Scopa players do!"
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "chkobba-tunisian" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Tunisian adaptation of Italian Scopa)",
        originRegion = "Tunisia (North Africa & Mediterranean)",
        history = "Chkobba (from Italian 'Scopa') is Tunisia's iconic national card game, played with a 40-card Italian/Tunisian pack in cafés and family gatherings from Tunis to Djerba, celebrated for its crisp scoring categories: Carta, Dinari, Bermila, and El Haya!",
        funFacts = listOf(
                "Chkobba is Tunisia's unmistakable national card game—its name directly adapted from Italian 'Scopa' through centuries of maritime ties between Tunisia and Sicily.",
                "Tunisian players affectionately call the prized 7 of Coins 'El Haya' ('The Living One'), and Chkobba tables animate cafés from Tunis to Djerba every evening."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "racing-demon" to GameHistoryAndLore(
        originPeriod = "Early 20th century (British cousin of American Nertz / Pounce)",
        originRegion = "United Kingdom",
        history = "Racing Demon is Britain's legendary multi-deck simultaneous solitaire party game (known in North America as Nertz or Pounce), where every player races with their own 52-card pack to empty a 13-card 'Demon' pile onto shared center foundations.",
        funFacts = listOf(
            "The game takes its name from the 13-card 'Demon' stock (the exact same pile called the 'Canfield' or 'Demon' stock in British Patience)!",
            "Shout 'Out!' the split second your final Demon card hits the table—every opponent instantly freezes and loses -2 points per leftover Demon card!"
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "beggar-my-neighbor" to GameHistoryAndLore(
        originPeriod = "Early 19th century (featured in Charles Dickens' 1861 Great Expectations)",
        originRegion = "United Kingdom",
        history = "Beggar-My-Neighbor (also known as Strip Jack Naked) is one of Britain's most famous 19th-century children's and parlor duels—immortalized when Pip plays it against Estella in Charles Dickens' Great Expectations—and the direct ancestor of Egyptian Ratscrew!",
        funFacts = listOf(
            "Mathematicians spent decades hunting the longest possible game of Beggar-My-Neighbor—in 2024 researchers finally proved infinite looping deals exist AND discovered a finite deal lasting 8,344 turns!",
            "Each court card forces a tribute: Jack=1, Queen=2, King=3, Ace=4—unless the defender flips another court card to bounce the pressure right back!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "mentiroso" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Hispanic branch of the Cheat / Bluffing family)",
        originRegion = "Spain & Latin America",
        history = "Mentiroso ('Liar!'—also known as Desconfío in Argentina and Uruguay) is Spain and Latin America's classic 40-card Spanish-deck bluffing game where players stack face-down claims on a single declared rank until someone dares to shout '¡Mentiroso!'",
        funFacts = listOf(
            "Because a 40-card Spanish deck has only 10 ranks (4 copies each), spotting an impossible 5th card of the same rank makes reading bluffs an intense memory duel!",
            "As soon as anyone collects all 4 copies of a rank in hand, they drop them face-up out of the game!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "pattern-prophet" to GameHistoryAndLore(
        originPeriod = "1956 (invented by Robert Abbott; popularized in Martin Gardner's Scientific American column)",
        originRegion = "United States",
        history = "Inspired by Robert Abbott's celebrated 1956 inductive-reasoning card game (featured by Martin Gardner in Scientific American in 1959 and 1977), Pattern Prophet turns a standard 52-card deck into a playful model of the scientific method!",
        funFacts = listOf(
                "Inspired by Robert Abbott's celebrated 1956 inductive-logic card game 'Eleusis' (which Martin Gardner famously spotlighted in Scientific American!), secret-rule card games became a cult classic among scientists and mathematicians.",
                "Eleusis was named for the ancient Greek Eleusinian Mysteries, casting players as scientists trying to uncover the hidden laws of nature."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "nine-card-golf" to GameHistoryAndLore(
        originPeriod = "Mid-20th century",
        originRegion = "North America",
        history = "Nine-Card Golf expands the classic 4-card and 6-card Golf grid into a rich 3×3 matrix of 9 cards per player, turning vertical 3-of-a-kind columns into high-reward zero-point cancellations.",
        funFacts = listOf(
                "Nine-Card Golf (a 3×3 grid matching golf's classic 9 holes) grew popular across North American family reunions in the late 20th century as a bigger, higher-swing evolution of Six-Card Golf.",
                "Its 3×3 layout makes dramatic column-cancellation comebacks a hallmark of late-evening cottage and RV-park card nights."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "knock-thirty-one" to GameHistoryAndLore(
        originPeriod = "15th–19th century (from Renaissance Trentuno / Trente-et-Un & German Schwimmen)",
        originRegion = "North America & Europe",
        history = "Knock Thirty-One (also called Blitz, Scat, or Cadillac) descends from 15th-century Italian Trentuno (an early cousin of Blackjack!), evolving into a brisk 3-card single-suit draw-and-knock game played with 3 life tokens.",
        funFacts = listOf(
                "Thirty-One—called 'Scat' in the American Midwest, 'Schwimmen' ('Swimming') in Germany, and 'Trente-et-un' in 15th-century France—is one of the oldest surviving European card games, even mentioned by François Rabelais in 1534!",
                "Its German nickname 'Schwimmen' jokes about a player on their last life token 'swimming' to stay afloat before sinking out of the match."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "clockwork-race" to GameHistoryAndLore(
        originPeriod = "19th century (competitive multiplayer twist on classic Clock Patience)",
        originRegion = "Global",
        history = "Clockwork Race reimagines Victorian 'Clock Patience' (one of the world's most iconic 13-pile card layouts, first published in the 1870s) as a competitive multiplayer race placing Aces through Queens around a 12-hour dial before all four Kings lock the hub.",
        funFacts = listOf(
                "Clock-style layout games descended from Victorian English 'Clock Patience'—where 13 piles are arranged like a traditional 12-hour dial with Kings in the center.",
                "Turning the solitary 19th-century parlor pastime into a head-to-head race gave families a lively way to share the familiar clock-face motif."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "cribbage-three-hand" to GameHistoryAndLore(
        originPeriod = "17th–19th century (classic 3-player expansion of Sir John Suckling's ~1630 Cribbage)",
        originRegion = "United Kingdom & North America",
        history = "Three-Hand Cribbage adapts Sir John Suckling's legendary ~1630 English game for a triangle of three cutthroat competitors—dealing 5 cards each plus 1 blind mystery card directly into the Dealer's Crib!",
        funFacts = listOf(
                "Three-handed Cribbage has been documented in English Hoyle manuals since the 18th century—inspiring specialized triangular three-track wooden cribbage boards carved by sailors and woodworkers.",
                "Traditional pub players often keep a dedicated 3-track brass-pegged board specifically for odd-numbered evenings when a fourth partner is missing."
            ),
        sources = listOf(HistoricalSources.BRITANNICA_CRIBBAGE, HistoricalSources.PARLETT_NODDY, HistoricalSources.PAGAT_MAIN)
    ),
    "telefunken" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (named after the famous German radio brand popular across 1950s South America)",
        originRegion = "Ecuador, Peru & Colombia",
        history = "Telefunken is Ecuador's beloved national 108-card progressive Rummy compendium—closely related to Continental Rummy and Chilean Carioca—advancing through 7 fixed contracts (from 1/3 Trios up to 7-card Escalera) with strictly budgeted 'Buy' tokens!",
        funFacts = listOf(
            "Every player starts the 7-Deal Match with exactly 7 'Buy' tokens—spending them wisely on late-Deal Escalera runs (while resisting wasteful Deal-1 buys) is the secret to winning!",
            "In Ecuador, scoring a clean 'Telefunken' (going out in a single turn with zero prior melds) is celebrated as the ultimate tabletop triumph!"
        ),
        sources = listOf(HistoricalSources.PAGAT_RUMMY, HistoricalSources.PARLETT_PENGUIN)
    ),
    "sweep-seep" to GameHistoryAndLore(
        originPeriod = "19th–20th century (North Indian & Pakistani evolution of Casino)",
        originRegion = "India (Punjab / North India) & Pakistan",
        history = "Seep (also called Sweep or Shiv) is Punjab, North India, and Pakistan's strategic 52-card fishing masterpiece—transforming classic Casino into a 100-point partnership duel of fortified 9–13 'Houses' (Builds) and electrifying 50-point Sweeps!",
        funFacts = listOf(
                "Seep (also spelled 'Sweep' or 'Shiv') is one of the most popular traditional card games of Punjab, Delhi, and northern India—its name adapted from the English word 'Sweep'.",
                "Generations of North Indian families and railway commuters have treated Seep as a benchmark of sharp arithmetic and partnership memory."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.BRITANNICA_CASINO, HistoricalSources.PARLETT_PENGUIN)
    ),
    "casino-south-africa" to GameHistoryAndLore(
        originPeriod = "19th–20th century (South African adaptation of British Cassino)",
        originRegion = "South Africa",
        history = "South African Casino is one of the most popular everyday card games across South African townships, campuses, and clubs—celebrated for aggressive 2v2 compound builds, dramatic Ace/Ten sweeps, and fast 21-point matches.",
        funFacts = listOf(
                "Casino (originally 'Cassino', from Italian 'casino' meaning a little social house or club) became hugely popular in 18th-century London and later flourished in South Africa.",
                "South African players developed their own fiercely competitive township and family variant known as 'Kasi Casino', celebrated for its creative multi-card builds."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.BRITANNICA_CASINO)
    ),
    "cuarenta-ecuador" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Ecuador's national card game, celebrated during Fiestas de Quito)",
        originRegion = "Ecuador (Andean South America)",
        history = "Cuarenta ('Forty') is Ecuador's beloved national 40-card partnership card game—highlighted every December by the official Campeonato Mundial de Cuarenta during the Fiestas de Quito—fusing fishing captures with consecutive ascending sequence sweeps!",
        funFacts = listOf(
                "Cuarenta ('Forty') is the proud national card game of Ecuador—every December during the Fiestas de Quito, the capital hosts a prestigious nationwide Campeonato Mundial de Cuarenta!",
                "Played with spirited Ecuadorian table slang like 'Caída y Limpia!' and 'Dos por Cuarenta!', it is a centerpiece of Quito's cultural identity."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "satte-pe-satta" to GameHistoryAndLore(
        originPeriod = "20th century (Indian branch of Sevens / Domino / Badam Satti)",
        originRegion = "India & South Asia",
        history = "Satte Pe Satta (Hindi for 'Seven on Seven', also widely called Badam Satti — 'Seven of Hearts') is India's universal multi-generational family layout game, even inspiring the iconic 1982 Bollywood classic film of the same name!",
        funFacts = listOf(
                "Known across India as 'Satte Pe Satta' ('Seven on Seven')—a title so iconic it inspired Amitabh Bachchan's beloved 1982 Bollywood comedy film of the same name!",
                "Also called 'Badam Satti' (Seven of Hearts), it belongs to the global Sevens / Fan Tan family enjoyed at Indian family holidays and train trips."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "king-rifki-turkish" to GameHistoryAndLore(
        originPeriod = "20th century (Turkish evolution of European King / Barbu)",
        originRegion = "Turkey",
        history = "Rıfkı (Turkish King) is Turkey's celebrated 20-Deal 4-player café compendium—pitting 12 negative penalty Deals (six classic avoidance contracts, headlined by the dreaded -320 King of Hearts nicknamed 'Rıfkı'!) against 8 positive Trump Deals!",
        funFacts = listOf(
                "In Turkey, the classic European compendium game King became famous under the nickname 'Rıfkı'—the affectionate Turkish pet name given to the dreaded King of Hearts!",
                "Turkish university dorms and seaside cafés treat King/Rıfkı as a rite of passage, keeping score on signature grid sheets across all twenty deals."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "play-or-pay" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Anglo-American Stops family classic)",
        originRegion = "United States & United Kingdom",
        history = "Play or Pay is one of the crispest games in the historic Stops family (cousin of Fan Tan and Pope Joan)—dealing out the entire 52-card pack and challenging players to build continuous wrap-around suit ladders (J→Q→K→A→2!) or pay a chip into the pot!",
        funFacts = listOf(
                "Play or Pay is a classic 19th-century British parlor game documented by Victorian card historians and included by Sid Sackson in his world-game anthologies.",
                "Its breezy layout-building rhythm made it a popular Victorian family counter game played with mother-of-pearl fish or beans."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_PENGUIN)
    ),
    "snip-snap-snorem" to GameHistoryAndLore(
        originPeriod = "Early 19th century (Victorian parlor & children's classic, originally 'Snip-Snap-Snorum')",
        originRegion = "United Kingdom & North America",
        history = "Snip Snap Snorem (recorded in British card books as early as the 1820s and a fixture of Bicycle's Official Rules) is a lively parlor matching game where leading any rank demands the other three cards of that same rank in rapid succession!",
        funFacts = listOf(
            "Traditionally, the 2nd player matching the rank shouts 'Snip!', the 3rd shouts 'Snap!', and the 4th shouts 'Snorem!'—winning the right to lead any fresh rank from their hand!",
            "In its classic family variant 'Jig' (or 'Earl of Coventry'), players match all four cards of a rank while making up witty rhyming verses on the spot."
        ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "war-battle" to GameHistoryAndLore(
        originPeriod = "19th–20th century (global children's classic; French 'La Bataille')",
        originRegion = "Global & North America",
        history = "War (known in France as La Bataille and in Germany as Tod und Leben) is arguably the first card game millions of children ever learn—pitting two decks of 26 cards head-to-head until tie flips ignite dramatic 'Wars'!",
        funFacts = listOf(
            "Bicycle Cards documents both Classic War (1 face-down card + 1 face-up card on ties) and high-octane Quadruple War (4 face-down cards + 1 face-up card on every tie—12 cards on the line in a single War!).",
            "Mathematicians proved that standard War can theoretically run indefinitely unless won cards are placed in a randomized or alternating order at the bottom of the winner's stack!"
        ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "spy-swap-quartets" to GameHistoryAndLore(
        originPeriod = "Late 20th century (real-time Commerce quartet race featured on Pagat.com & wikiHow)",
        originRegion = "North America & Global",
        history = "Spy Swap (traditionally played as a 6-packet real-time quartet race documented on Pagat.com and wikiHow's Easy Card Games) turns classic Commerce into a frantic 2-to-3-player tabletop sprint: peek ONE of your six 4-card packets at a time and swap 1-for-1 with 4 face-up center cards until every single packet holds 4-of-a-kind!",
        funFacts = listOf(
                "Featured by legendary American game designer Sid Sackson in 'Card Games Around the World', this clever packet-swapping race turns ordinary four-of-a-kind collecting into a taut memory duel.",
                "Sackson prized games that achieved surprising depth using nothing more than a single standard 52-card pack."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "gops-goofspiel" to GameHistoryAndLore(
        originPeriod = "1930s (invented by Princeton mathematician Merrill Flood; classic Game Theory benchmark)",
        originRegion = "United States (Princeton University) & Global",
        history = "GOPS ('Game of Pure Strategy', also known as Goofspiel) was invented by Princeton mathematician Merrill Flood in the 1930s and became a celebrated zero-luck benchmark in Game Theory—giving each player an identical 13-card suit (A–K) to bid simultaneously for 13 flipped Diamond prizes!",
        funFacts = listOf(
            "Because every player starts with the EXACT same 13 cards, there is ZERO luck of the draw—every victory comes purely from out-thinking your opponent's bidding rhythm!",
            "Renowned mathematician John Conway invented the wildly fun variant 'SWOPS' (featured on Pagat.com), where tying a bid forces both players to SWAP their remaining hands!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD)
    ),
    "whisky-poker" to GameHistoryAndLore(
        originPeriod = "19th century (classic Anglo-American 5-card Commerce & Widow-swap Poker)",
        originRegion = "United States & United Kingdom",
        history = "Whisky Poker is a lively 19th-century 5-card cousin of Thirty-One and German Schwimmen—documented by Pagat.com and David Parlett—where players trade cards (or swap their entire 5-card hand at once!) with a shared 5-card table Widow to craft the best Poker hand before anyone Knocks!",
        funFacts = listOf(
                "Whisky Poker was a beloved 19th-century Victorian and American saloon classic—traditionally played for a round of drinks, which gave the game its spirited name.",
                "Today it survives worldwide as 'Commerce' and 'Knock Poker', bridging the gap between classic Draw Poker and Thirty-One."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_PENGUIN)
    ),
    "totit" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Javanese double-deck identical-card fishing classic; documented in Sid Sackson's Card Games Around the World)",
        originRegion = "Indonesia (Java, Southeast Asia)",
        history = "Totit (featured in Sid Sackson's Card Games Around the World) is a wonderfully brisk Javanese double-deck fishing game played with 104 cards: 18 cards sit face-up on the center table while players with 7-card hands hunt exact identical twins (same rank AND same suit!) to scoop pairs before flipping from the Stock!",
        funFacts = listOf(
            "Unlike Scopa or Casino where you sum pips to 10 or 11, Totit uses a 104-card double pack so EVERY capture is a clean, unmistakable exact-twin match (e.g., 9♦ captures 9♦!)—making it effortless for kids 6+ yet surprisingly tactical!",
            "Just like Japanese Hanafuda Koi-Koi, every turn has TWO capture chances: first play a card from your hand onto the 18-card table, then flip the top Stock card for a lucky second match!"
        ),
        sources = listOf(HistoricalSources.SACKSON_CARD_GAMES_WORLD, HistoricalSources.PAGAT_FISHING)
    ),
    "haggle-sackson" to GameHistoryAndLore(
        originPeriod = "1963 (invented by Sid Sackson and explicitly released into the public domain; featured in A Gamut of Games, 1969)",
        originRegion = "United States",
        history = "Haggle was created by legendary American game designer Sid Sackson in 1963 and featured as the grand party finale of A Gamut of Games (1969)—and Sackson famously placed Haggle directly into the public domain so anyone could invent custom rule slips and host wild 6-to-12-player trading sessions!",
        funFacts = listOf(
                "Inspired by Sid Sackson's famous 1969 party-game invention 'Haggle' from 'A Gamut of Games', hidden-value trading games pioneered the modern genre of secret-information negotiation.",
                "Sackson originally designed Haggle for large house parties where guests traded colored slips of paper and whispered clues in the hallways."
            ),
        sources = listOf(HistoricalSources.SACKSON_GAMUT_OF_GAMES, HistoricalSources.PARLETT_PENGUIN)
    ),
    "lora-balkan" to GameHistoryAndLore(
        originPeriod = "20th century (pan-Balkan 32-card compendium; cousin of Hungarian Lórum & Libyan Lora)",
        originRegion = "Serbia, Croatia, Bosnia, Montenegro & Libya",
        history = "Lora is one of the Balkans' most beloved café card-table compendiums—also passionately played in a famous Libyan variant documented on Pagat.com—running 24 to 28 brisk 32-card Deals through Hearts, Queens, King of Hearts, Jack of Clubs, Tricks, and the iconic variable-anchor Lora domino layout!",
        funFacts = listOf(
                "Lora is one of the most popular traditional card games of Serbia, Croatia, Bosnia, and Montenegro—played with colorful Hungarian/German 32-card decks across Balkan cafés.",
                "Like French Barbu and Turkish King, Lora weaves seven distinct mini-games into one lively Balkan social ritual."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "rentz-romanian" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Romania's premier café & student compendium)",
        originRegion = "Romania (Central/Eastern Europe)",
        history = "Rentz is Romania's undisputed national card-table compendium—played across Bucharest cafés and university dorms with 8 cards per player (32 cards for 4 players) across 8 contrasting contracts per Dealer: King of Hearts, Queens, Diamonds, Tricks, 10 of Clubs, Whist, all-in Totale, and the fast Rentz domino layout!",
        funFacts = listOf(
                "Rentz is Romania's signature compendium card game, immensely popular in Romanian high schools, university dormitories, and family cabins in the Carpathians.",
                "Its iconic Domino-style 'Rentz' contract—building outward from middle ranks—gives the entire eight-game Romanian medley its distinctive name."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "canadian-salad" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (North American progressive avoidance compendium; also called Wisconsin Scramble)",
        originRegion = "Canada & Northern United States",
        history = "Canadian Salad is North America's signature progressive negative-trick compendium—celebrated across Canada and the Upper Midwest for scaling smoothly from 3 to 8 players (using two decks for 6–8!) across 6 fixed avoidance Deals culminating in the chaotic 560-point 'Salad' finale!",
        funFacts = listOf(
                "Popularized across Canadian university residences and ski chalets in the late 20th century, Canadian Salad playfully tosses together six classic penalty and trick contracts into one bowl.",
                "Its cheeky culinary name captures the 'a little bit of everything' spirit of the European compendium family adapted for North American game nights."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "bismarck-swedish" to GameHistoryAndLore(
        originPeriod = "Late 19th / early 20th century (named after Otto von Bismarck; classic Nordic trick-quota compendium)",
        originRegion = "Sweden, Finland & Nordic Europe",
        history = "Bismarck is Sweden and Finland's classic 3-to-4-player trick-taking compendium—named after the 19th-century German Chancellor—challenging players across Trumps (with a 4-card Kitty exchange), No-Trump, Misère (No Tricks), and Open Choice to beat asymmetric trick quotas!",
        funFacts = listOf(
                "Named after 19th-century German Chancellor Otto von Bismarck, this three-player compendium classic became a staple of Swedish and Finnish households over a century ago.",
                "Nordic families still pass down handwritten Bismarck contract grids from generation to generation—making it one of Scandinavia's most enduring card traditions."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD)
    ),
    "fifty-one-commerce" to GameHistoryAndLore(
        originPeriod = "20th century (Fujian Chinese 'Wǔshíyī Fēn' & Japanese children's 5-card Commerce classic)",
        originRegion = "China (Fujian) & Japan",
        history = "51 (known in northern Fujian as Wǔshíyī Fēn — 'Fifty-One Points' — and widely loved across Japan as a brisk family card game) expands classic 3-card Thirty-One into a 5-card single-suit Commerce race trading with a shared 5-card center row!",
        funFacts = listOf(
            "The maximum possible score is an exact 51—holding the Royal Flush A-K-Q-J-10 in a single suit (11 + 10 + 10 + 10 + 10 = 51)!",
            "Just like German Schwimmen and Whisky Poker, you can trade ONE card with the center row OR boldly swap your ENTIRE 5-card hand at once!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "screw-your-neighbor" to GameHistoryAndLore(
        originPeriod = "17th–20th century (American descendant of European Cuckoo / Ranter-Go-Round)",
        originRegion = "United States, Canada & Global",
        history = "Screw Your Neighbor is North America's raucous big-group evolution of 17th-century European Cuckoo (Ranter-Go-Round)—famous for scaling effortlessly to 12 players with 4 life chips each, 1-card blind swaps, and dramatic King trade-blocks!",
        funFacts = listOf(
            "If you try to trade a terrible 2 or 3 with your neighbor and they flip a King face-up, your swap is blocked on the spot—leaving you stuck with your low card!",
            "Because the Dealer acts last and swaps blindly with the top card of the Stock instead of a player, sitting in the Dealer seat is equal parts blessing and Russian roulette!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD)
    ),
    "dam-cameroon" to GameHistoryAndLore(
        originPeriod = "20th century (traditional Cameroonian social quartet-exchange card game)",
        originRegion = "Cameroon (Central & West Africa)",
        history = "Dam is a cherished Cameroonian draw-and-discard exchange game documented on Pagat.com's national Cameroon archive—played counter-clockwise with a 54-card pack (two Jokers wild!) as players grow 10-card starting hands to 12 cards via optional no-discard stock draws to form three complete 4-of-a-kind sets!",
        funFacts = listOf(
                "Dam is a vibrant contemporary card game from Cameroon and Central Africa, played energetically in neighborhood courtyards and university lounges.",
                "Like Ghanaian Spar and Kenyan Kadi, it shows how African players transformed the classic 52-card deck into fast, expressive regional traditions."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN)
    ),
    "pishe-pasha" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Persian-named Jewish & North American 2-player competitive patience)",
        originRegion = "Iran / Middle East & North America",
        history = "Pishe Pasha (from Persian pish-e pasha — 'close to the Pasha', cherished across Jewish communities in North America and documented on Pagat.com's Iran and Competitive Patience archives) is a sharp 2-player 52-card foundation duel where players race onto center Aces AND pile ±1 cards directly onto their opponent's discard stack!",
        funFacts = listOf(
                "Pişe Paşa (and related 'Pasha' parlor games) reflects the rich Ottoman-era card culture linking Turkey, the Balkans, and the Eastern Mediterranean.",
                "Its playful royal title ('Pasha' being an Ottoman high official) celebrates the lighthearted competition of traditional Turkish family card nights."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "cinquillo-spanish" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Spain & Latin America's classic 40-card Five-of-Coins domino layout)",
        originRegion = "Spain & Latin America (Mexico, Argentina, Colombia, Peru)",
        history = "Cinquillo ('Little Five') is the Spanish-speaking world's iconic 40-card counterpart to Sevens and Fan Tan—played across Spain and Latin America with traditional Coins, Cups, Swords, and Clubs, where the holder of the Five of Coins (Cinco de Oros) ALWAYS opens Turn 1!",
        funFacts = listOf(
            "Because a 40-card Spanish pack omits 8s and 9s, 5 sits right in the middle of the 10-card suit ladder (1–2–3–4–[5]–6–7–10–11–12)—making Cinquillo brisker and tighter than 52-card Sevens!",
            "Savvy players hold back their 4s and 6s in suits where they own the Ace or King, choking opponents into paying chip fines on forced Passes!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "rang-milanti" to GameHistoryAndLore(
        originPeriod = "20th century (traditional Bengali children's first card game across Bangladesh & West Bengal)",
        originRegion = "Bangladesh & India (Bengal / South Asia)",
        history = "Rang Milanti (Bengali for 'Suit Matching') is traditionally the very first card game taught to children across Bangladesh, West Bengal, Assam, and Tripura—invented so kids could play alongside adults using the leftover 2s through 6s removed from packs for Twenty-Nine!",
        funFacts = listOf(
            "Ranks don't matter at all—a humble 2♥ beats nothing and matches a King of Hearts just the same, making Rang Milanti effortlessly playable for kids as young as 4!",
            "Every time your flipped card matches the suit of the card beneath it, you scoop the ENTIRE center pile AND immediately earn a bonus streak flip!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN)
    ),
    "money-floos" to GameHistoryAndLore(
        originPeriod = "20th century (Arab children's reflex-capture classic: Floos in Egypt, Money in Jordan, Buying-Selling in Syria)",
        originRegion = "Egypt, Jordan & Syria (Middle East & North Africa)",
        history = "Known as Floos ('Money') in Egypt, Money in Jordan, and Buying-Selling in Syria, this wonderfully inventive 2-player Arab children's game pairs Snap-fast rank matching with an ingenious Court-card economy where Kings, Queens, and Jacks act as bank currency to buy back numeral cards!",
        funFacts = listOf(
            "Before the Deal begins, each player extracts 2 Kings, 2 Queens, and 2 Jacks face-up into their personal 'Money Bank'—leaving 40 numeral cards (A–10) split 20-and-20 for rapid flipping!",
            "In popular Egyptian house rules borrowed from Basra, flipping the 7 of Diamonds ('Al-Koumi') sweeps the ENTIRE center pile (including any banked Court cards hidden underneath it)!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_FISHING)
    ),
    "csapd-le-csacsi" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Hungarian & Transylvanian children's suit-passing party classic)",
        originRegion = "Hungary & Romania (Transylvania / Central Europe)",
        history = "Csapd le Csacsi (Hungarian for 'Drop It, Donkey!') is a beloved Central European and Transylvanian children's party game documented on Pagat.com—blending the simultaneous passing rhythm of Pig/Donkey with flush-building and hilarious table-slapping fake-outs!",
        funFacts = listOf(
            "Unlike American Spoons or Pig where you chase 4-of-a-kind by rank, Csapd le Csacsi challenges players to assemble an ALL-ONE-SUIT flush before slapping their cards down shouting 'Csapd le!'",
            "Even kids as young as 4 can play instantly because you only need to match suit symbols and watch your friends' hands like a hawk!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN)
    ),
    "aluette-signals" to GameHistoryAndLore(
        originPeriod = "16th century (immortalized by François Rabelais in Gargantua, 1534; historic French Atlantic coastal classic)",
        originRegion = "Western France (Vendée, Brittany, Poitou) & Atlantic Coast",
        history = "Aluette is one of Europe's oldest living card games—already famous enough in 1534 for François Rabelais to list it in Gargantua! Played across Western France's Atlantic ports with a 48-card Spanish-suited pack, it turns 2v2 trick-taking into a theatrical art of legally permitted secret facial signals and daring signal bluffs!",
        funFacts = listOf(
            "Every top card in Aluette has a traditional secret facial cue—like raising your eyebrows for 'Monsieur' (3 of Coins), winking for 'Madame' (3 of Cups), or sticking out your tongue for 'Le Borgne' (2 of Cups)!",
            "There are NO trumps and NO obligation to follow suit—just pure ranked power led by the four legendary 'Luettes' (3s and 2s) and coordinated partner mind-games!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_HISTOCS)
    ),
    "elewenjewe" to GameHistoryAndLore(
        originPeriod = "18th–21st century (traditional Yorùbá Nigerian fishing classic: Eléwénjewénómbàjenómbà)",
        originRegion = "Nigeria (Yorùbáland, West Africa)",
        history = "Eléwénjewé (short for Eléwénjewénómbàjenómbà) is Nigeria's centuries-old Yorùbá fishing classic documented in detail on Pagat.com—played from casual neighborhood gatherings (with wild 'Ipalemo' Jokers) to intense 3-round professional tournaments under strict 'Yorùbá rules'!",
        funFacts = listOf(
                "Eléwénjewé is a traditional Yoruba card game from southwestern Nigeria, celebrated in community gatherings and documented by ethnographic card-game researchers like John McLeod.",
                "Its lively Yoruba name and rhythmic call-and-response pace reflect West Africa's rich oral-culture approach to tabletop play."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PAGAT_MAIN)
    ),
    "casita-robada" to GameHistoryAndLore(
        originPeriod = "19th–20th century (global children's bundle-stealing classic: Casita Robada in Argentina, Rubamazzo in Italy, Stealing Bundles in North America)",
        originRegion = "Argentina, Italy & North America",
        history = "Known across Argentina and Latin America as Casita Robada ('Stolen Little House'), across Italy as Rubamazzo ('Steal the Deck'), and across North America as Stealing Bundles (Steal the Old Man's Pack), this timeless children's fishing game adds one unforgettable twist: matching the top card of an opponent's captured stack steals their ENTIRE bundle!",
        funFacts = listOf(
                "Literally 'Stolen Little House' in Spanish, La Casita Robada is one of the most beloved childhood card games across Argentina, Uruguay, Chile, and Spain!",
                "Almost every Rioplatense child learns Casita Robada with a 40-card Spanish deck—gleefully 'stealing' their sibling's entire captured stack in a single dramatic match."
            ),
        sources = listOf(HistoricalSources.PAGAT_FISHING, HistoricalSources.PARLETT_PENGUIN)
    ),
    "devyatka-ukrainian-nine" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Ukraine's classic 36-card suit-domino layout game, documented in Pagat.com's Layout Group)",
        originRegion = "Ukraine & Eastern Europe",
        history = "Devyatka (Дев'ятка — 'Nine') is Ukraine's quintessential 36-card adaptation of the global Sevens / Fan Tan card-domino family. Explicitly listed in Pagat.com's Layout Group as a Ukrainian 36-card game anchored on the Nines, it has introduced generations of Ukrainian families to suit-blocking and tempo control.",
        funFacts = listOf(
            "Because the traditional Eastern European deck runs from 6 to Ace (9 ranks per suit!), the 9 sits right near the middle—replacing Western Sevens as the natural opening anchor card!",
            "Across Ukraine, families play Devyatka with small candies, coins, or matchsticks tossed into the center saucer every time a player is forced to pass."
        ),
        sources = listOf(HistoricalSources.PAGAT_LAYOUT, HistoricalSources.PARLETT_PENGUIN)
    ),
    "pianytsia-ukrainian" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Ukraine & Eastern Europe's classic 36-card children's battle deck game)",
        originRegion = "Ukraine & Eastern Europe",
        history = "Pianytsia (П'яниця — playfully 'The Tipsy One') is often the very first card game Ukrainian children learn with a 36-card pack. Closely related to Western War (Bataille), it adds the famous folkloric underdog rule that the lowest card in the deck—the humble 6—defeats the mighty Ace!",
        funFacts = listOf(
            "Making the 6 beat the Ace isn't just playful folk humor: mathematicians note that breaking strict linear transitivity prevents high-card hoarding and triggers dramatic reversals right when a player seems unstoppable!",
            "Despite its cheeky traditional name, Pianytsia is universally a wholesome children's and grandparent-and-grandchild kitchen-table game across Ukraine."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    )
)
