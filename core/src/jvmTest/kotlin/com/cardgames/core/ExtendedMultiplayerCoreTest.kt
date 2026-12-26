package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import org.junit.Assert.*
import org.junit.Test

class ExtendedMultiplayerCoreTest {

    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun joinInviteCodecRoundTripAllChannelsAndTamperDetection() {
        for (channel in JoinInviteCodec.JoinChannel.entries) {
            val invite = JoinInviteCodec.JoinInvite(
                channel = channel,
                hostName = "Alice",
                roomCode = "K7P4M2",
                webUrl = "http://192.168.1.42:8088",
                lanHost = "192.168.1.42",
                lanPort = 41929,
                presetId = "spades",
                rulesetCode = "MCG1:test",
                turnCode = if (channel == JoinInviteCodec.JoinChannel.SMS_MMS_RCS) "MCGT3:sampletoken" else "",
                audioBandOrdinal = 2,
                matchId = "mcg-12345678",
                manualSdp = "CW2:manual"
            )
            val encoded = JoinInviteCodec.encode(invite)
            assertTrue(encoded.startsWith(JoinInviteCodec.PREFIX))
            val link = JoinInviteCodec.buildDeepLink(encoded)
            assertEquals(encoded, JoinInviteCodec.extractCode("Join my table! $link"))
            val decoded = JoinInviteCodec.decode(link)
            assertEquals(invite, decoded)

            // Raw protobuf byte round-trip (used by NFC/Ultrasonic)
            val rawBytes = JoinInviteCodec.encodeBytes(invite)
            assertEquals(invite, JoinInviteCodec.decodeBytes(rawBytes))
        }

        // Flip one bit of the stored CRC-32 (payload intact) so the checksum is the only reason to fail
        val validInvite = JoinInviteCodec.JoinInvite(JoinInviteCodec.JoinChannel.LOCAL_LAN, hostName = "Bob", lanHost = "10.0.0.5", lanPort = 51234)
        val valid = JoinInviteCodec.encode(validInvite)
        assertEquals("Untouched invite is the passing control", validInvite, JoinInviteCodec.decode(valid))
        val framed = java.util.Base64.getUrlDecoder().decode(valid.removePrefix(JoinInviteCodec.PREFIX))
        framed[4] = (framed[4].toInt() xor 0x01).toByte()
        val corrupted = JoinInviteCodec.PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(framed)
        val error = runCatching { JoinInviteCodec.decode(corrupted) }.exceptionOrNull()
        assertTrue("Corrupted MCGJ2 invite must fail CRC-32 check: $error", error is IllegalArgumentException)
        assertTrue("Failure must be the checksum mismatch: ${error?.message}", error?.message?.contains("checksum mismatch") == true)
    }

    @Test
    fun messageTurnCodecSignedRoundTripAndEndToEndAsyncTurnExchange() {
        val alice = Ed25519.createProfile("Alice")
        val bob = Ed25519.createProfile("Bob")
        val preset = registry.getPreset("crazy-eights")!!
        val seats = listOf(
            Seat(0, alice.publicKeyHex, alice.displayName),
            Seat(1, bob.publicKeyHex, bob.displayName)
        )

        val aliceCtrl = TableMatchController(
            matchId = "async-turn-1",
            preset = preset,
            ruleset = preset.defaultRuleset,
            playMode = PlayMode.SMS_MMS_RCS,
            seats = seats,
            autoStartFirstDeal = false
        )
        // Seat 1 deals the second Deal, so Alice opens it.
        aliceCtrl.startNewDeal(explicitSeed = 42424242L, explicitDealNumber = 2)

        // Alice plays or draws a legal turn on Seat 0
        val aliceSnap0 = aliceCtrl.snapshot(defaultViewerSeat = 0)
        assertEquals(0, aliceSnap0.activeSeatIndex)
        // Prefer a non-8 card so the play ends Alice's turn instead of opening a suit choice
        val legalCards = aliceSnap0.handCards.filter { it.id in aliceSnap0.legalCardIds }
        val playable = legalCards.firstOrNull { it.rank != 8 } ?: legalCards.firstOrNull()
        if (playable != null) {
            assertTrue(aliceCtrl.playSelectedCardsWithResult(0, listOf(playable)).accepted)
        } else {
            val act = aliceSnap0.actionButtons.first().id
            assertTrue(aliceCtrl.triggerAction(0, act))
        }
        assertEquals("Alice's move must hand the turn to Bob", 1, aliceCtrl.snapshot(defaultViewerSeat = 0).activeSeatIndex)

        // Alice (the Hub) sends Bob a view of his Seat: his hand and the face-up cards, no seed.
        val packet = MessageTurnCodec.createViewPacket(
            view = com.cardgames.core.multiplayer.SeatViews.forSeat(aliceCtrl, 1, ownerKey = bob.publicKeyHex),
            presetId = preset.id,
            profile = alice,
            turnSequence = 1,
            lastActionSummary = "Alice moved"
        )
        assertTrue("Ed25519 turn packet signature must verify", packet.verifySignature())

        val shareMsg = MessageTurnCodec.formatShareMessage(preset.displayName, packet, nextPlayerName = bob.displayName)
        val extracted = MessageTurnCodec.extractCode(shareMsg)
        assertNotNull(extracted)

        // Bob imports Alice's SMS/messenger turn
        val decoded = MessageTurnCodec.decode(shareMsg)
        assertTrue("Decoded turn packet signature must verify", decoded.verifySignature())
        assertEquals(alice.publicKeyHex, decoded.senderPeerId)
        // Look inside the Seat View itself: every field of the decoded snapshot, its log included.
        val seed = aliceCtrl.currentDealSeed().toString()
        fun carriesSeed(view: TableUiSnapshot) = view.toString().contains(seed)
        val bobView = SeatViewCodec.decode(decoded.seatView()!!.view)
        assertFalse("A Guest's turn code never carries the deal seed", carriesSeed(bobView))
        // Control: the same view with the seed written into its log must be caught.
        assertTrue("the seed check must see a leaked seed", carriesSeed(bobView.copy(recentLog = bobView.recentLog + "seed $seed")))

        val bobCtrl = com.cardgames.core.multiplayer.SeatViews.guestTable(null, decoded.seatView()!!, PlayMode.SMS_MMS_RCS)
        assertTrue(bobCtrl.isSeatViewMirror)
        val bobSnap = bobCtrl.snapshot(defaultViewerSeat = 1)
        assertEquals(aliceCtrl.snapshot(defaultViewerSeat = 0).tableCards, bobSnap.tableCards)
        assertEquals(aliceCtrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards, bobSnap.handCards)
        assertEquals("Bob must be the active seat after importing Alice's turn", 1, bobSnap.activeSeatIndex)

        // Bob moves on his view and replies with only that move; Alice plays it.
        val bobCard = bobSnap.handCards.firstOrNull { it.id in bobSnap.legalCardIds && it.rank != 8 }
        if (bobCard != null) assertTrue(bobCtrl.playSelectedCardsWithResult(1, listOf(bobCard)).accepted)
        else assertTrue(bobCtrl.triggerAction(1, bobSnap.actionButtons.first().id))
        val moves = com.cardgames.core.multiplayer.SeatViews.pendingMoves(bobCtrl)
        assertEquals(1, moves.size)
        val reply = MessageTurnCodec.decode(MessageTurnCodec.encode(MessageTurnCodec.createReplyPacket(
            aliceCtrl.matchId, preset.id, decoded.dealNumber, decoded.position, 1, moves, bob, 2, "Bob moved"
        )))
        assertTrue(reply.verifySignature())
        val before = aliceCtrl.currentActionHistory().size
        val applied = com.cardgames.core.multiplayer.SeatViews.applyReply(aliceCtrl, reply, 1)
        assertNull(applied.error)
        assertEquals(before + 1, applied.controller.currentActionHistory().size)
        // The same reply again no longer matches the table.
        assertNotNull(com.cardgames.core.multiplayer.SeatViews.applyReply(applied.controller, reply, 1).error)

        // Tampered packet fails signature verification
        val tampered = decoded.copy(lastActionSummary = "TAMPERED")
        assertFalse("Tampered turn packet must fail signature check", tampered.verifySignature())

        // Compressed binary round-trip (used by ultrasonic acoustic modem)
        val compressedBytes = MessageTurnCodec.encodeCompressedBytes(packet)
        val fromCompressed = MessageTurnCodec.decodeCompressedBytes(compressedBytes)
        assertEquals(decoded, fromCompressed)
    }

    @Test
    fun ultrasonicAcousticModemRoundTripAcrossAllThreeBandsIncludingPhoneCallVoice() {
        val invite = JoinInviteCodec.JoinInvite(
            channel = JoinInviteCodec.JoinChannel.USB_DIRECT,
            hostName = "HostPhone",
            lanHost = "192.168.42.129",
            lanPort = 41929,
            presetId = "spades"
        )
        val inviteBytes = JoinInviteCodec.encodeBytes(invite)

        for (band in UltrasonicAcousticModem.AcousticBand.entries) {
            val bursts = UltrasonicAcousticModem.modulatePacket(
                type = UltrasonicAcousticModem.PacketType.JOIN_INVITE,
                payload = inviteBytes,
                band = band,
                packetId = 7
            )
            val demod = UltrasonicAcousticModem.StreamDemodulator(band)
            var received: UltrasonicAcousticModem.DecodedPacket? = null
            for (b in bursts) {
                demod.feed(b, onPacket = { received = it })
            }
            demod.feed(ShortArray(band.symbolSamples * 2), onPacket = { received = it })

            val packet = received
            assertNotNull("Expected packet decode on band $band", packet)
            assertEquals(UltrasonicAcousticModem.PacketType.JOIN_INVITE, packet!!.type)
            assertEquals(invite, JoinInviteCodec.decodeBytes(packet.payload))

            // ACK round-trip on every band, acknowledging the packet ID that was actually received
            assertEquals("Received packet ID on $band", 7, packet.packetId)
            val ackPcm = UltrasonicAcousticModem.modulateAck(packet.packetId, band)
            val ackFrames = UltrasonicAcousticModem.demodulateBuffer(ackPcm, band)
            assertEquals("Expected ACK frame on $band", 1, ackFrames.size)
            assertEquals(UltrasonicAcousticModem.PacketType.ACK, ackFrames[0].type)
            assertEquals(packet.packetId, ackFrames[0].packetId)
        }
    }

    @Test
    fun qrCodeEncoderSupportsHighCapacityTurnPayloads() {
        val largePayload = "mcg://turn?data=MCGT3:" + "AbCdEf0123456789-_".repeat(22)
        assertTrue(largePayload.length > 350)
        val qr = QrCodeEncoder.encode(largePayload)
        assertTrue("Expected version >= 10 for large payload", qr.version >= 10)
        assertEquals(21 + (qr.version - 1) * 4, qr.size)
        // Top-left finder center (3, 3) and mandatory dark module (8, size - 8)
        assertTrue(qr.isDark(3, 3))
        assertTrue(qr.isDark(8, qr.size - 8))
    }

    @Test
    fun deterministicSeedSyncAndNextDealAcrossTwoControllers() {
        val preset = registry.getPreset("spades")!!
        val seats = (0 until 4).map { idx -> Seat(idx, "peer-$idx", "P${idx + 1}") }
        val seed1 = 987654321012345L
        val host = TableMatchController("m-sync", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats, explicitInitialSeed = seed1)
        val guest = TableMatchController("m-sync", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats, explicitInitialSeed = seed1)

        // Exact identical hands across all 4 seats on Deal 1
        for (s in 0 until 4) {
            assertEquals(
                "Seat $s hands must match identically for same seed",
                host.snapshot(defaultViewerSeat = s).handCards,
                guest.snapshot(defaultViewerSeat = s).handCards
            )
        }

        // Verify LobbySync protobuf round-trips initialDealSeed
        val lobbyMsg = TableMessage.LobbySync(
            matchId = "m-sync",
            hostPeerId = "peer-0",
            rulesetCode = RulesetCodec.toShareCode(preset.defaultRuleset),
            playTempo = preset.playTempo,
            fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
            seats = seats,
            spectators = emptyList(),
            initialDealSeed = seed1
        )
        val decodedLobby = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(lobbyMsg)) as TableMessage.LobbySync
        assertEquals(seed1, decodedLobby.initialDealSeed)

        // Play and settle Deal #1 identically across both host and guest before advancing to Deal #2
        var guard = 0
        while (!host.isDealComplete() && guard++ < 200) {
            val active = host.snapshot().activeSeatIndex
            val snap = host.snapshot(defaultViewerSeat = active)
            val action = if (snap.actionButtons.isNotEmpty()) {
                "ACT:$active:${snap.actionButtons.first().id}"
            } else {
                val card = snap.handCards.first { snap.legalCardIds.isEmpty() || it.id in snap.legalCardIds }
                "PLAY:$active:${card.id}"
            }
            assertTrue("Host rejected Deal 1 action $action", host.applySerializedAction(action))
            assertTrue("Guest rejected Deal 1 action $action", guest.applySerializedAction(action))
        }
        assertTrue("Host must finish Deal #1 before NEXT_DEAL", host.isDealComplete())
        assertTrue("Guest must finish Deal #1 before NEXT_DEAL", guest.isDealComplete())
        assertEquals("Deal #1 cumulative scores must match across devices", host.cumulativeScores, guest.cumulativeScores)

        // Verify deterministic NEXT_DEAL:<seed> keeps Deal #2 identical across devices
        val seed2 = 1122334455667788L
        assertTrue(host.applySerializedAction("ACT:0:NEXT_DEAL:$seed2"))
        assertTrue(guest.applySerializedAction("ACT:0:NEXT_DEAL:$seed2"))
        assertEquals(2, host.dealNumber)
        assertEquals(2, guest.dealNumber)
        assertEquals("Host must deal #2 from seed2", seed2, host.currentDealSeed())
        assertEquals("Guest must deal #2 from seed2", seed2, guest.currentDealSeed())
        for (s in 0 until 4) {
            assertEquals(
                "Seat $s Deal #2 hands must match identically",
                host.snapshot(defaultViewerSeat = s).handCards,
                guest.snapshot(defaultViewerSeat = s).handCards
            )
        }
    }

    @Test
    fun allPresetsExposeExtendedMultiplayerPlayModes() {
        val presets = registry.allPresets()
        assertTrue(presets.size >= 300)
        for (p in presets) {
            val modes = p.allSupportedPlayModes()
            if (p.supportedPlayModes.any { it.isLiveNetworked }) {
                assertTrue("${p.id} should support USB_DIRECT_P2P", PlayMode.USB_DIRECT_P2P in modes)
                assertTrue("${p.id} should support LOCAL_WEB_HOST", PlayMode.LOCAL_WEB_HOST in modes)
                if (p.playTempo != PlayTempo.REAL_TIME_REFLEX) {
                    assertTrue("${p.id} should support SMS_MMS_RCS", PlayMode.SMS_MMS_RCS in modes)
                    assertTrue("${p.id} should support ULTRASONIC_AUDIO", PlayMode.ULTRASONIC_AUDIO in modes)
                }
            }
        }
    }

    @Test
    fun presetDisplayNamesAndAliasesExcludeThirdPartyCommercialTrademarks() {
        val bannedMarkRegex = Regex(
            pattern = """\b(tripoley|james bond|cabo|commodity pit|skip-?bo|dutch blitz|ligretto|love letter|phase\s*10|monopoly|scrabble|exploding kittens|rummoli|rat a tat cat|liar'?s bar|triton poker|whot)\b""",
            option = RegexOption.IGNORE_CASE
        )
        val unoExactRegex = Regex("""\bUNO\b""")
        val unoCaseInsensitiveRegex = Regex("""\buno\b""", RegexOption.IGNORE_CASE)

        for (preset in registry.allPresets()) {
            assertFalse(
                "Preset ${preset.id} displayName must not include third-party trademark: ${preset.displayName}",
                bannedMarkRegex.containsMatchIn(preset.displayName) || unoCaseInsensitiveRegex.containsMatchIn(preset.displayName)
            )
            for (alias in com.cardgames.core.catalog.PresetAliasCatalog.aliasesFor(preset.id)) {
                assertFalse(
                    "Preset ${preset.id} alias must not include third-party trademark: $alias",
                    bannedMarkRegex.containsMatchIn(alias) || unoCaseInsensitiveRegex.containsMatchIn(alias)
                )
            }
            for (loc in com.cardgames.core.catalog.CatalogLocalizationRegistry.supportedLocales) {
                val localizedName = com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(preset.id, loc.code)?.displayName ?: continue
                val unoViolation = if (loc.code == "es" || loc.code == "it") {
                    unoExactRegex.containsMatchIn(localizedName)
                } else {
                    unoCaseInsensitiveRegex.containsMatchIn(localizedName)
                }
                assertFalse(
                    "Localized displayName (${loc.code}) for ${preset.id} must not include third-party trademark: $localizedName",
                    bannedMarkRegex.containsMatchIn(localizedName) || unoViolation
                )
            }
        }
    }

    @Test
    fun qrCodeDecoderRejectsOverflowDimensionsAndUltrasonicDemodulatorBoundsMalformedChunks() {
        // 65536 * 65536 overflows 32-bit Int to 0; must return null instead of crashing
        assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(ByteArray(100), 65536, 65536))
        assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(ByteArray(100), 5000, 5000))
        assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(ByteArray(10), 21, 21))

        // UltrasonicAcousticModem.StreamDemodulator must safely clamp length > chunk.size and negative lengths
        val demod = UltrasonicAcousticModem.StreamDemodulator(UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK)
        val tiny = ShortArray(128)
        demod.feed(tiny, length = 999_999)
        demod.feed(tiny, length = -50)
        // Must still decode a valid burst afterward
        val payload = "round18-ok".toByteArray(Charsets.UTF_8)
        val bursts = UltrasonicAcousticModem.modulatePacket(
            UltrasonicAcousticModem.PacketType.JOIN_INVITE,
            payload,
            UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK,
            packetId = 7
        )
        var decoded: UltrasonicAcousticModem.DecodedPacket? = null
        for (b in bursts) {
            demod.feed(b, onPacket = { decoded = it })
        }
        demod.feed(ShortArray(UltrasonicAcousticModem.SYMBOL_SAMPLES * 2), onPacket = { decoded = it })
        assertNotNull("Demodulator should recover after out-of-bounds length call", decoded)
        assertArrayEquals(payload, decoded!!.payload)
    }

    @Test
    fun qrCodeDecoderRoundTripsExtendedV1ToV20Payloads() {
        // Base64url-like bodies, as real invite/turn codes carry
        fun body(n: Int, salt: Int) = (0 until n).joinToString("") {
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"[(it * 37 + salt) % 64].toString()
        }
        // The shortest body that needs exactly version [v] (versions only grow with length).
        fun textForVersion(prefix: String, v: Int, salt: Int): String {
            var lo = 1
            var hi = 3000
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (com.cardgames.core.model.QrCodeEncoder.encode(prefix + body(mid, salt)).version >= v) hi = mid else lo = mid + 1
            }
            return prefix + body(lo, salt)
        }
        val samples = listOf(
            "mcg://j?r=AB1" to 1, // V1
            textForVersion("MCGJ2:", 7, 3) to 7, // V7 (version info + 3x3 alignment grid)
            textForVersion("MCGT3:", 11, 5) to 11, // V11 (16-bit byte length + multi-group RS)
            textForVersion("MCGT3:", 16, 7) to 16, // V16 (4x4 alignment grid + multi-group RS)
            textForVersion("MCGT3:", 20, 11) to 20 // V20
        )
        for ((text, expectedVersion) in samples) {
            val matrix = com.cardgames.core.model.QrCodeEncoder.encode(text)
            assertEquals("Payload of ${text.length}B must need exactly V$expectedVersion", expectedVersion, matrix.version)
            val decoded = com.cardgames.core.model.QrCodeDecoder.decodeMatrix(matrix)
            assertEquals("Failed direct decode for V${matrix.version} (${text.length}B)", text, decoded)

            // Also verify camera grayscale decoding with quiet zone at 4 px/module
            val scale = 4
            val quiet = 4
            val imgDim = (matrix.size + quiet * 2) * scale
            val lum = ByteArray(imgDim * imgDim) { 240.toByte() }
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix.isDark(x, y)) {
                        for (dy in 0 until scale) {
                            for (dx in 0 until scale) {
                                val py = (y + quiet) * scale + dy
                                val px = (x + quiet) * scale + dx
                                lum[py * imgDim + px] = 15.toByte()
                            }
                        }
                    }
                }
            }
            val camDecoded = com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(lum, imgDim, imgDim)
            assertEquals("Failed grayscale decode for V${matrix.version} (${text.length}B)", text, camDecoded)
        }
    }

    @Test
    fun codeRabbitGameplayCorrectnessRegressions() {
        val registry = com.cardgames.core.families.DefaultFamilyRegistry.create()
        val french = com.cardgames.core.deck.DeckSystems.get(com.cardgames.core.deck.DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun card(suit: String, rank: Int, id: Int = suit.hashCode() * 31 + rank) =
            com.cardgames.core.deck.Card(id, com.cardgames.core.deck.DeckSystemIds.FRENCH_52, 0, suit, rank, "${suit.first()}$rank", "$rank of $suit")

        // M093: DeckScaler rejects explicitCopies too small for required deal
        assertThrows(IllegalArgumentException::class.java) {
            com.cardgames.core.deck.DeckScaler.buildScaledDeck(
                com.cardgames.core.deck.DeckSystemIds.FRENCH_54_JOKERS, seatCount = 6, cardsPerSeat = 13, explicitCopies = 1
            )
        }

        // M094-M095: Truco accepted Retruco resumes interrupted card turn without letting a seat play twice
        val trucoRules = registry.getPreset("truco")!!.defaultRuleset
        val latin = com.cardgames.core.deck.DeckSystems.get(com.cardgames.core.deck.DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        var tr = com.cardgames.core.engine.TrucoTableSubEngine.createDeal(trucoRules, listOf(0, 1), latin, dealerSeat = 0)
        assertEquals(1, tr.activeSeatIndex)
        tr = com.cardgames.core.engine.TrucoTableSubEngine.callTrucoRaise(tr, 1)
        tr = com.cardgames.core.engine.TrucoTableSubEngine.respondToTruco(tr, 0, accept = true)
        assertEquals(1, tr.activeSeatIndex)
        tr = com.cardgames.core.engine.TrucoTableSubEngine.playCard(tr, 1, tr.hands.getValue(1).first())
        assertEquals(0, tr.activeSeatIndex) // Seat 0's turn to play card
        assertEquals(2, tr.trucoLevel)
        tr = com.cardgames.core.engine.TrucoTableSubEngine.callTrucoRaise(tr, 0) // Retruco
        assertEquals("Retruco call must be pending from Seat 0", 0, tr.pendingTrucoCaller)
        tr = com.cardgames.core.engine.TrucoTableSubEngine.respondToTruco(tr, 1, accept = true)
        assertNull(tr.pendingTrucoCaller)
        assertEquals("Accepted Retruco raises the stake to 3", 3, tr.trucoLevel)
        assertEquals("Accepted Retruco must resume Seat 0's card turn", 0, tr.activeSeatIndex)

        // M096-M097: Blackjack funds check & rotating player-banker
        val bjRules = registry.getPreset("blackjack")!!.defaultRuleset.withHouseRule("rotatingPlayerBanker", "true")
        val bjShoe = listOf(
            card("SPADES", 8, 1), card("HEARTS", 8, 2), // Seat 1 pair of 8s
            card("CLUBS", 10, 3), card("DIAMONDS", 7, 4), // Banker Seat 0 = 17
            card("SPADES", 2, 5), card("HEARTS", 3, 6)
        )
        val bjLowFunds = com.cardgames.core.engine.BlackjackTableSubEngine.createDeal(
            bjRules, listOf(0, 1), bjShoe, wagerAmount = 10L, dealerSeatIndex = 0, seatStacks = mapOf(0 to 100L, 1 to 10L)
        )
        assertEquals(0, bjLowFunds.bankerSeatIndex)
        assertFalse("Seat 1 with only 10 chips on 10 wager cannot double", com.cardgames.core.engine.BlackjackTableSubEngine.canDoubleDown(bjLowFunds, 1))
        assertFalse("Seat 1 with only 10 chips on 10 wager cannot split", com.cardgames.core.engine.BlackjackTableSubEngine.canSplit(bjLowFunds, 1))
        val bjDone = com.cardgames.core.engine.BlackjackTableSubEngine.stand(bjLowFunds, 1)
        val bjDeltas = com.cardgames.core.engine.BlackjackTableSubEngine.settleNetDeltas(bjDone)
        assertEquals(-10L, bjDeltas[1])
        assertEquals("Rotating player-banker collects player's loss", 10L, bjDeltas[0])

        // M105: Bidding hands preserved identically into trick-taking deal
        val spades = registry.getPreset("spades")!!
        var bidSt = com.cardgames.core.engine.TrickBiddingSubEngine.createBiddingState("spades", spades.defaultRuleset, 4, french, 0)
        val bidHandsSnapshot = bidSt.hands.mapValues { (_, h) -> h.map { it.id }.toSet() }
        repeat(4) { bidSt = com.cardgames.core.engine.TrickBiddingSubEngine.submitBid(bidSt, bidSt.activeBidderSeat, 2) }
        val trickDeal = com.cardgames.core.engine.TrickBiddingSubEngine.toTrickTakingDeal(bidSt)
        assertEquals("Bid hands must not be scrambled when entering trick play", bidHandsSnapshot, trickDeal.hands.mapValues { (_, h) -> h.map { it.id }.toSet() })

        // M120-M123: Compendium King 10-contract schedule & active contract guards
        val king = registry.getPreset("king")!!
        val kingMatch = com.cardgames.core.families.CompendiumEngine.createMatch(king.defaultRuleset, 4)
        assertEquals(10, kingMatch.availableContractsPerDealer.getValue(0).size)
        assertThrows(IllegalArgumentException::class.java) {
            com.cardgames.core.families.CompendiumEngine.recordDealScores(kingMatch, mapOf(0 to 0, 1 to 0, 2 to 0, 3 to 0))
        }
        val activeKing = com.cardgames.core.families.CompendiumEngine.selectContract(kingMatch, 0, "no-men")
        assertThrows(IllegalArgumentException::class.java) {
            com.cardgames.core.families.CompendiumEngine.selectContract(activeKing, 0, "no-hearts")
        }

        // M124: Six-Card Golf Twos = -2
        val golf6 = registry.getPreset("six-card-golf")!!.defaultRuleset
        assertEquals(-2, com.cardgames.core.families.MemoryGridEngine.golfCardPoints(card("SPADES", 2), golf6))

        // M134 & M144: Pianytsia 6 beats Ace; Devyatka routes to SevensSubEngine with 9♦ opener
        assertTrue("pianytsia-ukrainian" in com.cardgames.core.engine.WarSubEngine.PRESET_IDS)
        assertTrue("devyatka-ukrainian-nine" in com.cardgames.core.engine.SevensSubEngine.PRESET_IDS)
        val pianytsia = registry.getPreset("pianytsia-ukrainian")!!.defaultRuleset
        val warDeal = com.cardgames.core.engine.WarDealState(
            ruleset = pianytsia, seatCount = 2,
            stacks = mapOf(0 to listOf(card("SPADES", 6, 10), card("HEARTS", 7, 11)), 1 to listOf(card("CLUBS", 14, 12), card("DIAMONDS", 8, 13)))
        )
        val afterBattle = com.cardgames.core.engine.WarSubEngine.flipNext(warDeal, 0)
        assertEquals("6 must beat Ace in Pianytsia", 3, afterBattle.stacks.getValue(0).size)

        // M138-M143: Canasta 7-card set & Indian Rummy sequence-first declaration search
        val canastaRules = familyEngineRules(registry.getPreset("canasta")!!)
        val sevenSevens = (1..7).map { i -> card(listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")[i % 4], 7, 100 + i) }
        assertTrue("Canasta must allow 7-card natural sets", com.cardgames.core.families.RummyMeldingEngine.isValidSet(sevenSevens, canastaRules))
        val indianRules = registry.getPreset("indian-rummy")!!.defaultRuleset
        val indianHand = listOf(
            card("SPADES", 4, 201), card("SPADES", 5, 202), card("SPADES", 6, 203),
            card("HEARTS", 4, 204), card("HEARTS", 5, 205), card("HEARTS", 6, 206),
            card("CLUBS", 4, 207), card("CLUBS", 5, 208), card("CLUBS", 6, 209),
            card("SPADES", 13, 210), card("HEARTS", 13, 211), card("DIAMONDS", 13, 212), card("CLUBS", 13, 213)
        )
        val declaration = com.cardgames.core.families.RummyMeldingEngine.findValidIndianRummyDeclaration(indianHand, indianRules)
        assertNotNull(
            "Indian Rummy must find sequence-satisfying declaration even when all-sets also has 0 deadwood",
            declaration
        )
        val (declMelds, declDeadwood) = declaration!!
        assertEquals(0, declDeadwood)
        val runs = declMelds.filter { it.type == com.cardgames.core.families.MeldType.RUN }
        assertTrue("Declaration needs at least two runs: $declMelds", runs.size >= 2)
        assertTrue("Declaration needs a pure run: $declMelds", runs.any { it.isPureNatural })
        assertEquals("Every card must be melded", indianHand.map { it.id }.toSet(), declMelds.flatMap { m -> m.cards.map { it.id } }.toSet())

        // M146, M155, M160: Climbing duplicate rejection, Tien Len 3-card straight, Pusoy Dos ♦ > ♥ > ♠ > ♣
        val tienLen = familyEngineRules(registry.getPreset("tien-len")!!)
        val straight3 = listOf(card("SPADES", 4, 301), card("HEARTS", 5, 302), card("CLUBS", 6, 303))
        assertEquals(
            com.cardgames.core.families.ComboKind.STRAIGHT,
            com.cardgames.core.families.SheddingClimbingEngine.classifyCombo(straight3, tienLen, false)?.kind
        )
        val pusoy = familyEngineRules(registry.getPreset("pusoy-dos")!!)
        assertTrue(
            com.cardgames.core.families.SheddingClimbingEngine.climbingSuitOrder(card("DIAMONDS", 2), pusoy) >
                com.cardgames.core.families.SheddingClimbingEngine.climbingSuitOrder(card("HEARTS", 2), pusoy)
        )
        assertTrue(
            com.cardgames.core.families.SheddingClimbingEngine.climbingSuitOrder(card("SPADES", 2), pusoy) >
                com.cardgames.core.families.SheddingClimbingEngine.climbingSuitOrder(card("CLUBS", 2), pusoy)
        )
    }

    @Test
    fun aDenseCandidateThatWontDecodeFailsQuickly() {
        fun render(matrix: QrCodeEncoder.QrMatrix, findersOnly: Boolean): ByteArray {
            val dim = 640
            val scale = 3
            val offset = (dim - matrix.size * scale) / 2
            val lum = ByteArray(dim * dim) { 240.toByte() }
            val n = matrix.size
            fun inFinder(x: Int, y: Int) = (x < 8 && y < 8) || (x >= n - 8 && y < 8) || (x < 8 && y >= n - 8)
            for (y in 0 until n) for (x in 0 until n) {
                if (!matrix.isDark(x, y) || (findersOnly && !inFinder(x, y))) continue
                for (dy in 0 until scale) for (dx in 0 until scale) {
                    lum[(offset + y * scale + dy) * dim + offset + x * scale + dx] = 15.toByte()
                }
            }
            return lum
        }
        fun textOfVersion(v: Int): String {
            var lo = 1
            var hi = 2953
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                val ok = runCatching { com.cardgames.core.model.QrCodeEncoder.encode("q".repeat(mid)).version <= v }.getOrDefault(false)
                if (ok) lo = mid else hi = mid - 1
            }
            return "q".repeat(lo)
        }
        // Three real finders 90 and 170 modules apart (V20 and V40 at 3 px per module), nothing else.
        for (v in listOf(20, 40)) {
            val matrix = com.cardgames.core.model.QrCodeEncoder.encode(textOfVersion(v))
            assertEquals(v, matrix.version)
            val start = System.nanoTime()
            assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(render(matrix, findersOnly = true), 640, 640))
            val failMs = (System.nanoTime() - start) / 1_000_000
            val cleanStart = System.nanoTime()
            assertNotNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(render(matrix, findersOnly = false), 640, 640))
            val cleanMs = (System.nanoTime() - cleanStart) / 1_000_000
            println("V$v: failing scan ${failMs} ms, clean decode ${cleanMs} ms")
            assertTrue("A failing V$v scan took ${failMs} ms", failMs < 4_000)
        }
    }
}
