package com.cardgames.app

import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.network.WireCodec
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.TableMessage
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class AppViewModelAndMultiplayerTest {

    @Test
    fun wireCodecRoundTripsPeerHelloAndSeatMove() {
        val hello = TableMessage.PeerHello(roomCode = "A7K9P2", peerId = "peer-bob", displayName = "Bob")
        assertEquals(hello, WireCodec.decode(WireCodec.encode(hello)))

        val move = TableMessage.SeatMove(
            matchId = "mcg-1234",
            sequenceNumber = 7,
            seatIndex = 1,
            encodedAction = "PLAY:1:12,15"
        )
        assertEquals(move, WireCodec.decode(WireCodec.encode(move)))
    }

    @Test
    fun localPersistenceRepositoryRoundTripsAllArtifactsInTempDirectory() {
        val tmpDir = Files.createTempDirectory("mcg_persist_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val profile = repo.loadOrCreateProfile().copy(displayName = "TableHost")
            repo.saveProfile(profile)
            assertEquals("TableHost", repo.loadOrCreateProfile().displayName)
            assertEquals(profile.publicKeyHex, repo.loadOrCreateProfile().publicKeyHex)

            repo.saveFavorites(setOf("spades", "hanafuda-koi-koi"))
            assertEquals(setOf("spades", "hanafuda-koi-koi"), repo.loadFavorites())

            val registry = DefaultFamilyRegistry.create()
            val spades = registry.getPreset("spades")!!
            val customRules = spades.defaultRuleset.withHouseRule("nilBonus", "100")
            repo.saveRulesets(listOf(customRules))
            assertEquals("100", repo.loadSavedRulesets().single().stringRule("nilBonus", ""))

            val seats = listOf(
                Seat(0, profile.publicKeyHex, "TableHost"),
                Seat(1, "ai-1", "AI 2", isAi = true),
                Seat(2, "ai-2", "AI 3", isAi = true),
                Seat(3, "ai-3", "AI 4", isAi = true)
            )
            val controller = TableMatchController("m-save-1", spades, customRules, PlayMode.SOLO_AI, seats)
            val bidder = controller.snapshot().activeSeatIndex
            assertTrue("Opening bid must be legal", controller.triggerAction(bidder, "BID:3"))
            val paused = controller.exportPausedSnapshot()
            assertTrue("History must hold the bid before the round trip", paused.dealActionHistory.isNotEmpty())
            repo.savePausedMatch(paused)
            val reloadedPaused = repo.loadPausedMatches().single()
            assertEquals("m-save-1", reloadedPaused.matchId)
            assertEquals(paused.dealSeed, reloadedPaused.dealSeed)
            assertEquals(paused.dealActionHistory, reloadedPaused.dealActionHistory)

            val replay = controller.exportReplayRecord()
            repo.appendDealReplay(replay)
            val loadedReplay = repo.loadDealHistory().single()
            assertEquals(replay.auditDeckCommitmentHash, loadedReplay.auditDeckCommitmentHash)
            assertFalse(loadedReplay.auditDeckCommitmentHash.isNullOrBlank())

            val prefs = UiPreferences(
                preferredSkin = RegionalSuitSkin.FOUR_COLOR_TOURNAMENT,
                soundEnabled = false,
                hapticsEnabled = false,
                themeMode = AppThemeMode.DARK,
                highContrast = true,
                reduceMotion = true
            )
            repo.saveUiPreferences(prefs)
            assertEquals(prefs, repo.loadUiPreferences())

            val net = NetworkSettings(
                signalingServerUrl = "wss://custom.example.org/ws",
                turnUrl = "turn:relay.example.org:3478",
                turnUsername = "u1",
                turnCredential = "p1"
            )
            repo.saveNetworkSettings(net)
            assertEquals(net, repo.loadNetworkSettings())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun multiplayerSessionCoordinatorSyncsTwoPeersOverInMemoryTransportHub() {
        val registry = DefaultFamilyRegistry.create()
        val preset = registry.getPreset("spades")!!
        val alice = Ed25519.createProfile("Alice")
        val bob = Ed25519.createProfile("Bob")

        val hub = InMemoryTransportHub()
        val aliceTransport = hub.createTransport(alice.publicKeyHex)
        val bobTransport = hub.createTransport(bob.publicKeyHex)

        var bobSyncedLobby: TableMessage.LobbySync? = null
        var bobReceivedMove: String? = null
        var aliceReceivedMove: String? = null

        val hostCoord = MultiplayerSessionCoordinator(
            profile = alice,
            transport = aliceTransport,
            onRemoteSeatMove = { _, _, encoded -> aliceReceivedMove = encoded }
        )
        val guestCoord = MultiplayerSessionCoordinator(
            profile = bob,
            transport = bobTransport,
            onLobbySynced = { bobSyncedLobby = it },
            onRemoteSeatMove = { _, _, encoded -> bobReceivedMove = encoded }
        )

        val code = hostCoord.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 2, explicitRoomCode = "K9P4M2")
        assertEquals("K9P4M2", code)
        assertTrue(hostCoord.roomState.value.inviteUri!!.contains("room=K9P4M2"))

        guestCoord.joinRoom(code, hostPeerId = alice.publicKeyHex, transportKind = TransportChannelKind.LOCAL_LAN)
        assertTrue(hostCoord.roomState.value.connectedPeers.containsKey(bob.publicKeyHex))
        assertEquals("Bob", hostCoord.roomState.value.connectedPeers[bob.publicKeyHex])

        val seats = listOf(
            Seat(0, alice.publicKeyHex, "Alice"),
            Seat(1, bob.publicKeyHex, "Bob")
        )
        hostCoord.broadcastLobbyStart("match-p2p-1", preset, preset.defaultRuleset, seats)
        val syncedLobby = requireNotNull(bobSyncedLobby)
        assertEquals("match-p2p-1", syncedLobby.matchId)
        assertEquals(2, syncedLobby.seats.size)
        assertEquals("match-p2p-1", guestCoord.tableSession?.matchId)

        // The Hub's moves reach Guests only inside Seat Views; a Guest's move goes to the Hub.
        hostCoord.broadcastMove("match-p2p-1", seatIndex = 0, encodedAction = "ACT:0:BID_4")
        assertEquals(null, bobReceivedMove)
        guestCoord.broadcastMove("match-p2p-1", seatIndex = 1, encodedAction = "ACT:1:BID_4")
        assertEquals("ACT:1:BID_4", aliceReceivedMove)
        assertEquals(null, bobReceivedMove)
    }

    @Test
    fun appViewModelHandlesDeepLinkInviteAndPauseResumeLifecycle() {
        val tmpDir = Files.createTempDirectory("mcg_vm_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val vm = AppViewModel(repository = repo)

            // Deep-link invite opens Lobby with target preset and active room
            val invite = InviteLinkCodec.encode(InviteLinkPayload(roomCode = "Q4W8E2", presetId = "cribbage"))
            assertTrue(vm.handleIncomingInviteUri(invite))
            val lobbyScreen = vm.uiState.value.screen as? AppScreen.Lobby
            assertNotNull(lobbyScreen)
            assertEquals("cribbage", lobbyScreen!!.preset.id)
            assertEquals("Q4W8E2", vm.uiState.value.roomState.roomCode)
            assertTrue(vm.uiState.value.roomState.isActive)

            // Favorites and profile persist through ViewModel
            vm.toggleFavorite("cribbage")
            assertTrue("cribbage" in vm.uiState.value.favorites)
            vm.updateProfileName("CardShark")
            assertEquals("CardShark", vm.uiState.value.profile.displayName)

            // Start a structured match, pause, and resume deterministically
            val preset = vm.registry.getPreset("sevens")!!
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "CardShark"),
                Seat(1, "ai-1", "AI 2", isAi = true),
                Seat(2, "ai-2", "AI 3", isAi = true),
                Seat(3, "ai-3", "AI 4", isAi = true)
            )
            vm.startMatch(preset, preset.defaultRuleset.copy(matchMode = MatchMode.STRUCTURED), PlayMode.SOLO_AI, seats)
            val active = vm.uiState.value.screen as AppScreen.ActiveTable
            val originalMatchId = active.controller.matchId
            vm.pauseAndExitTable()
            assertEquals(AppScreen.Home, vm.uiState.value.screen)
            assertEquals(1, vm.uiState.value.pausedMatches.size)
            assertEquals(originalMatchId, vm.uiState.value.pausedMatches.single().matchId)

            vm.resumePausedMatch(vm.uiState.value.pausedMatches.single())
            val resumed = vm.uiState.value.screen as AppScreen.ActiveTable
            assertEquals(originalMatchId, resumed.controller.matchId)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun splitTableSeatActionsSoundToggleAndIceServersUrlWorkCleanly() {
        val tmpDir = Files.createTempDirectory("mcg_split_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val vm = AppViewModel(repository = repo)

            // Sound toggle persists through UiPreferences
            assertTrue(vm.uiState.value.uiPrefs.soundEnabled)
            vm.updateUiPreferences(vm.uiState.value.uiPrefs.copy(soundEnabled = false))
            assertFalse(repo.loadUiPreferences().soundEnabled)

            // ICE servers URL derivation from signaling WebSocket URL
            val defaultSettings = NetworkSettings()
            assertEquals(
                "https://multiplayer-card-games-signaling.fly.dev/ice-servers",
                defaultSettings.iceServersEndpointUrl()
            )
            assertEquals(
                "http://192.168.1.10:8080/ice-servers",
                NetworkSettings(signalingServerUrl = "ws://192.168.1.10:8080/ws").iceServersEndpointUrl()
            )

            // Same-Device Split-Table independent 2-player actions on Egyptian Ratscrew
            val ers = vm.registry.getPreset("egyptian-ratscrew")!!
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "Bottom Player"),
                Seat(1, "local-human-1", "Top Player")
            )
            vm.startMatch(ers, ers.defaultRuleset, PlayMode.SPLIT_TABLE, seats)
            val tickBefore = vm.uiState.value.tableTick
            assertTrue(vm.triggerSeatAction(0, "FLIP"))
            val tickAfterFirst = vm.uiState.value.tableTick
            assertTrue(tickAfterFirst > tickBefore)
            assertTrue(vm.triggerSeatAction(1, "FLIP"))
            assertTrue(vm.uiState.value.tableTick > tickAfterFirst)
            val active = vm.uiState.value.screen as AppScreen.ActiveTable
            val snap = active.controller.snapshot()
            // Normally 2 cards sit on the center pile; if Seat 0 flipped a Jack (1-chance challenge)
            // and Seat 1 flipped a non-face card, Seat 0 immediately sweeps the pile.
            assertTrue(snap.tableCards.size >= 2 || (snap.tableCards.isEmpty() && snap.recentLog.isNotEmpty()))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun systemLanguageDetectionAndInAppSwitcherPersistCleanly() {
        val tmpDir = Files.createTempDirectory("mcg_lang_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val vm = AppViewModel(repository = repo)

            // Default preference is "system" and follows device locale automatically
            assertEquals("system", vm.uiState.value.uiPrefs.languageTag)
            vm.updateSystemLocale("es-MX")
            assertEquals("es", vm.uiState.value.detectedSystemLocale.code)
            assertEquals("es", vm.uiState.value.effectiveLocale.code)
            assertFalse(vm.uiState.value.effectiveLocale.isRtl)

            // Arabic device locale automatically switches to RTL
            vm.updateSystemLocale("ar-SA")
            assertEquals("ar", vm.uiState.value.effectiveLocale.code)
            assertTrue(vm.uiState.value.effectiveLocale.isRtl)

            // Manual language override persists across repository reload
            vm.setLanguageTag("ja")
            assertEquals("ja", vm.uiState.value.effectiveLocale.code)
            assertFalse(vm.uiState.value.effectiveLocale.isRtl)
            assertEquals("ja", repo.loadUiPreferences().languageTag)

            // Returning to System Default follows device locale again
            vm.setLanguageTag("system")
            assertEquals("ar", vm.uiState.value.effectiveLocale.code)

            // Verify Ukrainian, Cantonese (zh-HK & yue), Tagalog/Filipino (fil-PH & tl), and Hindi auto-detection
            vm.updateSystemLocale("uk-UA")
            assertEquals("uk", vm.uiState.value.effectiveLocale.code)
            vm.updateSystemLocale("zh-HK")
            assertEquals("yue", vm.uiState.value.effectiveLocale.code)
            assertEquals("啤牌遊戲", com.cardgames.app.ui.AppStringsCatalog.forLocale("zh-HK").appTitle)
            vm.updateSystemLocale("fil-PH")
            assertEquals("tl", vm.uiState.value.effectiveLocale.code)
            assertEquals("Mga Larong Baraha", com.cardgames.app.ui.AppStringsCatalog.forLocale("fil-PH").appTitle)
            vm.updateSystemLocale("hi-IN")
            assertEquals("hi", vm.uiState.value.effectiveLocale.code)

            // Verify all 14 AppStringsCatalog locales return non-blank localized titles, glossary & history labels
            assertEquals(14, com.cardgames.core.catalog.CatalogLocalizationRegistry.supportedLocales.size)
            for (loc in com.cardgames.core.catalog.CatalogLocalizationRegistry.supportedLocales) {
                val strings = com.cardgames.app.ui.AppStringsCatalog.forLocale(loc.code)
                assertTrue("Blank appTitle for ${loc.code}", strings.appTitle.isNotBlank())
                assertTrue("Blank language label for ${loc.code}", strings.language.isNotBlank())
                assertTrue("Blank glossary label for ${loc.code}", strings.glossary.isNotBlank())
                assertTrue("Blank cardGameGlossary label for ${loc.code}", strings.cardGameGlossary.isNotBlank())
                assertTrue("Blank historyAndFacts label for ${loc.code}", strings.historyAndFacts.isNotBlank())
                assertTrue("Blank sources label for ${loc.code}", strings.sources.isNotBlank())
                assertTrue("Blank catTrickTaking label for ${loc.code}", strings.catTrickTaking.isNotBlank())
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun goFishSelectsOneWholeRankAndAsksForIt() {
        val tmpDir = Files.createTempDirectory("mcg_go_fish_select_test").toFile()
        try {
            val vm = AppViewModel(repository = LocalPersistenceRepository(tmpDir))
            val goFish = vm.registry.getPreset("go-fish")!!
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "You", isAi = false),
                Seat(1, "ai-1", "Bot 1", isAi = true),
                Seat(2, "ai-2", "Bot 2", isAi = true)
            )
            vm.startMatch(goFish, goFish.defaultRuleset, PlayMode.SOLO_AI, seats)
            val controller = (vm.uiState.value.screen as AppScreen.ActiveTable).controller
            val hand = controller.snapshot(0).handCards
            val byRank = hand.groupBy({ it.rank }, { it.id }).mapValues { it.value.toSet() }
            for (card in hand) {
                vm.toggleCardSelection(card)
                val expected = byRank.getValue(card.rank)
                if (vm.uiState.value.selectedCardIds.isEmpty()) vm.toggleCardSelection(card)
                assertEquals("only the tapped rank is selected", expected, vm.uiState.value.selectedCardIds)
            }
            assertTrue(vm.playSelectedCards())
            assertTrue(controller.snapshot(0).actionButtons.any { it.id.endsWith(":${hand.last().rank}") })
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun appViewModelSurfacesValidationMessageAndPauseEvictionWarning() {
        val tmpDir = Files.createTempDirectory("mcg_val_evict_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val vm = AppViewModel(repository = repo)

            // 1. Selecting cards during 5-Card Draw betting surfaces validation message instead of silent no-op (#21)
            val drawPoker = vm.registry.getPreset("five-card-draw")!!
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "You", isAi = false, playChips = 1000L),
                Seat(1, "ai-1", "Bot 1", isAi = true, playChips = 1000L)
            )
            vm.startMatch(drawPoker, drawPoker.defaultRuleset, PlayMode.SOLO_AI, seats)
            val active = vm.uiState.value.screen as AppScreen.ActiveTable
            active.controller.stepAllPendingAiTurns()
            val card = active.controller.snapshot(0).handCards.first()
            vm.toggleCardSelection(card)
            assertNotNull("Expected validation hint when tapping card during betting", vm.uiState.value.tableValidationMessage)
            assertTrue(vm.uiState.value.selectedCardIds.isEmpty())
            vm.clearTableValidationMessage()
            assertNull(vm.uiState.value.tableValidationMessage)

            // 2. Saving beyond MAX_PAUSED_MATCHES triggers explicit eviction warning instead of silent overwrite
            val sevens = vm.registry.getPreset("sevens")!!
            val sevensSeats = (0..3).map { idx ->
                Seat(idx, if (idx == 0) vm.uiState.value.profile.publicKeyHex else "ai-$idx", "P$idx", isAi = idx != 0)
            }
            repeat(AppViewModel.MAX_PAUSED_MATCHES) { i ->
                val c = TableMatchController("saved-$i", sevens, sevens.defaultRuleset.copy(matchMode = MatchMode.STRUCTURED), PlayMode.SOLO_AI, sevensSeats)
                repo.savePausedMatch(c.exportPausedSnapshot(nowMs = 1000L + i))
            }
            vm.startMatch(sevens, sevens.defaultRuleset.copy(matchMode = MatchMode.STRUCTURED), PlayMode.SOLO_AI, sevensSeats)
            vm.pauseAndExitTable()
            assertNotNull("Expected eviction warning when at max paused slots", vm.uiState.value.pendingPauseEviction)
            // Replacing oldest saves the new match and exits cleanly
            vm.confirmPauseWithEviction("saved-0")
            assertNull(vm.uiState.value.pendingPauseEviction)
            assertEquals(AppScreen.Home, vm.uiState.value.screen)
            assertEquals(AppViewModel.MAX_PAUSED_MATCHES, vm.uiState.value.pausedMatches.size)
            assertFalse(vm.uiState.value.pausedMatches.any { it.matchId == "saved-0" })
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun soloOneHumanPausedGamesResumeAcrossBothMatchModesAndAutoSave() {
        val tmpDir = Files.createTempDirectory("mcg_solo_resume_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val vm = AppViewModel(repository = repo)
            val hearts = requireNotNull(vm.registry.getPreset("hearts"))
            val soloSeats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "You", isAi = false),
                Seat(1, "ai-1", "AI 2", isAi = true),
                Seat(2, "ai-2", "AI 3", isAi = true),
                Seat(3, "ai-3", "AI 4", isAi = true)
            )

            // 1. DROP_IN mode with 1 human player MUST save when paused & resume cleanly!
            val dropInRules = hearts.defaultRuleset.copy(matchMode = MatchMode.DROP_IN)
            vm.startMatch(hearts, dropInRules, PlayMode.SOLO_AI, soloSeats)
            val dropInMatchId = (vm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId
            vm.pauseAndExitTable()
            assertEquals(AppScreen.Home, vm.uiState.value.screen)
            val savedDropIn = vm.uiState.value.pausedMatches.firstOrNull { it.matchId == dropInMatchId }
            assertNotNull("DROP_IN 1-human Solo game must be saved when paused", savedDropIn)
            assertEquals(1, requireNotNull(savedDropIn).seats.count { !it.isAi })

            // Resume it cleanly!
            vm.resumePausedMatch(savedDropIn)
            val resumed = vm.uiState.value.screen as AppScreen.ActiveTable
            assertEquals(dropInMatchId, resumed.controller.matchId)
            assertEquals(PlayMode.SOLO_AI, resumed.controller.playMode)
            assertEquals(1, resumed.controller.seats.count { !it.isAi })

            // 2. autoSaveActiveMatchIfNeeded (Activity onStop) persists active Solo match even without exiting
            val stud5 = requireNotNull(vm.registry.getPreset("five-card-stud"))
            vm.startMatch(stud5, stud5.defaultRuleset.copy(startingPlayChips = 500L), PlayMode.SOLO_AI, soloSeats)
            val studMatchId = (vm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId
            vm.autoSaveActiveMatchIfNeeded()
            assertTrue(
                "autoSaveActiveMatchIfNeeded must persist active Solo match",
                vm.uiState.value.pausedMatches.any { it.matchId == studMatchId }
            )
            // Fresh AppViewModel reading from disk still sees both paused Solo matches!
            val vmRestarted = AppViewModel(repository = repo)
            assertTrue(vmRestarted.uiState.value.pausedMatches.any { it.matchId == dropInMatchId })
            assertTrue(vmRestarted.uiState.value.pausedMatches.any { it.matchId == studMatchId })
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun persistedSkinSortAiPaceSoloUndoAndReplayCardParserWork() {
        val tmpDir = Files.createTempDirectory("mcg_prefs_undo_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val vm = AppViewModel(repository = repo)

            // 1. Persist card skin, sortByRank, and AI pace across restarts (#45, #48)
            vm.setPreferredSkin(RegionalSuitSkin.SWISS_SUITS)
            vm.setSortHandByRank(true)
            vm.setAiPaceMs(750L)

            val reloaded = AppViewModel(repository = repo)
            assertEquals(RegionalSuitSkin.SWISS_SUITS, reloaded.uiState.value.uiPrefs.preferredSkin)
            assertTrue(reloaded.uiState.value.uiPrefs.sortHandByRank)
            assertEquals(750L, reloaded.uiState.value.uiPrefs.aiPaceMs)

            // 2. Solo Undo via AppViewModel rewinds human move cleanly (#48)
            val holdem = requireNotNull(reloaded.registry.getPreset("texas-holdem"))
            val seats = listOf(
                Seat(0, "h-0", "You", isAi = false, playChips = 1000L),
                Seat(1, "a-1", "AI 2", isAi = true, playChips = 1000L),
                Seat(2, "a-2", "AI 3", isAi = true, playChips = 1000L)
            )
            reloaded.startMatch(holdem, holdem.defaultRuleset, PlayMode.SOLO_AI, seats)
            assertTrue(reloaded.triggerTableAction("RAISE_TO:60"))
            assertTrue(reloaded.undoLastMove())
            val active = reloaded.uiState.value.screen as AppScreen.ActiveTable
            assertEquals(0, active.controller.snapshot().activeSeatIndex)

            // 3. Visual replay card parser extracts cards cleanly from event strings (#51)
            val parsed = com.cardgames.app.ui.ReplayCardCodeParser.extractCardsFromEvent("Player 1 played SA, H10, JK1")
            assertEquals(3, parsed.size)
            assertEquals("SPADES", parsed[0].suit)
            assertEquals(14, parsed[0].rank)
            assertEquals("HEARTS", parsed[1].suit)
            assertEquals(10, parsed[1].rank)
            assertEquals("JOKER", parsed[2].suit)
            val trickPlay = com.cardgames.app.ui.ReplayCardCodeParser.extractCardsFromEvent("Alice played A of Spades")
            assertEquals(listOf("SA"), trickPlay.map { it.code })
            assertTrue(com.cardgames.app.ui.ReplayCardCodeParser.extractCardsFromEvent("Bea played S2", deckSystemId = "latin-40").isEmpty())
            assertEquals(null, com.cardgames.app.ui.ReplayCardCodeParser.parseAll(listOf("S2", "B2"), "french-52"))
            assertEquals(null, com.cardgames.app.ui.ReplayCardCodeParser.parseAll(listOf("S2"), "latin-40"))
            assertEquals(2, com.cardgames.app.ui.ReplayCardCodeParser.parseAll(listOf("S2", "HA"), "french-52")?.size)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}

