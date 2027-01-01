package com.cardgames.app

import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.app.ui.CardVisualMapper
import com.cardgames.app.ui.SuitVectorIcons
import com.cardgames.app.ui.TableAudioCue
import com.cardgames.app.ui.TableAudioSynthesizer
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.TableMessage
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NewFeaturesAndUiAccessibilityTest {

    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun allThirtyThreeCustomSuitVectorIconsAndSvgAssetsResolveCleanly() {
        assertEquals(33, SuitVectorIcons.allIconKeys.size)
        for (key in SuitVectorIcons.allIconKeys) {
            val vec = SuitVectorIcons.vectorForKey(key)
            assertNotNull("Null ImageVector for key $key", vec)
            assertEquals(24f, vec.viewportWidth)
            assertEquals(24f, vec.viewportHeight)
        }

        // Verify all 17 custom suit options resolve across all skins
        for (suitOpt in AdventurousHouseRules.ALL_SUIT_OPTIONS) {
            for (skin in RegionalSuitSkin.entries) {
                val key = SuitVectorIcons.iconKeyForSuit(suitOpt.id, skin)
                assertTrue("Unregistered iconKey $key for ${suitOpt.id}/$skin", key in SuitVectorIcons.allIconKeys)
            }
        }

        // Verify every deck system's cards map to a valid custom SVG vector icon
        for (deckSystem in DeckSystems.all()) {
            val sampleCard = DeckScaler.buildScaledDeck(deckSystem.id, seatCount = 2, cardsPerSeat = 1).cards.first()
            for (skin in RegionalSuitSkin.entries) {
                val spec = CardVisualMapper.resolve(sampleCard, skin)
                assertTrue(
                    "Deck ${deckSystem.id} card ${sampleCard.code} mapped to unknown iconKey ${spec.suitIconKey}",
                    spec.suitIconKey in SuitVectorIcons.allIconKeys
                )
            }
        }

        // Verify standalone MIT-licensed SVG files exist in docs/assets/suits/
        val repoRoot = listOf(File("."), File("..")).firstOrNull { File(it, "docs/assets/suits").isDirectory }
        if (repoRoot != null) {
            val suitsDir = File(repoRoot, "docs/assets/suits")
            for (key in SuitVectorIcons.allIconKeys) {
                val svgFile = File(suitsDir, "$key.svg")
                assertTrue("Missing SVG asset ${svgFile.path}", svgFile.exists())
                val text = svgFile.readText()
                assertTrue("Invalid SVG markup in ${svgFile.name}", text.contains("<svg") && text.contains("viewBox=\"0 0 24 24\""))
            }
        }
    }

    @Test
    fun proceduralAudioSynthesizerProducesValidNonSilentPcmForAllCues() {
        for (cue in TableAudioCue.entries) {
            val pcm = TableAudioSynthesizer.pcmFor(cue)
            assertTrue("PCM buffer for $cue should be non-empty", pcm.size > 400)
            val maxAmp = pcm.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("PCM buffer for $cue should not be silent", maxAmp > 500)
            assertTrue("PCM buffer for $cue should stay within 16-bit bounds", maxAmp <= 32767)
        }
    }

    @Test
    fun aTakeoverTimerThatFiresDuringASeatReassignmentSeesTheNewOwner() {
        val hub = InMemoryTransportHub()
        val hostProfile = PlayerProfile("HostAlice", 0xFF1B4332L, "host-key", "host-priv")
        val guestProfile = PlayerProfile("GuestBob", 0xFF1E3A8AL, "guest-key", "guest-priv")
        val hostCoord = MultiplayerSessionCoordinator(hostProfile, hub.createTransport("host-key"))
        val guestCoord = MultiplayerSessionCoordinator(guestProfile, hub.createTransport("guest-key"))
        var timer: (() -> Unit)? = null
        hostCoord.scheduleAfter = { _, task -> timer = task; {} }
        var takeovers = 0
        hostCoord.onBotTakeoverReceived = { if (it.botHolding) takeovers++ }

        val spades = registry.getPreset("spades")!!
        val roomCode = hostCoord.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4, transportKind = TransportChannelKind.INTERNET_WEBRTC)
        guestCoord.joinRoom(roomCode, hostPeerId = "host-key", asSpectator = false)
        val seats = listOf(
            Seat(0, "host-key", "HostAlice"), Seat(1, "ai-1", "Bot1", isAi = true),
            Seat(2, "guest-key", "GuestBob"), Seat(3, "ai-3", "Bot3", isAi = true)
        )
        hostCoord.broadcastLobbyStart("match-1", spades, spades.defaultRuleset, seats)
        hub.simulateDisconnect("guest-key")
        val fire = requireNotNull(timer) { "Bob's drop starts the reconnect grace" }

        // The Hub moves Seat 2 to another connection while Bob's grace runs out on another thread.
        val reassigning = java.util.concurrent.CountDownLatch(1)
        val timerThread = Thread {
            reassigning.await()
            fire()
        }
        timerThread.start()
        hostCoord.withTakeoverLock {
            reassigning.countDown()
            Thread.sleep(150) // the timer is now waiting for the lock, not deciding
            hostCoord.updateActiveMatchContext("match-1", seats.map { if (it.seatIndex == 2) it.copy(peerId = "seat-2-waiting") else it })
        }
        timerThread.join(5_000)
        assertEquals("the timer must see the Seat's new owner", 0, takeovers)
        assertFalse(2 in hostCoord.roomState.value.botHeldSeats)
    }

    @Test
    fun anEarlierDropsTimerCannotEndALaterDropsGrace() {
        val hub = InMemoryTransportHub()
        val hostProfile = PlayerProfile("HostAlice", 0xFF1B4332L, "host-key", "host-priv")
        val guestProfile = PlayerProfile("GuestBob", 0xFF1E3A8AL, "guest-key", "guest-priv")
        val hostCoord = MultiplayerSessionCoordinator(hostProfile, hub.createTransport("host-key"))
        val guestCoord = MultiplayerSessionCoordinator(guestProfile, hub.createTransport("guest-key"))
        val timers = mutableListOf<() -> Unit>()
        // Each timer's cancel handle does nothing, as when the task already started and waits for the lock.
        hostCoord.scheduleAfter = { _, task -> timers += task; {} }
        var takeovers = 0
        hostCoord.onBotTakeoverReceived = { if (it.botHolding) takeovers++ }

        val spades = registry.getPreset("spades")!!
        val roomCode = hostCoord.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4, transportKind = TransportChannelKind.INTERNET_WEBRTC)
        guestCoord.joinRoom(roomCode, hostPeerId = "host-key", asSpectator = false)
        val seats = listOf(
            Seat(0, "host-key", "HostAlice"), Seat(1, "ai-1", "Bot1", isAi = true),
            Seat(2, "guest-key", "GuestBob"), Seat(3, "ai-3", "Bot3", isAi = true)
        )
        hostCoord.broadcastLobbyStart("match-1", spades, spades.defaultRuleset, seats)
        hub.simulateDisconnect("guest-key")
        hub.simulateReconnect("guest-key")
        guestCoord.requestResync("match-1")
        hub.simulateDisconnect("guest-key")
        assertTrue("each drop starts its own grace", timers.size >= 2)
        timers.first()()
        assertEquals("the first drop's timer is stale", 0, takeovers)
        timers.last()()
        assertEquals("the latest drop's grace runs out", 1, takeovers)
    }

    @Test
    fun aPlayerWhoComesBackAsASpectatorStillLeavesTheirSeatToTheAi() {
        val hub = InMemoryTransportHub()
        val hostProfile = PlayerProfile("HostAlice", 0xFF1B4332L, "host-key", "host-priv")
        val guestProfile = PlayerProfile("GuestBob", 0xFF1E3A8AL, "guest-key", "guest-priv")
        val hostCoord = MultiplayerSessionCoordinator(hostProfile, hub.createTransport("host-key"))
        val guestCoord = MultiplayerSessionCoordinator(guestProfile, hub.createTransport("guest-key"))
        val timers = mutableListOf<() -> Unit>()
        var cancelled = 0
        hostCoord.scheduleAfter = { _, task -> timers += task; { cancelled++ } }
        var takeovers = 0
        hostCoord.onBotTakeoverReceived = { if (it.botHolding) takeovers++ }

        val spades = registry.getPreset("spades")!!
        val roomCode = hostCoord.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4, transportKind = TransportChannelKind.INTERNET_WEBRTC)
        guestCoord.joinRoom(roomCode, hostPeerId = "host-key", asSpectator = false)
        val seats = listOf(
            Seat(0, "host-key", "HostAlice"), Seat(1, "ai-1", "Bot1", isAi = true),
            Seat(2, "guest-key", "GuestBob"), Seat(3, "ai-3", "Bot3", isAi = true)
        )
        hostCoord.broadcastLobbyStart("match-1", spades, spades.defaultRuleset, seats)
        hub.simulateDisconnect("guest-key")
        // Bob comes back on a fresh connection only to watch: that doesn't end his drop's grace.
        val watcher = MultiplayerSessionCoordinator(guestProfile, hub.createTransport("guest-key"))
        hub.simulateReconnect("guest-key")
        watcher.joinRoom(roomCode, hostPeerId = "host-key", asSpectator = true)
        assertTrue("he is watching", hostCoord.roomState.value.spectators.any { it.peerId == "guest-key" })
        assertEquals("a Spectator greeting cancels nothing", 0, cancelled)
        watcher.requestResync("match-1")
        assertEquals("nor does a Spectator's resync", 0, cancelled)
        assertTrue("his drop still stands", "guest-key" in hostCoord.roomState.value.disconnectedPeerIds)
        timers.last()()
        assertEquals("the AI takes the Seat he left", 1, takeovers)
    }

    @Test
    fun endToEndP2pSpectatorReadyChecksDropInVotingResyncAndSwitchGame() {
        val hub = InMemoryTransportHub()
        val hostProfile = com.cardgames.core.crypto.Ed25519.createProfile("HostAlice")
        val hostKey = hostProfile.publicKeyHex
        val guestProfile = com.cardgames.core.crypto.Ed25519.createProfile("GuestBob")
        val guestKey = guestProfile.publicKeyHex
        val specProfile = com.cardgames.core.crypto.Ed25519.createProfile("SpecEve")
        val specKey = specProfile.publicKeyHex

        val hostCoord = MultiplayerSessionCoordinator(hostProfile, hub.createTransport(hostKey))
        val guestCoord = MultiplayerSessionCoordinator(guestProfile, hub.createTransport(guestKey))
        val specCoord = MultiplayerSessionCoordinator(specProfile, hub.createTransport(specKey))

        val spades = registry.getPreset("spades")!!
        val dropInRules = spades.defaultRuleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false)

        // 1. Host opens room & guest + spectator join (#55, #60)
        val roomCode = hostCoord.hostRoom(spades, dropInRules, expectedSeatCount = 4, transportKind = TransportChannelKind.INTERNET_WEBRTC)
        guestCoord.joinRoom(roomCode, hostPeerId = hostKey, asSpectator = false)
        specCoord.joinRoom(roomCode, hostPeerId = hostKey, asSpectator = true)

        assertEquals(2, hostCoord.roomState.value.connectedPeers.size)
        assertEquals(1, hostCoord.roomState.value.spectators.size)
        assertEquals("spades", guestCoord.roomState.value.previewPresetId)

        // 2. Interactive pre-game Ready Check & Seat Claim (#60)
        guestCoord.setLocalReady(ready = true, claimedSeatIndex = 2)
        assertTrue(guestKey in hostCoord.roomState.value.readyPeers)
        assertEquals(guestKey, hostCoord.roomState.value.claimedSeats[2])

        // 3. Start match & verify Spectator sees spectators list without taking a seat (#55)
        var guestSynced: TableMessage.LobbySync? = null
        var specSynced: TableMessage.LobbySync? = null
        guestCoord.onLobbySynced = { guestSynced = it }
        specCoord.onLobbySynced = { specSynced = it }
        val seats = listOf(
            Seat(0, hostKey, "HostAlice", isAi = false),
            Seat(1, "ai-1", "Bot1", isAi = true),
            Seat(2, guestKey, "GuestBob", isAi = false),
            Seat(3, "ai-3", "Bot3", isAi = true)
        )
        hostCoord.broadcastLobbyStart("match-1", spades, dropInRules, seats)
        assertNotNull(guestSynced)
        assertNotNull(specSynced)
        assertTrue(specCoord.roomState.value.isSpectator)
        assertEquals(1, guestSynced!!.spectators.size)

        // 4. Drop-In Between-Deal House Rule Proposal & Majority Vote (#55)
        var approvedRule: Pair<String, String>? = null
        hostCoord.onRuleProposalApproved = { _, k, v -> approvedRule = k to v }
        val propId = hostCoord.proposeHouseRule("targetScore", "300")
        guestCoord.voteHouseRule(propId, approve = true)
        assertEquals("targetScore" to "300", approvedRule)

        // 5. Mid-game Disconnect, Temporary Bot Hold & ResyncState Recovery (#59)
        val controller = TableMatchController("match-1", spades, dropInRules, PlayMode.WEBRTC_P2P, seats)
        hostCoord.markPeerDisconnected(guestKey, seatIndex = 2, matchId = "match-1")
        assertTrue(guestKey in hostCoord.roomState.value.disconnectedPeerIds)
        assertTrue(2 in guestCoord.roomState.value.botHeldSeats)

        var receivedResync: TableMessage.ResyncState? = null
        hostCoord.onResyncRequested = { fromPeer, _ ->
            hostCoord.sendResyncState(fromPeer, controller.exportResyncState(hostCoord.roomState.value.spectators))
        }
        guestCoord.onResyncStateReceived = { receivedResync = it }
        guestCoord.requestResync("match-1")
        assertNotNull("Reconnecting peer must receive ResyncState from host", receivedResync)
        assertEquals("match-1", receivedResync!!.matchId)

        // 6. Post-Match Switch Game (Keep Room) broadcasts preview to guest (#58)
        val hearts = registry.getPreset("hearts")!!
        var guestPreview: TableMessage.LobbyRulesPreview? = null
        guestCoord.onRulesPreviewReceived = { guestPreview = it }
        hostCoord.broadcastRulesPreview(hearts.id, hearts.defaultRuleset, seatCount = 4)
        assertEquals("hearts", guestPreview?.presetId)
        assertTrue(guestCoord.roomState.value.isActive)
    }

    @Test
    fun allFourteenLocalesPassRtlBidiAccessibilityAndCompactLayoutBudgets() {
        // Issue #64: Verify all 14 locales (including Arabic RTL) have non-blank strings, safe BiDi isolation,
        // compact bottom-nav label length budgets (preventing truncation on 360dp phones), and domain enum coverage.
        assertEquals(14, CatalogLocalizationRegistry.supportedLocales.size)

        for (opt in CatalogLocalizationRegistry.supportedLocales) {
            val strings = AppStringsCatalog.forLocale(opt.code)
            // Bottom nav items must stay compact on 360dp phones (<= 22 chars)
            val navLabels = listOf(strings.navPlay, strings.navBrowse, strings.navLobbies, strings.navProfile)
            for (lbl in navLabels) {
                assertTrue("Blank nav label in ${opt.code}", lbl.isNotBlank())
                assertTrue("Nav label '$lbl' in ${opt.code} too long for 360dp bar", lbl.length <= 22)
            }

            // Arabic must be RTL with Unicode LTR isolate protection for card tokens
            if (opt.code == "ar") {
                assertTrue("Arabic must be marked RTL", opt.isRtl)
                val isolated = GameplayLocalization.bidiIsolateLtr("Q♠", "ar")
                assertTrue(isolated.startsWith("\u2066") && isolated.endsWith("\u2069"))
            } else {
                assertFalse("Non-Arabic locale ${opt.code} should be LTR", opt.isRtl)
            }

            // Every Felt Theme & Card Back Pattern & FairPlayMode must have a non-blank translation
            for (felt in TableFeltTheme.entries) {
                assertTrue(GameplayLocalization.feltThemeName(felt.name, opt.code).isNotBlank())
            }
            for (back in CardBackPattern.entries) {
                assertTrue(GameplayLocalization.cardBackName(back.name, opt.code).isNotBlank())
            }
            for (fp in FairPlayMode.entries) {
                assertTrue(GameplayLocalization.fairPlayTitle(fp.name, opt.code).isNotBlank())
                assertTrue(GameplayLocalization.fairPlayExplanation(fp.name, opt.code).isNotBlank())
            }
        }
    }

    @Test
    fun reconnectResyncNoMidMatchHostMigrationAndLanE2eCryptoWorkEndToEnd() {
        val hub = InMemoryTransportHub()
        val hostProfile = PlayerProfile("HostAlice", 0xFF1B4332L, "host-key", "host-priv")
        val guestAProfile = PlayerProfile("GuestBob", 0xFF1E3A8AL, "guest-a", "ga-priv")
        val guestBProfile = PlayerProfile("GuestCara", 0xFF7C2D12L, "guest-b", "gb-priv")

        val hostCoord = MultiplayerSessionCoordinator(hostProfile, hub.createTransport("host-key"))
        val guestACoord = MultiplayerSessionCoordinator(guestAProfile, hub.createTransport("guest-a"))
        val guestBCoord = MultiplayerSessionCoordinator(guestBProfile, hub.createTransport("guest-b"))

        val spades = registry.getPreset("spades")!!
        val rules = spades.defaultRuleset
        val code = hostCoord.hostRoom(spades, rules, expectedSeatCount = 4, transportKind = TransportChannelKind.LOCAL_LAN)
        guestACoord.joinRoom(code, hostPeerId = "host-key")
        guestBCoord.joinRoom(code, hostPeerId = "host-key")

        val seats = listOf(
            Seat(0, "host-key", "HostAlice", isAi = false),
            Seat(1, "guest-a", "GuestBob", isAi = false),
            Seat(2, "guest-b", "GuestCara", isAi = false),
            Seat(3, "ai-3", "Bot3", isAi = true)
        )
        hostCoord.broadcastLobbyStart("match-mig", spades, rules, seats)
        assertEquals("host-key", guestACoord.roomState.value.hostPeerId)
        assertEquals("host-key", guestBCoord.roomState.value.hostPeerId)

        // 1. GuestB drops and reconnects -> asks the Host to catch it up automatically.
        val controller = TableMatchController("match-mig", spades, rules, PlayMode.LAN_TCP_P2P, seats)
        hostCoord.onResyncRequested = { fromPeer, _ ->
            hostCoord.sendResyncState(fromPeer, controller.exportResyncState())
        }
        var autoResyncedState: TableMessage.ResyncState? = null
        guestBCoord.onResyncStateReceived = { autoResyncedState = it }

        hub.simulateDisconnect("guest-b")
        assertTrue("guest-b" in hostCoord.roomState.value.disconnectedPeerIds)
        hub.simulateReconnect("guest-b")

        assertNotNull("Auto-reconnected guest must be caught up by the Host", autoResyncedState)
        assertEquals("match-mig", autoResyncedState!!.matchId)

        // 2. The Host dropping mid-match elects nobody: only the Hub holds the deal, so Guests wait.
        var migratedAtB: Pair<String, Int>? = null
        guestBCoord.onHostMigrated = { newHost, term -> migratedAtB = newHost to term }
        hub.simulateDisconnect("host-key")
        assertFalse("No Guest takes over a Match it can't see", guestACoord.roomState.value.isHost)
        assertEquals("host-key", guestACoord.roomState.value.hostPeerId)
        assertNull(migratedAtB)
        assertTrue(guestBCoord.roomState.value.statusMessage.contains("host disconnected"))

        // 3. Verify LAN Transport ECDH P-256 + AES-256-GCM framing (opaque ciphertext + tamper rejection)
        val kpA = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
        val kpB = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
        val keyA = com.cardgames.app.network.PeerChannelCrypto.deriveSharedAesKey(
            kpA.private, com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(kpB), "host-key", "guest-a"
        )
        val keyB = com.cardgames.app.network.PeerChannelCrypto.deriveSharedAesKey(
            kpB.private, com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(kpA), "guest-a", "host-key"
        )
        assertArrayEquals(keyA.encoded, keyB.encoded)

        val msg = TableMessage.HostMigration("match-mig", "guest-a", term = 1)
        val plaintext = com.cardgames.app.network.WireCodec.encode(msg)
        val sealed = com.cardgames.app.network.LanFrameCrypto.seal(keyA, plaintext)
        assertFalse("Encrypted LAN frame must not equal plaintext", sealed.contentEquals(plaintext))
        val opened = com.cardgames.app.network.LanFrameCrypto.open(keyB, sealed)
        assertEquals(msg, com.cardgames.app.network.WireCodec.decode(opened))

        // Flip 1 byte and verify AES-GCM rejects tampered frame
        val tampered = sealed.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte() }
        assertThrows(Exception::class.java) {
            com.cardgames.app.network.LanFrameCrypto.open(keyB, tampered)
        }
    }

    @Test
    fun courtRegaliaHanafudaArtPersistentAiTierAndLocalesConfigXmlParity() {
        // 1. All 15 bespoke court regalia + 12 Hanafuda month art vectors compile cleanly
        assertEquals(15, SuitVectorIcons.allArtKeys.size)
        for (artKey in SuitVectorIcons.allArtKeys) {
            val vec = SuitVectorIcons.artVectorForKey(artKey)
            assertEquals(24f, vec.viewportWidth)
            assertEquals(24f, vec.viewportHeight)
        }
        val kingSpades = com.cardgames.core.deck.Card(1, "french_52", 0, "SPADES", 13, "K♠", "King of Spades")
        val queenHearts = com.cardgames.core.deck.Card(2, "french_52", 0, "HEARTS", 12, "Q♥", "Queen of Hearts")
        val jackClubs = com.cardgames.core.deck.Card(3, "french_52", 0, "CLUBS", 11, "J♣", "Jack of Clubs")
        assertEquals("court_king", CardVisualMapper.resolve(kingSpades, RegionalSuitSkin.FRENCH_CLASSIC).centerArtKey)
        assertEquals("court_queen", CardVisualMapper.resolve(queenHearts, RegionalSuitSkin.FRENCH_CLASSIC).centerArtKey)
        assertEquals("court_jack", CardVisualMapper.resolve(jackClubs, RegionalSuitSkin.FRENCH_CLASSIC).centerArtKey)

        val hanaDeck = DeckScaler.buildScaledDeck(com.cardgames.core.deck.DeckSystemIds.HANAFUDA_48, 2, 12).cards
        val seenHanaArtKeys = hanaDeck.mapNotNull {
            CardVisualMapper.resolve(it, RegionalSuitSkin.HANAFUDA_JAPANESE).centerArtKey
        }.toSet()
        assertEquals("All 12 Hanafuda months must resolve distinct art keys", 12, seenHanaArtKeys.size)

        // 2. Persistent defaultAiTier in UiPreferences
        val prefs = com.cardgames.app.data.UiPreferences(defaultAiTier = 9)
        assertEquals(9, prefs.defaultAiTier)

        // 3. locales_config.xml declares all 14 supported locales
        val repoRoot = listOf(File("."), File("..")).firstOrNull { File(it, "app/src/main/res/xml/locales_config.xml").isFile }
        if (repoRoot != null) {
            val xml = File(repoRoot, "app/src/main/res/xml/locales_config.xml").readText()
            val expectedTags = listOf("en", "es", "fr", "de", "pt", "it", "uk", "ar", "hi", "tl", "ja", "ko", "zh-Hans", "yue")
            for (tag in expectedTags) {
                assertTrue("locales_config.xml missing android:name=\"$tag\"", xml.contains("android:name=\"$tag\""))
            }
        }
    }
}
