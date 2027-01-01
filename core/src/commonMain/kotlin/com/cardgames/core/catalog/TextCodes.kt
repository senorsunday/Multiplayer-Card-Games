package com.cardgames.core.catalog

/**
 * The number each table message has in Seat Views and turn codes.
 *
 * Numbers are positions in [LIST] and other devices rely on them, so **only add at the end**: never
 * insert, reorder, rename or remove. A message left out still arrives, spelled out by name, but
 * makes turn codes longer. `TextCodesTest` prints the line to add for new messages.
 */
object TextCodes {
    /** Message [code] as section and key, or null for a number from a newer version. */
    fun messageOf(code: Int): Pair<String, String>? = messages.getOrNull(code)

    /** The number of message [key] in [section], or null if it isn't listed. */
    fun codeOf(section: String, key: String): Int? = codes[section to key]

    val size: Int get() = messages.size

    // Lines are "section: key key ...". The first sixteen messages take one byte each, the rest two.
    private const val LIST = """
        banners: dealPrefixFormat turnFormat
        actions: verbPlay
        hints: useButtons waitingForFormat
        logs: timeoutAutoPlayFormat dealStartedFormat wonDealFormat finishedDealFormat tiedDealFormat
        games: tricksNote winsTrick passes turnOf
        banners: biddingFormat wonAuctionCallTrumpFormat selectThreeToPassFormat pickContractFormat blackjackStatusFormat
        banners: trucoStatusFormat trumpTricksFormat drawPhaseFormat pokerPotBetFormat raisesCapped chooseWildSuitFormat
        banners: sevenSwapPrompt activeSuitFormat drawPenaltyTagFormat durakStatusFormat defendingFormat attackingFormat
        banners: revolutionPrefix toBeatFormat stockCapturedFormat speedStatusFormat flipToBattle stackFormat bankFormat
        banners: pileStackFormat rummyStatusFormat tableMeldsFormat cheatEmptiedFormat cheatNextRankFormat
        banners: bestSuitTotalFormat cuckooStatusFormat golfPromptFormat sevensAnchorFormat openFirstAnchor
        banners: cribbageDiscardFormat cribbagePeggingFormat cribbageComplete ninetyNineStatusFormat
        banners: dealCompleteUpdatedFormat goFishStatusFormat goFishAskWhomFormat chooseFishingCaptureFormat
        banners: chooseNinetyNineValueFormat
        actions: bidNil bidFormat hit stand doubleDown split surrender quieroEnvido quieroAccept noQuieroPt noQuieroFold
        actions: envido doubleDealer standPat check callFormat raise fold swapWithFormat drawPlusFormat drawOne jumpIn
        actions: takeCards endBout pass passNoPlay sayGo koiKoiContinue stopAndScore flipCenterPiles flipCard flipCardBang
        actions: slap drawStock takeDiscard layOffFormat gin knockScoreFormat knock callBluff acceptWin keepCard
        actions: swapWithStock swapLeft takeTopDiscard drawAndDiscard snapDiscard repayLoanFormat borrowPeerFormat
        actions: borrowBankFormat newTableResetChips newMatchResetScores startDealFormat verbPassThreeFormat
        actions: verbDiscardDraw verbMeldDiscard verbDiscard verbClaim verbSwap verbDefend verbAttack verbToCrib verbPeg
        actions: verbRace verbClimb askForRankFormat askSeatFormat chooseAnotherRank goFish verbAskFor cancel
        actions: captureCardsFormat prevOptionsFormat nextOptionsFormat ninetyNineOptionFormat trucoCallTruco
        actions: trucoCallRetruco trucoCallValeCuatro trucoCallValeCuatroMax
        hints: dealComplete chooseBidOrTrump pickContract useBlackjackButtons respondTruco chooseWildSuit
        hints: chooseSwapOpponent challengeOrAccept bettingRound useKeepOrSwap useFlipOrSlap chooseKoiKoi drawFirst
        hints: noLegalCardPlay cardsCannotPlay moveNotLegal cardCannotPlay chooseAskTarget chooseCaptureOption
        hints: chooseNinetyNineValue
        logs: wonTableFormat blindsEscalatedLogFormat blindsUpTitleFormat blindsUpDetailFormat bankLoanTitle
        logs: bankLoanDetailFormat playerLoanTitle playerLoanDetailFormat loanRepaidTitle loanRepaidDetailFormat
        logs: moveUndoneTitle moveUndoneDetail botHoldingLogFormat reclaimedSeatLogFormat rulesUpdatedLogFormat
        logs: dealBiddingOpenedFormat dealHeartsPassStartedFormat dealStartedTrumpFormat dealStartedWagerFormat
        logs: dealStartedTrucoFormat dealStartedPotFormat compendiumChooseContractFormat contractSelectedFormat
        logs: reboughtChipsFormat sandbagPenaltyFormat bustedOutFormat heartsPassSelectedFormat
        logs: heartsPassesExchangedFormat bidPlacedFormat bidNilPlacedFormat biddingCompleteTrumpFormat
        logs: calledTrumpFormat doubledDealerFormat playedCardFormat discardedDrewFormat checksFormat callsFormat
        logs: checksCappedFormat callsCappedFormat raisesToFormat foldsFormat standsPatFormat hitsFormat standsFormat
        logs: doublesDownFormat splitsPairFormat surrendersFormat trucoTrickWonFormat trucoTrickTiedFormat
        logs: trucoEnvidoCalledFormat trucoRaiseCalledFormat trucoEnvidoWonFormat trucoEnvidoDeclinedFormat
        logs: trucoAcceptedFormat trucoDeclinedFormat shedCardFormat shedAndSwappedFormat playedWildSuitFormat
        logs: jumpedInFormat drawsCardFormat defendedWithFormat attackedWithFormat defendedBoutFormat
        logs: pickedUpTableFormat climbedWithFormat passesFormat calledKoiKoiFormat stoppedYakuFormat
        logs: capturedCardsFormat meldedCardsFormat discardedCardFormat laidOffCardFormat drawsStockFormat
        logs: takesDiscardFormat knocksFormat knocksFinalLapFormat swappedGridSlotFormat tookDiscardIntoSlotFormat
        logs: drewDiscardedStockFormat snappedDiscardFormat keepsCardFormat swapsCardFormat connectedCardFormat
        logs: passesBlockedFormat discardedToCribFormat peggedCardFormat saysGoFormat playedNinetyNineFormat
        logs: racedCardFormat flipsCardFormat freshSpeedPiles slappedWonPileFormat falseSlapFormat
        logs: warBankBoughtCenterFormat warBankBoughtPeerFormat warPlayedBankedFormat warMatchSweptFormat
        logs: warFlippedCardFormat warUnresolved warWonFormat warBattleWonFormat claimedRankFormat bluffCaughtFormat
        logs: claimTruthfulFormat finalClaimStoodFormat goFishHandedFormat goFishSaysFormat goFishNoOneToAskFormat
        logs: goFishStockEmptyFormat goFishFishesFormat goFishFishesWantedFormat goFishFishesAgainFormat
        logs: goFishBooksSuffixFormat goFishAsksAgainFormat goFishNextUpFormat matchVictoryFormat
        logs: matchVictorySkunkFormat matchVictoryDoubleSkunkFormat
        events: pileWonTitle falseSlapTitle bluffCaughtTitle claimTruthfulTitle street2 street3 street4 street5 street6
        events: street7 eliminated allIn studCardsFormat teamFormat communityBoard starterCard cribOfFormat
        events: cribOfScoreFormat debtFormat foldedHidden wonUncontested showPointsFormat lowball badugiFormat
        suits: SPADES HEARTS DIAMONDS CLUBS COINS CUPS SWORDS BATONS ROSES SHIELDS ACORNS BELLS STARS CIRCLES TRIANGLES
        suits: CROSSES SQUARES CRIMSON COBALT EMERALD AMBER NO_TRUMP NONE
        tableUi: unitChips unitPoints unitWins unitPtsShort goFishSeatSummaryFormat passDirectionLeft passDirectionRight
        tableUi: passDirectionAcross contractNoTricks contractNoHearts contractNoDiamonds contractNoQueens contractNoMen
        tableUi: contractNoKingHearts contractNoLastTwo contractTrumps contractTrumpsRoundFormat contractDominoSevens
        tableUi: contractTrix
        balance: openHandNote
        games: BLIND COL CONTRA DOUBLE FIGHT HALF KONG MUS PASS PUNG TWIN WHIST abundance acceptExchange acceptProposal
        games: acceptSideShow acceptSwap acceptTrade acceptsProposal aceHigh aceLow aceSolo addToBuild addToBundle
        games: addToKong addToMeld addUpcard addsTo allHearts allInFor allPacketsDone allPassPlay allPassScored
        games: allPassStatus allPassed allTrumps allow announceBird announces answerWithRule anteEach arrangeForMe
        games: asFrontRow asMiddleRow asRank ashkal askFor askHalf askMarriage askSeat askSideShow askStatus askTrump
        games: askWithin asksSideShow attackWith attacksWith auctionStatus baccaratDeal baccaratResult baccaratStatus
        games: back bagPenalty bankNote bankRow bankStatus bankerNote basra battleStatus bawn beatStatus beatWith
        games: beatenOff beatsCard becomeProphet becomesProphet beg begs besserrufer bestHand bestTrumpScores betAmount
        games: betBlind betInTheDark betSeen betStatus betWholePot betli betsBlind betsInTheDark betsOn betsSeen bettel
        games: bettelOuvert bidDirection bidHouse bidPoints bidPointsSuit bidStatus bidTricks biddingStatus bidsBlindNil
        games: bidsGame bidsHouse bidsNil bidsNumber bidsPoints bidsPointsSuit bidsSealed bidsTied bigGin bigPepper
        games: blackjackStatus blindNil blindNilNote blindNote blockAs blocksPenalty blucher bluffCaught boardCard
        games: bombNow bombs bonusCard bonusScored bonusSuit boston bottomSide bottomTrumps boxNote breaksNil
        games: brelanCarre brelanPaid brightPenalty buildNote buildStatus buildTotal buildsHouse buildsTotal buriesBid
        games: buriesBottom burnsPile buryBid buryCards busts bustsOut buyCard buyCards buys buysFromPile buysFromRival
        games: caida callBridge callCambio callDraw callFailed callFor callGo callGrand callJhyap callJoker callKemps
        games: callKnock callKoiKoi callLiar callMade callOffer callOut callSmall callStop callYaniv callerNote calls
        games: callsAce callsAceOf callsBet callsBridge callsDash callsDouble callsDraw callsEnd callsFirst callsFriend
        games: callsGo callsGrand callsJodhi callsKhanak callsKoiKoi callsLiarOn callsRonda callsSmall callsStop
        games: callsThunee callsTricks callsTringa callsWedding calypsoNote calypsoStatus canasta canastaNote cancelsSur
        games: cannotBid cannotPlay cannotPlayLog capot capotBid capotMade captureCards capturedNote captures cardBreaks
        games: cardCount cardFits cardIsWith cardPointsWon cardsOver cardsPassed cardsShown carteBlanche catchesFox
        games: catchesMond catchesSkus caughtDropping caughtOut cementedNote cementsHouse challenge challengeFails
        games: challengeSwap challengeWild charlieWins check checkiNote checks chinchon chipsNote chooseMatch
        games: choosesTrumps choosing claimCard claimChow claimFlush claimKong claimPung claimRight claimSet
        games: claimSixtySix claimStatus claimStraightFlush claimThirtyOne claimWasFalse claimWasTrue claimWrong
        games: claimsCards claimsChow claimsHand claimsPung claimsSixtySix claimsThirtyOne clearsPile clearsStock
        games: clearsTable clockStatus closeClean closeStock closeWith closedKong closes closesHand closesInHand
        games: closesStock codille coiffeurChoose coiffeurPick coiffeurScores coinche coinches collectRank collectSuit
        games: columnClosed columnScore completesCalypso completesSet concede contractDealStatus contractGameStatus
        games: contractIs contractIsPoints contractIsSuit contractLost contractNamed contractPoints contractPointsStatus
        games: contractStatus contractWon contraflor contraflorResto corners countStatus countsPoints courierDiscards
        games: courierKnows courierLooks courierPlays courierSwaps courierTurn courier_1 courier_2 courier_3 courier_4
        games: courier_5 courier_6 courier_7 courier_8 courtBlockReply courtBlocks courtCaught courtDeclares_ASSASSINATE
        games: courtDeclares_COUP courtDeclares_EXCHANGE courtDeclares_FOREIGN_AID courtDeclares_INCOME
        games: courtDeclares_STEAL courtDeclares_TAX courtExchangeStatus courtLoseStatus courtLoses courtProved
        games: courtReply courtTurn court_ASSASSINATE court_ASSASSINATE_on court_COUP court_COUP_on court_EXCHANGE
        games: court_FOREIGN_AID court_INCOME court_STEAL court_STEAL_on court_TAX coverCard coverStatus covers
        games: cucumberNote currentClaim cutMus cutStock cutsCard cutsKing cutsMus cutsRound dash dashNote deadHand
        games: deadwoodNote dealerChooses dealerFails dealerHas dealerPicks dealerPicksLaw dealerPicksStatus
        games: dealerQualifies dealerShows dealtEscoba dealtFour dealtMonths dealtTonk dealtUp decidesStatus deckRanOut
        games: declareBid declareCombos declareDry declareMarriages declareNoTrumps declareStatus declareSuit
        games: declareTrumps declareTute declaredAbundance declarerNote declares31 declaresBid declaresCombos
        games: declaresMarriage declaresTrumps declaresTute demandNothing demandRank demandStatus demandsRank demonNote
        games: digFor digsFor directionTurns dirtyClubs discardCard discardCards discards discardsCards discardsKitty
        games: discardsQuartet dishIs dishStatus dish_DOMINOES dish_NO_HEARTS dish_NO_HEART_KING dish_NO_KING
        games: dish_NO_LAST dish_NO_LAST_TWO dish_NO_QUEENS dish_NO_TRICKS dish_NO_TRUMP dish_SALAD dish_TRUMPS
        games: doesNotHave dogNote dogReturns dogWaited dogWaits dogsLife dontDouble double doubleDown doubleStake
        games: doubleStatus doubledContract doubles doublesDown doublesList doublesNobody doublesPlayers doublesSettled
        games: doublesStake doubt doubtsPlay doubtsSwap downtown dragonGoes dragonStatus dragonTo drawAndPass drawCard
        games: drawCards drawFromStatus drawNth drawStatus drawStock drawsAndPairs drawsCard drawsFrom drawsFromStock
        games: drawsFromWaste dreier dropBomb dropFor dropOut dropWith dropped drops dropsBomb dropsHand dropsOut
        games: dryNote duelLost duelTied dummyNote dummyStatus durakAttacks durakDefends durakTaking durchmars endAttack
        games: endDeal endTurn envido envidoCall envidoShown envidoStatus euchred everyoneTied exactlyBack exchangeCards
        games: exchangeStatus exchanges exposeCard exposes failedCall failedUlti failsContract fakeGrab fallenRonda
        games: fallsBetween fallsOutside faltaEnvido farbendreier farbensolo fewestCards fight fightStatus fights
        games: fillGap fillsPlace fillsRow findsPair finishingOrder firstHandNote flipStock flips florCall florLess
        games: florShown florStatus flower_animals flower_blueAnimals flower_blueRibbons flower_boarDeerButterfly
        games: flower_boarDeerGeese flower_brights flower_chaff flower_drinking flower_fiveBrights flower_flowerViewing
        games: flower_fourBrights flower_godori flower_moonViewing flower_poetryAnimals flower_poetryRibbons
        games: flower_rainyFour flower_redAnimals flower_redRibbons flower_ribbons flower_threeBrights flush fold
        games: foldFor foldedNote folds forcedSpadille forcedToTake foreplace foreplacedNote foreplaces forgotLastCard
        games: forgotPageOne fortyHundred fortyHundredUlti foulsRows fourGame fourHigh fourJack fourKind fourKindOf
        games: fourKings fourLow fourNines fourNinesRedeal fourSevens friendFirstTrick friendIs friendNote frozenStatus
        games: fullHour fullHouse fullHouseOf gahwa gameBonus gamePoint garde gardeContre gardeSans generalMarket
        games: gesture0 gesture1 gesture2 gesture3 getsAway getsBolt getsCucumber getsLetter getsMarks getsStakeBack
        games: giveAway giveBack giveCard giveCardTo giveOnePoint giveUp givesBack givesBackCard givesCard givesMate
        games: givesUp goOutNow goOutWith goPenalty goesDown goesDry goesGin goesOut goesToDeck goingAlone goingOutBonus
        games: grabSpoon grabsFirst grandGame grandNote grandStatus gridOpen growsBundle guessRight guessRole guessWrong
        games: haggle0 haggle1 haggle10 haggle11 haggle12 haggle2 haggle3 haggle4 haggle5 haggle6 haggle7 haggle8
        games: haggle9 haggleReveal haggleStatus hakemNote halfWhist halfWhists handCounts handDoubled handPoints
        games: handTotalStatus handsOver hasAllCards hasJuego hasPares hasPassed hasSets haveJuego havePares healthy
        games: heldAt hiddenTrumpStatus hideTrump hidesTrump highCard highCardOf highHalf highTrump hit hitSpread
        games: hitsPost hokom holdBack holdBid holdIn holdingCard holdsBid holdsIn holdsLead holeStatus houseBidStatus
        games: inNote insuranceStatus isBete isBhabhi isBourre isBucked isFool isFriend isLandlord isNat isOut isSet
        games: isSkitgubbe isSpoiled jackSolo jackTrump jassMatch jass_ACORNS jass_BELLS jass_BOTTOMS jass_GUSTI
        games: jass_JOKER jass_MISERE jass_ROSES jass_SHIELDS jass_SLALOM jass_TOPS jink jinkFails jinks joinSvara
        games: joinsSvara jokerAsks jokerAsksFor jokerCalled jumpIn jumpsIn junkPenalty kaboot kakadu keepAll keepCard
        games: keepHand keepHidden keepSecret keepStake keeps keepsAll kempsRight kempsStatus kempsWrong keptHand khanak
        games: kingBlocks kingLocks kingUltimo kingsStatus knock knockStatus knockTo knockedStatus knocks knocksTo
        games: knownRules kontraNote kot laidNote landlordNote landlordWins lastCardNote lastStockTrick lastTrick
        games: lastTrickWins lastTurnOf law0 law1 law10 law11 law2 law3 law4 law5 law6 law7 law8 law9 lawChosen
        games: lawStatus lawWas layContract layDown layMeld layMeldFor layOnTable laysHidden laysOnTable laysRedThree
        games: leadAnyRank leadMarriage leadStatus leadsAgain leadsOrFollows leaveTurned leftWithJoker letItGo
        games: lettersNote levelNote levelStatus levelUp levelsUp limpia lingersLongest littlePepper livesLeft loadRival
        games: loadsRival lookAtCards lookFirst looksAtCards losesChips losesLife losesRound lowHalf lowTrump
        games: lowestCount luette0 luette1 luette2 luette3 luette4 luette5 luette6 luette7 lungeStatus lunges maalNote
        games: mahjongFrom mahjongSelf maker makesBid makesContract makesDoppelkopf makesGesture makesKong makesNil
        games: makesTrumps maoBadCard maoFailed maoLawACE_SKIPS maoLawCLUB_LOW maoLawDIAMOND_FACES maoLawEIGHT_TURNS
        games: maoLawKINGS maoLawQUEENS maoLawRED_FIVES maoLawSEVEN maoLawSPADES maoLawTENS maoLawTHREE_AGAIN
        games: maoLawTWO_DRAWS maoLegislates maoNewLaw maoPenalty maoSayHAIL maoSayKNOCK maoSayNAME maoSayNICE_DAY
        games: maoSayNONE maoSayTHANKS maoSpeak maoSpoke maoTalking marabu march marketEmpty marksKing marryWith
        games: matchFalls matchPot matchStatus matchesPot mateStatus mauMau mayMeld meetsQuota meldTricksNote meldUpcard
        games: meldedNote melds melds11 meldsFor meldsPoints meldsUpcard michiganACE michiganEIGHT_NINE_TEN michiganJACK
        games: michiganKING michiganKING_QUEEN michiganKITTY michiganQUEEN michiganStatus michiganTEN middleCard misere
        games: missTurns missa missesQuota missesTurn molodka monReste mordienne moskva mostCards mostCardsHeld
        games: mostClubs mostCoins mostSevens mostTricks mostTricksWhy movePileOnto movesPile musAsk musCHICA musGRANDE
        games: musJUEGO musPARES musPUNTO musScores musShows musStatus musikNumber mustDraw nameSuit namesSuit nap
        games: napola natural newPool nextHand nilBid nilNote noBidYet noCall noDash noDeclaration noDouble noForeplace
        games: noFriend noHalfThere noInsurance noJuego noMarriage noMarriageThere noMatches noMeld noOffer noPair
        games: noPares noPlayFits noPlayRight noPlayWrong noQuiero noScore noSignalYet noTarget noThunee noTrump
        games: noTrumpDouble noTrumpsNamed noTrumpsThisTime noTrumpsYet noWinner noWish nobodyIsFool nobodyMadeIt
        games: nobodyOpens nobodyScores nothingOpen nothingToAdd nowWild nullGame nullOuvert obenabe ochkoStatus
        games: offerCards offerRule offerTo offering offersRule offersTrade ombreBid1 ombreBid2 ombreBid3 ombreStatus
        games: ombreWins onAndar onBahar onBanker onBarrel onPlayer onTheCounty onTie openBetli openClaim openDurchmars
        games: openMisere openPacket openStatus openStockStatus openWith opensBottom ordago orderStatus orderUp
        games: orderUpAlone outNote overbid owesCards packetStatus pagatUltimo pair pairOf pairsNote palaceNote
        games: palaceSwap paso pass passCard passCard2 passCards passStatus passToStatus passesCards passesOn passesTo
        games: patienceStatus payAndPass payToSee payTribute payoffNote paysPot paysTax paysToSee paysTribute
        games: peasantsWin peekAt peeksAt peepWidow peeps petitAlone petitAuBout petite picaPica piccolo piccoloOuvert
        games: pickBlind pickFront pickMiddle pickStatus pickUpCards pickUpStatus pickUpTrick picker picksBlind
        games: picksContract picksContractStatus picksUp picksUpTrick pileRetired pileStatus pique pisti pitStatus
        games: placeNote play playAsIs playAsNumber playBlind playBomb playCard playCards playHand playItOut playOn
        games: playOnCard playRole playTakingPile playThisSuit playTogether playerHolds playsAgain playsAlone playsBlind
        games: playsBomb playsCard playsCards playsHandGame playsHokom playsLeaster playsNoTrump playsOn playsPayoff
        games: playsSun playsWay pointName pointsNote pokerFIVE_OF_A_KIND pokerFLUSH pokerFOUR_OF_A_KIND pokerFULL_HOUSE
        games: pokerHIGH_CARD pokerONE_PAIR pokerSTRAIGHT pokerSTRAIGHT_FLUSH pokerStage pokerTHREE_OF_A_KIND
        games: pokerTWO_PAIR poolACE poolGAME poolINTRIGUE poolJACK poolKING poolMATRIMONY poolNote poolPOPE poolQUEEN
        games: popeStatus postsBlind postsShown postsUp potRides potStatus potStays poverty primiera prizeStatus
        games: prophetFalls prophetJudges prophetNote proposal propose proposeExchange proposes puesta pullFrom
        games: pullsCard pushes putBack putInPlace putOut putOutStatus putsOut quadruple queenSolo quiero raceBlocked
        games: raceStatus raiseBuild raiseBy raiseTo raises raisesStake raisesTo rankNote rankOnly reNote ready
        games: realEnvido redBetli redDurchmars redFortyHundred redFortyHundredUlti redSimple redTwentyHundred
        games: redTwentyHundredUlti redUlti redeemsJoker redouble redoubledContract redoubles refuseCard refuseExchange
        games: refuseSideShow refuseTrade refusedExchange refusedWhy refusesProposal refusesSideShow rejectedNote
        games: relaysTo repique replaceWith replacesSlot reserveStatus resistsTribute returnStatus revealHand
        games: revealsHand reverseMoon revolution ringBell robWith robs role_ASSASSIN role_CAPTAIN role_ENVOY
        games: role_TREASURER role_WARDEN rotatesHands royalAbundance rubiconed rufer ruleTradeStatus rulesSwapped
        games: runCards runStops runsCards sayBlack sayBreaks sayChecki sayFits sayKontra sayLastCard sayMus sayPageOne
        games: sayRe sayUnder saysBelote saysChecki saysContraflor saysContraflorResto saysEnvido saysEnvidoCall
        games: saysFaltaEnvido saysFlor saysFlorLess saysJhyap saysLastCard saysMonReste saysNoQuiero saysOrdago
        games: saysPageOne saysQuiero saysRealEnvido saysSnap saysSnip saysSnorem saysTongits saysYaniv schieben
        games: scienceStatus scoreHalved scoresEnvido scoresFlor scoresFor scoresFor2 scoresHonours scoresPit scoresRoem
        games: scoresSur scoresTokens scoresTotal sechserdreier secondHalf secretFour secretTrumpStatus seenNote
        games: seesTiplu seizesLead sequences setsName setsNote setsRows sevenOfCoins sevenOfTrumps shakes shedStatus
        games: shelem shelemMade shengStatus shieldedNote shootsMoon showHandful showPure showSeven showSeven2 showThree
        games: showsAll showsBura showsCard showsHand showsHandful showsMeld showsPerfect showsRoyal showsTalon
        games: showsToTransfer showsTotal showsTunnela sideScores sideShowLost sideShowStatus sidesScore signalCard
        games: signalSeen silentUlti simple singMarriage singsMarriage sinks sirGarnet sitOut sitsOut skip skipHandCard
        games: skipped skipsHandCard skipsNext slam slapDown slapPile slapStatus smallNote snapCard snapTheirs snaps
        games: snatchCapture snatches soloFive solodreier solorufer spitCalled spiteStatus splitPair splitsPair
        games: spreadStatus spring springLocked stackNote stackStatus stacks stakeNote stakePotStatus stakeStatus stakes
        games: stalemate stand standPat stands standsPat startBottoms startFrom startOver startPlay startTops startsFrom
        games: stayAndDraw stayAndKeep stayFor stayIn stayOut stayStatus stays staysDraws staysIn stealBundle stealTop
        games: stealsBundle stealsJunk stealsTop stockNote stockOut stockShows stockStatus stoneStops stopCalled
        games: stopKemps stopRight stopWith stopWrong straight straightFlush straightOf stunsa suitBonusStatus suitGame
        games: suitOffered suitSolo suitStatus suitTotal sun sunStatus surcoinche surcoinches surrender surrenders svara
        games: svaraStatus swapAll swapAway swapBadHand swapFor swapHandsWith swapJoker swapWithNext swapWithPartner
        games: swapsAll swapsFor swapsHand swapsHands swapsSeven swapsWith swapsWithPartner sweepAll sweepPoints
        games: sweepWorth sweeps sweepsAll swims swoops tableRankStatus takeCard takeCards takeHandOf takeInsurance
        games: takeNextInstead takeOtherHand takePile takePot takeSkat takeTalon takeUp takesCard takesCards
        games: takesDiscard takesFoot takesGarnet takesHandOf takesInsurance takesKitty takesMusik takesPenalty
        games: takesPile takesPileWith takesPot takesRest takesStrike takesTalon talonLeads target tarotResult taxStatus
        games: taxesCard tensNote term_allTricks term_dominoes term_heartKingAndLast term_lastTrick term_misere
        games: term_noClubJack term_noDiamonds term_noHeartKing term_noHearts term_noLast term_noLastTwo term_noMen
        games: term_noQueens term_noTricks term_noTrumps term_spadeTrumps term_tenOfClubs term_totale term_trumps
        games: term_turnedTrump theirCard thirdBolt thirdCard thirdsNote threeAces threeColour threeHigh threeKind
        games: threeKindOf threePair threePrial threeQuartets threeRows threeRun threeRunningFlush threeStacks
        games: throwFails throwLoose throwTwin throwsDown throwsIn throwsOne throwsTwin thunee thuneeDouble thuneeFails
        games: thuneeMade thuneeStatus tiedPoints tiedTricks tipluStatus tipluWas toColumn toCorner toEmptyPile
        games: toEmptySide toFoundation toFoundationBy toSidePile toTheDeck toepenStatus tokensAndCards tonk
        games: tookOtherHand tossStatus touchNose tradeDone tradeRefused tradeStatus tradeWith tradesCards trailCard
        games: trails transferShowing transferWith transfersAttack tributeStatus trickDiscarded trickNo trickNoAndNote
        games: trickSpoiled tricksOfNote triple trischaken trucRaise trucStatus trucoCall2 trucoCall3 trucoCall4
        games: trucoSaid2 trucoSaid3 trucoSaid4 trull trumpIs trumpStatus trumpTurned trumpsAlone trumpsAre trust
        games: trustsPlay turnHour turnHub turnTopCard turnUp turnUpNth turnUpTwo turnedJack turnedStatus turnsCard
        games: turnsDown turnsUp turnsUpCard turnsUpSlot twentyHundred twentyHundredUlti twinStatus twoPair twoPairOf
        games: tycoonFalls uhu ultiBid undenufe underNine undercuts upcardStatus upsideDown uptown usePower usingPower
        games: valat vole voleWhy vueltaTrumps vulnerableNote waitingForPasses wantsMus war warUnsettled wasFake wedding
        games: wellington wenz whist whistStatus whists whiteJokers wildCardStatus wildIs wildRankStatus willTake
        games: winSelfDrawn winWith winsAtOnce winsAuction winsBattle winsBid winsChips winsGame winsHand winsHandFor
        games: winsKnock winsLeaster winsOrdago winsPokerPot winsPool winsPot winsPotOf winsPrize winsSeal winsTens
        games: winsWith winsWithPoints wishFor wishStatus wishedStatus wishesFor withOuvert withSchneider withSchwarz
        games: withWild withdrawOffer wonNote wonSweepsNote wrongSnap zetema zetemaStatus zwiccolo zwick
        actions: verbPassOn verbBury verbTurnUp verbOffer
        games: accuse allCoins bidsTooLow blindSwapStatus callsRank cardsJoin claimsRole commerceFlush commerceFour
        games: commercePair commercePoint commerceSequence commerceStatus commerceTricon crossesCount dealtFifteen
        games: doublesBox dwarfStatus figureCHOR figureMANTRI figureRAJA figureRANI figureSIPAHI figureVILLAGER
        games: findThiefStatus findsThief flipCalling goWithout goesWithout grandOpera grande inPlace keepsQuiet
        games: kingPays kittiRides kittiStatus knockBonus knocksFor missesThief nameAndPot nextCard nobodyBets
        games: noddyHand noddyHitter noddyKnave noddyLast noddyPlay noddyStatus offerWidow oteaStatus partnersWin
        games: penaltyNote piccola placeInCell placeStatus pochBetStatus pochStatus poolCENTRE poolPOCH poolSEQUENCE
        games: poolTEN porrazo pounceOn roleClaimStatus rondaPaid salami sanBenito sayNothing sayRole saysGo saysRole
        games: setAside setTied shipBecalmed shipSails showsRole slapsLast slapsWrong snapNow snapStatus starterIs
        games: stillChoosing swapUnseen sweepsBox tendido term_hundred term_lorum term_noJacks term_quads term_train
        games: threeSets tookEverything widowGrows widowIs winsSet
        games: geier leftWithOddCard setCancelled
        logs: goldenDealStarts goldenDealScored catchUpGainFormat catchUpReliefFormat dealLimitFormat mercyRuleFormat
        games: betOn betPlaced betSideNote dealerHand
        logs: lostDealFormat
        games: mostSpades decideStatus decidePot contractRuns contractSets
        games: pileBuild pileCorner pileCount pileDiscard pileHeld pileMiddle pileNeeds pileStock pileTrump
        games: pileTurnedUp rowBack rowFront rowMiddle
        games: coiffeurCounts hourNote hubNote knowsLaw wonSweepPointsNote madeAgainst failedAgainst
        logs: nobodyWonDealFormat
        games: laysOff
    """

    private val messages: List<Pair<String, String>> by lazy {
        LIST.trim().lines().flatMap { line ->
            val section = line.substringBefore(':').trim()
            line.substringAfter(':').trim().split(' ').map { section to it }
        }
    }

    private val codes: Map<Pair<String, String>, Int> by lazy { messages.withIndex().associate { (i, m) -> m to i } }
}
