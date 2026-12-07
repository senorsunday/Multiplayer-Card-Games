package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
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
                turnCode = if (channel == JoinInviteCodec.JoinChannel.SMS_MMS_RCS) "MCGT1:sampletoken" else "",
                uhfBandOrdinal = 2,
                matchId = "mcg-12345678",
                manualSdp = "CW2:manual"
            )
            val encoded = JoinInviteCodec.encode(invite)
            assertTrue(encoded.startsWith(JoinInviteCodec.PREFIX))
            val link = JoinInviteCodec.buildDeepLink(encoded)
            assertEquals(encoded, JoinInviteCodec.extractCode("Join my table! $link"))
            val decoded = JoinInviteCodec.decode(link)
            assertEquals(invite, decoded)

            // Raw protobuf byte round-trip (used by NFC/UHF)
            val rawBytes = JoinInviteCodec.encodeBytes(invite)
            assertEquals(invite, JoinInviteCodec.decodeBytes(rawBytes))
        }

        // Flip a character in the Base64 payload to verify CRC-32 tamper detection
        val valid = JoinInviteCodec.encode(
            JoinInviteCodec.JoinInvite(JoinInviteCodec.JoinChannel.LOCAL_LAN, hostName = "Bob", lanHost = "10.0.0.5", lanPort = 51234)
        )
        val body = valid.removePrefix(JoinInviteCodec.PREFIX).toCharArray()
        body[body.lastIndex - 2] = if (body[body.lastIndex - 2] == 'A') 'B' else 'A'
        val corrupted = JoinInviteCodec.PREFIX + String(body)
        val failed = runCatching { JoinInviteCodec.decode(corrupted) }.isFailure
        assertTrue("Corrupted MCGJ2 invite must fail CRC-32 check", failed)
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
            explicitInitialSeed = 42424242L
        )

        // Alice plays or draws a legal turn on Seat 0
        val aliceSnap0 = aliceCtrl.snapshot(defaultViewerSeat = 0)
        assertEquals(0, aliceSnap0.activeSeatIndex)
        val playable = aliceSnap0.handCards.firstOrNull { it.id in aliceSnap0.legalCardIds }
        if (playable != null) {
            assertTrue(aliceCtrl.playSelectedCardsWithResult(0, listOf(playable)).accepted)
        } else {
            val act = aliceSnap0.actionButtons.first().id
            assertTrue(aliceCtrl.triggerAction(0, act))
        }

        val resync = aliceCtrl.exportResyncState()
        val packet = MessageTurnCodec.createSignedPacket(
            resyncState = resync,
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
        assertEquals(resync.dealSeed, decoded.resyncState.dealSeed)
        assertEquals(resync.actionHistory, decoded.resyncState.actionHistory)

        val bobCtrl = TableMatchController.fromResyncState(decoded.resyncState, preset, PlayMode.SMS_MMS_RCS)
        assertEquals(aliceCtrl.snapshot(defaultViewerSeat = 0).tableCards, bobCtrl.snapshot(defaultViewerSeat = 1).tableCards)
        assertEquals(aliceCtrl.snapshot(defaultViewerSeat = 1).handCards, bobCtrl.snapshot(defaultViewerSeat = 1).handCards)

        // Tampered packet fails signature verification
        val tampered = decoded.copy(lastActionSummary = "TAMPERED")
        assertFalse("Tampered turn packet must fail signature check", tampered.verifySignature())

        // Compressed binary round-trip (used by UHF acoustic modem)
        val compressedBytes = MessageTurnCodec.encodeCompressedBytes(packet)
        val fromCompressed = MessageTurnCodec.decodeCompressedBytes(compressedBytes)
        assertEquals(decoded, fromCompressed)
    }

    @Test
    fun uhfAcousticModemRoundTripAcrossAllThreeBandsIncludingPhoneCallVoice() {
        val invite = JoinInviteCodec.JoinInvite(
            channel = JoinInviteCodec.JoinChannel.USB_DIRECT,
            hostName = "HostPhone",
            lanHost = "192.168.42.129",
            lanPort = 41929,
            presetId = "spades"
        )
        val inviteBytes = JoinInviteCodec.encodeBytes(invite)

        for (band in UhfAcousticModem.UhfBand.entries) {
            val bursts = UhfAcousticModem.modulatePacket(
                type = UhfAcousticModem.PacketType.JOIN_INVITE,
                payload = inviteBytes,
                band = band,
                packetId = 7
            )
            val demod = UhfAcousticModem.StreamDemodulator(band)
            var received: UhfAcousticModem.DecodedPacket? = null
            for (b in bursts) {
                demod.feed(b, onPacket = { received = it })
            }
            demod.feed(ShortArray(band.symbolSamples * 2), onPacket = { received = it })

            val packet = received
            assertNotNull("Expected packet decode on band $band", packet)
            assertEquals(UhfAcousticModem.PacketType.JOIN_INVITE, packet!!.type)
            assertEquals(invite, JoinInviteCodec.decodeBytes(packet.payload))

            // ACK round-trip on every band
            val ackPcm = UhfAcousticModem.modulateAck(7, band)
            val ackFrames = UhfAcousticModem.demodulateBuffer(ackPcm, band)
            assertEquals("Expected ACK frame on $band", 1, ackFrames.size)
            assertEquals(UhfAcousticModem.PacketType.ACK, ackFrames[0].type)
            assertEquals(7, ackFrames[0].packetId)
        }
    }

    @Test
    fun qrCodeEncoderSupportsHighCapacityTurnPayloads() {
        val largePayload = "mcg://turn?data=MCGT1:" + "AbCdEf0123456789-_".repeat(22)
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

        // Verify deterministic NEXT_DEAL:<seed> keeps Deal #2 identical across devices
        val seed2 = 1122334455667788L
        assertTrue(host.applySerializedAction("ACT:0:NEXT_DEAL:$seed2"))
        assertTrue(guest.applySerializedAction("ACT:0:NEXT_DEAL:$seed2"))
        assertEquals(2, host.dealNumber)
        assertEquals(2, guest.dealNumber)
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
                    assertTrue("${p.id} should support UHF_RADIO", PlayMode.UHF_RADIO in modes)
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
    fun qrCodeDecoderRejectsOverflowDimensionsAndUhfDemodulatorBoundsMalformedChunks() {
        // 65536 * 65536 overflows 32-bit Int to 0; must return null instead of crashing
        assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(ByteArray(100), 65536, 65536))
        assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(ByteArray(100), 5000, 5000))
        assertNull(com.cardgames.core.model.QrCodeDecoder.decodeGrayscale(ByteArray(10), 21, 21))

        // UhfAcousticModem.StreamDemodulator must safely clamp length > chunk.size and negative lengths
        val demod = UhfAcousticModem.StreamDemodulator(UhfAcousticModem.UhfBand.AUDIBLE_FALLBACK)
        val tiny = ShortArray(128)
        demod.feed(tiny, length = 999_999)
        demod.feed(tiny, length = -50)
        // Must still decode a valid burst afterward
        val payload = "round18-ok".toByteArray(Charsets.UTF_8)
        val bursts = UhfAcousticModem.modulatePacket(
            UhfAcousticModem.PacketType.JOIN_INVITE,
            payload,
            UhfAcousticModem.UhfBand.AUDIBLE_FALLBACK,
            packetId = 7
        )
        var decoded: UhfAcousticModem.DecodedPacket? = null
        for (b in bursts) {
            demod.feed(b, onPacket = { decoded = it })
        }
        demod.feed(ShortArray(UhfAcousticModem.SYMBOL_SAMPLES * 2), onPacket = { decoded = it })
        assertNotNull("Demodulator should recover after out-of-bounds length call", decoded)
        assertArrayEquals(payload, decoded!!.payload)
    }
}
