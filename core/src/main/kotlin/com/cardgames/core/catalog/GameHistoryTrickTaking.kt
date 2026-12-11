package com.cardgames.core.catalog

import com.cardgames.core.model.GameHistoryAndLore

internal fun trickTakingHistories(): Map<String, GameHistoryAndLore> = mapOf(
    "spades" to GameHistoryAndLore(
        originPeriod = "Late 1930s",
        originRegion = "Midwestern United States",
        history = "Spades emerged in the late 1930s in the American Midwest (widely linked to college campuses around Cincinnati) as a streamlined, permanent-trump descendant of Whist and Contract Bridge. It spread nationwide and internationally via U.S. soldiers during World War II and later became a cornerstone of American parlor, military, and online card culture.",
        funFacts = listOf(
                "Spades first spread rapidly across the American Midwest in the late 1930s and became a staple of U.S. military barracks during World War II.",
                "Unlike Bridge—whose formal bidding conventions require years of study—Spades became an informal fixture of American college dorms and family cookouts."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "hearts" to GameHistoryAndLore(
        originPeriod = "18th–19th Century",
        originRegion = "Spain & United States",
        history = "Hearts descends from 16th–18th century Spanish and French trick-avoidance games such as Reversis. Modern Hearts crystallized in the United States in the 1880s, and the iconic 13-point Queen of Spades ('Black Lady') plus 'Shooting the Moon' were popularized in the early 20th century.",
        funFacts = listOf(
            "Bundling Microsoft Hearts with Windows for Workgroups 3.11 in 1992 (and Windows 95) introduced tens of millions of computer users to the Queen of Spades and Shooting the Moon.",
            "In its 16th-century ancestor Reversis, the dreaded penalty card was the Jack of Diamonds—called 'Quinola' after a Spanish admiral."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_EUCHRE, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "oh-hell" to GameHistoryAndLore(
        originPeriod = "1930s",
        originRegion = "United States & United Kingdom",
        history = "First popularized in the 1930s under names including Oh Hell, Oh Pshaw, Nomination Whist, and Blackout, Oh Hell fused exact-bid trick-taking with an elevator hand-size schedule (rising from 1 card to maximum and back down).",
        funFacts = listOf(
            "The famous 'Screw the Dealer' (Hook) rule forbids the sum of all bids from equaling the number of tricks, guaranteeing at least one player must miss their contract every Deal.",
            "It is known by dozens of regional names worldwide, including German Stiche-Raten, Romanian Whist, and Polish Planowanie."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "briscola" to GameHistoryAndLore(
        originPeriod = "18th–19th Century",
        originRegion = "Italy & Mediterranean",
        history = "One of Italy's quintessential national card games, Briscola belongs to the widespread European Ace-Ten point-trick family and evolved from earlier 17th-century French and Dutch games such as Brusquembille. Played with traditional 40-card Italian/Spanish suits, it spread across Croatia (Briškula), Spain (Brisca), Portugal (Bisca), and the Americas.",
        funFacts = listOf(
                "Its name likely derives from the French 'brusquembille' or Italian 'brisca', and it remains one of Italy's most iconic café and piazza card games.",
                "In traditional Italian four-player Briscola, regional clubs allow subtle facial signals—like winking or puckering lips—as part of the game's lively table culture."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "euchre" to GameHistoryAndLore(
        originPeriod = "Early 19th Century",
        originRegion = "Alsace / Rhineland → United States",
        history = "Euchre evolved from the Alsatian five-trick game Juckerspiel brought to Pennsylvania and the Midwest by German immigrants. By 1829 it was documented aboard Mississippi riverboats, and throughout the mid-19th century it reigned as the most popular card game in the United States.",
        funFacts = listOf(
            "Euchre is directly responsible for inventing the modern Joker! American card makers added an extra 'Best Bower' card in the 1860s specifically for Euchre before it became a universal wild card.",
            "The word 'Bower' comes from the German 'Bauer' (farmer/peasant), the traditional name for the Jack in German-suited packs."
        ),
        sources = listOf(HistoricalSources.PARLETT_EUCHRE, HistoricalSources.GUARDIAN_CARDS, HistoricalSources.PARLETT_OXFORD)
    ),
    "whist" to GameHistoryAndLore(
        originPeriod = "16th–17th Century",
        originRegion = "England",
        history = "Whist grew out of the Tudor English game Ruff and Honours (earlier called Whisk) and became the centerpiece of 18th-century London coffee-house society. In 1742 Edmond Hoyle published 'A Short Treatise on the Game of Whist', codifying probability-based partnership strategy and creating the phrase 'according to Hoyle'.",
        funFacts = listOf(
            "The name 'Whist' comes from an old English call for silence ('whist!'), reflecting the quiet concentration expected at serious partnership tables.",
            "In Jules Verne's 'Around the World in Eighty Days', Phileas Fogg makes his famous £20,000 wager right in the middle of a rubber of Whist at the Reform Club."
        ),
        sources = listOf(HistoricalSources.HOYLE_1742, HistoricalSources.PARLETT_OXFORD, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "tressette" to GameHistoryAndLore(
        originPeriod = "Late 17th / Early 18th Century",
        originRegion = "Naples / Southern Italy",
        history = "Tressette ('Three Sevens') is one of Italy's oldest surviving no-trump partnership trick-taking games, documented in early 18th-century Naples and Venice—and even played by Wolfgang Amadeus Mozart in Vienna in the 1780s.",
        funFacts = listOf(
            "Tressette's upside-down card ranking (3 > 2 > A > K > Kn > J > 7 > 6 > 5 > 4) preserves the ancient Spanish Ombre/Tresillo tradition where low pip cards outranked court cards.",
            "Traditional Italian tables use formal verbal signals like 'busso' (knock—play your highest), 'striscio' (slide—I have more in this suit), and 'volo' (fly—this is my last card of the suit)."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.IPCS, HistoricalSources.PAGAT_MAIN)
    ),
    "skat" to GameHistoryAndLore(
        originPeriod = "c. 1810–1817",
        originRegion = "Altenburg, Thuringia (Germany)",
        history = "Germany's national card game was created around 1810–1817 by members of the Brommesche Gesellschaft card club in Altenburg, fusing Bavarian Schafkopf's permanent top trumps with Tarot's two-card widow ('scarto', hence 'Skat') and Ombre's 1-vs-2 solo auction.",
        funFacts = listOf(
            "Altenburg still houses the official Skat Court (Skatgericht), which has arbitrated disputed German Skat rules since 1927.",
            "The 1999 unified rules adopted by both the Deutscher Skatverband and ISPA govern international Skat tournaments across more than a dozen countries."
        ),
        sources = listOf(HistoricalSources.BRITANNICA_SKAT, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "belote" to GameHistoryAndLore(
        originPeriod = "c. 1914–1920",
        originRegion = "France",
        history = "Belote became France's most widely played household card game after World War I, adapting the Dutch/Jewish immigrant game Klaberjass (Clobyosh) to a crisp four-player fixed-partnership format. Its auction-bidding variant Coinche dominates French tournament clubs.",
        funFacts = listOf(
            "The word 'Belote' is traditionally called out when playing the first card of a Trump King+Queen pair, followed by 'Rebelote' on the second—scoring an extra 20 points.",
            "Belote shares the exact same Trump Jack (20) and Trump Nine (14) hierarchy as Dutch Klaverjas, Swiss Jass, and Saudi Baloot."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.BRITANNICA_KLABERJASS, HistoricalSources.PAGAT_MAIN)
    ),
    "pinochle" to GameHistoryAndLore(
        originPeriod = "Mid-19th Century",
        originRegion = "France & Germany → United States",
        history = "Pinochle evolved directly from the 19th-century French trick-and-meld game Bézique, passing through German-speaking immigrants ('Binokel') into the United States, where it became a massive 20th-century parlor and club favorite.",
        funFacts = listOf(
            "The signature 40-point meld of Queen of Spades + Jack of Diamonds (called 'Bézique' in France) became known as 'Pinochle'—likely derived from French 'binocle' (eyeglasses).",
            "A single Pinochle deck has 48 cards made by combining two copies each of 9 through Ace in all four suits."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_EUCHRE, HistoricalSources.PAGAT_MAIN)
    ),
    "french-tarot" to GameHistoryAndLore(
        originPeriod = "15th Century (Italy) → 17th–20th Century (France)",
        originRegion = "Northern Italy & France",
        history = "Tarot packs originated in 1440s Milan and Ferrara as 'carte da trionfi' purely for trick-taking games—three centuries before occult cartomancy appeared in late-18th-century Paris. French Tarot was standardized by the Fédération Française de Tarot (FFT) in 1973 and remains France's second most popular card game.",
        funFacts = listOf(
            "The three Oudlers (Pagat/1, World/21, and The Excuse/Fool) drop the Taker's required target from 56 down to 36 out of 91 points.",
            "French Tarot is the direct living descendant of the Renaissance game that invented the very concept of a permanent trump suit."
        ),
        sources = listOf(HistoricalSources.DUMMETT_MCLEOD_TAROT, HistoricalSources.PAGAT_TAROT, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "swiss-jass" to GameHistoryAndLore(
        originPeriod = "Late 18th Century",
        originRegion = "Switzerland (from Dutch mercenaries)",
        history = "Jass was introduced to Switzerland in the late 18th century by Swiss mercenaries returning from Dutch service, where they learned Klaverjas. It quickly became Switzerland's unofficial national pastime, played with distinctive Swiss-German suits (Roses, Shields, Acorns, Bells) in eastern cantons and French suits in western Switzerland.",
        funFacts = listOf(
            "The televised Swiss show 'Samschtig-Jass' has aired continuously since 1968, making it one of the longest-running TV programs in Europe.",
            "In Schieber Jass, passing the trump choice to your partner ('schieben') is one of the most iconic partnership decisions in European cards."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN, HistoricalSources.IPCS)
    ),
    "schafkopf" to GameHistoryAndLore(
        originPeriod = "Late 18th Century",
        originRegion = "Bavaria & Franconia (Germany)",
        history = "Schafkopf ('Sheepshead') originated in late-18th-century Bavaria and Franconia as a 32-card German-suited game (Acorns, Leaves, Hearts, Bells) where all four Obers and four Unters act as permanent trumps. It is the direct ancestor of both German Skat and American Sheepshead.",
        funFacts = listOf(
            "The name 'Schafkopf' likely comes from the old practice of tallying game scores in chalk lines resembling a stylized sheep's head on tavern tabletops.",
            "In a standard 'Rufspiel', players do not know who their partner is until the called Ace is played onto a trick!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_SKAT)
    ),
    "baloot" to GameHistoryAndLore(
        originPeriod = "20th Century",
        originRegion = "Saudi Arabia & Arabian Gulf",
        history = "Baloot is the premier competitive card game of Saudi Arabia and the Gulf states, closely related to French Belote and likely introduced via Indian Ocean and Red Sea trade routes before developing its distinctive Hokom (trump) vs. Sun (no-trump) bidding economy.",
        funFacts = listOf(
            "Saudi Arabia's General Entertainment Authority hosts national Baloot Championships drawing over 12,000 competitors in Riyadh.",
            "Unlike French Belote, Baloot's Sun (No-Trump) contract awards 26 game points per Deal vs. 16 for Hokom, making Sun bids dramatic swing hands."
        ),
        sources = listOf(HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PAGAT_MAIN)
    ),
    "call-break" to GameHistoryAndLore(
        originPeriod = "Mid–Late 20th Century",
        originRegion = "Nepal & Northern India",
        history = "Call Break (also called Lakdi or Ghochi in parts of India) is a fast four-player Spades derivative that became a beloved festival and household staple across Nepal and India, especially during Dashain and Tihar.",
        funFacts = listOf(
                "Immensely popular across Nepal and northern India, Call Break is especially played during the autumn festivals of Dashain and Tihar.",
                "Locally also called 'Lakdi' or 'Ghochi' in parts of India, it evolved from British-era Spades and Whist into one of South Asia's most downloaded mobile card games."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "twenty-nine" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "South Asia (Bengal, Kerala & North India)",
        history = "28 (popular in Kerala and South India) and 29 (iconic in West Bengal, Bangladesh, and North India) are South Asian descendants of the Dutch Jass family, likely brought to the Indian subcontinent by Dutch traders before evolving their signature hidden-trump mechanic.",
        funFacts = listOf(
            "The trump suit remains literally face-down and secret until a player is void in the led suit and asks to 'open trump'!",
            "Just like Swiss Jass and Dutch Klaverjas, Jacks (3 pts) and Nines (2 pts) outrank Aces (1 pt) and Tens (1 pt)."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "five-hundred" to GameHistoryAndLore(
        originPeriod = "1904",
        originRegion = "United States → Australia & New Zealand",
        history = "Five Hundred was invented and copyrighted in 1904 by the United States Playing Card Company (USPCC) in Cincinnati as an upgraded auction version of Euchre. While Bridge eventually eclipsed it in the U.S., Five Hundred became the beloved national card game of Australia and New Zealand.",
        funFacts = listOf(
                "Copyrighted in 1904 by the United States Playing Card Company in Cincinnati, Five Hundred was briefly America's #1 card game before Auction Bridge took over.",
                "After fading in the U.S., Five Hundred was embraced so enthusiastically in Australia and New Zealand that it became Australia's unofficial national card game, inspiring custom 43-card decks with 11s, 12s, and red 13s."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.WOPC, HistoricalSources.PAGAT_MAIN)
    ),
    "sheng-ji" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "China",
        history = "Sheng Ji ('Leveling Up', also known as Tractor / Tuolaji or 80 Points / Bashi Fen) rose to immense popularity across China in the latter half of the 20th century, expanding single-deck Baifen into a double-deck 108-card partnership game with multi-card 'Tractor' leads.",
        funFacts = listOf(
                "Literally meaning 'Leveling Up' (or 'Tractor' / Tuolaji in northern China), Sheng Ji rose to immense popularity among Chinese university students and families in the late 20th century.",
                "Because teams climb through ranks from 2 up to Ace over a marathon evening, Sheng Ji became a beloved staple of Chinese New Year gatherings and long train journeys."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "crown-57" to GameHistoryAndLore(
        originPeriod = "Early 20th Century Tradition",
        originRegion = "North America",
        history = "Crown 57 carries forward the beloved early-20th-century North American 4-color numbered trick-taking tradition (56 numbered cards 1–14 across four distinct colors plus one 20-point High Wild Trump and a 5-card Nest), popularized in communities that preferred non-traditional suits.",
        funFacts = listOf(
            "Using four distinct colorblind-safe colors (Crimson, Cobalt, Emerald, Amber) with 1–14 numbering lets players jump straight into point-trick bidding without traditional court-card ambiguity.",
            "In classic 4-color Nest play, burying point cards in the 5-card Nest or keeping the 20-point Wild Trump for a final-trick ambush can swing a Deal by 40+ points."
        ),
        sources = listOf(HistoricalSources.PAGAT_SITEMAP, HistoricalSources.PARLETT_PENGUIN)
    ),
    "schnapsen" to GameHistoryAndLore(
        originPeriod = "17th–19th Century",
        originRegion = "Austria & Germany",
        history = "Schnapsen (20 cards) and its close German cousin Sixty-Six / Sechsundsechzig (24 cards) belong to the historic Marriage family of Ace-Ten trick-and-meld games, thriving in Austrian coffee houses and taverns since the 19th century.",
        funFacts = listOf(
            "Because the stock starts open (free-play) and abruptly switches to strict follow-suit-and-overtrump once exhausted or 'closed', Schnapsen plays like two completely different games in a single 2-minute Deal.",
            "The name 'Schnapsen' is widely linked to playing for rounds of schnapps—and its crisp 66-point race inspired modern card-game AI research."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.WOPC, HistoricalSources.PAGAT_MAIN)
    ),
    "contract-bridge" to GameHistoryAndLore(
        originPeriod = "1925",
        originRegion = "United States (from Whist & Auction Bridge)",
        history = "Contract Bridge represents the culmination of a 300-year evolution from English Whist → Biritch/Bridge Whist → Auction Bridge → French Plafond. In November 1925, aboard the steamship SS Finland sailing from Los Angeles to Havana, Harold Stirling Vanderbilt finalized the scoring table and vulnerability rules that created modern Contract Bridge.",
        funFacts = listOf(
            "The International Olympic Committee recognized the World Bridge Federation (founded 1958) as an international sports federation in 1999.",
            "Because Duplicate Bridge deals identical hands to every table, it eliminates deal luck and turns Bridge into a pure partnership mind sport."
        ),
        sources = listOf(HistoricalSources.BRITANNICA_BRIDGE, HistoricalSources.GUARDIAN_CARDS, HistoricalSources.PARLETT_OXFORD)
    ),
    "doppelkopf" to GameHistoryAndLore(
        originPeriod = "Late 19th / Early 20th Century",
        originRegion = "Northern Germany",
        history = "Doppelkopf ('Double Head', derived from Double Schafkopf) emerged in northern Germany by combining two stripped decks into a 48-card pack (or 40-card 'ohne Neunen' without 9s). Its signature twist—making the two holders of the Queens of Clubs secret partners—created one of Europe's deepest social trick-takers.",
        funFacts = listOf(
                "Doppelkopf ('Double Head') evolved in northern and central Germany from Schafkopf and is named for its doubled 40- or 48-card pack.",
                "Germany's national Doppelkopf association (Deutscher Doppelkopf-Verband), founded in 1982, maintains official tournament rules alongside hundreds of quirky local pub 'Sonderregeln' (house rules)."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "klaverjas" to GameHistoryAndLore(
        originPeriod = "17th–18th Century",
        originRegion = "The Netherlands",
        history = "The national card game of the Netherlands, Klaverjas ('Club Jack') is the patriarch of the entire Jass/Belote/Klaberjass family. Mentioned in Dutch sources from the 17th–18th centuries, it split into two famous regional rule schools: strict Rotterdam rules and partner-friendly Amsterdam rules.",
        funFacts = listOf(
            "Although any suit can be trump today, the game's name literally means 'Jack of Clubs'—preserving an era when Clubs were always permanent trumps.",
            "In Amsterdam rules, you do NOT have to overtrump if your partner is already winning the trick; in Rotterdam rules, you must trump whenever void!"
        ),
        sources = listOf(HistoricalSources.PARLETT_EUCHRE, HistoricalSources.BRITANNICA_KLABERJASS, HistoricalSources.PAGAT_MAIN)
    ),
    "konigrufen-tarock" to GameHistoryAndLore(
        originPeriod = "Late 18th / 19th Century",
        originRegion = "Austria & Habsburg Central Europe",
        history = "Königrufen ('Calling the King') is Austria's premier 54-card Tarock game, originating in the coffee houses of Vienna during the Habsburg Empire. Unlike 78-card French Tarot, Central European Tarock drops low pip cards to 54 cards and promotes the Fool ('Sküs') into the highest trump (22) alongside Mond (21) and Pagat (1).",
        funFacts = listOf(
            "John McLeod's encyclopedic card-game website Pagat.com is named after the Pagat—the lowest Tarock trump (I)—which scores a huge 'Pagat Ultimo' bonus if it wins the very last trick!",
            "Players call a missing King to summon a secret partner, creating hilarious moments when the declarer accidentally calls a King sitting in their own Talon."
        ),
        sources = listOf(HistoricalSources.DUMMETT_MCLEOD_TAROT, HistoricalSources.PAGAT_TAROT)
    ),
    "preferans" to GameHistoryAndLore(
        originPeriod = "Early 19th Century",
        originRegion = "Austria → Russia & the Balkans",
        history = "Born in 1820s Vienna as Préférence, Preferans spread rapidly to Imperial Russia in the 1840s and across the Balkans, becoming the quintessential intellectual parlor game of Russian literature—featured memorably in Leo Tolstoy's 'War and Peace' and 'The Death of Ivan Ilyich'.",
        funFacts = listOf(
            "Preferans uses a three-zone ledger called a 'Pulya' (Pool, Mountain, and Whists) that converts everyone's wins and penalties into a balanced zero-sum settlement.",
            "In Russian cultural history, Preferans clubs developed distinct regional rule codices named after major cities: Leningrad, Sochi, and Rostov."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "pitch-setback" to GameHistoryAndLore(
        originPeriod = "17th Century (England) → 19th Century (USA)",
        originRegion = "England → United States",
        history = "Pitch (also called Setback or High-Low-Jack) is the direct American auction descendant of the 17th-century English game All Fours, which Charles Cotton described in 'The Compleat Gamester' (1674) as 'a game very much played in Kent'.",
        funFacts = listOf(
            "The English idiom 'on all fours' (meaning exact correspondence) and the phrase 'high, low, jack, and the game' both come straight from this 350-year-old trick-taker!",
            "Unusually, in classic Pitch you are allowed to 'revoke' by playing a trump card even when you hold the suit led."
        ),
        sources = listOf(HistoricalSources.PARLETT_EUCHRE, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "bid-whist" to GameHistoryAndLore(
        originPeriod = "Late 19th / Early 20th Century",
        originRegion = "United States",
        history = "Bid Whist evolved from classic English Whist into a vibrant, expressive American partnership game featuring a 6-card Kitty, Jokers, and Uptown (Ace-high) vs. Downtown (Ace-low) bids. It became a cherished cultural institution in African-American social clubs, HBCUs, and family gatherings across the United States.",
        funFacts = listOf(
                "Bid Whist became a cherished pillar of African American social clubs, family reunions, and HBCU campuses throughout the 20th century.",
                "In American parlor culture, Bid Whist is celebrated for its expressive table banter, dramatic card-slapping ('popping' a winning card onto the table), and lively partnership rhythm."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "ninety-nine-trick" to GameHistoryAndLore(
        originPeriod = "1967",
        originRegion = "United Kingdom",
        history = "Widely acclaimed as one of the finest modern original trick-taking games ever invented, 99 was created in 1967 by renowned British card-game historian David Parlett specifically to give three players a deep, balanced trick-taker without a widow or dummy.",
        funFacts = listOf(
            "Its signature stroke of genius is secret suit-coded bidding: you discard 3 of your 12 cards face-down where Clubs=3, Hearts=2, Spades=1, and Diamonds=0, meaning your bid literally shapes the 9 cards you play with!",
            "If you discard a 'Declaration' (e.g., all three suits of the same color), you reveal extra risk for bonus points."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "kaiser" to GameHistoryAndLore(
        originPeriod = "Early 20th Century",
        originRegion = "Saskatchewan & Canadian Prairies",
        history = "Kaiser (also known as Troika) blossomed across Saskatchewan, Alberta, and Manitoba in the early 20th century among Ukrainian, German, and Polish immigrant farming communities, blending a 32-card pack with unique +5 and -3 point cards.",
        funFacts = listOf(
                "Kaiser (also called 'Troika' or 'Joffre') is a fiercely loved regional game of the Canadian Prairies—especially Saskatchewan—brought by Eastern European and German-speaking settlers in the early 1900s.",
                "During World War I, patriotic Canadian players briefly renamed the game 'Joffre' after the French marshal to avoid using the German imperial title 'Kaiser'."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "piquet" to GameHistoryAndLore(
        originPeriod = "Early 16th Century (c. 1530s)",
        originRegion = "France",
        history = "Piquet is one of Europe's oldest continuously played card games, mentioned by François Rabelais in 'Gargantua' (1534) and revered across France and England for four centuries as the supreme two-player card duel. It popularized the 32-card 'Piquet pack' (7–A) still used across Central Europe today.",
        funFacts = listOf(
            "The common English expression 'carte blanche' (literally 'white card'—a hand with zero court cards) entered everyday language directly from Piquet!",
            "Molière wrote an entire famous scene in his 1661 comedy 'Les Fâcheux' recounting a disastrous Piquet hand card by card."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_HISTOCS, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "bezique" to GameHistoryAndLore(
        originPeriod = "Mid-19th Century (c. 1840s–1860s)",
        originRegion = "France → United Kingdom",
        history = "Bézique swept Paris in the 1840s and ignited a Victorian craze in London in the 1860s, becoming Winston Churchill's lifelong favorite card game (often in its 6-pack Rubicon Bézique form). It also fathered American Pinochle.",
        funFacts = listOf(
            "Victorian players bought bespoke mahogany 'Bézique markers' with hinged brass flaps just to track scores climbing into the thousands.",
            "David Parlett notes that the famous Bézique pairing of Queen of Spades + Jack of Diamonds playfully parodied traditional King+Queen Marriages!"
        ),
        sources = listOf(HistoricalSources.PARLETT_EUCHRE, HistoricalSources.WOPC, HistoricalSources.GUARDIAN_CARDS)
    ),
    "tute" to GameHistoryAndLore(
        originPeriod = "19th Century",
        originRegion = "Spain (from Italian Tutti)",
        history = "Spain's premier point-trick game, Tute derives its name from the Italian 'tutti' ('all'), referring to the instant-win declaration of holding all four Kings or all four Knights. Regional branches include Tute Subastado (auction) and Aragonese Guiñote.",
        funFacts = listOf(
            "Spanish players 'sing' ('cantar') their King+Knight marriages—40 points in trump ('las cuarenta') and 20 in plain suits ('las veinte')—giving rise to the Spanish idiom 'cantar las cuarenta' (to give someone a piece of your mind!).",
            "Unlike Briscola, Tute enforces strict 'must-head-the-trick' rules, requiring players to beat the highest card on the table whenever possible."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "sueca" to GameHistoryAndLore(
        originPeriod = "19th–20th Century",
        originRegion = "Portugal, Brazil & Lusophone Africa",
        history = "Sueca ('The Swedish Woman') is the undisputed national 4-player trick-taking game of Portugal, Brazil, Angola, Mozambique, and Cape Verde. Part of the Bisca/Briscola Ace-Seven point-trick family, it is played in strict silence without partner table-talk.",
        funFacts = listOf(
                "Literally 'Swedish Woman' in Portuguese, Sueca is the national card game of Portugal and is equally iconic across Brazil, Angola, Mozambique, and Cabo Verde.",
                "Traditional Portuguese cafés still feature lively four-player Sueca tables where partners sit opposite one another in strict silence—forbidden from giving any hint about their cards."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "napoleon-nap" to GameHistoryAndLore(
        originPeriod = "c. 1870s",
        originRegion = "United Kingdom",
        history = "Named after Napoleon III (who was living in exile in England in the early 1870s), Napoleon—affectionately shortened to 'Nap'—became one of Victorian Britain's most popular pub and parlor games, evolving from Euchre and Loo into a lightning-fast 5-card solo auction.",
        funFacts = listOf(
            "In British slang, 'going Nap' (betting everything on a bold 5-trick slam) became a widespread racing and newspaper tipster term for a 'best bet of the day'!",
            "Higher slam bids above 'Nap' were playfully named after Napoleon's historic nemeses: 'Wellington' (double stakes) and 'Blücher' (quadruple stakes)."
        ),
        sources = listOf(HistoricalSources.PARLETT_EUCHRE, HistoricalSources.WOPC, HistoricalSources.PARLETT_OXFORD)
    ),
    "sheepshead" to GameHistoryAndLore(
        originPeriod = "Mid–Late 19th Century",
        originRegion = "Wisconsin & U.S. Midwest (from Bavaria)",
        history = "German immigrants settling in Milwaukee and across Wisconsin in the 19th century brought Bavarian Schafkopf and adapted it to French-suited 32-card packs as Sheepshead. In 1983 the Milwaukee Common Council officially named Sheepshead the Official Card Game of Milwaukee!",
        funFacts = listOf(
                "Brought by 19th-century German immigrants who played Schafkopf, Sheepshead became so culturally ingrained in Milwaukee that the city officially named it Milwaukee's Official Card Game in 1983.",
                "Wisconsin taverns, fish fries, and church basements still host weekly Sheepshead tournaments—keeping its Bavarian nickname 'Schafkopf' alive across the American Midwest."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "double-deck-pinochle" to GameHistoryAndLore(
        originPeriod = "Early–Mid 20th Century",
        originRegion = "United States",
        history = "Double-Deck Pinochle stripped the Nines from two Pinochle packs (leaving 80 cards: four copies each of 10, J, Q, K, A) to eliminate low-value chaff and dramatically amplify melding combos, becoming the dominant club and tournament Pinochle format in America.",
        funFacts = listOf(
                "Double-Deck Pinochle grew out of 19th-century German-American Binokel clubs and became especially popular in Pennsylvania, Ohio, and across U.S. military bases in the 1940s.",
                "The word 'Pinochle' likely evolved from French 'binocle' (eyeglasses)—referring to the classic Queen of Spades and Jack of Diamonds meld."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "tarneeb" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century",
        originRegion = "The Levant (Syria, Lebanon, Jordan, Palestine) & Egypt",
        history = "Tarneeb (literally 'trump' in Levantine Arabic) is the quintessential coffee-house and family partnership trick-taking game across the Levant and broader Arab world, combining classic Whist trick play with a crisp 7-to-13 trick auction.",
        funFacts = listOf(
            "Bidding and winning all 13 tricks is celebrated as a 'Kaboot'—earning a massive bonus that can turn a match upside down.",
            "In Egyptian and Syrian variants (Tarneeb 41 / Syrian 41), players bid individually rather than by partnership, turning it into a fierce Spades-like free-for-all."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PAGAT_SITEMAP)
    ),
    "ulti" to GameHistoryAndLore(
        originPeriod = "Late 19th / Early 20th Century",
        originRegion = "Hungary",
        history = "Ulti (short for 'Ultimo'—the final trick) evolved in Hungary from 19th-century Central European Marriage games like Sixty-Six and Mariáš, growing into Hungary's beloved national three-player bidding game.",
        funFacts = listOf(
                "Born in 19th-century Hungary and played with colorful William Tell (Hungarian/German-suited) decks, Ulti is widely regarded as Hungary's national card game.",
                "Its name comes from Latin 'ultimus' ('the last'), celebrating the dramatic Hungarian tradition of trying to win the final trick with the lowest trump card."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "sergeant-major-358" to GameHistoryAndLore(
        originPeriod = "Mid-20th Century (WWII Era)",
        originRegion = "United Kingdom & Commonwealth",
        history = "Also called Sergeant Major (popularized in Royal Air Force messes during World War II) or 8-5-3, this ingenious 3-player game assigns asymmetric trick quotas (8 to the Dealer, 5 to Eldest, 3 to Third) totaling all 16 tricks from a 52-card deck with a 4-card Kitty.",
        funFacts = listOf(
            "Its clever card-exchange rule rewards any player who beats their quota by letting them force deficit players to hand over their highest cards before the next Deal!",
            "In South Asia, a famous 30-card cousin called '3-2-5' (Teen Do Paanch) uses the exact same rotating quota principle."
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "all-fours" to GameHistoryAndLore(
        originPeriod = "17th century (documented 1674 in Charles Cotton's Compleat Gamester)",
        originRegion = "England & Caribbean (Trinidad & Tobago / North America)",
        history = "All Fours—also called Seven Up or High-Low-Jack—is one of England's oldest surviving trump games, first printed in Charles Cotton's 1674 Compleat Gamester. Carried across the Atlantic, it evolved into American Pitch/Setback and became the beloved national card game of Trinidad and Tobago.",
        funFacts = listOf(
            "The English idiom 'on all fours' (meaning completely matching in every detail) and 'begging' in card play both owe popularity to All Fours' four scoring categories: High, Low, Jack, and Game!",
            "In Trinidad & Tobago, lively partner sign-language ('kicking' the Ace or Jack) is an accepted cultural hallmark of tournament All Fours."
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "marjapussi" to GameHistoryAndLore(
        originPeriod = "19th century (from German Mariage / Sixty-Six roots)",
        originRegion = "Finland (Karelia & Southern Finland)",
        history = "Marjapussi (literally 'Berry Bag'—a playful Finnish folk-etymology pun on French 'Mariage'!) is Finland's most celebrated traditional partnership trick-taking game, descending from the European King-and-Queen marriage family (Schnapsen, Pinochle, Bézique).",
        funFacts = listOf(
                "Its Finnish name 'Marjapussi' (literally 'Berry Bag') is actually a humorous folk-etymology pun on the French card term 'mariage' (marriage), borrowed via Swedish and Russian.",
                "Played across Finland since the 19th century, Marjapussi remains a staple of summer-cottage ('mökki') evenings and regional Finnish card tournaments."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "manille" to GameHistoryAndLore(
        originPeriod = "Mid-19th century",
        originRegion = "Belgium, Northern France & Spain",
        history = "Manille swept cafes across Flanders, Wallonia, and northern France in the 1850s–1890s, named after the Spanish card term 'malilla' for the high-ranking Ten. Even after Belote rose in the 1920s, Manille remained a prized Belgian club game.",
        funFacts = listOf(
                "Manille flourished in 19th-century France, Belgium, and Spain—its name comes from Spanish 'malilla', the traditional name of the top-ranking card in Ombre.",
                "Before Belote swept France in the 1920s, Manille was the dominant café card game across northern France and Flanders, where regional leagues still preserve it today."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "whist-solo" to GameHistoryAndLore(
        originPeriod = "Late 19th century (1880s London, from Belgian Whist)",
        originRegion = "United Kingdom & Belgium",
        history = "Solo Whist emerged in Victorian London's East End and card clubs in the 1880s from Belgian 'Wiezen', introducing flexible single-Deal bids (Proposal & Acceptance, Solo, Misère, Abondance) long before Contract Bridge existed.",
        funFacts = listOf(
                "Solo Whist surged to massive popularity in Victorian London's working-men's clubs and commuter trains in the 1880s, offering faster solo-vs-table drama than formal four-hand Whist.",
                "Card historian David Parlett traces its lineage directly to the Belgian game 'Whist à la Couleur' (Color Whist), imported across the English Channel in the late 19th century."
            ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "hokm" to GameHistoryAndLore(
        originPeriod = "19th–20th century (related to South Asian Court Piece / Rang)",
        originRegion = "Iran, Afghanistan & South Asia",
        history = "Hokm (Persian for 'Command' or 'Ruling') is Iran's premier social card game, closely linked to South Asian Court Piece / Rung and historical Whist. The Ruler (Hakem) commits to a trump suit after seeing only their first 5 of 13 cards.",
        funFacts = listOf(
                "Meaning 'Command' or 'Ruling' in Persian (Farsi), Hokm is Iran's most beloved social card game—played at Nowruz holiday gatherings, picnics, and family tea tables worldwide.",
                "It belongs to the global Court Piece / Rang family that spread between Persia, South Asia, and the British Raj in the 19th century."
            ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "mighty" to GameHistoryAndLore(
        originPeriod = "1960s–1970s (university campuses in South Korea)",
        originRegion = "South Korea",
        history = "Mighty was created and refined on South Korean university campuses (notably Seoul National University) in the 1960s–70s, blending elements of 5-player partner-calling trick games (like Sheepshead and Skat) with a 53-card Joker deck.",
        funFacts = listOf(
                "Developed on South Korean university campuses in the 1960s and 1970s, Mighty became the quintessential Korean college-club and MT (membership training) card game.",
                "Its English loanword name 'Mighty' honors the Ace of Spades—the supreme card of the game—and reflects post-war cultural exchange between Korean students and classic trick-taking games."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "sixty-six" to GameHistoryAndLore(
        originPeriod = "17th century (documented in Germany by 1652)",
        originRegion = "Germany (Paderborn / Westphalia)",
        history = "Sixty-Six (Sechsundsechzig) is one of Germany's oldest living 2-player point-trick classics and the direct 24-card parent of Austrian Schnapsen, famous for its Ace-Ten point values, 20/40 King-Queen Marriages, and tactical 'closing the stock'.",
        funFacts = listOf(
            "Local legend claims Sixty-Six was invented in 1652 in an inn at 66 Eckkamp Street in Paderborn, Germany!",
            "Holding the lowly 9 of Trumps lets you swap it directly for the face-up trump card sitting beneath the stock once you win a trick!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_CARD_GAME)
    ),
    "ecarte" to GameHistoryAndLore(
        originPeriod = "Early 19th century (1815–1825 Restoration Paris)",
        originRegion = "France",
        history = "Écarté (from French 'écarter', to discard) swept Parisian salons in the 1820s, evolving out of 17th-century Triomphe into a brisk 5-trick duel prized for its bluff-rich 'Propose / Refuse' discard exchange.",
        funFacts = listOf(
            "In Écarté the Ace sits BELOW the Jack (K > Q > J > A > 10 > 9 > 8 > 7), preserving the ancient medieval ranking of French court cards!",
            "If the Dealer refuses your proposal to exchange cards and then fails to win 3 tricks, you immediately score DOUBLE (2 points instead of 1)!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "ombre" to GameHistoryAndLore(
        originPeriod = "Late 16th / early 17th century (immortalized in Alexander Pope's 1714 The Rape of the Lock)",
        originRegion = "Spain & Western Europe",
        history = "Ombre (from Spanish 'El Hombre', 'The Man'—also played as Tresillo) revolutionized European card play around 1600 by introducing bidding, variable trump selection, and 1-vs-2 alliances, spawning Quadrille, Solo, Boston, Skat, and Preferans.",
        funFacts = listOf(
            "Alexander Pope devoted an entire canto of his famous 1714 mock-epic poem 'The Rape of the Lock' to an exact trick-by-trick game of Ombre!",
            "The name of its top three trump 'Matadors'—Spadille (A♠), Manille, and Basto (A♣)—literally means 'Killers' in Spanish!"
        ),
        sources = listOf(HistoricalSources.PARLETT_OXFORD, HistoricalSources.BRITANNICA_CARD_GAME, HistoricalSources.PAGAT_MAIN)
    ),
    "german-whist" to GameHistoryAndLore(
        originPeriod = "Late 19th century",
        originRegion = "United Kingdom & Germany",
        history = "German Whist is one of the finest 2-player adaptations of classic Whist ever invented, splitting each Deal into a 13-trick drafting phase for revealed stock cards followed by a tense 13-trick full-information endgame.",
        funFacts = listOf(
            "Despite its name, German Whist was popularized primarily in Britain and North America during the late 1800s as a sharp 2-player alternative to Piquet!",
            "Because Phase 1 tricks don't score points directly, deliberately LOSING a trick when a weak 2 or 3 sits on top of the stock is often the winning play!"
        ),
        sources = listOf(HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "bisca" to GameHistoryAndLore(
        originPeriod = "18th–19th century (Lusophone evolution of Italian Briscola)",
        originRegion = "Portugal, Brazil & Lusophone Africa",
        history = "Bisca is Portugal and Brazil's universal everyday cousin of Italian Briscola and Sueca, swapping the Italian 10-point Three for the signature Lusophone 10-point Seven ('Bisca') across both rapid 3-card and deeper 9-card Deals.",
        funFacts = listOf(
            "In Portuguese, the word 'bisca' refers both to the game itself and to the valuable 10-point Sevens and 11-point Aces you hunt across every trick!",
            "In 9-card 'Bisca Lambida' (Played widely in Brazil and Portugal), you get 9 cards in hand right away for deeper trump control."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "coinche" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Provence / Marseille & Lyon, France)",
        originRegion = "France",
        history = "Belote Coinchée (or Belote Contrée) transformed France's national game Belote into a competitive auction classic where pairs bid exact point contracts (80 to 160, Capot, All-Trump, or No-Trump) and opponents can double by shouting 'Coinche!'",
        funFacts = listOf(
            "The word 'Coinche' originated in Marseille and Provence café culture—when doubled ('Coinché!') and redoubled ('Surcoinché!'), a single Deal can swing over 600 points!",
            "In All-Trump ('Tout Atout'), EVERY Jack counts 14 points and EVERY Nine counts 9 points across all four suits!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "tysiac-1000" to GameHistoryAndLore(
        originPeriod = "19th century (from Russian/Polish Mariage & Sixty-Six traditions)",
        originRegion = "Poland, Ukraine, Belarus & Russia",
        history = "Tysiąc (Polish for 'Thousand', known as Tysyacha in Russian/Ukrainian) is one of Eastern Europe's most enduring 24-card 3-player bidding games, blending a 3-card Musik kitty, dynamic Marriage trumps, and the notorious 800/900 'Barrel' climax.",
        funFacts = listOf(
                "Known across Poland as 'Tysiąc' and across Russia and Ukraine as 'Tysyacha' (both literally meaning 'One Thousand'), it has been a household classic in Eastern Europe since the 19th century.",
                "Like German Skat and Austrian Schnapsen, Tysiąc belongs to the historic Central European Marriage (Ace-Ten) family that spread along Habsburg and Baltic trade routes."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "teen-do-paanch" to GameHistoryAndLore(
        originPeriod = "20th century (South Asian cousin of British 3-5-8)",
        originRegion = "India & Nepal",
        history = "Teen Do Paanch ('3-2-5') is India and Nepal's beloved 30-card 3-player trick-taking game—using only 8 through Ace plus 7♠ and 7♥—where rotating quotas of 5, 3, and 2 tricks create fierce card-pulling duels across Deals.",
        funFacts = listOf(
                "Its Hindi name 'Teen Do Paanch' literally translates to '3-2-5', naming the exact trick targets of the three players, and it is a beloved train-journey and family staple across India.",
                "Variants of 3-2-5 are also popular in Pakistan, Nepal, and East Africa's South Asian diaspora, often taught to children as their very first trick-taking game."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "mendikot" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Western & Northern India)",
        originRegion = "India (Gujarat, Maharashtra & North India)",
        history = "Mendikot (also known as Dehla Pakad, 'Catch the Tens') is one of India's most universally played 4-player partnership games, blending Court Piece / Hokm trump play with a dramatic treasure hunt for the deck's four Tens ('Mendis').",
        funFacts = listOf(
            "In traditional 'Band Hukum' (Closed Trump) rules, nobody knows what suit is trump until a player is void in the led suit and asks to flip the Dealer's secret face-down card!",
            "Capturing all four Tens is a 'Mendikot', and capturing all 13 tricks is a legendary '52-Card Whitewash'!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "omi-sri-lanka" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Sri Lankan adaptation of European 32-card trump games)",
        originRegion = "Sri Lanka",
        history = "Omi is Sri Lanka's cherished national 32-card (7–A) partnership trick-taking game—played across family celebrations, festivals, and clubs—famous for its bold 4-card trump declaration and tense token carryover on 4–4 ties.",
        funFacts = listOf(
                "Omi is Sri Lanka's national traditional card game, played passionately during Sinhala and Tamil New Year (Avurudu) celebrations and village festivals.",
                "Its name comes from Dutch 'Omber' (via Portuguese/Spanish 'Hombre'), reflecting Sri Lanka's 17th-century colonial maritime history."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "judgement-kachuful" to GameHistoryAndLore(
        originPeriod = "20th century (Indian adaptation of Oh Hell / Nomination Whist)",
        originRegion = "India (Gujarat & Western India)",
        history = "Kachuful (also called Judgement across India) is Gujarat's iconic family trick-prediction game whose very name is an acronym for the rotating trump suit cycle in Gujarati: Kali (♠), Chokat (♦), Fuli (♣), and Lal (♥)!",
        funFacts = listOf(
                "Known in Gujarat as 'Kachuful'—an acronym for the Gujarati suit order Kaali (Spades), Charkat (Diamonds), Fulli (Clubs), and Laal (Hearts)—it is one of India's favorite family parlor games.",
                "Outside western India it is widely called 'Judgement' or 'Prediction', sharing roots with the international Oh Hell family popularized in 1930s New York."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "klawerjas-sa" to GameHistoryAndLore(
        originPeriod = "18th–19th century (brought to Cape Town via Dutch Klaverjas)",
        originRegion = "South Africa (Western Cape / Cape Town)",
        history = "Klawerjas is a pillar of Cape Town and Western Cape card culture—descending from Dutch Klaverjas and evolving its own lively South African vocabulary: Boertjie (Trump Jack = 20), Nel (Trump 9 = 14), Stuk (Trump K+Q = 20), and Roem melds!",
        funFacts = listOf(
                "Klawerjas traveled from the Netherlands to South Africa in the 17th and 18th centuries with Dutch settlers and became an enduring staple of Cape Town and Karoo communities.",
                "Its name comes from Dutch 'Klaverjassen' ('Club-Jacks'), sharing direct ancestry with French Belote and Dutch Klaverjas."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_KLABERJASS, HistoricalSources.PARLETT_PENGUIN)
    ),
    "belote-algerian" to GameHistoryAndLore(
        originPeriod = "Early 20th century (French & Maghreb café culture)",
        originRegion = "Algeria, Tunisia & Morocco (North Africa)",
        history = "Belote Algérienne is North Africa's passionate café mainstay—a brisk 32-card partnership Belote tradition celebrated across Algiers, Oran, and Constantine for crisp two-round trump auctions, Rebelote bonuses, and Capot sweeps.",
        funFacts = listOf(
                "Belote took root in Algeria during the 20th century and evolved a distinctive North African café culture, played energetically over mint tea from Algiers to Oran.",
                "Alongside Moroccan Ronda and Tunisian Chkobba, Algerian Belote forms part of the vibrant Maghreb card-café heritage."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.BRITANNICA_KLABERJASS)
    ),
    "thunee" to GameHistoryAndLore(
        originPeriod = "Late 19th / early 20th century (brought to Natal by Indian indentured workers from South India)",
        originRegion = "South Africa (Durban / KwaZulu-Natal)",
        history = "Thunee is Durban and KwaZulu-Natal's iconic 24-card (9–A) partnership trick-taking game—evolving from South Indian Twenty-Eight (28) into a uniquely South African phenomenon celebrated for 'Jodhi' Marriages, 'Royals', and high-stakes 'Thunee!' sweeps!",
        funFacts = listOf(
                "Thunee was born in the Durban Indian community of KwaZulu-Natal, South Africa, in the 20th century—its name deriving from the Tamil word 'thanni' (water/wash) or 'tuni'.",
                "Celebrated in South African music, comedy, and neighborhood tournaments, Thunee is famous for its rapid-fire table banter and expressive callouts like 'Royals!' and 'Jodhi!'."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "konkian-ghana-spar" to GameHistoryAndLore(
        originPeriod = "20th century (West African street & club classic)",
        originRegion = "Ghana, Nigeria & West Africa",
        history = "Spa (also called Spar or Kpokpo) is Ghana and West Africa's electrifying 5-trick no-trump street game, famous for energetic card-slapping rhythm and its razor-sharp rule that ONLY the 5th and final trick scores!",
        funFacts = listOf(
                "Known across Ghana as 'Spa' (or 'Spar') and in neighboring West Africa as 'Konkian', it is a fiercely social street and campus game played with emphatic card-snapping flair.",
                "Rather than quiet parlor play, West African Spar tables celebrate dramatic reveals—especially landing a rare 6 or 7 final-trick sweep ('dry' or 'kora') to cheers from spectators."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "estimation-egypt" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Egyptian evolution of Oh Hell / Nomination Whist)",
        originRegion = "Egypt & Arab World",
        history = "Estimation is Egypt's quintessential university and café 4-player trick-taking game, combining a trump auction with strict exact-trick predictions, non-13 bid ceilings, and high-stakes 'Dash' (0-trick) calls!",
        funFacts = listOf(
            "The sum of all four players' bids can NEVER equal 13—meaning every Deal is guaranteed to be either an 'Over' battle (too many tricks bid) or an 'Under' trap (too few tricks bid)!",
            "Calling 'Dash' (predicting 0 tricks) BEFORE the auction begins earns +33 points if successful—or -33 if you accidentally win a single trick!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "kout-bo-6" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Kuwait & Arabian Gulf, adapted from Court Piece / Hokm)",
        originRegion = "Kuwait, Bahrain & Arabian Gulf",
        history = "Kout Bo 6 ('Kout of Six') is Kuwait and the Arabian Gulf's signature 6-player 3-vs-3 trick-taking game—one of the world's rarest dedicated 6-player partnership classics—played with a 48-card deck (2s removed) across intense 5-to-9 trick auctions!",
        funFacts = listOf(
            "A bold 'Kout' bid vows that your 3-player team will sweep all 8 tricks—and if you win a 'Kout' contract, you can clinch an entire 32-point Match in a single Deal!",
            "Kout Bo 6 is celebrated in Kuwaiti diwaniyas (traditional social gatherings) as the ultimate test of silent 3-partner teamwork."
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "shelem-persian" to GameHistoryAndLore(
        originPeriod = "20th century (Iranian 165-point cousin of Rook & Tarneeb)",
        originRegion = "Iran",
        history = "Shelem (from French 'Chelem' / Slam!) is Iran's premier strategic 2v2 auction trick-taking game—rivaling Hokm in popularity—featuring a 165-point deck (5 pts per trick + Aces/10s=10 + 5s=5), a 4-card center Kitty, and thrilling 330-point full-sweep Shelems!",
        funFacts = listOf(
                "Its Persian name 'Shelem' is an adaptation of the English word 'Slam' (from Bridge and Whist), reflecting how 20th-century Iranian players fused Rook and Whist into a uniquely Persian classic.",
                "Alongside Hokm, Shelem is a centerpiece of Iranian family nights and diaspora gatherings, prized for its strategic partnership bidding."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "batak-turkish" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (Turkish evolution of Spades & Tarneeb)",
        originRegion = "Turkey",
        history = "Batak (literally 'Swamp' or 'Sinking'—from 'batmak', to sink when failing your bid!) is Turkey's most widely played 52-card trick-taking game in tea houses (kıraathanes) and campuses, combining auction trump selection with strict mandatory over-playing.",
        funFacts = listOf(
            "Unlike American Spades, Batak strictly forces you to BEAT the highest card played in suit if you can (and forces you to trump/overtrump when void)!",
            "Even defenders cannot coast passively—taking ZERO tricks as a defender sinks you for a -30 penalty!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "leekha-levant" to GameHistoryAndLore(
        originPeriod = "20th century (Levantine evolution of Hearts / Black Lady)",
        originRegion = "Lebanon, Syria & Jordan",
        history = "Leekha (named after the dreaded Queen of Spades, 'Al-Leekha') is Lebanon and Syria's favorite 4-player Hearts-family avoidance game, adding a second giant landmine—the 10 of Diamonds ('Caro', worth +10 penalty points!)—alongside Q♠ (+13) and all 13 Hearts!",
        funFacts = listOf(
                "Beloved across Lebanon, Syria, Jordan, and Palestine—where it is often spelled 'Likha'—this Hearts cousin is a staple of Levantine cafés and Ramadan evening gatherings.",
                "Its name comes from Levantine Arabic slang for a 'mess' or 'sticky situation'—jokingly capturing the dread of being stuck with the Queen of Spades or Ten of Diamonds."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "cacho-brisca-puerto-rico" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Spanish & Caribbean Brisca tradition)",
        originRegion = "Puerto Rico, Cuba & Dominican Republic",
        history = "Brisca Boricua is the Caribbean's cherished 40-card Spanish-deck version of Briscola—staple of family patios and festivals across Puerto Rico and Cuba—featuring classic Aces (11), Threes (10), and the iconic 'La Vida' (Life Card) trump swap!",
        funFacts = listOf(
            "Holding the 7 of Trumps lets you swap it directly for the face-up high trump card ('La Vida') sitting beneath the Stock—and the 2 of Trumps swaps for any low card!",
            "In 4-player Caribbean Brisca, traditional partner facial signals ('señas') are part of the joyful cultural spectacle!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "tute-cabrero" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Rioplatense & Spanish evolution of Tute)",
        originRegion = "Argentina, Uruguay & Spain",
        history = "Tute Cabrero ('Furious' or 'Cutthroat' Tute) is Argentina, Uruguay, and Spain's most fiendish 3–5 player Tute variation—famous for its 'High-or-Low' survival scoring where ONLY the single highest and single lowest scores escape penalty!",
        funFacts = listOf(
                "The word 'Tute' comes from Italian 'tutti' ('all'), originally referring to holding all four Kings or Knights in 19th-century Spain—before spreading across Spain and Latin America.",
                "Tute Cabrero ('Grumpy' or 'Vexing' Tute) earned its playful Spanish nickname because players who win neither the MOST nor the FEWEST points are punished, keeping table rivalries lively."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "booray-bourre" to GameHistoryAndLore(
        originPeriod = "19th–20th century (French-Acadian evolution of Écarté & Loo)",
        originRegion = "Louisiana & Gulf South, United States",
        history = "Booray (spelled Bourré in Cajun French, meaning 'stuffed') emerged across Acadiana in southern Louisiana as a high-energy fusion of 5-card Draw Poker's ante-and-draw decision with European trick-taking games like Rams and Loo.",
        funFacts = listOf(
            "Any player who stays in the hand and fails to win a single trick is 'Boorayed'—and must match the ENTIRE Play-Chips pot into the next Deal!",
            "Booray became famous in American locker rooms and touring buses, where mandatory heading-the-trick rules keep every Deal tense to the 5th card."
        ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "forty-five" to GameHistoryAndLore(
        originPeriod = "18th–19th century (Irish & Maritime Canadian evolution of Spoil Five)",
        originRegion = "Ireland & Atlantic Canada (Nova Scotia, Newfoundland, PEI)",
        history = "Forty-Five (45s) evolved directly from Ireland's national game Spoil Five and traveled with Irish immigrants to Atlantic Canada and New England, where it remains one of the most cherished community tournament games.",
        funFacts = listOf(
            "Its archaic trump order—5 of Trumps, Jack of Trumps, Ace of Hearts, Ace of Trumps—preserves 16th-century 'Maw' hierarchy where red pip cards rank high (10→2) and black pip cards rank low (2→10)!",
            "Holding the Ace of Trumps lets you 'Rob' the turned-up trump card—and the top three trumps (5, J, A♥) are legally allowed to renege when a lower trump is led!"
        ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "spoil-five" to GameHistoryAndLore(
        originPeriod = "17th century (descendant of Tudor 'Maw' & 'Five Cards')",
        originRegion = "Ireland",
        history = "Spoil Five is Ireland's historic 17th-century national card game—direct descendant of Tudor 'Maw'—famous for its dramatic 'Spoil' rule: if no single player wins 3 of the 5 tricks, the hand is spoiled and the pot rolls over!",
        funFacts = listOf(
                "Described by historians as Ireland's national card game since at least the 17th century (under its older name 'Maw'), Spoil Five was famously played by King James VI of Scotland.",
                "Its quirky Ace-of-Hearts and 5-of-Trumps hierarchy survives as a living fossil of Renaissance-era European trick-taking before modern Ace-high standardization."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PAGAT_MAIN)
    ),
    "cinch-double-pedro" to GameHistoryAndLore(
        originPeriod = "1880s (American elaboration of All Fours & Sancho Pedro)",
        originRegion = "Midwest & Western United States",
        history = "Cinch (also known as High Five or Double Pedro) swept American card clubs in the 1890s as the pinnacle of the All Fours family before Auction and Contract Bridge rose to prominence—adding both 5s of the trump color ('Right Pedro' and 'Left Pedro') as massive 5-point prizes!",
        funFacts = listOf(
                "Cinch (also called High Five or Double Pedro) swept American card clubs in the 1890s—giving English the everyday slang phrase 'it's a cinch!' meaning a sure thing.",
                "Its nickname 'Pedro' comes from the Spanish name for the 5 of trumps in the 19th-century American West's Pitch/Sancho Pedro tradition."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "california-jack" to GameHistoryAndLore(
        originPeriod = "1850s (California Gold Rush variant of All Fours)",
        originRegion = "California, United States",
        history = "California Jack appeared during the 1850s Gold Rush as an ingenious 2-player All Fours twist: instead of leaving the Stock face-down, the entire remaining 40-card pack is turned FACE UP so both players fight over visible upcoming treasures!",
        funFacts = listOf(
                "California Jack emerged during the 1849 California Gold Rush as miners adapted English All Fours (Seven-Up) into a tighter two-player duel.",
                "First documented in American Hoyle rulebooks of the 1850s, it helped inspire the whole family of frontier Pitch and Pedro games."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD)
    ),
    "shasta-sam" to GameHistoryAndLore(
        originPeriod = "Late 19th century (American Western counterpart to California Jack)",
        originRegion = "Western United States",
        history = "Shasta Sam is California Jack's classic blind-stock sibling—featured alongside California Jack in Bicycle's Official Rules—keeping the 40-card replenishment Stock face DOWN so every post-trick draw carries pure mystery.",
        funFacts = listOf(
            "Named after California's Mount Shasta region, Shasta Sam pairs seamlessly with California Jack for players who want the same 10-point High-Low-Jack-Game scoring with hidden draws.",
            "Like All Fours and Pitch, ties to 10 points are broken strictly in the canonical order: High, Low, Jack, then Game!"
        ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "pepper-bid-euchre" to GameHistoryAndLore(
        originPeriod = "Early 20th century (Midwest American evolution of Euchre)",
        originRegion = "Midwest United States (Iowa, Minnesota, Nebraska, Illinois)",
        history = "Pepper (a lively regional classic of Bid Euchre) deals out ALL 24 cards of a Euchre pack (6 cards each to 4 players) and adds an energetic auction culminating in 'Little Pepper' and double-stakes 'Big Pepper' sweep bids!",
        funFacts = listOf(
                "Bid Euchre (known as 'Pepper' in Iowa, Nebraska, and Ontario) grew out of 19th-century Midwest farm-community Euchre nights and remains a staple of county fairs and senior centers.",
                "The name 'Pepper' originally referred to a bold high-stakes opening bid that spiced up routine Euchre hands."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "spades-with-jokers" to GameHistoryAndLore(
        originPeriod = "Mid-to-late 20th century (American tournament & house-party Spades standard)",
        originRegion = "United States",
        history = "Spades with Jokers ('Joker-Joker-Deuce-Deuce') became the dominant community and tournament configuration across the United States—removing 2♣ and 2♥ to insert the Big Joker and Little Joker, then promoting 2♦ and 2♠ right above the Ace of Spades!",
        funFacts = listOf(
                "Adding Big Joker (colored) and Little Joker (monochrome) became the gold-standard house variant of Spades across American neighborhoods, college campuses, and military rec rooms from the 1960s onward.",
                "Many regional players affectionately call the Big and Little Jokers 'Big Mo' and 'Little Mo'—a cultural nod to the card-table banter of classic American Spades."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "peep-nap" to GameHistoryAndLore(
        originPeriod = "Late 19th century (Victorian British club evolution of Napoleon)",
        originRegion = "United Kingdom",
        history = "Peep Nap spiced up Victorian Britain's beloved 5-card Napoleon by dealing a single face-down Widow card—and charging 1 chip into the Pool for any player who wants to secretly 'Peep' at it before bidding!",
        funFacts = listOf(
                "Napoleon—universally nicknamed 'Nap'—became the premier British pub and parlor game of the late Victorian era after being named for French Emperor Napoleon III.",
                "The 'Peep' variant became a favorite in 1890s English clubs, where players paid a penny into the kitty just for the privilege of peeking at the hidden center card."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_PENGUIN)
    ),
    "sir-garnet" to GameHistoryAndLore(
        originPeriod = "1880s (named after British Field Marshal Sir Garnet Wolseley)",
        originRegion = "United Kingdom",
        history = "Sir Garnet is a Victorian Napoleon variant named after the famous British general Sir Garnet Wolseley ('all Sir Garnet' meant everything was shipshape!)—adding a 5-card extra hand that any player may pick up in exchange for a mandatory Nap bid!",
        funFacts = listOf(
                "This Victorian English variant of Napoleon was named after Field Marshal Sir Garnet Wolseley—the celebrated British general who inspired Gilbert & Sullivan's 'Modern Major-General' in 1879!",
                "The phrase 'all Sir Garnet' even entered 19th-century British slang meaning 'everything is in perfect order', mirroring the game's bonus reserve hand."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_OXFORD)
    ),
    "linger-longer" to GameHistoryAndLore(
        originPeriod = "20th century (classic American family trick-taking twist)",
        originRegion = "United States",
        history = "Linger Longer flips normal shedding upside down: instead of racing to empty your hand, every trick winner draws a fresh card from the Stock—and the LAST player still holding cards wins!",
        funFacts = listOf(
                "Linger Longer is a traditional English parlor and family trick-taking game documented by British card authors in the mid-20th century.",
                "Its playful name celebrates the suspense of trying to outlast the rest of the table in a lighthearted elimination format popular at holiday gatherings."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PAGAT_MAIN)
    ),
    "rolling-stone" to GameHistoryAndLore(
        originPeriod = "19th century (English & American name for French 'Enflé')",
        originRegion = "France, United Kingdom & United States",
        history = "Rolling Stone (known in France as Enflé — 'Swollen') is a classic trick-shedding game using a scaled stripped pack (32 cards for 4 players, 40 for 5, 48 for 6) where failing to follow suit forces you to absorb every card played to that trick!",
        funFacts = listOf(
                "Known in German-speaking Europe as 'Enflé' or 'Schwellen' and in English as 'Rolling Stone', this classic shedding-trick hybrid dates back to 19th-century French and German salons.",
                "Card historian David Parlett highlights it as one of the earliest recorded 'trick-shedding' games—a fascinating evolutionary bridge between Whist and modern shedding games."
            ),
        sources = listOf(HistoricalSources.BICYCLE_CARDS, HistoricalSources.PARLETT_PENGUIN, HistoricalSources.PAGAT_MAIN)
    ),
    "knockout-whist" to GameHistoryAndLore(
        originPeriod = "20th century (British & North American diminishing-hand survival Whist)",
        originRegion = "United Kingdom & North America",
        history = "Knock-Out Whist (also called Trumps or Scrounge in North America) distilled 18th-century Whist into a punchy 7-to-1 diminishing-hand elimination contest—widely taught across British schools, pubs, and family tables as the fastest gateway into trick-taking.",
        funFacts = listOf(
            "In the beloved British 'Dog's Life' rule, the first time you fail to win a single trick you aren't knocked out immediately—you get ONE heroic 1-card survival Deal to fight back into the Match!",
            "Because the trick winner of each round gets to name the trump suit for the next Deal (shrinking from 7 cards down to 1), controlling the final trick of a round is huge!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "toepen" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Dutch tavern classic; cousin of Austrian Schnellen & German Tappen)",
        originRegion = "Netherlands",
        history = "Toepen (Dutch for 'Knocking') is one of the Netherlands' most electrifying 32-card pub and student classics—dealing just 4 cards per player with inverted card ranks (10 > 9 > 8 > 7 > A > K > Q > J) where ONLY winning the 4th and final trick counts!",
        funFacts = listOf(
                "Toepen (literally 'Tapping' or 'Knocking') is one of the Netherlands' and Belgium's most popular pub and student games—named for the signature knock on the wooden table used to raise the stakes.",
                "Dutch cultural lore prizes Toepen's pure bluffing theater: seasoned pub players often tap the table with a poker face while holding nothing but low 7s and 8s."
            ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "buck-euchre" to GameHistoryAndLore(
        originPeriod = "Late 19th / early 20th century (Midwest American solo countdown evolution of Euchre)",
        originRegion = "Midwest United States (Wisconsin, Michigan, Iowa, Illinois)",
        history = "Buck Euchre (also widely called Dirty Clubs when Clubs force everyone to stay in!) transformed 4-player partnership Euchre into a razor-sharp cutthroat race down from 15 points to 0—where every non-maker must decide whether to Stay In or Drop Out before Trick 1!",
        funFacts = listOf(
            "Failing to take a single trick after choosing to Stay In—or failing to take 3 tricks as the Maker—hits you with a painful '+5 Buck' penalty right back up the scoreboard!",
            "Under the famous 'Dirty Clubs' rule, whenever Clubs are turned up as Trump, nobody is allowed to chicken out and drop—all four players MUST play the Deal!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_EUCHRE, HistoricalSources.PARLETT_PENGUIN)
    ),
    "calypso" to GameHistoryAndLore(
        originPeriod = "1954 (invented in Trinidad by R. W. Willis; standardized by Kenneth Konstam)",
        originRegion = "Trinidad & Tobago, United Kingdom & United States",
        history = "Calypso was invented in Trinidad in 1954 by R. W. Willis and championed internationally by British Bridge star Kenneth Konstam—creating a dazzling 4-deck (208-card) 2v2 partnership game where EVERY player has their own permanent personal trump suit!",
        funFacts = listOf(
            "Because four identical 52-card decks are shuffled together, ties happen constantly—and when two cards of the exact same rank and suit hit a trick, the FIRST one played wins!",
            "Collecting all 13 ranks (A through K) of your personal trump suit completes a 'Calypso' worth +500 points (and +750 for your 2nd, +1,000 for your 3rd!)—making it one of David Parlett's all-time favorite modern trick-taking inventions!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD, HistoricalSources.PARLETT_PENGUIN)
    ),
    "cucumber-agurk" to GameHistoryAndLore(
        originPeriod = "20th century (pan-Nordic & Polish avoidance classic: Agurk, Gurka, Ogórek, Rassi)",
        originRegion = "Denmark, Norway, Sweden, Finland & Poland",
        history = "Cucumber (Agurk in Denmark/Norway, Gurka in Sweden, Ogórek in Poland, Rassi in Finland) is Northern Europe's beloved 7-card suitless last-trick avoidance game—where suits don't matter at all, players beat the highest card or dump their lowest, and whoever wins Trick 7 draws a giant cucumber on the scoresheet!",
        funFacts = listOf(
            "In Denmark and Norway, passing 21 penalty points knocks you out—traditionally celebrated by sketching a cartoon cucumber ('Agurk!') next to your name on the pad!",
            "Winning Trick 7 with a Two inflicts DOUBLE penalty (or a flat 4 points in house variants), while winning with an Ace costs a devastating 14 points—nearly eliminating you in a single trick!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "reverse-hearts" to GameHistoryAndLore(
        originPeriod = "Mid-20th century (classic American & Pagat positive-scoring variants of Hearts)",
        originRegion = "North America & Global",
        history = "Reverse Hearts and Omnibus Hearts (highlighted on Pagat.com's Hearts Variants page) flip traditional Hearts strategy on its head: instead of dodging Hearts and the Queen of Spades, players fight to CAPTURE them as positive points—or race for the prized Omnibus 10♦ / J♦ bonus!",
        funFacts = listOf(
            "In Reverse Hearts, taking EVERY Heart plus the Queen of Spades backfires—Shooting the Moon in reverse awards +26 to every OPPONENT instead of you!",
            "Omnibus Hearts adds the Jack (or Ten) of Diamonds as a -10 bonus card—creating tense tug-of-war decisions between chasing -10 and avoiding a rival's Moon attempt!"
        ),
        sources = listOf(HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "polish-bezique" to GameHistoryAndLore(
        originPeriod = "Late 19th century (Central & Western European evolution of French Bézique)",
        originRegion = "Poland, United Kingdom & Europe",
        history = "Polish Bézique (featured in Sid Sackson's Card Games Around the World and documented by Pagat.com and David Parlett) reimagines classic 2-player 64-card Bézique with a dramatic twist: you may ONLY meld cards that you have WON IN TRICKS—never directly from your hand!",
        funFacts = listOf(
            "Because cards must be won into your personal trick pile before you can declare Marriages, Sequences, Four Aces, or Double Bézique (500 pts!), winning tricks with 10s, Aces, and Court cards matters from Trick 1!",
            "Once a card has been used in a meld, it can still be reused in HIGHER-value combinations—creating explosive multi-meld chains late in the Stock!"
        ),
        sources = listOf(HistoricalSources.SACKSON_CARD_GAMES_WORLD, HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_PENGUIN)
    ),
    "rubicon-bezique" to GameHistoryAndLore(
        originPeriod = "1880s (Victorian London & Parisian club pinnacle of Bézique; Sir Winston Churchill's favorite card game)",
        originRegion = "United Kingdom & France",
        history = "Rubicon Bézique (highlighted in Sid Sackson's Card Games Around the World) scaled 2-player Bézique up to a majestic 4-deck (128-card) pack with 9-card hands—becoming the premier aristocratic club duel of late-Victorian Britain and Sir Winston Churchill's lifelong favorite card game!",
        funFacts = listOf(
                "Rubicon Bézique was invented in late-19th-century French and English high-society clubs—Winston Churchill was famously a lifelong devotee who played it daily well into his eighties!",
                "Its name invokes Julius Caesar's crossing of the Rubicon in 49 BC, referring to the dramatic scoring threshold that doubles a losing opponent's margin."
            ),
        sources = listOf(HistoricalSources.SACKSON_CARD_GAMES_WORLD, HistoricalSources.PAGAT_MAIN, HistoricalSources.PARLETT_OXFORD)
    ),
    "mate-capellen" to GameHistoryAndLore(
        originPeriod = "1915 (invented by German musicologist & game theorist Georg Capellen; preserved in Sid Sackson's A Gamut of Games)",
        originRegion = "Germany & United States",
        history = "Mate ('Schach-Kartenspiel') was invented in 1915 by Georg Capellen and rescued for modern players in Sid Sackson's classic 1969 book A Gamut of Games—a razor-sharp 2-player 20-card trick-taking duel explicitly modeled on Chess checkmate!",
        funFacts = listOf(
            "Instead of just trying to win tricks, you are hunting your opponent's exposed cards: whenever you force your rival to play a card they CANNOT legally follow or beat under checkmate rules, you declare 'Mate!' and win on the spot!",
            "Both players hold 10 cards from a 20-card pack (A, 10, K, Q and 7 of each suit), so every card is in play—combining the perfect-information calculation of Chess with classic trick-taking!"
        ),
        sources = listOf(HistoricalSources.SACKSON_GAMUT_OF_GAMES, HistoricalSources.PARLETT_PENGUIN)
    ),
    "kalabrias" to GameHistoryAndLore(
        originPeriod = "19th century (descended from Dutch Klaverjas and 1802 Danish Frantsfuus; flourished across Central & Eastern Europe and diaspora communities)",
        originRegion = "Central & Eastern Europe (Ukraine, Poland, Hungary, Austria) & Global Diaspora",
        history = "Known across Europe and the world as Kalabrias, Kalabriasz, Klaberjass, Clobyosh, and Bela, this celebrated 32-card Jack-Nine point-trick and melding game migrated from the Low Countries through Central Europe, Galicia, Ukraine, and Hungary—becoming a cornerstone of Ashkenazi Jewish café culture, Scottish mining communities, and South African and North American card clubs.",
        funFacts = listOf(
            "Card-game historian David Parlett called Klaberjass/Kalabrias one of the most skillfully constructed two-player card games ever devised, noting it has more regional spellings—Clob, Clobyosh, Kalabriasz, Bela, Senserln—than almost any other game!",
            "In parts of Eastern Europe and diaspora communities, it was affectionately called 'Finefindred' or 'Cinq Cents' after its classic 500/501-point match target, while Scottish miners named it 'Bela' after the trump King-Queen call."
        ),
        sources = listOf(HistoricalSources.PAGAT_BELA, HistoricalSources.PAGAT_KLABBERJASS, HistoricalSources.PARLETT_OXFORD)
    ),
    "deberts-kharkiv" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Ukraine's iconic city-club evolution of Klaberjass/Kalabrias; famed in Kharkiv, Kyiv, and Odesa)",
        originRegion = "Ukraine (Kharkiv, Odesa, Kyiv & Black Sea Ports)",
        history = "Deberts (Деберць) in Kharkiv and Kyiv—and Klabor (Клабор) in Odesa and Ukraine's Black Sea ports—represents Ukraine's vibrant urban evolution of the Klaberjass/Kalabrias family. For over a century it has been a fixture of Kharkiv university dorms, Odesa courtyards, and competitive Ukrainian club tournaments.",
        funFacts = listOf(
            "Kharkiv is widely celebrated as the unofficial capital of Ukrainian Deberts, with distinct local tournament etiquette and specialized geometric chalk/pencil scorekeeping symbols called 'bolts' and 'bites'!",
            "Along Ukraine's Black Sea coast in Odesa and Mykolaiv, the closely related port-city version is famously called 'Klabor', preserving a direct linguistic bridge back to Dutch Klaverjas and Central European Kalabrias."
        ),
        sources = listOf(HistoricalSources.WIKI_DEBERTS, HistoricalSources.PAGAT_KLABBERJASS, HistoricalSources.PAGAT_BELA)
    ),
    "bura-thirty-one" to GameHistoryAndLore(
        originPeriod = "Early–Mid 20th century (Eastern European 36-card Ace-Ten multi-card trick-taker)",
        originRegion = "Ukraine & Eastern Europe",
        history = "Bura (Бура — also nicknamed 'Thirty-One') is a fast, nerve-wracking 36-card Eastern European Ace-Ten trick-taking game renowned across Ukraine and neighboring countries for its simultaneous multi-card leads and strict mental point-counting without peeking at captured tricks.",
        funFacts = listOf(
            "In Eastern European card folklore, Bura earned a reputation as a razor-sharp memory game played on long train journeys and in late-night yard gatherings where peeking back at your captured pile was strictly taboo!",
            "Its unusual simultaneous 2- and 3-card suit leads link it to a tiny, distinctive Eastern European branch of Ace-Ten games shared only with its four-card cousin Kozel."
        ),
        sources = listOf(HistoricalSources.PAGAT_BURA, HistoricalSources.PARLETT_PENGUIN)
    ),
    "kozel-ukrainian" to GameHistoryAndLore(
        originPeriod = "20th century (beloved Ukrainian courtyard, park-bench, and overnight-train partnership classic)",
        originRegion = "Ukraine & Eastern Europe",
        history = "Kozel (Козел — literally 'The Goat', closely related to Bura and German Doppelkopf/Schafkopf heritage) is a staple of Ukrainian neighborhood courtyards, parks, and overnight Ukrzaliznytsia train rides. Played solo or in lively 2v2 teams with a 36-card pack, teams battle across 120 Ace-Ten points to saddle rivals with 12 penalty marks.",
        funFacts = listOf(
            "Across Ukraine, losing a match by reaching 12 penalty points earns the playful folklore title of 'Kozel' (goat)—a lighthearted tradition shared with courtyard domino matches played on the very same wooden park tables!",
            "Because players hold just 4 cards and may lead 1 to 4 same-suit cards at once, an experienced Ukrainian 2v2 pair can finish a lively match in under fifteen minutes."
        ),
        sources = listOf(HistoricalSources.PAGAT_BURA, HistoricalSources.PAGAT_MAIN)
    ),
    "tysiacha-lviv" to GameHistoryAndLore(
        originPeriod = "19th–20th century (Galician & Western Ukrainian ruleset of Eastern Europe's iconic 24-card Marriage game)",
        originRegion = "Western Ukraine (Lviv & Galicia)",
        history = "Tysiacha ('1000') is one of the grandest card traditions of Ukraine, Poland (Tysiąc), and Belarus—descending from Central European 66 and Mariáš. Documented directly from Lviv players on Pagat.com, the Lviv variant elevates the endgame drama with a 900-point indefinite 'Barrel' (Bochka) where multiple rivals can sit simultaneously while Marriages lose their bonus.",
        funFacts = listOf(
            "Lviv's coffeehouses and university student halls helped codify the distinctive 900-point Barrel ruleset documented in John McLeod's international Pagat archive!",
            "Unlike ordinary Tysiacha where falling off the 880 barrel happens after three deals, Lviv's 900-point indefinite barrel can trap all three players at 900 simultaneously in a nail-biting tactical standoff."
        ),
        sources = listOf(HistoricalSources.PAGAT_1000, HistoricalSources.PARLETT_OXFORD)
    )
)
