package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.CardGamesNfcHceService
import com.cardgames.app.network.LocalWebHostServer
import com.cardgames.app.network.NfcHcePayloadStore
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.model.*
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.MessageTurnCodec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ExtendedMultiplayerAppTest {

    private fun newViewModel(name: String): Pair<AppViewModel, java.io.File> {
        val dir = Files.createTempDirectory("mcg_ext_mp_test").toFile()
        val repo = LocalPersistenceRepository(dir)
        val profile = repo.loadOrCreateProfile().copy(displayName = name)
        repo.saveProfile(profile)
        return AppViewModel(repository = repo) to dir
    }

    @Test
    fun twoDeviceLiveSyncGivesTheGuestOnlyItsOwnHand() {
        val (hostVm, hostDir) = newViewModel("Alice")
        val (guestVm, guestDir) = newViewModel("Bob")
        try {
            val hub = InMemoryTransportHub()
            val hostId = hostVm.uiState.value.profile.publicKeyHex
            val guestId = guestVm.uiState.value.profile.publicKeyHex
            hostVm.sessionCoordinator.attachTransport(hub.createTransport(hostId), TransportChannelKind.INTERNET_WEBRTC)
            guestVm.sessionCoordinator.attachTransport(hub.createTransport(guestId), TransportChannelKind.INTERNET_WEBRTC)

            val preset = hostVm.registry.getPreset("crazy-eights")!!
            val roomCode = hostVm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 2)
            guestVm.sessionCoordinator.joinRoom(roomCode, hostPeerId = hostId, transportKind = TransportChannelKind.INTERNET_WEBRTC)

            val seats = listOf(
                Seat(0, hostId, "Alice"),
                Seat(1, guestId, "Bob")
            )
            hostVm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)

            val hostTable = hostVm.uiState.value.screen as? AppScreen.ActiveTable
            val guestTable = guestVm.uiState.value.screen as? AppScreen.ActiveTable
            assertNotNull("Host should be at active table", hostTable)
            assertNotNull("Guest should have its table from the Hub's first Seat View", guestTable)
            val host = hostTable!!.controller
            val guest = guestTable!!.controller

            // The Guest follows Seat Views: no deal seed, only its own hand.
            assertTrue(guest.isSeatViewMirror)
            assertEquals(0L, guest.currentDealSeed())
            assertEquals(0, hostVm.localSeatIndexFor(host))
            assertEquals("Guest must resolve local seat 1, not seat 0!", 1, guestVm.localSeatIndexFor(guest))
            assertEquals(host.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards, guest.snapshot().handCards)
            val aliceHand = host.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).handCards.toSet()
            val guestSees = guest.snapshot().let { it.handCards + it.tableCards + it.visibleSeatCards.flatMap { s -> s.cards } }
            assertTrue("Alice's hand must not reach Bob's device", guestSees.none { it in aliceHand })

            // Host takes Seat 0's turn -> the Guest's next view shows it
            val hostSnap = host.snapshot(defaultViewerSeat = 0)
            val legalCard = hostSnap.handCards.firstOrNull { it.id in hostSnap.legalCardIds }
            if (legalCard != null) {
                hostVm.toggleCardSelection(legalCard)
                assertTrue(hostVm.playSelectedCards())
                val wildBtn = host.snapshot(defaultViewerSeat = 0).actionButtons.firstOrNull { it.id.startsWith("WILD_SUIT:") }
                if (wildBtn != null) {
                    assertTrue(hostVm.triggerTableAction(wildBtn.id))
                }
            } else {
                val act = hostSnap.actionButtons.first().id
                assertTrue(hostVm.triggerTableAction(act))
            }
            assertEquals(host.currentActionHistory().size, guest.currentActionHistory().size)
            assertEquals(host.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).tableCards, guest.snapshot().tableCards)

            // Bob's move goes to the Hub, which applies it and answers with a new view.
            val guestSnap = guest.snapshot()
            if (guestSnap.activeSeatIndex == 1 && !guestSnap.dealComplete) {
                val before = host.currentActionHistory().size
                val card = guestSnap.handCards.firstOrNull { it.id in guestSnap.legalCardIds }
                if (card != null) {
                    guestVm.toggleCardSelection(card)
                    assertTrue(guestVm.playSelectedCards())
                } else {
                    assertTrue(guestVm.triggerTableAction(guestSnap.actionButtons.first().id))
                }
                // A wild card asks its Player for a suit, as on the Hub's own screen.
                guest.snapshot().actionButtons.firstOrNull { it.id.startsWith("WILD_SUIT:") }
                    ?.let { assertTrue(guestVm.triggerTableAction(it.id)) }
                assertTrue("the Hub applied Bob's move", host.currentActionHistory().size > before)
                assertEquals(host.currentActionHistory().size, guest.currentActionHistory().size)
                assertEquals(host.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards, guest.snapshot().handCards)
            }
        } finally {
            hostDir.deleteRecursively()
            guestDir.deleteRecursively()
        }
    }

    @Test
    fun anOlderHostAttemptsReadySignalCannotCommitOverANewerOne() {
        val (vm, dir) = newViewModel("Alice")
        try {
            val preset = vm.registry.getPreset("spades")!!
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, "ai-1", "Bot 1", isAi = true),
                Seat(2, "ai-2", "Bot 2", isAi = true),
                Seat(3, "ai-3", "Bot 3", isAi = true)
            )
            vm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
            // Two host attempts overlap: LAN first, then Nearby. The LAN host's ready signal arrives late.
            val lanReady = vm.syncModeCommitterFor(PlayMode.LAN_TCP_P2P)
            val nearbyReady = vm.syncModeCommitterFor(PlayMode.NEARBY_P2P)
            lanReady()
            assertEquals("the older attempt must not commit", PlayMode.SMS_MMS_RCS, vm.uiState.value.activeSyncMode)
            nearbyReady()
            assertEquals(PlayMode.NEARBY_P2P, vm.uiState.value.activeSyncMode)
            lanReady()
            assertEquals(PlayMode.NEARBY_P2P, vm.uiState.value.activeSyncMode)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aWildCardsSuitPickerSentByTurnCodeReachesTheGuest() {
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        try {
            val preset = aliceVm.registry.getPreset("crazy-eights")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, bobVm.uiState.value.profile.publicKeyHex, "Bob")
            )
            // Deal until Bob is on turn holding an 8 (always playable, and it asks for a suit).
            var eight: com.cardgames.core.deck.Card? = null
            var hub: com.cardgames.core.engine.TableMatchController? = null
            for (attempt in 0 until 40) {
                aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
                val ctrl = (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller
                var guard = 0
                while (ctrl.snapshot().activeSeatIndex == 0 && guard++ < 60) ctrl.stepSeatZero()
                if (ctrl.snapshot().activeSeatIndex != 1) continue
                val bobSnap = ctrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
                eight = bobSnap.handCards.firstOrNull { it.rank == 8 && it.id in bobSnap.legalCardIds && bobSnap.handCards.size > 1 }
                if (eight != null) { hub = ctrl; break }
            }
            val hubCtrl = requireNotNull(hub) { "no deal gave Bob an 8 on turn" }
            assertNotNull(bobVm.importTurnCode(aliceVm.exportCurrentTurnCode("Bob's turn")!!))
            val position = hubCtrl.currentActionCount()

            // Bob's 8 reaches the Hub, which asks him for a suit without advancing its moves.
            assertTrue(hubCtrl.applySerializedAction("PLAY:1:${eight!!.id}"))
            assertEquals(position, hubCtrl.currentActionCount())
            val pickerCode = aliceVm.exportCurrentTurnCode("Pick a suit")!!
            assertNotNull("the same-position turn with the suit picker is new to Bob", bobVm.importTurnCode(pickerCode))
            val bobCtrl = (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            assertTrue(bobCtrl.snapshot().actionButtons.any { it.id.startsWith("WILD_SUIT:") })
            assertNull("the same turn twice is old news", bobVm.importTurnCode(pickerCode))
        } finally {
            aliceDir.deleteRecursively()
            bobDir.deleteRecursively()
        }
    }

    @Test
    fun hostingOverAPendingJoinEndsThatJoinsWait() {
        val dir = Files.createTempDirectory("mcg_ext_mp_test").toFile()
        // A LAN join whose host never answers: it stays pending until something supersedes it.
        val factory = object : LiveTransportFactory {
            override fun hostTransport(
                kind: TransportChannelKind, profile: PlayerProfile, settings: com.cardgames.app.network.NetworkSettings, starTopology: Boolean,
                maxPeers: Int, isPublic: Boolean, presetId: String?, roomCode: String?,
                onRoomReady: (roomCode: String?) -> Unit, onError: (String) -> Unit
            ): com.cardgames.core.protocol.PeerTransport? = null
            override fun joinTransport(
                kind: TransportChannelKind, roomCode: String, profile: PlayerProfile, settings: com.cardgames.app.network.NetworkSettings,
                onJoined: (hostPeerId: String?) -> Unit, onError: (String) -> Unit
            ): com.cardgames.core.protocol.PeerTransport? = null
            override fun connectDirectLan(
                hostIp: String, port: Int, profile: PlayerProfile,
                onJoined: (hostPeerId: String?) -> Unit, onError: (String) -> Unit
            ): com.cardgames.core.protocol.PeerTransport? =
                InMemoryTransportHub(starHostPeerId = "silent-host").createTransport(profile.publicKeyHex)
            override fun stopActiveTransport() = Unit
        }
        val repo = LocalPersistenceRepository(dir)
        val vm = AppViewModel(repository = repo, transportFactory = factory)
        try {
            assertTrue(vm.joinLanDirectHost("192.168.1.20", 4000))
            val attempt = vm.latestJoinAttempt()
            assertNull(vm.uiState.value.joinOutcome?.takeIf { it.attempt == attempt })
            vm.startLanDirectHost()
            assertEquals(JoinOutcome(attempt, null, cancelled = true), vm.uiState.value.joinOutcome)
        } finally {
            vm.leaveP2pRoom()
            dir.deleteRecursively()
        }
    }

    @Test
    fun theHubsUnchangedTurnReleasesAMoveItDidNotTake() {
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        try {
            val preset = aliceVm.registry.getPreset("crazy-eights")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, bobVm.uiState.value.profile.publicKeyHex, "Bob")
            )
            var hub: com.cardgames.core.engine.TableMatchController? = null
            for (attempt in 0 until 40) {
                aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
                val ctrl = (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller
                var guard = 0
                while (ctrl.snapshot().activeSeatIndex == 0 && guard++ < 60) ctrl.stepSeatZero()
                if (ctrl.snapshot().activeSeatIndex == 1) { hub = ctrl; break }
            }
            requireNotNull(hub) { "no deal put Bob on turn" }
            val turnCode = aliceVm.exportCurrentTurnCode("Bob's turn")!!
            assertNotNull(bobVm.importTurnCode(turnCode))
            val bobCtrl = (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            val bobSnap = bobCtrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
            val move = bobSnap.handCards.firstOrNull { it.id in bobSnap.legalCardIds }
            if (move != null) {
                assertTrue(bobCtrl.playSelectedCards(1, listOf(move)))
            } else {
                assertTrue(bobVm.triggerTableAction(bobSnap.actionButtons.first().id))
            }
            assertEquals(1, com.cardgames.core.multiplayer.SeatViews.pendingMoves(bobCtrl).size)

            // The Hub never took that move and sends its unchanged turn again.
            assertNotNull("the unchanged turn releases Bob's waiting move", bobVm.importTurnCode(turnCode))
            val after = (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            assertTrue(com.cardgames.core.multiplayer.SeatViews.pendingMoves(after).isEmpty())
            assertNull("with nothing waiting, the same turn is old news", bobVm.importTurnCode(turnCode))
        } finally {
            aliceDir.deleteRecursively()
            bobDir.deleteRecursively()
        }
    }

    @Test
    fun midMatchSyncModeSwitchAndAsyncTurnExchangePreserveFullState() {
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        try {
            val preset = aliceVm.registry.getPreset("spades")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, bobVm.uiState.value.profile.publicKeyHex, "Bob"),
                Seat(2, "ai-2", "Bot 1", isAi = true),
                Seat(3, "ai-3", "Bot 2", isAi = true)
            )
            aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            val originalMatchId = (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId

            // Switch live mid-match from WebRTC -> SMS/MMS/RCS turn-by-turn
            aliceVm.switchActiveMatchSyncMode(PlayMode.SMS_MMS_RCS)
            assertEquals(PlayMode.SMS_MMS_RCS, aliceVm.uiState.value.activeSyncMode)
            assertEquals(originalMatchId, (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId)

            // In Spades, Dealer is Seat 0 so Seat 1 (Bob) bids first — Alice shares initial Deal #1 turn packet
            val shareText = aliceVm.exportCurrentTurnShareMessage("Deal #1 started")
            assertNotNull(shareText)
            assertTrue(shareText!!.contains(MessageTurnCodec.PREFIX))

            // Bob imports Alice's SMS share text via universal payload router
            val notice = bobVm.handleIncomingRawPayload(shareText)
            assertNotNull("Bob should import Alice's turn message", notice)
            val bobTable = bobVm.uiState.value.screen as? AppScreen.ActiveTable
            assertNotNull(bobTable)
            assertEquals(originalMatchId, bobTable!!.controller.matchId)
            assertEquals(1, bobVm.localSeatIndexFor(bobTable.controller))
            assertEquals(1, bobTable.controller.snapshot(defaultViewerSeat = 1).activeSeatIndex)

            // Bob places his bid on Seat 1 -> automatically refreshes signed turn prompt!
            assertTrue(bobVm.triggerTableAction("BID_3"))
            assertTrue(bobVm.uiState.value.pendingTurnSyncPrompt)

            // Switch Bob to ULTRASONIC_AUDIO and export compressed binary turn packet -> Alice imports bytes
            bobVm.switchActiveMatchSyncMode(PlayMode.ULTRASONIC_AUDIO)
            val ultrasonicBytes = bobVm.exportCurrentTurnCompressedBytes("Bob bid 3")
            assertNotNull(ultrasonicBytes)
            val aliceNotice = aliceVm.importTurnCompressedBytes(ultrasonicBytes!!, PlayMode.ULTRASONIC_AUDIO)
            assertNotNull(aliceNotice)
            assertEquals(
                bobTable.controller.currentActionHistory(),
                (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.currentActionHistory()
            )
        } finally {
            aliceDir.deleteRecursively()
            bobDir.deleteRecursively()
        }
    }

    @Test
    fun universalJoinPayloadRouterHandlesAllInviteChannels() {
        val (vm, dir) = newViewModel("Guest")
        try {
            // 1. Internet Room Code MCGJ2 invite
            val inetCode = JoinInviteCodec.encode(
                JoinInviteCodec.JoinInvite(
                    channel = JoinInviteCodec.JoinChannel.INTERNET_WEBRTC,
                    hostName = "Host",
                    roomCode = "Q4W8R2",
                    presetId = "hearts"
                )
            )
            assertNotNull(vm.handleIncomingRawPayload(JoinInviteCodec.buildDeepLink(inetCode)))
            val lobby1 = vm.uiState.value.screen as? AppScreen.Lobby
            assertNotNull(lobby1)
            assertEquals("hearts", lobby1!!.preset.id)
            assertEquals(PlayMode.WEBRTC_P2P, lobby1.initialPlayMode)

            // 2. USB Direct MCGJ2 invite
            val usbCode = JoinInviteCodec.encode(
                JoinInviteCodec.JoinInvite(
                    channel = JoinInviteCodec.JoinChannel.USB_DIRECT,
                    hostName = "UsbHost",
                    lanHost = "192.168.42.129",
                    lanPort = 41929,
                    presetId = "gin-rummy"
                )
            )
            assertNotNull(vm.handleIncomingRawPayload(usbCode))
            val lobby2 = vm.uiState.value.screen as? AppScreen.Lobby
            assertNotNull(lobby2)
            assertEquals("gin-rummy", lobby2!!.preset.id)
            assertEquals(PlayMode.USB_DIRECT_P2P, lobby2.initialPlayMode)

            // 3. Direct USB IP submission via submitJoinDialog()
            vm.selectJoinTransport(TransportChannelKind.USB_DIRECT)
            vm.updateJoinInput("192.168.42.129:41929")
            assertTrue(vm.submitJoinDialog())
            assertEquals("192.168.42.129", vm.uiState.value.usbDirectIp)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun localWebHostServerServesClientJoinsSeatAndExecutesBrowserAction() {
        val (hostVm, dir) = newViewModel("WebHost")
        try {
            val preset = hostVm.registry.getPreset("spades")!!
            val seats = listOf(
                Seat(0, hostVm.uiState.value.profile.publicKeyHex, "WebHost"),
                Seat(1, "open-1", "Seat 2", isAi = false),
                Seat(2, "ai-2", "Bot 1", isAi = true),
                Seat(3, "ai-3", "Bot 2", isAi = true)
            )
            hostVm.startMatch(preset, preset.defaultRuleset, PlayMode.LOCAL_WEB_HOST, seats)

            val startedLatch = CountDownLatch(1)
            var boundPort = -1
            val server = LocalWebHostServer(
                indexHtmlProvider = { "<html><body>MCG Web Table</body></html>".toByteArray(Charsets.UTF_8) },
                bridge = object : com.cardgames.app.network.CardWebHostBridge {
                    private var version = 1L
                    private val tokens = mutableMapOf<String, Pair<Int, String>>()
                    override fun currentStateVersion(): Long = version
                    override fun currentLobbySnapshot() = com.cardgames.app.network.CardWebLobbySnapshot(
                        hostDisplayName = "WebHost",
                        gameTitle = preset.displayName,
                        presetId = preset.id,
                        fairPlayLabel = "Private Shuffling",
                        seats = seats
                    )
                    override fun currentTableSnapshotForSeat(seatIndex: Int) =
                        (hostVm.uiState.value.screen as AppScreen.ActiveTable).controller.snapshot(defaultViewerSeat = seatIndex)
                    override fun joinBrowserPlayer(displayName: String, existingToken: String?): com.cardgames.app.network.CardWebJoinResult {
                        val tok = "tok-seat1"
                        tokens[tok] = 1 to displayName
                        version++
                        return com.cardgames.app.network.CardWebJoinResult(true, token = tok, seatIndex = 1, displayName = displayName)
                    }
                    override fun resolveSeatForToken(token: String) = tokens[token]
                    override fun submitBrowserPlayCards(token: String, cardIds: List<Int>) = com.cardgames.app.network.CardWebActionResult(true)
                    override fun submitBrowserAction(token: String, actionId: String): com.cardgames.app.network.CardWebActionResult {
                        val (sIdx, _) = tokens[token] ?: return com.cardgames.app.network.CardWebActionResult(false, "no seat")
                        val ok = hostVm.triggerSeatAction(sIdx, actionId)
                        if (ok) version++
                        return com.cardgames.app.network.CardWebActionResult(ok, if (ok) null else "illegal")
                    }
                }
            )
            server.start(
                preferredPort = 0,
                bindAddress = InetAddress.getByName("127.0.0.1"),
                onStarted = { p, _ ->
                    boundPort = p
                    startedLatch.countDown()
                }
            )
            try {
                assertTrue("Web server must start within 5s", startedLatch.await(5, TimeUnit.SECONDS))
                assertTrue(boundPort > 0)

                // 1. GET / serves HTML
                val html = httpGet("http://127.0.0.1:$boundPort/")
                assertTrue(html.contains("MCG Web Table"))

                // 2. POST /api/join assigns Seat 1
                val joinResp = JSONObject(httpPost("http://127.0.0.1:$boundPort/api/join", """{"name":"SafariGuest"}"""))
                assertTrue(joinResp.getBoolean("ok"))
                assertEquals(1, joinResp.getInt("seatIndex"))
                val token = joinResp.getString("token")

                // 3. In Spades, Seat 1 (browser guest) bids first — verify state JSON and execute POST /api/action
                val stateJson = JSONObject(httpGet("http://127.0.0.1:$boundPort/api/state?token=$token"))
                val matchObj = stateJson.getJSONObject("match")
                assertEquals(1, matchObj.getInt("activeSeatIndex"))
                assertTrue(matchObj.getBoolean("isMyTurn"))
                assertEquals(13, matchObj.getJSONArray("handCards").length())

                val actResp = JSONObject(
                    httpPost("http://127.0.0.1:$boundPort/api/action", """{"token":"$token","actionId":"BID_4"}""")
                )
                assertTrue("Browser guest bid must succeed", actResp.getBoolean("ok"))
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun nfcHceServiceServesFullPayloadAcrossChunksAndNotifiesOnComplete() {
        val samplePayload = "mcg://join?data=MCGJ2:" + "X".repeat(310)
        var servedCount = 0
        NfcHcePayloadStore.setPayloadText(samplePayload) { servedCount++ }
        try {
            val hce = CardGamesNfcHceService()
            val aid = NfcHcePayloadStore.AID_BYTES
            val selectApdu = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid + byteArrayOf(0x00)
            val selResp = hce.processCommandApdu(selectApdu, null)
            assertEquals(4, selResp.size)
            assertEquals(0x90.toByte(), selResp[2])
            assertEquals(0x00.toByte(), selResp[3])
            val totalLen = ((selResp[0].toInt() and 0xFF) shl 8) or (selResp[1].toInt() and 0xFF)
            assertEquals(samplePayload.toByteArray(Charsets.UTF_8).size, totalLen)

            val received = java.io.ByteArrayOutputStream(totalLen)
            var offset = 0
            while (offset < totalLen) {
                val chunkLen = minOf(200, totalLen - offset)
                val readApdu = byteArrayOf(
                    0x00,
                    0xB0.toByte(),
                    ((offset ushr 8) and 0xFF).toByte(),
                    (offset and 0xFF).toByte(),
                    chunkLen.toByte()
                )
                val resp = hce.processCommandApdu(readApdu, null)
                assertEquals(0x90.toByte(), resp[resp.size - 2])
                assertEquals(0x00.toByte(), resp[resp.size - 1])
                received.write(resp, 0, resp.size - 2)
                offset += resp.size - 2
            }
            assertEquals(samplePayload, received.toString("UTF-8"))
            assertEquals(1, servedCount)
        } finally {
            NfcHcePayloadStore.clear()
        }
    }

    @Test
    fun autoScanSettingIsOffByDefaultPersistsAndNeverScansWithoutPermission() {
        val dir = Files.createTempDirectory("mcg_perm_gate_test").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            assertFalse("Auto-scan must be OFF by default", repo.loadNetworkSettings().autoScanWifiAndBluetooth)

            var startDiscoveryCalls = 0
            var internetRefreshCalls = 0
            var stopCalls = 0
            val fakeDiscovery = object : com.cardgames.app.network.LobbyDiscoveryCoordinator {
                override fun startDiscovery(
                    profile: com.cardgames.core.model.PlayerProfile,
                    settings: com.cardgames.app.network.NetworkSettings,
                    listener: com.cardgames.app.network.LobbyDiscoveryListener,
                    forceRefreshOnlineRooms: Boolean
                ) {
                    startDiscoveryCalls++
                }

                override fun refreshInternetRooms(
                    settings: com.cardgames.app.network.NetworkSettings,
                    listener: com.cardgames.app.network.LobbyDiscoveryListener
                ) {
                    internetRefreshCalls++
                }

                override fun stopDiscovery() {
                    stopCalls++
                }
            }

            var wifiGranted = false
            var nearbyGranted = false
            val checker = object : com.cardgames.app.network.LocalDiscoveryPermissionChecker {
                override fun hasWifiDiscoveryPermission(): Boolean = wifiGranted
                override fun hasNearbyPermission(): Boolean = nearbyGranted
            }

            val vm = AppViewModel(
                repository = repo,
                discoveryCoordinator = fakeDiscovery,
                permissionChecker = checker
            )

            // 1. Entering Lobbies with default settings (auto-scan OFF & auto-refresh online rooms OFF) performs ZERO network or radio activity
            vm.selectTab(HomeTab.LOBBIES)
            assertEquals(0, startDiscoveryCalls)
            assertEquals(0, internetRefreshCalls)
            assertFalse(vm.uiState.value.isScanningLobbies)
            assertEquals("Auto-scan off • Tap Scan", vm.uiState.value.lobbyChannelStatuses[TransportChannelKind.LOCAL_LAN])
            assertEquals("Auto-scan off • Tap Scan", vm.uiState.value.lobbyChannelStatuses[TransportChannelKind.OFFLINE_NEARBY])
            assertEquals("Auto-refresh off • Tap Refresh", vm.uiState.value.lobbyChannelStatuses[TransportChannelKind.INTERNET_WEBRTC])

            // 1b. Opting into auto-refresh online rooms triggers internet room listing while keeping Wi-Fi/BT off
            vm.setAutoRefreshOnlineRooms(true)
            assertTrue(repo.loadNetworkSettings().autoRefreshOnlineRooms)
            assertEquals(0, startDiscoveryCalls)
            assertEquals(1, internetRefreshCalls)

            // 2. Enabling auto-scan WITHOUT permissions STILL refuses to scan Wi-Fi/Bluetooth
            vm.setAutoScanWifiAndBluetooth(true)
            assertTrue(repo.loadNetworkSettings().autoScanWifiAndBluetooth)
            assertEquals(0, startDiscoveryCalls)
            assertFalse(vm.uiState.value.isScanningLobbies)
            assertEquals("Permission required", vm.uiState.value.lobbyChannelStatuses[TransportChannelKind.LOCAL_LAN])

            // 3. Manual scan WITHOUT permissions STILL refuses to scan Wi-Fi/Bluetooth
            vm.refreshLobbyDiscovery()
            assertEquals(0, startDiscoveryCalls)
            assertFalse(vm.uiState.value.isScanningLobbies)
            assertNotNull(vm.uiState.value.permissionNotice)

            // 4. Once permissions are granted, manual scan AND auto-scan on Lobbies entry succeed
            wifiGranted = true
            nearbyGranted = true
            vm.refreshLobbyDiscovery()
            assertEquals(1, startDiscoveryCalls)
            assertTrue(vm.uiState.value.isScanningLobbies)
            assertNull(vm.uiState.value.permissionNotice)

            // 5. Turning auto-scan back OFF stops discovery and persists false
            vm.setAutoScanWifiAndBluetooth(false)
            assertFalse(repo.loadNetworkSettings().autoScanWifiAndBluetooth)
            assertFalse(vm.uiState.value.isScanningLobbies)
            assertTrue(stopCalls > 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun appPermissionsMapCorrectlyAcrossAndroidApiLevels() {
        // Android 13+ (API 33): BLUETOOTH_SCAN/ADVERTISE/CONNECT + NEARBY_WIFI_DEVICES + POST_NOTIFICATIONS
        val nearby33 = com.cardgames.app.network.AppPermissions.nearbyPermissionsForSdk(33)
        assertTrue(android.Manifest.permission.BLUETOOTH_SCAN in nearby33)
        assertTrue(android.Manifest.permission.BLUETOOTH_ADVERTISE in nearby33)
        assertTrue(android.Manifest.permission.BLUETOOTH_CONNECT in nearby33)
        assertTrue(android.Manifest.permission.NEARBY_WIFI_DEVICES in nearby33)
        assertFalse(android.Manifest.permission.ACCESS_FINE_LOCATION in nearby33)

        val wifi33 = com.cardgames.app.network.AppPermissions.wifiDiscoveryPermissionsForSdk(33)
        assertEquals(listOf(android.Manifest.permission.NEARBY_WIFI_DEVICES), wifi33)

        val notif33 = com.cardgames.app.network.AppPermissions.notificationPermissionsForSdk(33)
        assertEquals(listOf(android.Manifest.permission.POST_NOTIFICATIONS), notif33)

        // Android 12 (API 31): BLUETOOTH_* + ACCESS_FINE_LOCATION, no POST_NOTIFICATIONS
        val nearby31 = com.cardgames.app.network.AppPermissions.nearbyPermissionsForSdk(31)
        assertTrue(android.Manifest.permission.BLUETOOTH_SCAN in nearby31)
        assertTrue(android.Manifest.permission.ACCESS_FINE_LOCATION in nearby31)
        assertTrue(com.cardgames.app.network.AppPermissions.notificationPermissionsForSdk(31).isEmpty())

        // Android 10 (API 29): ACCESS_FINE_LOCATION only
        assertEquals(
            listOf(android.Manifest.permission.ACCESS_FINE_LOCATION),
            com.cardgames.app.network.AppPermissions.nearbyPermissionsForSdk(29)
        )

        // Direct LAN IP:port invite does NOT require Wi-Fi scanning permission, whereas keyless LAN invite does
        val directLanInvite = JoinInviteCodec.JoinInvite(
            channel = JoinInviteCodec.JoinChannel.LOCAL_LAN,
            hostName = "Host",
            lanHost = "192.168.1.5",
            lanPort = 41234
        )
        assertTrue(com.cardgames.app.network.AppPermissions.requiredPermissionsForJoinInvite(directLanInvite, 33).isEmpty())

        val scanLanInvite = JoinInviteCodec.JoinInvite(
            channel = JoinInviteCodec.JoinChannel.LOCAL_LAN,
            hostName = "Host"
        )
        assertEquals(wifi33, com.cardgames.app.network.AppPermissions.requiredPermissionsForJoinInvite(scanLanInvite, 33))
    }

    @Test
    fun bundledLicenseAssetsContainRequiredOflAndApacheTexts() {
        val oflFile = java.io.File("src/main/assets/licenses/OFL-1.1.txt")
        val apacheFile = java.io.File("src/main/assets/licenses/APACHE-2.0.txt")
        val privacyFile = java.io.File("src/main/assets/licenses/PRIVACY_POLICY.txt")
        assertTrue("Bundled OFL-1.1.txt must exist for Fraunces and Plus Jakarta Sans", oflFile.isFile)
        assertTrue("Bundled APACHE-2.0.txt must exist for Apache-2.0 runtime libraries", apacheFile.isFile)
        assertTrue("Bundled PRIVACY_POLICY.txt must exist for in-app Privacy Policy viewer", privacyFile.isFile)

        val oflText = oflFile.readText(Charsets.UTF_8)
        assertTrue(oflText.contains("SIL OPEN FONT LICENSE Version 1.1"))
        assertTrue(oflText.contains("The Fraunces Project Authors"))
        assertTrue(oflText.contains("The Plus Jakarta Sans Project Authors"))

        val apacheText = apacheFile.readText(Charsets.UTF_8)
        assertTrue(apacheText.contains("Apache License"))
        assertTrue(apacheText.contains("Version 2.0, January 2004"))

        val privacyText = privacyFile.readText(Charsets.UTF_8)
        assertTrue(privacyText.contains("PRIVACY POLICY"))
        assertTrue(privacyText.contains("Play-Chips"))
        assertTrue(privacyText.contains("android:allowBackup"))
        assertTrue(privacyText.contains("Fly.io"))
        assertTrue(privacyText.contains("GET /rooms"))
        assertTrue(privacyText.contains("ACCESS_COARSE_LOCATION"))
        assertTrue(privacyText.contains("Android 12L"))

        val manifestText = java.io.File("src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        assertTrue(
            "AndroidManifest.xml must defensively strip AD_ID permission",
            manifestText.contains("com.google.android.gms.permission.AD_ID") &&
                manifestText.contains("tools:node=\"remove\"")
        )
        assertTrue(manifestText.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(manifestText.contains("android:fullBackupContent=\"@xml/full_backup_content\""))
        assertTrue(manifestText.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))

        val proguardText = java.io.File("proguard-rules.pro").readText(Charsets.UTF_8)
        assertTrue(proguardText.contains("-assumenosideeffects class android.util.Log"))

        val nfcAidText = java.io.File("src/main/res/xml/nfc_aid_list.xml").readText(Charsets.UTF_8)
        assertTrue(
            "NFC HCE must require device unlock to prevent locked-pocket reads",
            nfcAidText.contains("android:requireDeviceUnlock=\"true\"")
        )
    }

    @Test
    fun localWebHostEnforcesPinHidesUnauthenticatedLegalCardsAndSetsSecurityHeaders() {
        val (hostVm, dir) = newViewModel("PinHost")
        try {
            val preset = hostVm.registry.getPreset("crazy-eights")!!
            val seats = listOf(
                Seat(0, hostVm.uiState.value.profile.publicKeyHex, "PinHost"),
                Seat(1, "open-1", "Seat 2", isAi = false)
            )
            hostVm.startMatch(preset, preset.defaultRuleset, PlayMode.LOCAL_WEB_HOST, seats)

            val startedLatch = CountDownLatch(1)
            var boundPort = -1
            val server = LocalWebHostServer(
                indexHtmlProvider = { "<html><body>Hardened Web Host</body></html>".toByteArray(Charsets.UTF_8) },
                bridge = object : com.cardgames.app.network.CardWebHostBridge {
                    override fun currentStateVersion(): Long = 1L
                    override fun currentLobbySnapshot() = com.cardgames.app.network.CardWebLobbySnapshot(
                        hostDisplayName = "PinHost",
                        gameTitle = preset.displayName,
                        presetId = preset.id,
                        fairPlayLabel = "Private Shuffling",
                        seats = seats
                    )
                    override fun currentTableSnapshotForSeat(seatIndex: Int) =
                        (hostVm.uiState.value.screen as AppScreen.ActiveTable).controller.snapshot(defaultViewerSeat = seatIndex)
                    override fun joinBrowserPlayer(displayName: String, existingToken: String?) =
                        com.cardgames.app.network.CardWebJoinResult(true, token = "tok-sec", seatIndex = 1, displayName = displayName)
                    override fun resolveSeatForToken(token: String) = if (token == "tok-sec") 1 to "Guest" else null
                    override fun submitBrowserPlayCards(token: String, cardIds: List<Int>) = com.cardgames.app.network.CardWebActionResult(true)
                    override fun submitBrowserAction(token: String, actionId: String) = com.cardgames.app.network.CardWebActionResult(true)
                },
                joinPin = "4829"
            )
            server.start(
                preferredPort = 0,
                bindAddress = InetAddress.getByName("127.0.0.1"),
                onStarted = { p, _ ->
                    boundPort = p
                    startedLatch.countDown()
                }
            )
            try {
                assertTrue(startedLatch.await(5, TimeUnit.SECONDS))

                // 1. Unauthenticated /api/state hides Seat 0 handCards AND legalCardIds and omits wildcard CORS
                val conn = URL("http://127.0.0.1:$boundPort/api/state").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                val stateBody = conn.inputStream.bufferedReader().use { it.readText() }
                assertNull("Wildcard CORS must be removed", conn.getHeaderField("Access-Control-Allow-Origin"))
                assertEquals("nosniff", conn.getHeaderField("X-Content-Type-Options"))
                assertEquals("DENY", conn.getHeaderField("X-Frame-Options"))
                assertNotNull("CSP header must be present", conn.getHeaderField("Content-Security-Policy"))

                val stateJson = JSONObject(stateBody)
                val lobbyObj = stateJson.getJSONObject("lobby")
                assertTrue(lobbyObj.getBoolean("pinRequired"))
                assertEquals("Table Host", lobbyObj.getString("hostDisplayName"))
                assertEquals("Seat 1", lobbyObj.getJSONArray("seats").getJSONObject(0).getString("displayName"))
                val matchObj = stateJson.getJSONObject("match")
                assertEquals(0, matchObj.getJSONArray("handCards").length())
                assertEquals(0, matchObj.getJSONArray("legalCardIds").length())
                assertEquals(0, matchObj.getJSONArray("tableCards").length())
                assertEquals(0, matchObj.getJSONArray("recentLog").length())
                assertEquals(0, matchObj.getJSONArray("seats").length())

                // Unauthenticated long-poll (?since=99&waitMs=5000) must return immediately without holding a server thread
                val t0 = System.nanoTime()
                httpGet("http://127.0.0.1:$boundPort/api/state?since=99&waitMs=5000")
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0)
                assertTrue("Unauthenticated long-poll must not block worker thread (took ${elapsedMs}ms)", elapsedMs < 2000L)

                // 2. Wrong or missing PIN is rejected with HTTP 403
                val badConn = URL("http://127.0.0.1:$boundPort/api/join").openConnection() as HttpURLConnection
                badConn.requestMethod = "POST"
                badConn.doOutput = true
                badConn.setRequestProperty("Content-Type", "application/json")
                badConn.outputStream.use { it.write("""{"name":"Intruder","pin":"0000"}""".toByteArray()) }
                assertEquals(403, badConn.responseCode)

                // 3. Correct PIN succeeds and X-MCG-Token header authenticates /api/state without putting token in URL
                val okResp = JSONObject(httpPost("http://127.0.0.1:$boundPort/api/join", """{"name":"Friend","pin":"4829"}"""))
                assertTrue(okResp.getBoolean("ok"))
                assertEquals(1, okResp.getInt("seatIndex"))
                val tok = okResp.getString("token")
                val authConn = URL("http://127.0.0.1:$boundPort/api/state").openConnection() as HttpURLConnection
                authConn.requestMethod = "GET"
                authConn.setRequestProperty("X-MCG-Token", tok)
                val authJson = JSONObject(authConn.inputStream.bufferedReader().use { it.readText() })
                assertEquals(1, authJson.getInt("seatIndex"))
                assertEquals("PinHost", authJson.getJSONObject("lobby").getString("hostDisplayName"))
                assertTrue(authJson.getJSONObject("match").getJSONArray("seats").length() >= 2)
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ed25519KeyExchangeBlocksRelayMitmAndDerivesMatchingSafetyCode() {
        val alice = com.cardgames.core.crypto.Ed25519.createProfile("Alice")
        val bob = com.cardgames.core.crypto.Ed25519.createProfile("Bob")
        val mallory = com.cardgames.core.crypto.Ed25519.createProfile("Mallory")

        val aliceTransport = com.cardgames.app.network.RemoteRelayTransport(
            localPeerId = alice.publicKeyHex,
            localPrivateKeyHex = alice.privateKeyHex
        )
        try {
            val bobEphemeral = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            val bobPubEncoded = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(bobEphemeral)

            // 1. Tampered/unsigned MITM key exchange claiming to be Bob is rejected
            val forgedSig = com.cardgames.app.network.PeerChannelCrypto.signKeyExchange(
                roomCode = "",
                senderPeerId = bob.publicKeyHex,
                targetPeerId = alice.publicKeyHex,
                senderEphemeralPubEncoded = bobPubEncoded,
                senderPrivateKeyHex = mallory.privateKeyHex
            )!!
            aliceTransport.handleRelayPayload(
                fromPeerId = bob.publicKeyHex,
                payload = JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", bobPubEncoded).put("sig", forgedSig)
            )
            assertNull("Forged MITM key exchange must be rejected", aliceTransport.safetyCodeForPeer(bob.publicKeyHex))

            // 2. Authentic Ed25519-signed key exchange from Bob succeeds and computes a 6-digit safety code
            val validSig = com.cardgames.app.network.PeerChannelCrypto.signKeyExchange(
                roomCode = "",
                senderPeerId = bob.publicKeyHex,
                targetPeerId = alice.publicKeyHex,
                senderEphemeralPubEncoded = bobPubEncoded,
                senderPrivateKeyHex = bob.privateKeyHex
            )!!
            aliceTransport.handleRelayPayload(
                fromPeerId = bob.publicKeyHex,
                payload = JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", bobPubEncoded).put("sig", validSig)
            )
            val safetyCode = aliceTransport.safetyCodeForPeer(bob.publicKeyHex)
            assertNotNull("Authentic signed KX must succeed", safetyCode)
            assertTrue(safetyCode!!.matches(Regex("\\d{3}-\\d{3}")))
        } finally {
            aliceTransport.closeAll()
        }
    }

    @Test
    fun aRestoredPlayersNewKeyIsAcceptedOnlyAfterTheHubApprovesIt() {
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        // Bob's phone restored from backup: same Player, new signing key.
        val (restoredBobVm, restoredDir) = newViewModel("Bob")
        try {
            val oldKey = bobVm.uiState.value.profile.publicKeyHex
            val newKey = restoredBobVm.uiState.value.profile.publicKeyHex
            assertNotEquals(oldKey, newKey)
            val preset = aliceVm.registry.getPreset("crazy-eights")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, oldKey, "Bob")
            )
            aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
            val aliceCtrl = (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller
            var guard = 0
            val results = mutableListOf<Boolean>()
            while (aliceCtrl.snapshot().activeSeatIndex == 0 && guard++ < 60) results += aliceCtrl.stepSeatZero()
            assertEquals("Alice's turn should pass to Bob: complete=${aliceCtrl.isDealComplete()} results=${results.take(5)} log=${aliceCtrl.snapshot().recentLog.takeLast(6)}", 1, aliceCtrl.snapshot().activeSeatIndex)
            val code = aliceVm.exportCurrentTurnCode("Your turn")!!
            assertNotNull(restoredBobVm.importTurnCode(code))

            // The restored phone makes Bob's move and replies, signed by its new key.
            val bobCtrl = (restoredBobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            val snap = bobCtrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
            // Not an 8: the Hub takes an 8 without advancing its moves (it asks for a suit next), and
            // this test checks the move lands.
            val legal = snap.handCards.firstOrNull { it.id in snap.legalCardIds && it.rank != 8 }
            if (legal != null) bobCtrl.playSelectedCardsWithResult(1, listOf(legal))
            if (com.cardgames.core.multiplayer.SeatViews.pendingMoves(bobCtrl).isEmpty()) bobCtrl.triggerAction(1, "DRAW")
            assertTrue(com.cardgames.core.multiplayer.SeatViews.pendingMoves(bobCtrl).isNotEmpty())
            val reply = restoredBobVm.exportCurrentTurnCode()!!
            val before = aliceCtrl.currentActionHistory().size

            // Alice is asked first, with the new key's device ID to check.
            assertNull(aliceVm.importTurnCode(reply))
            val pending = aliceVm.uiState.value.pendingKeyChange!!
            assertEquals(oldKey, pending.oldKey)
            assertEquals(newKey, pending.newKey)
            assertEquals(1, pending.seatIndex)
            assertEquals(newKey.take(16), pending.newKeyCode)
            aliceVm.declinePendingKeyChange()
            assertEquals(before, (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.currentActionHistory().size)
            assertEquals(oldKey, (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.seats[1].peerId)

            // Accepting rebinds Bob's Seat to the new key and imports the move.
            assertNull(aliceVm.importTurnCode(reply))
            assertNotNull(aliceVm.acceptPendingKeyChange())
            assertEquals(newKey, (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.seats[1].peerId)
            assertTrue((aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller.currentActionHistory().size > before)
            // The old key is now the stranger.
            assertNull(aliceVm.uiState.value.pendingKeyChange)
        } finally {
            aliceDir.deleteRecursively(); bobDir.deleteRecursively(); restoredDir.deleteRecursively()
        }
    }

    @Test
    fun relayKeyReplacementFailsClosedAtTheRetiredKeyLimit() {
        val alice = com.cardgames.core.crypto.Ed25519.createProfile("Alice")
        val bob = com.cardgames.core.crypto.Ed25519.createProfile("Bob")
        val aliceTransport = com.cardgames.app.network.RemoteRelayTransport(
            localPeerId = alice.publicKeyHex,
            localPrivateKeyHex = alice.privateKeyHex
        )
        fun signedKx(): Pair<String, JSONObject> {
            val pub = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(
                com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            )
            val sig = com.cardgames.app.network.PeerChannelCrypto.signKeyExchange(
                roomCode = "",
                senderPeerId = bob.publicKeyHex,
                targetPeerId = alice.publicKeyHex,
                senderEphemeralPubEncoded = pub,
                senderPrivateKeyHex = bob.privateKeyHex
            )!!
            return pub to JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", pub).put("sig", sig)
        }
        try {
            val exchanges = (0..64).map { signedKx() }
            fun installed() = aliceTransport.installedRelayKeyForPeer(bob.publicKeyHex)
            // 65 keys: the first 64 were each replaced and retired, filling the list.
            for ((i, exchange) in exchanges.withIndex()) {
                aliceTransport.handleRelayPayload(bob.publicKeyHex, exchange.second)
                assertEquals("replacement $i below the limit is accepted", exchange.first, installed())
            }
            val atLimit = installed()
            // A replayed retired key is refused...
            aliceTransport.handleRelayPayload(bob.publicKeyHex, exchanges[3].second)
            assertEquals(atLimit, installed())
            // ...and so is any new key once the list is full: replays can't be ruled out any more.
            aliceTransport.handleRelayPayload(bob.publicKeyHex, signedKx().second)
            assertEquals("fails closed at the limit", atLimit, installed())
        } finally {
            aliceTransport.closeAll()
        }
    }

    @Test
    fun secretsExcludedFromBackupFilesAndKeyRotationAndEraseWorkCleanly() {
        val root = Files.createTempDirectory("mcg_secrets_test").toFile()
        val storeDir = java.io.File(root, "mcg_store")
        val secretsDir = java.io.File(root, "mcg_secrets")
        try {
            val repo = LocalPersistenceRepository(storeDir, secretsDir)
            val vm = AppViewModel(repository = repo)
            val originalPubKey = vm.uiState.value.profile.publicKeyHex

            // Save TURN credential & screenPrivacy preference
            vm.updateNetworkSettings(
                vm.uiState.value.networkSettings.copy(
                    turnUrl = "turns:turn.example.com:5349",
                    turnUsername = "u1",
                    turnCredential = "super-secret-turn-pw"
                )
            )
            vm.updateUiPreferences(vm.uiState.value.uiPrefs.copy(screenPrivacyEnabled = true))

            // Verify backup-eligible profile.json & network.json NEVER contain plaintext secrets
            val profileJsonText = java.io.File(storeDir, "profile.json").readText(Charsets.UTF_8)
            val networkJsonText = java.io.File(storeDir, "network.json").readText(Charsets.UTF_8)
            assertFalse("privateKeyHex must not be stored in backup-eligible profile.json", profileJsonText.contains("privateKeyHex"))
            assertFalse("turnCredential must not be stored in backup-eligible network.json", networkJsonText.contains("super-secret-turn-pw"))
            assertTrue("Encrypted secrets file must live in excluded mcg_secrets/", java.io.File(secretsDir, "device_secrets.enc").isFile)

            // Reloading from disk recovers both private key and TURN credential seamlessly
            val reloaded = LocalPersistenceRepository(storeDir, secretsDir)
            assertEquals(originalPubKey, reloaded.loadOrCreateProfile().publicKeyHex)
            assertEquals("super-secret-turn-pw", reloaded.loadNetworkSettings().turnCredential)
            assertTrue(reloaded.loadUiPreferences().screenPrivacyEnabled)

            // Rotate Ed25519 identity key preserves displayName while changing publicKeyHex
            vm.updateProfileName("Alex")
            vm.rotateIdentityKey()
            assertEquals("Alex", vm.uiState.value.profile.displayName)
            assertNotEquals(originalPubKey, vm.uiState.value.profile.publicKeyHex)

            // Erase all local data resets profile, prefs, and TURN credentials
            vm.eraseAllLocalData()
            assertEquals("Player", vm.uiState.value.profile.displayName)
            assertEquals("", vm.uiState.value.networkSettings.turnCredential)
            assertFalse(vm.uiState.value.uiPrefs.screenPrivacyEnabled)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nfcHcePayloadAutoExpiresAfterTtlAndInsecureRelayUrlIsFlagged() {
        var nowMs = 1_000_000L
        NfcHcePayloadStore.clockMs = { nowMs }
        try {
            NfcHcePayloadStore.setPayloadText("mcg://join?data=MCGJ2:TEST", ttlMs = 5_000L)
            assertTrue(NfcHcePayloadStore.activePayload.isNotEmpty())
            nowMs += 6_000L
            assertTrue("NFC payload must auto-expire after TTL", NfcHcePayloadStore.activePayload.isEmpty())
            val hce = CardGamesNfcHceService()
            val aid = NfcHcePayloadStore.AID_BYTES
            val selectApdu = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid + byteArrayOf(0x00)
            val resp = hce.processCommandApdu(selectApdu, null)
            assertEquals(0x6A.toByte(), resp[0])
            assertEquals(0x82.toByte(), resp[1])
        } finally {
            NfcHcePayloadStore.clockMs = { System.currentTimeMillis() }
            NfcHcePayloadStore.clear()
        }

        // Insecure ws:// remote host warning helper (aligned with network_security_config.xml: loopback-only cleartext)
        assertTrue(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://relay.example.com/ws"))
        assertFalse(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("wss://relay.example.com/ws"))
        assertTrue(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://192.168.1.50:8080/ws"))
        assertFalse(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://localhost:8080/ws"))
        assertFalse(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://127.0.0.1:8080/ws"))
    }

    @Test
    fun localWebHostLocksOutPinBruteForceAndPayloadRouterRejectsOversizedOrPhishingUrls() {
        val (vm, dir) = newViewModel("GuardHost")
        try {
            // 1. Oversized incoming payloads (>64 KB) and public phishing URLs are rejected
            assertNull("Oversized intent payload must be rejected", vm.handleIncomingRawPayload("X".repeat(70_000)))
            assertNull("Public phishing URL must not be accepted as Local Web Host", vm.handleIncomingRawPayload("https://evil.example.com/phish"))
            assertNotNull("Private LAN Web Host URL is accepted", vm.handleIncomingRawPayload("http://192.168.1.20:8088/?pin=4829"))

            // 2. LocalWebHostServer locks out an IP with HTTP 429 after 5 failed PIN attempts
            val preset = vm.registry.getPreset("spades")!!
            val startedLatch = CountDownLatch(1)
            var boundPort = -1
            val server = LocalWebHostServer(
                indexHtmlProvider = { "<html><body>PIN Lockout</body></html>".toByteArray(Charsets.UTF_8) },
                bridge = object : com.cardgames.app.network.CardWebHostBridge {
                    override fun currentStateVersion(): Long = 1L
                    override fun currentLobbySnapshot() = com.cardgames.app.network.CardWebLobbySnapshot(
                        hostDisplayName = "GuardHost",
                        gameTitle = preset.displayName,
                        presetId = preset.id,
                        fairPlayLabel = "Private Shuffling",
                        seats = emptyList()
                    )
                    override fun currentTableSnapshotForSeat(seatIndex: Int) = null
                    override fun joinBrowserPlayer(displayName: String, existingToken: String?) =
                        com.cardgames.app.network.CardWebJoinResult(true, token = "tok", seatIndex = 1, displayName = displayName)
                    override fun resolveSeatForToken(token: String) = null
                    override fun submitBrowserPlayCards(token: String, cardIds: List<Int>) = com.cardgames.app.network.CardWebActionResult(true)
                    override fun submitBrowserAction(token: String, actionId: String) = com.cardgames.app.network.CardWebActionResult(true)
                },
                joinPin = "9137"
            )
            server.start(
                preferredPort = 0,
                bindAddress = InetAddress.getByName("127.0.0.1"),
                onStarted = { p, _ ->
                    boundPort = p
                    startedLatch.countDown()
                }
            )
            try {
                assertTrue(startedLatch.await(5, TimeUnit.SECONDS))
                repeat(LocalWebHostServer.MAX_FAILED_PIN_ATTEMPTS) {
                    val conn = URL("http://127.0.0.1:$boundPort/api/join").openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write("""{"name":"Brute","pin":"0000"}""".toByteArray()) }
                    assertEquals(403, conn.responseCode)
                }
                // Even supplying the correct PIN while locked out must return 429
                val lockedConn = URL("http://127.0.0.1:$boundPort/api/join").openConnection() as HttpURLConnection
                lockedConn.requestMethod = "POST"
                lockedConn.doOutput = true
                lockedConn.setRequestProperty("Content-Type", "application/json")
                lockedConn.outputStream.use { it.write("""{"name":"Brute","pin":"9137"}""".toByteArray()) }
                assertEquals(429, lockedConn.responseCode)
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionCoordinatorRejectsSpoofedSeatMovesPeerReadyAndNonHostLobbySync() {
        val (hostVm, hostDir) = newViewModel("Alice")
        val (guest1Vm, guest1Dir) = newViewModel("Bob")
        val (guest2Vm, guest2Dir) = newViewModel("Eve")
        try {
            val hub = InMemoryTransportHub()
            val hostId = hostVm.uiState.value.profile.publicKeyHex
            val guest1Id = guest1Vm.uiState.value.profile.publicKeyHex
            val guest2Id = guest2Vm.uiState.value.profile.publicKeyHex
            val hostTransport = hub.createTransport(hostId)
            val guest1Transport = hub.createTransport(guest1Id)
            val guest2Transport = hub.createTransport(guest2Id)
            hostVm.sessionCoordinator.attachTransport(hostTransport, TransportChannelKind.INTERNET_WEBRTC)
            guest1Vm.sessionCoordinator.attachTransport(guest1Transport, TransportChannelKind.INTERNET_WEBRTC)
            guest2Vm.sessionCoordinator.attachTransport(guest2Transport, TransportChannelKind.INTERNET_WEBRTC)

            val preset = hostVm.registry.getPreset("crazy-eights")!!
            val roomCode = hostVm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 3)
            guest1Vm.sessionCoordinator.joinRoom(roomCode, hostPeerId = hostId, transportKind = TransportChannelKind.INTERNET_WEBRTC)
            guest2Vm.sessionCoordinator.joinRoom(roomCode, hostPeerId = hostId, transportKind = TransportChannelKind.INTERNET_WEBRTC)

            // 1. Eve cannot spoof Bob's PeerReady status or seat claim
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.PeerReady(
                    roomCode = roomCode,
                    peerId = guest1Id,
                    ready = true,
                    claimedSeatIndex = 1
                )
            )
            assertFalse("Spoofed PeerReady must be rejected", guest1Id in hostVm.sessionCoordinator.roomState.value.readyPeers)

            val seats = listOf(
                Seat(0, hostId, "Alice"),
                Seat(1, guest1Id, "Bob"),
                Seat(2, guest2Id, "Eve")
            )
            hostVm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            val matchId = (hostVm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId

            // 2. Eve cannot spoof LobbySync to hijack host authority
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.LobbySync(
                    matchId = "hijacked-match",
                    hostPeerId = guest2Id,
                    rulesetCode = com.cardgames.core.model.RulesetCodec.toShareCode(preset.defaultRuleset),
                    playTempo = PlayTempo.TURN_BASED,
                    fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
                    seats = seats,
                    spectators = emptyList()
                )
            )
            assertEquals("Host peer must remain Alice after spoofed LobbySync", hostId, guest1Vm.sessionCoordinator.roomState.value.hostPeerId)

            // 3. Eve cannot spoof SeatMove for Bob's seat (seat 1)
            var receivedHostMoves = 0
            hostVm.sessionCoordinator.onRemoteSeatMove = { _, _, _ -> receivedHostMoves++ }
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.SeatMove(
                    matchId = matchId,
                    sequenceNumber = 1,
                    seatIndex = 1,
                    encodedAction = "DRAW:1"
                )
            )
            assertEquals("Spoofed SeatMove for another player's seat must be rejected", 0, receivedHostMoves)

            // Authentic move from Bob for seat 1 IS accepted
            guest1Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.SeatMove(
                    matchId = matchId,
                    sequenceNumber = 2,
                    seatIndex = 1,
                    encodedAction = "DRAW:1"
                )
            )
            assertEquals("Authentic SeatMove from seat owner must be accepted", 1, receivedHostMoves)

            // 4. Eve cannot forge HostMigration to an unseated attacker or with stale term
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.HostMigration(
                    matchId = matchId,
                    newHostPeerId = "unseated-attacker",
                    term = 5
                )
            )
            assertEquals(hostId, guest1Vm.sessionCoordinator.roomState.value.hostPeerId)
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.HostMigration(
                    matchId = matchId,
                    newHostPeerId = guest2Id,
                    term = 0
                )
            )
            assertEquals(hostId, guest1Vm.sessionCoordinator.roomState.value.hostPeerId)
        } finally {
            hostDir.deleteRecursively()
            guest1Dir.deleteRecursively()
            guest2Dir.deleteRecursively()
        }
    }

    @Test
    fun importTurnCodeRejectsTamperedEd25519Signature() {
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        try {
            val preset = aliceVm.registry.getPreset("spades")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, bobVm.uiState.value.profile.publicKeyHex, "Bob"),
                Seat(2, "ai-2", "Bot 1", isAi = true),
                Seat(3, "ai-3", "Bot 2", isAi = true)
            )
            aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
            val validCode = aliceVm.exportCurrentTurnCode("Alice opened")
            assertNotNull(validCode)

            // Valid signed packet imports cleanly with verified checkmark
            val okNotice = bobVm.importTurnCode(validCode!!)
            assertNotNull("Valid signed turn packet must import cleanly", okNotice)
            assertTrue(okNotice!!.contains("✓"))

            // Tampering with the decoded packet while preserving Alice's signature must be rejected
            val decoded = MessageTurnCodec.decode(validCode)
            val tamperedPacket = decoded.copy(
                lastActionSummary = "TAMPERED_MOVE",
                signatureHex = decoded.signatureHex
            )
            val tamperedCode = MessageTurnCodec.encode(tamperedPacket)
            val rejected = bobVm.importTurnCode(tamperedCode)
            assertNull("Tampered signed turn packet must be rejected", rejected)
            assertTrue(
                "Rejection notice must explain invalid Ed25519 signature",
                bobVm.uiState.value.pendingInviteNotice?.contains("invalid Ed25519 signature") == true
            )
        } finally {
            aliceDir.deleteRecursively()
            bobDir.deleteRecursively()
        }
    }

    @Test
    fun localWebHostBlocksDnsRebindingAndCsrfAndTurnCachePrunesOldSnapshots() {
        // 1. Host header & Origin header validation helpers
        assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("127.0.0.1:8088"))
        assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("192.168.1.42:8088"))
        assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("10.0.0.5:8088"))
        assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("172.16.0.9:8088"))
        assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("localhost:8088"))
        assertFalse("Public domain Host header must be rejected (DNS rebinding)", LocalWebHostServer.isAllowedLocalHostHeader("evil.example.com:8088"))
        assertFalse("Public IP Host header must be rejected", LocalWebHostServer.isAllowedLocalHostHeader("8.8.8.8:8088"))
        assertFalse("172.32.x.x is public and must be rejected", LocalWebHostServer.isAllowedLocalHostHeader("172.32.0.1:8088"))

        assertTrue(LocalWebHostServer.isSameOriginAsHost("http://192.168.1.42:8088", "192.168.1.42:8088"))
        assertFalse("Cross-origin website must be rejected (CSRF)", LocalWebHostServer.isSameOriginAsHost("https://evil.example.com", "192.168.1.42:8088"))
        assertFalse("Null origin (sandboxed iframe) must be rejected", LocalWebHostServer.isSameOriginAsHost("null", "192.168.1.42:8088"))

        // 2. Live server rejects cross-origin POST /api/join with HTTP 403
        val startedLatch = CountDownLatch(1)
        var boundPort = -1
        val server = LocalWebHostServer(
            indexHtmlProvider = { "<html><body>CSRF Guard</body></html>".toByteArray(Charsets.UTF_8) },
            bridge = object : com.cardgames.app.network.CardWebHostBridge {
                override fun currentStateVersion(): Long = 1L
                override fun currentLobbySnapshot() = com.cardgames.app.network.CardWebLobbySnapshot(
                    hostDisplayName = "Host",
                    gameTitle = "Spades",
                    presetId = "spades",
                    fairPlayLabel = "Private Shuffling",
                    seats = emptyList()
                )
                override fun currentTableSnapshotForSeat(seatIndex: Int) = null
                override fun joinBrowserPlayer(displayName: String, existingToken: String?) =
                    com.cardgames.app.network.CardWebJoinResult(true, token = "tok", seatIndex = 1, displayName = displayName)
                override fun resolveSeatForToken(token: String) = null
                override fun submitBrowserPlayCards(token: String, cardIds: List<Int>) = com.cardgames.app.network.CardWebActionResult(true)
                override fun submitBrowserAction(token: String, actionId: String) = com.cardgames.app.network.CardWebActionResult(true)
            },
            joinPin = "1234"
        )
        server.start(
            preferredPort = 0,
            bindAddress = InetAddress.getByName("127.0.0.1"),
            onStarted = { p, _ ->
                boundPort = p
                startedLatch.countDown()
            }
        )
        try {
            assertTrue(startedLatch.await(5, TimeUnit.SECONDS))
            // Send raw HTTP request with spoofed Host (DNS rebinding) -> 403
            java.net.Socket("127.0.0.1", boundPort).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write("GET /api/health HTTP/1.1\r\nHost: evil.example.com\r\n\r\n".toByteArray())
                val respLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 on DNS rebinding Host, got: $respLine", respLine.contains("403"))
            }
            // A valid join (right PIN) fails only because of its cross-site Origin -> 403,
            // and the same request from the table's own origin succeeds.
            fun postJoin(origin: String): String = java.net.Socket("127.0.0.1", boundPort).use { sock ->
                sock.soTimeout = 3000
                val body = """{"name":"Eve","pin":"1234"}"""
                sock.getOutputStream().write(
                    ("POST /api/join HTTP/1.1\r\nHost: 127.0.0.1:$boundPort\r\nOrigin: $origin\r\n" +
                        "Content-Length: ${body.toByteArray().size}\r\n\r\n$body").toByteArray()
                )
                sock.getInputStream().bufferedReader().readLine()
            }
            val crossOrigin = postJoin("https://attacker.example")
            assertTrue("Expected 403 on cross-origin POST, got: $crossOrigin", crossOrigin.contains("403"))
            val sameOrigin = postJoin("http://127.0.0.1:$boundPort")
            assertTrue("Expected 200 on same-origin POST with the PIN, got: $sameOrigin", sameOrigin.contains("200"))
            // Send raw HTTP request with oversized Content-Length -> 413, negative Content-Length -> 400
            java.net.Socket("127.0.0.1", boundPort).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write(
                    "POST /api/join HTTP/1.1\r\nHost: 127.0.0.1:$boundPort\r\nContent-Length: 9999999\r\n\r\n".toByteArray()
                )
                val respLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 413 on oversized Content-Length, got: $respLine", respLine.contains("413"))
            }
            java.net.Socket("127.0.0.1", boundPort).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write(
                    "POST /api/join HTTP/1.1\r\nHost: 127.0.0.1:$boundPort\r\nContent-Length: -5\r\n\r\n".toByteArray()
                )
                val respLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 400 on negative Content-Length, got: $respLine", respLine.contains("400"))
            }
        } finally {
            server.stop()
        }

        // Oversized InviteLinkCodec URI (>16 KB) is rejected and control chars stripped
        assertNull(
            "Oversized InviteLink URI must be rejected",
            com.cardgames.core.model.InviteLinkCodec.decode("mcg://join?room=A7K9P2&rules=" + "a".repeat(20_000))
        )
        val cleanInvite = com.cardgames.core.model.InviteLinkCodec.decode("mcg://join?room=A7K9P2&preset=spades%0A%0D")
        assertEquals("spades", cleanInvite?.presetId)

        // 3. Cached MMS turn snapshots prune beyond 5 files and >24h old
        val turnsDir = Files.createTempDirectory("mcg_turns_prune").toFile()
        try {
            val now = 10_000_000_000L
            for (i in 1..8) {
                val f = java.io.File(turnsDir, "table_m_d$i.png")
                f.writeBytes(byteArrayOf(1, 2, 3))
                f.setLastModified(now - (i * 1000L))
            }
            val stale = java.io.File(turnsDir, "table_old.png")
            stale.writeBytes(byteArrayOf(1))
            stale.setLastModified(now - (48L * 60L * 60L * 1000L))

            com.cardgames.app.ui.MessageTurnShareHelper.pruneTurnSnapshotCache(turnsDir, maxFiles = 5, nowMs = now)
            val remaining = turnsDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            assertTrue("Cache must retain at most 5 newest snapshots", remaining.size == 5)
            assertFalse("Stale 48h snapshot must be pruned", "table_old.png" in remaining)
        } finally {
            turnsDir.deleteRecursively()
        }
    }

    @Test
    fun round5BlocksTurnSignatureStrippingAndSanitizesBeaconsAndPublicRooms() {
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        try {
            val preset = aliceVm.registry.getPreset("spades")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, bobVm.uiState.value.profile.publicKeyHex, "Bob"),
                Seat(2, "ai-2", "Bot 1", isAi = true),
                Seat(3, "ai-3", "Bot 2", isAi = true)
            )
            aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
            val validCode = aliceVm.exportCurrentTurnCode("Alice opened")!!
            val decoded = MessageTurnCodec.decode(validCode)

            // 1. Signature-stripping downgrade (clearing signatureHex while keeping Ed25519 senderPeerId) MUST be rejected
            val strippedPacket = decoded.copy(lastActionSummary = "FORGED", signatureHex = "")
            val strippedCode = MessageTurnCodec.encode(strippedPacket)
            assertNull("Stripped-signature turn packet from Ed25519 sender must be rejected", bobVm.importTurnCode(strippedCode))

            // 2. LobbyBeaconCodec & RemoteRelayTransport.parsePublicRoomsJson strip control chars and cap room count
            val parsedBeacon = com.cardgames.app.network.LobbyBeaconCodec.parse("MCG|Evil\n\r\u0007Host|spades\t|4")
            assertEquals("EvilHost", parsedBeacon.hostName)
            assertEquals("spades", parsedBeacon.presetId)

            val hugeRoomsArr = JSONArray()
            repeat(250) { i ->
                hugeRoomsArr.put(
                    JSONObject()
                        .put("room", "RM${i.toString().padStart(4, '0')}")
                        .put("hostName", "Host\n\r$i")
                        .put("players", 999)
                        .put("topology", "invalid")
                )
            }
            val parsedRooms = com.cardgames.app.network.RemoteRelayTransport.parsePublicRoomsJson(
                JSONObject().put("rooms", hugeRoomsArr).toString()
            )
            assertEquals("Public room list must be capped at 200 entries", 200, parsedRooms.size)
            assertEquals("Host0", parsedRooms.first().hostName)
            assertEquals(32, parsedRooms.first().currentPlayers)
            assertNull("Invalid topology must be filtered out", parsedRooms.first().topology)

            // 3. PeerChannelCrypto rejects invalid/oversized remote ECDH key bytes
            val localKp = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            val oversizedB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(300) { 1 })
            try {
                com.cardgames.app.network.PeerChannelCrypto.deriveSharedAesKey(localKp.private, oversizedB64, "a", "b")
                fail("Expected oversized remote ECDH key to throw")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        } finally {
            aliceDir.deleteRecursively()
            bobDir.deleteRecursively()
        }
    }

    @Test
    fun round6BlocksMaliciousJoinInvitesAndDirectPeerLinkCandidateFlood() {
        val (vm, dir) = newViewModel("SafeJoin")
        try {
            // 1. MCGJ2 invites targeting public phishing URLs or non-local LAN/USB hosts are rejected
            val phishInvite = com.cardgames.core.model.JoinInviteCodec.JoinInvite(
                channel = com.cardgames.core.model.JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST,
                webUrl = "https://evil-phishing.example.com/steal"
            )
            assertNull("Non-local Web Host invite URL must be rejected", vm.applyJoinInvite(phishInvite))

            val ssrfLanInvite = com.cardgames.core.model.JoinInviteCodec.JoinInvite(
                channel = com.cardgames.core.model.JoinInviteCodec.JoinChannel.LOCAL_LAN,
                lanHost = "evil.attacker.example",
                lanPort = 443
            )
            assertNull("Public DNS LAN invite host must be rejected", vm.applyJoinInvite(ssrfLanInvite))

            val ssrfUsbInvite = com.cardgames.core.model.JoinInviteCodec.JoinInvite(
                channel = com.cardgames.core.model.JoinInviteCodec.JoinChannel.USB_DIRECT,
                lanHost = "8.8.8.8",
                lanPort = 41929
            )
            assertNull("Public IP USB invite host must be rejected", vm.applyJoinInvite(ssrfUsbInvite))

            val okLanWebInvite = com.cardgames.core.model.JoinInviteCodec.JoinInvite(
                channel = com.cardgames.core.model.JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST,
                webUrl = "http://192.168.1.25:8088/?pin=4829"
            )
            assertNotNull("Valid private LAN Web Host invite must succeed", vm.applyJoinInvite(okLanWebInvite))

            // 2. DirectPeerLink caps candidates to 8 and rejects DNS hostnames in MCG2 tokens
            val kp = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            val link = com.cardgames.app.network.DirectPeerLink(
                localPeerId = "peer-local",
                localKeyPair = kp,
                stunUrls = emptyList(),
                onPeerConnected = {},
                onPeerDisconnected = {},
                onMessage = { _, _ -> }
            )
            try {
                val floodToken = link.encodeToken(
                    com.cardgames.app.network.DirectPeerLink.InvitePayload(
                        peerId = "peer-remote",
                        type = "offer",
                        publicKeyEncoded = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(kp),
                        udpCandidates = listOf("dns-leak.evil.example:9999") + (1..20).map { "192.168.1.$it:5000" },
                        tcpCandidates = listOf("evil.example:443") + (1..20).map { "10.0.0.$it:6000" },
                        nonce = "abcd1234"
                    )
                )
                val decoded = link.decodeToken(floodToken)
                assertTrue("UDP candidates must be capped <= 8", decoded.udpCandidates.size <= 8)
                assertTrue("TCP candidates must be capped <= 8", decoded.tcpCandidates.size <= 8)
                assertFalse("DNS hostnames must be stripped from UDP candidates", decoded.udpCandidates.any { it.contains("evil") })
                assertFalse("DNS hostnames must be stripped from TCP candidates", decoded.tcpCandidates.any { it.contains("evil") })

                // STUN response with bad magic cookie must be rejected
                val badStun = ByteArray(20)
                badStun[0] = 0x01; badStun[1] = 0x01 // STUN Binding Success
                badStun[4] = 0x00 // Wrong magic cookie
                val txId = ByteArray(12) { 7 }
                System.arraycopy(txId, 0, badStun, 8, 12)
                assertNull("STUN response with invalid magic cookie must be rejected", link.parseStunBindingResponse(badStun, 20, txId))
            } finally {
                link.closeAll()
            }

            // 3. NFC HCE rejects mismatched AID on SELECT and caps payloads at 32 KB
            try {
                NfcHcePayloadStore.setPayloadText("X".repeat(NfcHcePayloadStore.MAX_HCE_PAYLOAD_BYTES + 10))
                assertTrue("Oversized NFC HCE payload (>32 KB) must be rejected", NfcHcePayloadStore.activePayload.isEmpty())

                NfcHcePayloadStore.setPayloadText("mcg://join?data=MCGJ2:VALID")
                val hce = CardGamesNfcHceService()
                val wrongAid = byteArrayOf(0xF0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01)
                val wrongSelect = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, wrongAid.size.toByte()) + wrongAid
                val wrongResp = hce.processCommandApdu(wrongSelect, null)
                assertEquals("Mismatched AID must return 6A82", 0x6A.toByte(), wrongResp[0])
                assertEquals("Mismatched AID must return 6A82", 0x82.toByte(), wrongResp[1])

                val rightAid = NfcHcePayloadStore.AID_BYTES
                val rightSelect = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, rightAid.size.toByte()) + rightAid
                val rightResp = hce.processCommandApdu(rightSelect, null)
                assertEquals("Matching AID must return 9000", 0x90.toByte(), rightResp[rightResp.size - 2])
                assertEquals("Matching AID must return 9000", 0x00.toByte(), rightResp[rightResp.size - 1])
            } finally {
                NfcHcePayloadStore.clear()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun round15BlocksPrefixAndUserinfoPhishingUrlsAndStrictHostOriginChecks() {
        val (vm, dir) = newViewModel("StrictHost")
        try {
            // 1. Prefix-spoofed and userinfo-spoofed phishing URLs MUST be rejected
            val badUrls = listOf(
                "http://192.168.evil.com/",
                "http://10.attacker.com:8088/",
                "http://172.16.phishing.example/",
                "http://10.0.0.1@evil.com:8088/",
                "http://192.168.1.999:8088/",
                "http://172.32.0.1:8088/",
                "javascript:alert(1)"
            )
            for (u in badUrls) {
                assertFalse("Phishing/invalid URL must be rejected: $u", vm.isLocalLanWebHostUrl(u))
                assertNull(
                    "LOCAL_WEB_HOST invite with spoofed URL must be rejected: $u",
                    vm.applyJoinInvite(
                        com.cardgames.core.model.JoinInviteCodec.JoinInvite(
                            channel = com.cardgames.core.model.JoinInviteCodec.JoinChannel.LOCAL_WEB_HOST,
                            webUrl = u
                        )
                    )
                )
            }

            // Valid private/loopback LAN URLs continue to work
            val goodUrls = listOf(
                "http://192.168.1.42:8088/?pin=1234",
                "http://10.0.0.5:8088",
                "http://172.20.10.2:8088",
                "http://127.0.0.1:8088",
                "http://localhost:8088"
            )
            for (u in goodUrls) {
                assertTrue("Valid LAN URL must be accepted: $u", vm.isLocalLanWebHostUrl(u))
            }

            // 2. LocalWebHostServer strict host & origin validation
            assertFalse(LocalWebHostServer.isAllowedLocalHostHeader("192.168.1.999:8088"))
            assertFalse(LocalWebHostServer.isAllowedLocalHostHeader("10.1:8088"))
            assertFalse(LocalWebHostServer.isAllowedLocalHostHeader("fddeadbeef"))
            assertFalse(LocalWebHostServer.isAllowedLocalHostHeader("10.0.0.1@evil.com"))
            assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("192.168.1.42:8088"))
            assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("[fe80::1]:8088"))
            assertTrue(LocalWebHostServer.isAllowedLocalHostHeader("table-host.local:8088"))

            // Missing Host header must NOT allow cross-port local Origin CSRF
            assertFalse(LocalWebHostServer.isSameOriginAsHost("http://127.0.0.1:9999", null, serverPort = 8088))
            assertTrue(LocalWebHostServer.isSameOriginAsHost("http://127.0.0.1:8088", null, serverPort = 8088))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun round16HardensIdentitySyncLiveHostMigrationPeerHelloRelayUrlAndWireCodec() {
        val (hostVm, hostDir) = newViewModel("Alice")
        val (guest1Vm, guest1Dir) = newViewModel("Bob")
        val (guest2Vm, guest2Dir) = newViewModel("Eve")
        try {
            // 1. Key rotation & eraseAllLocalData MUST update sessionCoordinator.localPeerId immediately
            val beforeKey = hostVm.uiState.value.profile.publicKeyHex
            assertEquals(beforeKey, hostVm.sessionCoordinator.localPeerId)
            hostVm.rotateIdentityKey()
            val rotatedKey = hostVm.uiState.value.profile.publicKeyHex
            assertNotEquals(beforeKey, rotatedKey)
            assertEquals("sessionCoordinator must adopt rotated Ed25519 key", rotatedKey, hostVm.sessionCoordinator.localPeerId)

            val (wipeVm, wipeDir) = newViewModel("ToWipe")
            try {
                val oldWipeKey = wipeVm.uiState.value.profile.publicKeyHex
                wipeVm.eraseAllLocalData()
                assertNotEquals(oldWipeKey, wipeVm.uiState.value.profile.publicKeyHex)
                assertEquals(
                    "sessionCoordinator must adopt fresh key after eraseAllLocalData",
                    wipeVm.uiState.value.profile.publicKeyHex,
                    wipeVm.sessionCoordinator.localPeerId
                )
                assertEquals("Player", wipeVm.sessionCoordinator.profile.displayName)
                assertNull(wipeVm.uiState.value.lastTurnMessageCode)
            } finally {
                wipeDir.deleteRecursively()
            }

            // 2. Live-host HostMigration hijack & out-of-order failover & PeerHello spoofing & spectator votes
            val hub = InMemoryTransportHub()
            val hostId = hostVm.uiState.value.profile.publicKeyHex
            val guest1Id = guest1Vm.uiState.value.profile.publicKeyHex
            val guest2Id = guest2Vm.uiState.value.profile.publicKeyHex
            val specId = "spec-peer-16"

            val hostTransport = hub.createTransport(hostId)
            val guest1Transport = hub.createTransport(guest1Id)
            val guest2Transport = hub.createTransport(guest2Id)
            val specTransport = hub.createTransport(specId)

            hostVm.sessionCoordinator.attachTransport(hostTransport, TransportChannelKind.INTERNET_WEBRTC)
            guest1Vm.sessionCoordinator.attachTransport(guest1Transport, TransportChannelKind.INTERNET_WEBRTC)
            guest2Vm.sessionCoordinator.attachTransport(guest2Transport, TransportChannelKind.INTERNET_WEBRTC)

            val preset = hostVm.registry.getPreset("spades")!!
            val code = hostVm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 3)
            guest1Vm.sessionCoordinator.joinRoom(code, hostPeerId = hostId)
            guest2Vm.sessionCoordinator.joinRoom(code, hostPeerId = hostId)

            // Spoofed PeerHello claiming another peer's ID MUST be dropped
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.PeerHello(code, peerId = guest1Id, displayName = "ImposterBob")
            )
            assertEquals("Bob", hostVm.sessionCoordinator.roomState.value.connectedPeers[guest1Id])

            val seats = listOf(Seat(0, hostId, "Alice"), Seat(1, guest1Id, "Bob"), Seat(2, guest2Id, "Eve"))
            hostVm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            val matchId = (hostVm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId

            // Seated guest Eve CANNOT hijack Host authority while Alice is still connected!
            guest2Transport.broadcast(
                com.cardgames.core.protocol.TableMessage.HostMigration(matchId, newHostPeerId = guest2Id, term = 99)
            )
            assertEquals("Live host must not be hijacked at Alice", hostId, hostVm.sessionCoordinator.roomState.value.hostPeerId)
            assertEquals("Live host must not be hijacked at Bob", hostId, guest1Vm.sessionCoordinator.roomState.value.hostPeerId)

            // Spectator CANNOT register a house-rule proposal or vote
            specTransport.broadcast(
                com.cardgames.core.protocol.TableMessage.PeerHello(code, peerId = specId, displayName = "Watcher", isSpectator = true)
            )
            specTransport.broadcast(
                com.cardgames.core.protocol.TableMessage.HouseRuleProposal("spec-p1", "nilPoints", "200", specId)
            )
            assertTrue(
                "Spectator proposal must be ignored",
                hostVm.sessionCoordinator.roomState.value.activeRuleProposals.none { it.proposalId == "spec-p1" }
            )

            // Votes follow the current Seat assignment: when Bob's Seat goes to Carol, his earlier vote
            // stops counting, so one Seat never casts two votes on the same proposal.
            val pid = hostVm.sessionCoordinator.proposeHouseRule("nilPoints", "150")
            val pidDigest = hostVm.sessionCoordinator.roomState.value.activeRuleProposals.first { it.proposalId == pid }.digestHex
            // Every ballot from another device is signed, as a real client's is.
            fun signedVote(voter: com.cardgames.core.model.PlayerProfile, approve: Boolean) =
                com.cardgames.core.protocol.TableMessage.HouseRuleVote(
                    pid, voter.publicKeyHex, approve = approve,
                    signatureHex = com.cardgames.core.protocol.HouseRuleAuth.signVote(voter, pid, approve, pidDigest, 1),
                    proposalDigestHex = pidDigest, revision = 1
                )
            guest1Transport.broadcast(signedVote(guest1Vm.uiState.value.profile, approve = false))
            val carolProfile = com.cardgames.core.crypto.Ed25519.createProfile("Carol")
            val carolId = carolProfile.publicKeyHex
            val carolTransport = hub.createTransport(carolId)
            hostVm.sessionCoordinator.updateActiveMatchContext(
                matchId, listOf(Seat(0, hostId, "Alice"), Seat(1, carolId, "Carol"), Seat(2, guest2Id, "Eve"))
            )
            carolTransport.broadcast(signedVote(carolProfile, approve = false))
            assertNull(
                "Bob's vote no longer counts once his Seat is Carol's",
                hostVm.sessionCoordinator.roomState.value.activeRuleProposals.first { it.proposalId == pid }.approved
            )
            guest2Transport.broadcast(signedVote(guest2Vm.uiState.value.profile, approve = false))
            assertEquals(false, hostVm.sessionCoordinator.roomState.value.activeRuleProposals.first { it.proposalId == pid }.approved)
            hostVm.sessionCoordinator.updateActiveMatchContext(matchId, seats)

            // 3. NetworkSettings.isInsecureRemoteRelayUrl blocks prefix/userinfo bypasses & RemoteRelayTransport enforces it
            assertTrue(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://10.evil.com/ws"))
            assertTrue(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://192.168.attacker.example/ws"))
            assertTrue(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://10.0.0.1@evil.com/ws"))
            assertFalse(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("ws://127.0.0.1:8080/ws"))
            assertFalse(com.cardgames.app.network.NetworkSettings.isInsecureRemoteRelayUrl("wss://10.evil.com/ws"))

            var relayError: String? = null
            com.cardgames.app.network.RemoteRelayTransport.fetchPublicRooms(
                settings = com.cardgames.app.network.NetworkSettings(signalingServerUrl = "ws://10.evil.com/ws"),
                onResult = { fail("Insecure remote relay must not fetch public rooms") },
                onError = { relayError = it }
            )
            assertNotNull("Expected fetchPublicRooms to reject insecure remote ws:// URL", relayError)

            // 4. WireCodec rejects oversized payloads and caps legacy JSON arrays
            try {
                com.cardgames.app.network.WireCodec.decode(ByteArray(com.cardgames.app.network.WireCodec.MAX_WIRE_MESSAGE_BYTES + 1))
                fail("Expected WireCodec.decode to reject >2 MB message")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        } finally {
            hostDir.deleteRecursively()
            guest1Dir.deleteRecursively()
            guest2Dir.deleteRecursively()
        }
    }

    @Test
    fun round17BlocksSpectatorResyncDealSeedLeakAndMalformedDirectTokens() {
        val (hostVm, hostDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        try {
            val hub = InMemoryTransportHub()
            val hostId = hostVm.uiState.value.profile.publicKeyHex
            val bobId = bobVm.uiState.value.profile.publicKeyHex
            val specId = "spectator-peer-17"
            val outsiderId = "outsider-peer-17"

            val hostTransport = hub.createTransport(hostId)
            val bobTransport = hub.createTransport(bobId)
            val specTransport = hub.createTransport(specId)
            val outsiderTransport = hub.createTransport(outsiderId)

            var specReceivedResync = false
            var outsiderReceivedResync = false
            var bobReceivedResync = false
            var specView: com.cardgames.core.protocol.TableMessage.SeatView? = null
            var bobView: com.cardgames.core.protocol.TableMessage.SeatView? = null
            specTransport.setMessageListener { _, msg ->
                if (msg is com.cardgames.core.protocol.TableMessage.ResyncState) specReceivedResync = true
                if (msg is com.cardgames.core.protocol.TableMessage.SeatView) specView = msg
            }
            outsiderTransport.setMessageListener { _, msg -> if (msg is com.cardgames.core.protocol.TableMessage.ResyncState) outsiderReceivedResync = true }
            bobVm.sessionCoordinator.attachTransport(bobTransport, TransportChannelKind.INTERNET_WEBRTC)
            bobVm.sessionCoordinator.onResyncStateReceived = { bobReceivedResync = true }
            val bobOnView = bobVm.sessionCoordinator.onSeatViewReceived
            bobVm.sessionCoordinator.onSeatViewReceived = { bobView = it; bobOnView(it) }

            hostVm.sessionCoordinator.attachTransport(hostTransport, TransportChannelKind.INTERNET_WEBRTC)
            val preset = hostVm.registry.getPreset("spades")!!
            val code = hostVm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 4)
            bobVm.sessionCoordinator.joinRoom(code, hostPeerId = hostId)
            specTransport.sendToPeer(hostId, com.cardgames.core.protocol.TableMessage.PeerHello(code, specId, "Watcher", isSpectator = true))

            val seats = listOf(
                Seat(0, hostId, "Alice"),
                Seat(1, bobId, "Bob"),
                Seat(2, "ai-2", "Bot 1", isAi = true),
                Seat(3, "ai-3", "Bot 2", isAi = true)
            )
            hostVm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            val matchId = (hostVm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId

            // 1. Spectator & unseated outsider MUST NOT receive ResyncState (which contains dealSeed!)
            // The match start already sent the Spectator a view; the resync must send a fresh one.
            specView = null
            specTransport.sendToPeer(hostId, com.cardgames.core.protocol.TableMessage.ResyncRequest(matchId, specId, "Watcher"))
            val resyncedSpecView = requireNotNull(specView) { "the Spectator's resync must answer with a Seat View" }
            specTransport.sendToPeer(hostId, com.cardgames.core.protocol.TableMessage.ResyncRequest("", specId, "Watcher"))
            outsiderTransport.sendToPeer(hostId, com.cardgames.core.protocol.TableMessage.ResyncRequest(matchId, outsiderId, "Eve"))
            assertFalse("Spectator must NEVER receive ResyncState with dealSeed", specReceivedResync)
            assertFalse("Unseated outsider must NEVER receive ResyncState with dealSeed", outsiderReceivedResync)

            // A Spectator gets the table as a Spectator sees it: no hand at all.
            val spec = com.cardgames.core.protocol.SeatViewCodec.decode(resyncedSpecView.view)
            assertTrue(spec.isSpectatorView)
            assertTrue(spec.handCards.isEmpty())

            // 2. Seated human player Bob gets a Seat View of his own Seat on reconnect, never the deal itself
            bobView = null
            bobVm.sessionCoordinator.requestResync(matchId)
            assertFalse("Nobody receives ResyncState any more", bobReceivedResync)
            val view = requireNotNull(bobView) { "Seated human player must receive a Seat View on reconnect" }
            assertEquals(1, view.seatIndex)
            val bobTable = (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            assertTrue(bobTable.isSeatViewMirror)
            assertEquals(0L, bobTable.currentDealSeed())

            // 3. DirectPeerLink rejects self-loopback or short-nonce MCG2 tokens
            val kp = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            val link = com.cardgames.app.network.DirectPeerLink(
                localPeerId = "peer-self",
                localKeyPair = kp,
                stunUrls = emptyList(),
                onPeerConnected = {},
                onPeerDisconnected = {},
                onMessage = { _, _ -> }
            )
            try {
                val selfToken = link.encodeToken(
                    com.cardgames.app.network.DirectPeerLink.InvitePayload(
                        peerId = "peer-self",
                        type = "offer",
                        publicKeyEncoded = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(kp),
                        udpCandidates = emptyList(),
                        tcpCandidates = emptyList(),
                        nonce = "12345678"
                    )
                )
                try {
                    link.decodeToken(selfToken)
                    fail("Expected self-loopback MCG2 token to be rejected")
                } catch (_: IllegalArgumentException) {
                    // Expected
                }

                val shortNonceToken = link.encodeToken(
                    com.cardgames.app.network.DirectPeerLink.InvitePayload(
                        peerId = "peer-other",
                        type = "offer",
                        publicKeyEncoded = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(kp),
                        udpCandidates = emptyList(),
                        tcpCandidates = emptyList(),
                        nonce = "abc"
                    )
                )
                try {
                    link.decodeToken(shortNonceToken)
                    fail("Expected short-nonce MCG2 token to be rejected")
                } catch (_: IllegalArgumentException) {
                    // Expected
                }
            } finally {
                link.closeAll()
            }
        } finally {
            hostDir.deleteRecursively()
            bobDir.deleteRecursively()
        }
    }

    @Test
    fun round18RelayReplayRejectionKeyPinningWebHeaderTokenAndBoundedPersistence() {
        // 1. RemoteRelayTransport: replay protection + forged frame non-poisoning + key overwrite & reflection block
        val alice = com.cardgames.core.crypto.Ed25519.createProfile("Alice")
        val bob = com.cardgames.core.crypto.Ed25519.createProfile("Bob")
        val aliceTransport = com.cardgames.app.network.RemoteRelayTransport(
            localPeerId = alice.publicKeyHex,
            localPrivateKeyHex = alice.privateKeyHex
        )
        val received = mutableListOf<com.cardgames.core.protocol.TableMessage>()
        aliceTransport.setMessageListener { _, msg -> received += msg }

        try {
            // Establish authenticated session with Bob
            val bobKp = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            val bobPub = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(bobKp)
            val validSig = com.cardgames.app.network.PeerChannelCrypto.signKeyExchange(
                roomCode = "",
                senderPeerId = bob.publicKeyHex,
                targetPeerId = alice.publicKeyHex,
                senderEphemeralPubEncoded = bobPub,
                senderPrivateKeyHex = bob.privateKeyHex
            )
            aliceTransport.handleRelayPayload(
                bob.publicKeyHex,
                org.json.JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", bobPub).put("sig", validSig)
            )
            val initialSafetyCode = aliceTransport.safetyCodeForPeer(bob.publicKeyHex)
            assertNotNull(initialSafetyCode)

            // Unauthenticated key replacement on an already-authenticated peer must be rejected
            val rogueKp = com.cardgames.app.network.PeerChannelCrypto.generateEphemeralKeyPair()
            val roguePub = com.cardgames.app.network.PeerChannelCrypto.encodePublicKey(rogueKp)
            aliceTransport.handleRelayPayload(
                bob.publicKeyHex,
                org.json.JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", roguePub)
            )
            assertEquals("Safety code must not change on unauthenticated kx overwrite", initialSafetyCode, aliceTransport.safetyCodeForPeer(bob.publicKeyHex))

            // Unauthenticated legacy peer: once established, unsolicited second kx must be rejected
            val legacyTransport = com.cardgames.app.network.RemoteRelayTransport(localPeerId = "peer-local")
            try {
                legacyTransport.handleRelayPayload(
                    "peer-legacy",
                    org.json.JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", bobPub)
                )
                val legacyCode = legacyTransport.safetyCodeForPeer("peer-legacy")
                assertNotNull(legacyCode)
                legacyTransport.handleRelayPayload(
                    "peer-legacy",
                    org.json.JSONObject().put("mcg_relay", true).put("k", "kx").put("pub", roguePub)
                )
                assertEquals("Legacy peer key must remain pinned until disconnect", legacyCode, legacyTransport.safetyCodeForPeer("peer-legacy"))
            } finally {
                legacyTransport.closeAll()
            }

            // Build a genuinely encrypted relay data frame from Bob -> Alice using msgId = 42
            val alicePub = aliceTransport.currentLocalPubKeyEncoded
            val sharedKey = com.cardgames.app.network.PeerChannelCrypto.deriveSharedAesKey(
                localPrivateKey = bobKp.private,
                remotePublicKeyEncoded = alicePub,
                peerIdA = bob.publicKeyHex,
                peerIdB = alice.publicKeyHex
            )
            val hello = com.cardgames.core.protocol.TableMessage.PeerHello("R1", bob.publicKeyHex, "Bob")
            val ct = com.cardgames.app.network.PeerChannelCrypto.encrypt(
                sharedKey,
                com.cardgames.app.network.WireCodec.encode(hello),
                com.cardgames.app.network.RemoteRelayTransport.relayDataAad(bob.publicKeyHex, alice.publicKeyHex, 42)
            )
            val b64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ct)

            // First, an attacker sends a forged ciphertext with msgId = 42: must be rejected WITHOUT poisoning msgId 42
            val badB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(ct.size) { 0x5A })
            aliceTransport.handleRelayPayload(
                bob.publicKeyHex,
                org.json.JSONObject().put("mcg_relay", true).put("k", "d").put("id", 42).put("i", 0).put("n", 1).put("b", badB64)
            )
            assertEquals(0, received.size)

            // Relay tampering envelope "id" from 42 to 43 must fail GCM AAD authentication (S11/S12)
            aliceTransport.handleRelayPayload(
                bob.publicKeyHex,
                org.json.JSONObject().put("mcg_relay", true).put("k", "d").put("id", 43).put("i", 0).put("n", 1).put("b", b64)
            )
            assertEquals("Tampered msgId envelope must fail GCM AAD authentication", 0, received.size)

            // Genuine msgId = 42 succeeds once
            val validDataFrame = org.json.JSONObject().put("mcg_relay", true).put("k", "d").put("id", 42).put("i", 0).put("n", 1).put("b", b64)
            aliceTransport.handleRelayPayload(bob.publicKeyHex, validDataFrame)
            assertEquals(1, received.size)

            // Replaying the exact same msgId = 42 ciphertext must be dropped
            aliceTransport.handleRelayPayload(bob.publicKeyHex, validDataFrame)
            assertEquals("Replayed relay message must be dropped", 1, received.size)
        } finally {
            aliceTransport.closeAll()
        }

        // 2. LocalWebHostServer accepts X-MCG-Token header on /api/action without token in JSON body
        var lastTokenSeen = ""
        val bridge = object : com.cardgames.app.network.CardWebHostBridge {
            override fun currentStateVersion() = 1L
            override fun currentLobbySnapshot() = com.cardgames.app.network.CardWebLobbySnapshot(
                hostDisplayName = "Host", gameTitle = "Spades", presetId = "spades",
                fairPlayLabel = "Host-Dealt", seats = emptyList()
            )
            override fun currentTableSnapshotForSeat(seatIndex: Int) = null
            override fun joinBrowserPlayer(displayName: String, existingToken: String?) =
                com.cardgames.app.network.CardWebJoinResult(true, token = "hdr-tok", seatIndex = 1, displayName = displayName)
            override fun resolveSeatForToken(token: String) = if (token == "hdr-tok") 1 to "WebGuest" else null
            override fun submitBrowserPlayCards(token: String, cardIds: List<Int>): com.cardgames.app.network.CardWebActionResult {
                lastTokenSeen = token
                return com.cardgames.app.network.CardWebActionResult(token == "hdr-tok")
            }
            override fun submitBrowserAction(token: String, actionId: String): com.cardgames.app.network.CardWebActionResult {
                lastTokenSeen = token
                return com.cardgames.app.network.CardWebActionResult(token == "hdr-tok")
            }
        }
        val server = com.cardgames.app.network.LocalWebHostServer(
            indexHtmlProvider = { "<html>ok</html>".toByteArray() },
            bridge = bridge,
            joinPin = "1234"
        )
        val started = CountDownLatch(1)
        var boundPort = -1
        server.start(preferredPort = 0, bindAddress = java.net.InetAddress.getByName("127.0.0.1"), onStarted = { p, _ ->
            boundPort = p
            started.countDown()
        })
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val conn = URL("http://127.0.0.1:$boundPort/api/action").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("X-MCG-Token", "hdr-tok")
            conn.outputStream.use { it.write("""{"actionId":"DRAW"}""".toByteArray(Charsets.UTF_8)) }
            assertEquals(200, conn.responseCode)
            assertEquals("hdr-tok", lastTokenSeen)
        } finally {
            server.stop()
        }

        // 3. LocalPersistenceRepository rejects oversized corrupted ui_prefs.json (> 256 KB) cleanly
        val storeDir = java.nio.file.Files.createTempDirectory("mcg-r18-store").toFile()
        try {
            val repo = com.cardgames.app.data.LocalPersistenceRepository(storeDir)
            val prefsFile = java.io.File(storeDir, "ui_prefs.json")
            // A small valid object loads its non-default value...
            prefsFile.writeText("""{"themeMode":"DARK"}""")
            assertEquals(com.cardgames.app.data.AppThemeMode.DARK, repo.loadUiPreferences().themeMode)
            // ...and the same valid object padded past the limit is refused, not parsed.
            prefsFile.writeText("""{"themeMode":"DARK","pad":"${"a".repeat(300 * 1024)}"}""")
            assertEquals(com.cardgames.app.data.UiPreferences(), repo.loadUiPreferences())
        } finally {
            storeDir.deleteRecursively()
        }
    }

    @Test
    fun codeRabbitSecurityAndIntegrityRegressions() {
        // 1. UTF-8 multi-byte LobbyBeaconCodec encoding stays strictly <= 63 UTF-8 bytes (#22)
        val unicodeName = "🃏プレイヤー🎉🔥".repeat(5)
        val beacon = com.cardgames.app.network.LobbyBeaconCodec.encode(unicodeName, "hanafuda-koi-koi", 4, "AB12CD")
        assertTrue(
            "Beacon UTF-8 byte length must be <= 63, was ${beacon.toByteArray(Charsets.UTF_8).size}",
            beacon.toByteArray(Charsets.UTF_8).size <= 63
        )
        val parsedBeacon = com.cardgames.app.network.LobbyBeaconCodec.parse(beacon)
        assertEquals("AB12CD", parsedBeacon.roomCode)
        assertEquals(4, parsedBeacon.maxPlayers)

        // 2. PeerReady cannot steal another peer's claimed seat (#24) & SeatMove cannot spoof another seat (#13)
        val hostProfile = com.cardgames.core.crypto.Ed25519.createProfile("Host")
        val guestA = com.cardgames.core.crypto.Ed25519.createProfile("GuestA")
        val guestB = com.cardgames.core.crypto.Ed25519.createProfile("GuestB")
        val coord = com.cardgames.app.network.MultiplayerSessionCoordinator(hostProfile)
        val transport = object : com.cardgames.core.protocol.PeerTransport {
            override val localPeerId = hostProfile.publicKeyHex
            var listener: ((String, com.cardgames.core.protocol.TableMessage) -> Unit)? = null
            override fun sendToPeer(targetPeerId: String, message: com.cardgames.core.protocol.TableMessage) = Unit
            override fun broadcast(message: com.cardgames.core.protocol.TableMessage) = Unit
            override fun setMessageListener(listener: (String, com.cardgames.core.protocol.TableMessage) -> Unit) {
                this.listener = listener
            }
            override fun connectedPeerIds(): Set<String> = setOf(guestA.publicKeyHex, guestB.publicKeyHex)
        }
        coord.attachTransport(transport, com.cardgames.app.network.TransportChannelKind.LOCAL_LAN)
        val registry = com.cardgames.core.families.DefaultFamilyRegistry.create()
        val spades = registry.getPreset("spades")!!
        val code = coord.hostRoom(spades, spades.defaultRuleset, 4, com.cardgames.app.network.TransportChannelKind.LOCAL_LAN)
        transport.listener?.invoke(guestA.publicKeyHex, com.cardgames.core.protocol.TableMessage.PeerHello(code, guestA.publicKeyHex, "GuestA"))
        transport.listener?.invoke(guestB.publicKeyHex, com.cardgames.core.protocol.TableMessage.PeerHello(code, guestB.publicKeyHex, "GuestB"))
        transport.listener?.invoke(guestA.publicKeyHex, com.cardgames.core.protocol.TableMessage.PeerReady(code, guestA.publicKeyHex, true, claimedSeatIndex = 1))
        assertEquals(guestA.publicKeyHex, coord.roomState.value.claimedSeats[1])
        // GuestB attempts to steal seat 1 — must be rejected!
        transport.listener?.invoke(guestB.publicKeyHex, com.cardgames.core.protocol.TableMessage.PeerReady(code, guestB.publicKeyHex, true, claimedSeatIndex = 1))
        assertEquals("Seat 1 must remain owned by GuestA", guestA.publicKeyHex, coord.roomState.value.claimedSeats[1])
        // Out-of-bounds seat claim must be rejected
        transport.listener?.invoke(guestB.publicKeyHex, com.cardgames.core.protocol.TableMessage.PeerReady(code, guestB.publicKeyHex, true, claimedSeatIndex = 99))
        assertNull(coord.roomState.value.claimedSeats[99])

        // SeatMove seat-spoofing check (#13, S07)
        val deliveredMoves = mutableListOf<String>()
        coord.onRemoteSeatMove = { _, _, encoded -> deliveredMoves += encoded }
        coord.updateActiveMatchContext(
            "m-spoof",
            listOf(
                Seat(0, hostProfile.publicKeyHex, "Host"),
                Seat(1, guestA.publicKeyHex, "GuestA"),
                Seat(2, guestB.publicKeyHex, "GuestB")
            )
        )
        // GuestA owns seat 1 but encodes ACT:0:PASS targeting host seat 0 — must be dropped!
        transport.listener?.invoke(
            guestA.publicKeyHex,
            com.cardgames.core.protocol.TableMessage.SeatMove("m-spoof", seatIndex = 1, encodedAction = "ACT:0:PASS", sequenceNumber = 1)
        )
        assertTrue("Spoofed seat in encodedAction must be dropped", deliveredMoves.isEmpty())
        // Genuine seat 1 move is accepted
        transport.listener?.invoke(
            guestA.publicKeyHex,
            com.cardgames.core.protocol.TableMessage.SeatMove("m-spoof", seatIndex = 1, encodedAction = "ACT:1:PASS", sequenceNumber = 2)
        )
        assertEquals(listOf("ACT:1:PASS"), deliveredMoves)

        // 3. Stale turn packet rollback & unauthorized outsider rejection (S15, summary #11/#17)
        val (aliceVm, aliceDir) = newViewModel("Alice")
        val (bobVm, bobDir) = newViewModel("Bob")
        val (malloryVm, malloryDir) = newViewModel("Mallory")
        try {
            val preset = aliceVm.registry.getPreset("crazy-eights")!!
            val seats = listOf(
                Seat(0, aliceVm.uiState.value.profile.publicKeyHex, "Alice"),
                Seat(1, bobVm.uiState.value.profile.publicKeyHex, "Bob")
            )
            aliceVm.startMatch(preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats)
            // Alice moves first if she's on turn: a turn code goes to the Player on turn.
            val aliceCtrl = (aliceVm.uiState.value.screen as AppScreen.ActiveTable).controller
            var aliceGuard = 0
            // A turn of drawing can take several moves, so allow enough for any deal.
            while (aliceCtrl.snapshot().activeSeatIndex == 0 && aliceGuard++ < 60) aliceCtrl.stepSeatZero()
            assertEquals("Bob is on turn before the first code", 1, aliceCtrl.snapshot().activeSeatIndex)
            val firstCode = aliceVm.exportCurrentTurnCode("Deal #1 start")!!
            val firstPacket = com.cardgames.core.protocol.MessageTurnCodec.decode(firstCode)
            // The import prompt can't vouch for a sender it has never seen, whatever name they typed.
            assertEquals(ExternalTurnSigner.FIRST_CONTACT, bobVm.externalTurnSigner(firstPacket))
            // A turn that waited while another table opened isn't imported against the new table.
            bobVm.pendingExternalTurn = firstCode
            assertTrue(bobVm.pendingExternalTurnStillApplies())
            assertNotNull("Bob's first import must succeed", bobVm.importTurnCode(firstCode))
            assertFalse(bobVm.pendingExternalTurnStillApplies())
            bobVm.pendingExternalTurn = null
            assertEquals(ExternalTurnSigner.KNOWN_KEY, bobVm.externalTurnSigner(firstPacket))
            assertEquals(ExternalTurnSigner.UNSIGNED, bobVm.externalTurnSigner(firstPacket.copy(signatureHex = "", senderPeerId = "")))
            assertEquals(ExternalTurnSigner.BAD_SIGNATURE, bobVm.externalTurnSigner(firstPacket.copy(turnSequence = firstPacket.turnSequence + 1)))

            // Advance Bob's local table by 1 move
            val activeCtrl = (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            val activeSeat = activeCtrl.snapshot().activeSeatIndex
            val snapBefore = activeCtrl.snapshot(defaultViewerSeat = activeSeat, forceViewerSeat = true)
            if (snapBefore.legalCardIds.isNotEmpty()) {
                val card = snapBefore.handCards.first { it.id in snapBefore.legalCardIds }
                activeCtrl.playSelectedCardsWithResult(activeSeat, listOf(card))
            }
            // The mirror's history holds the Hub's moves as empty placeholders, so look for a real local move.
            // If the play recorded none (it can wait on a follow-up choice), draw instead so the table advances.
            if (com.cardgames.core.multiplayer.SeatViews.pendingMoves(activeCtrl).isEmpty()) activeCtrl.triggerAction(activeSeat, "DRAW")
            val pendingBefore = com.cardgames.core.multiplayer.SeatViews.pendingMoves(activeCtrl)
            assertTrue("Bob must have a pending local move", pendingBefore.isNotEmpty())
            val advancedCount = activeCtrl.currentActionHistory().size

            // The Hub's same turn again, while Bob's move waits, is how a Hub that refused the move
            // answers: it releases the move, so Bob is never stuck waiting on a reply that won't come.
            assertNotNull("the Hub's unchanged turn answers Bob's waiting move", bobVm.importTurnCode(firstCode))
            val afterStaleCtrl = (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller
            assertEquals(advancedCount - pendingBefore.size, afterStaleCtrl.currentActionHistory().size)
            assertTrue(com.cardgames.core.multiplayer.SeatViews.pendingMoves(afterStaleCtrl).isEmpty())
            // With nothing waiting, the same turn is old news and changes nothing.
            assertNull("Stale signed turn packet must be rejected", bobVm.importTurnCode(firstCode))
            val baseCount = afterStaleCtrl.currentActionHistory().size

            // Outsider Mallory signing a newer packet for the same matchId must be rejected (S15)
            val first = com.cardgames.core.protocol.MessageTurnCodec.decode(firstCode)
            val forgedPacket = com.cardgames.core.protocol.MessageTurnCodec.createViewPacket(
                view = com.cardgames.core.protocol.TableMessage.SeatView(
                    first.matchId, first.seatIndex, first.dealNumber, first.position + 5, first.view!!
                ),
                presetId = first.presetId,
                profile = malloryVm.uiState.value.profile,
                turnSequence = 999_999
            )
            val forgedCode = com.cardgames.core.protocol.MessageTurnCodec.encode(forgedPacket)
            assertEquals(ExternalTurnSigner.CHANGED_KEY, bobVm.externalTurnSigner(forgedPacket))
            assertNull("Outsider signed turn packet must be rejected", bobVm.importTurnCode(forgedCode))
            // A new key is never taken silently: Bob is asked, and declining leaves the table as it was.
            assertEquals(malloryVm.uiState.value.profile.publicKeyHex, bobVm.uiState.value.pendingKeyChange?.newKey)
            bobVm.declinePendingKeyChange()
            assertNull(bobVm.uiState.value.pendingKeyChange)
            assertEquals(baseCount, (bobVm.uiState.value.screen as AppScreen.ActiveTable).controller.currentActionHistory().size)

            // 4. Pass-and-Play forceViewerSeat prevents Browser Host hand leakage (S05)
            val pnpCtrl = com.cardgames.core.engine.TableMatchController(
                matchId = "pnp-s05",
                preset = preset,
                ruleset = preset.defaultRuleset,
                playMode = PlayMode.PASS_AND_PLAY,
                seats = seats
            )
            pnpCtrl.confirmPassAndPlayHandoff()
            val seat0View = pnpCtrl.snapshot(defaultViewerSeat = 0, forceViewerSeat = true)
            val seat1View = pnpCtrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
            assertEquals(0, seat0View.viewingSeatIndex)
            assertEquals(1, seat1View.viewingSeatIndex)
            assertNotEquals(
                "Seat 1 forced browser snapshot must not receive seat 0's hand",
                seat0View.handCards.map { it.id },
                seat1View.handCards.map { it.id }
            )
        } finally {
            aliceDir.deleteRecursively()
            bobDir.deleteRecursively()
            malloryDir.deleteRecursively()
        }

        // 5. Deleting last paused match retires legacy JSON & empty pb is authoritative (#16),
        //    and restoring backed-up profile.json + paused_matches.pb without secrets rebinds local seat (#25)
        val persistDir = java.nio.file.Files.createTempDirectory("mcg-cr-persist").toFile()
        try {
            val repo1 = com.cardgames.app.data.LocalPersistenceRepository(persistDir)
            val origProfile = repo1.loadOrCreateProfile()
            val preset = com.cardgames.core.families.DefaultFamilyRegistry.create().getPreset("spades")!!
            val paused = com.cardgames.core.storage.PausedMatchSnapshot(
                matchId = "restore-m1",
                rulesetCode = com.cardgames.core.model.RulesetCodec.toShareCode(preset.defaultRuleset),
                familyId = preset.familyId,
                presetId = preset.id,
                fairPlayMode = com.cardgames.core.model.FairPlayMode.HOST_DEALT,
                dealNumber = 1,
                seatScores = mapOf("0" to 0, "1" to 0),
                savedAtEpochMs = System.currentTimeMillis(),
                playMode = PlayMode.SOLO_AI,
                seats = listOf(
                    Seat(0, "other-peer", "Other"),
                    Seat(1, origProfile.publicKeyHex, "OriginalName")
                )
            )
            repo1.savePausedMatch(paused)
            // Simulate cloud backup restore: delete device-bound .mcg_secrets directory while retaining profile.json & paused_matches.pb
            java.io.File(persistDir, ".mcg_secrets").deleteRecursively()
            val repo2 = com.cardgames.app.data.LocalPersistenceRepository(persistDir)
            val restoredProfile = repo2.loadOrCreateProfile()
            assertNotEquals("Restore must mint a fresh keypair", origProfile.publicKeyHex, restoredProfile.publicKeyHex)
            val restoredMatches = repo2.loadPausedMatches()
            assertEquals(1, restoredMatches.size)
            assertEquals(
                "Restored paused match seat 1 must be rebound to new device identity",
                restoredProfile.publicKeyHex,
                restoredMatches.first().seats.first { it.seatIndex == 1 }.peerId
            )
            // Deleting the last paused match writes 0-byte pb and returns empty even if a legacy JSON file existed
            java.io.File(persistDir, "paused_matches.json").writeText("""[{"matchId":"stale"}]""")
            repo2.removePausedMatch("restore-m1")
            assertTrue("Empty paused_matches.pb must be authoritative", repo2.loadPausedMatches().isEmpty())
            assertFalse("Legacy paused_matches.json must be retired", java.io.File(persistDir, "paused_matches.json").exists())
        } finally {
            persistDir.deleteRecursively()
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun httpPost(url: String, jsonBody: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        return stream.bufferedReader().use { it.readText() }
    }

    /**
     * One step of Seat 0's turn: a pending wild-suit choice is answered first, since a timeout play
     * of an eight leaves Seat 0 on turn until a suit is picked.
     */
    private fun com.cardgames.core.engine.TableMatchController.stepSeatZero(): Boolean {
        val suit = snapshot(defaultViewerSeat = 0, forceViewerSeat = true).actionButtons.firstOrNull { it.id.startsWith("WILD_SUIT:") }
        return if (suit != null) triggerAction(0, suit.id) else autoPlayForTimeout(0)
    }
}
