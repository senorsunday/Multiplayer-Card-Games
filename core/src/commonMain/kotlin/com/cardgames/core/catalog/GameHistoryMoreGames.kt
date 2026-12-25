package com.cardgames.core.catalog

import com.cardgames.core.model.GameHistoryAndLore
import com.cardgames.core.model.HistoricalSource

private fun wiki(title: String, url: String) = HistoricalSource(title = title, authorOrOrg = "Wikipedia contributors", year = "Ongoing", url = url)
private fun pagat(url: String) = HistoricalSource(title = "Pagat.com: Card Game Rules", authorOrOrg = "John McLeod", year = "1995–present", url = url)

/** Histories of the games in [com.cardgames.core.families.MoreGamesPresets]. */
internal fun moreGamesHistories(): Map<String, GameHistoryAndLore> = mapOf(
    "kein-stich" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Germany",
        history = "Kein Stich, \"no trick\", is a German family game for four with the 32-card pack. It belongs to the same group as Barbu, Herzeln and Lorum: a fixed list of deals in which each deal gives you something else to avoid.",
        funFacts = listOf("The King of Hearts is nicknamed Max in some circles, so the fourth deal is simply called \"no Max\".", "The last deal turns the game round: after four deals of dodging, everybody races to get rid of their cards."),
        sources = listOf(wiki("Kein Stich", "https://en.wikipedia.org/wiki/Kein_Stich"))
    ),
    "rosbiratschka" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Germany and Austria",
        history = "Rosbiratschka is a German-language penalty game with six short deals. Three are trick games, one ends as soon as the King of Hearts falls, one is an adding game and the last is a layout from the Jacks, which gives the whole game its name.",
        funFacts = listOf("Staying clean hurts the others twice: as soon as somebody has taken nothing, every penalty of the deal counts double.", "In the adding deal only Aces, Kings, Queens, Jacks and Tens count. Nines, Eights and Sevens add nothing."),
        sources = listOf(wiki("Rosbiratschka", "https://en.wikipedia.org/wiki/Rosbiratschka"))
    ),
    "lorum" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Hungary",
        history = "Lórum is Hungary's version of the Central European compendium that is called Lora in the Balkans and Rentz in Romania. Each dealer deals seven different games in a fixed order, so a full match has 28 deals. It is played with German-suited cards, which this table shows as the usual four suits.",
        funFacts = listOf("The sixth game is called the Hairy Monkey. The monkey is the King of Hearts.", "The Fast Train and Quads are not trick games at all, but races to run out of cards."),
        sources = listOf(HistoricalSource(title = "Lorum: Game Rules", authorOrOrg = "GameRules.com", year = "Ongoing", url = "https://gamerules.com/rules/lorum/"))
    ),
    "poker-squares" to GameHistoryAndLore(
        originPeriod = "Early 20th century",
        originRegion = "United States and Britain",
        history = "Poker Squares began as a patience, also known as Poker Patience, and works just as well as a contest: everybody fills their own square with the same cards in the same order, so only the placing decides.",
        funFacts = listOf("The American values follow how rare a hand is at the poker table. The English values reflect how hard it is to build in the square, which is why a straight beats a flush there.", "Nobody can blame the cards: all players get exactly the same ones."),
        sources = listOf(wiki("Poker squares", "https://en.wikipedia.org/wiki/Poker_squares"))
    ),
    "cribbage-squares" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "United States and Britain",
        history = "Cribbage Squares carries the show of Cribbage over to a square of sixteen cards. It is best known as a patience, and playing it side by side with the same cards makes it a contest.",
        funFacts = listOf("Sixty-one points is considered a win when the game is played alone, after the length of a short Cribbage game.", "The starter counts for all eight lines, so a single lucky card can be worth twenty points."),
        sources = listOf(wiki("Cribbage Squares", "https://en.wikipedia.org/wiki/Cribbage_Squares"))
    ),
    "commerce" to GameHistoryAndLore(
        originPeriod = "18th century, most popular in the 19th century",
        originRegion = "France and England",
        history = "Commerce came from France to England and was a favorite parlor game for a hundred years. Its idea of trading cards with a hand on the table lives on in Whisky Poker, Thirty-One and Stop the Bus.",
        funFacts = listOf("In Jane Austen's Pride and Prejudice, Mrs Philips asks whether her nieces like Vingt-un better than Commerce.", "Buying one more life after the last one was called \"buying a horse\"."),
        sources = listOf(wiki("Commerce (card game)", "https://en.wikipedia.org/wiki/Commerce_(card_game)"))
    ),
    "my-ship-sails" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Britain and North America",
        history = "My Ship Sails is a children's game from the family of Pig and Spoons. Everybody passes cards at the same time, and the cry \"my ship sails!\" ends the deal.",
        funFacts = listOf("It needs no counting, no reading and no turns, which makes it one of the first games young children can win against adults.", "A suit has thirteen cards, so only one ship of each suit can ever sail."),
        sources = listOf(wiki("My ship sails", "https://en.wikipedia.org/wiki/My_ship_sails"))
    ),
    "stop-the-bus" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Britain",
        history = "Stop the Bus combines the hands of British Brag with the draw and discard of rummy games. It is played in pubs, on school trips and, as the name suggests, on buses.",
        funFacts = listOf("Three Threes are the best hand in the game, better than three Aces, as in Brag.", "Players without lives are said to be on welfare or floating: they get one last chance."),
        sources = listOf(pagat("https://www.pagat.com/draw/stop_the_bus.html"))
    ),
    "yellow-dwarf" to GameHistoryAndLore(
        originPeriod = "18th century (around 1760)",
        originRegion = "France (Lorraine)",
        history = "Nain Jaune, the Yellow Dwarf, appeared in Lorraine around 1760 and is still sold in France as a family game in a wooden box. The dwarf in the middle of the board holds the 7 of Diamonds.",
        funFacts = listOf("The game was also known as Lindor.", "The five boxes take 1, 2, 3, 4 and 5 counters from each player, fifteen in all, and the Dwarf's is the fullest."),
        sources = listOf(wiki("Nain Jaune", "https://en.wikipedia.org/wiki/Nain_Jaune"))
    ),
    "poch" to GameHistoryAndLore(
        originPeriod = "15th century (first mentioned in Strasbourg in 1441)",
        originRegion = "Germany",
        history = "Poch is one of the oldest card games still played. Its painted boards with a pool for each honour were made as early as the 16th century, and its middle part, in which players bluff about their sets, belongs to the ancestry of poker.",
        funFacts = listOf("\"Ich poche\" means I knock, and it is how you announce a bet.", "The French form of the game was called Poque, a word often named as the source of the word poker."),
        sources = listOf(pagat("https://www.pagat.com/stops/poch.html"))
    ),
    "noddy" to GameHistoryAndLore(
        originPeriod = "16th century",
        originRegion = "England",
        history = "Noddy was played in Shakespeare's England and is the ancestor of Cribbage, which added the crib and a longer game in the 17th century. These rules follow the description by the naturalist Francis Willughby from the 1660s.",
        funFacts = listOf("The Knave of trumps is called Knave Noddy and is worth a point, as his nob still is in Cribbage.", "Fifteen is not the only number that counts: twenty-five and thirty-one score as well."),
        sources = listOf(HistoricalSources.PARLETT_NODDY)
    ),
    "raja-mantri" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "India",
        history = "Raja, Mantri, Chor, Sipahi is played all over South Asia with four folded slips of paper. Everybody draws a slip, the King and the Soldier speak up, and the Soldier must find the Thief by looking into two faces. At this table, cards stand in for the paper slips.",
        funFacts = listOf("It needs no cards at all: in class and at home it is played with folded slips of paper.", "With more players, a Queen and villagers join the court."),
        sources = listOf(wiki("Raja Chor Mantri Sipahi", "https://en.wikipedia.org/wiki/Raja_Chor_Mantri_Sipahi"))
    ),
    "irish-snap" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Britain and Ireland",
        history = "Irish Snap takes the slap from Snap and Slapjack and adds a count that everybody says aloud. The eye sees one card while the ear hears another, and that is where the mistakes come from.",
        funFacts = listOf("It is one of the few card games in which looking away from the cards can help.", "Players without cards are not safe: they still have to slap in time."),
        sources = listOf(pagat("https://www.pagat.com/war/slapjack.html"))
    ),
    "cirulla" to GameHistoryAndLore(
        originPeriod = "19th–20th century",
        originRegion = "Italy (Genoa and Liguria)",
        history = "Cirulla is Genoa's own Scopa. The extra captures by fifteen, the wild 7 of Cups and the bonuses for a lucky hand make it faster and higher-scoring than its Italian relatives.",
        funFacts = listOf("The wild Seven is called the matta, the madwoman.", "The bonus for three equal cards is called the barsegon and the one for nine at most the barsega."),
        sources = listOf(pagat("https://www.pagat.com/fishing/cirulla.html"))
    ),
    "diloti" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Greece",
        history = "Diloti is the favorite fishing game of Greece and a close relative of Casino. The name comes from declaring: players announce the total of a pile and take it on a later turn, if nobody gets there first.",
        funFacts = listOf("Clearing the table is called xeri, which is also the name of a simpler Greek game, the cousin of the Turkish Pişti.", "The normal points of a deal add up to 11, so one xeri is worth almost as much as everything else together."),
        sources = listOf(pagat("https://www.pagat.com/fishing/diloti.html"))
    ),
    "porrazo" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Mexico",
        history = "Porrazo, \"a blow\", is a Mexican fishing game related to Caída and Ecuador's Cuarenta. Nearly everything scores at once, and the match ends in the middle of a deal as soon as somebody reaches 61.",
        funFacts = listOf("The san benito, the fourth equal card in a row, wins the match whatever the score.", "Runs go round the corner: after the King come the Ace and the Two."),
        sources = listOf(pagat("https://www.pagat.com/fishing/porrazo.html"))
    ),
    "kitti" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Nepal and northern India",
        history = "Kitti is played at the great autumn festivals, Dashain and Tihar in Nepal and Diwali in India, when families sit down to play cards through the night. It uses the hands of Teen Patti, but there is no betting during the deal: everything depends on how you arrange your nine cards.",
        funFacts = listOf("Winning all three sets is called a salami.", "An undecided deal is itself called a kitti, and it makes the next one worth more."),
        sources = listOf(HistoricalSource(title = "Kitti Card Game Rules", authorOrOrg = "Bhoos Games", year = "Ongoing", url = "https://www.bhoos.com/"))
    ),
    "forty-one" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Syria",
        history = "Forty-One is played in Syria alongside partnership Tarneeb. Partners sit opposite each other and help each other, but each keeps their own score, and nobody can win while their partner is below zero.",
        funFacts = listOf("Lebanon plays a close relative under the name Four Hundred.", "A bid of seven counts 14, so a third of the whole match can be won in one deal."),
        sources = listOf(pagat("https://www.pagat.com/auctionwhist/41.html"))
    ),
    "albastini" to GameHistoryAndLore(
        originPeriod = "20th century",
        originRegion = "Tanzania",
        history = "Albastini is a coffee-house game in Tanzania. It belongs to the family of Bisca and Briscola, with the Seven in the second place, as in Portugal.",
        funFacts = listOf("Catching the Seven with the Ace of the same suit is called ndoa, a wedding.", "A losing side that takes enough points to avoid the double loss has reached the mrithi."),
        sources = listOf(pagat("https://www.pagat.com/aceten/albastini.html"))
    )
)
