package com.cardgames.core

import com.cardgames.core.crypto.*
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.protocol.*
import com.cardgames.core.storage.HostedSeat
import com.cardgames.core.storage.HostedTable
import com.cardgames.core.storage.PausedMatchSnapshot
import org.junit.Assert.*
import org.junit.Test

class ProtobufCodecTest {

    @Test
    fun allNineteenTableMessagesRoundTripLosslesslyThroughProtobuf() {
        val sampleMessages: List<TableMessage> = listOf(
            TableMessage.LobbySync(
                matchId = "match-spades-01",
                hostPeerId = "peer-host-abcdef",
                rulesetCode = "MCG1:spades:v1",
                playTempo = PlayTempo.TURN_BASED,
                fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
                seats = listOf(
                    Seat(0, "peer-host-abcdef", "Alice ♠", isAi = false, aiDifficultyTier = 5, partnershipId = "NS", playChips = 1500L),
                    Seat(1, "ai-1", "Bot Bob", isAi = true, aiDifficultyTier = 8, aiRunnerPeerId = "peer-host-abcdef", partnershipId = "EW", sittingOut = true, playChips = -250L)
                ),
                spectators = listOf(Spectator("spec-1", "Carol"))
            ),
            TableMessage.ShufflePass("deal-1", 2, listOf("0a1b", "2c3d", "4e5f")),
            TableMessage.LockSlotsPass("deal-1", 3, listOf("ff00", "1122")),
            TableMessage.PrivateSlotKeyShare("deal-1", 17, "deadbeef"),
            TableMessage.PublicSlotKeyReveal("deal-1", 5, "cafebabe"),
            TableMessage.PassCardKeyShare("deal-1", 9, "peer-2", "12345678"),
            TableMessage.ResignUndrawnKeys("deal-1", mapOf(0 to "aa", 51 to "bb")),
            TableMessage.CommitBroadcast(SignedCommit("deal-2", "bid", "peer-1", "hash123", "sig123")),
            TableMessage.RevealBroadcast(SignedReveal("deal-2", "bid", "peer-1", "BID:4", "nonce99", "sig456")),
            TableMessage.HostCommitBroadcast(HostDealCommitment("deal-3", "hostpub", "deckhash", "hostsig")),
            TableMessage.HostPrivateHandGrant("deal-3", "peer-2", mapOf(0 to 14, 1 to 27, 2 to 51)),
            TableMessage.HostPublicCardReveal("deal-3", 12, 33),
            TableMessage.HostAuditBroadcast(HostDealAuditReveal("deal-3", (0 until 52).reversed().toList(), "nonce-audit", "sig-audit")),
            TableMessage.RaceClaimMessage(RaceClaim("deal-4", "slap-1", "peer-3", 1700000001234L, "sig-race")),
            TableMessage.RaceVerdictBroadcast(RaceVerdict("deal-4", "slap-1", "peer-3", 42L, "hostpub", "sig-verdict")),
            TableMessage.HouseRuleProposal("prop-1", "reverseRankOrder", "true", "peer-1"),
            TableMessage.HouseRuleVote("prop-1", "peer-2", true),
            TableMessage.PeerHello("A7K9P2", "peer-guest", "Dave"),
            TableMessage.SeatMove("match-1", 19, 2, "PLAY:2:14,27")
        )

        assertEquals(19, sampleMessages.size)
        for (msg in sampleMessages) {
            val bytes = TableMessageProtobufCodec.encode(msg)
            assertTrue("Encoded protobuf for ${msg::class.simpleName} must be non-empty", bytes.isNotEmpty())
            assertNotEquals("Protobuf binary must not begin with JSON '{'", '{'.code.toByte(), bytes.first())
            val decoded = TableMessageProtobufCodec.decode(bytes)
            assertEquals("Round-trip mismatch for ${msg::class.simpleName}", msg, decoded)
        }
    }

    @Test
    fun signedHouseRuleMessagesRoundTripThroughProtobuf() {
        val signedProposal = TableMessage.HouseRuleProposal(
            proposalId = "prop-signed-1",
            key = "reverseRankOrder",
            value = "true",
            proposedByPeerId = "peer-1",
            signatureHex = "ab".repeat(64),
            matchId = "match-spades-01"
        )
        val signedVote = TableMessage.HouseRuleVote(
            proposalId = "prop-signed-1",
            voterPeerId = "peer-2",
            approve = true,
            signatureHex = "cd".repeat(64),
            proposalDigestHex = "ef".repeat(32),
            revision = 3
        )
        for (msg in listOf<TableMessage>(signedProposal, signedVote)) {
            val decoded = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(msg))
            assertEquals("Signed round-trip mismatch for ${msg::class.simpleName}", msg, decoded)
        }
    }

    @Test
    fun protobufDecoderSkipsUnknownFutureFieldsCleanly() {
        val original = TableMessage.SeatMove("match-99", 7, 1, "PASS:1")
        val baseBytes = TableMessageProtobufCodec.encode(original)

        // Append unknown fields (varint field 99, length-delimited field 100, fixed32 field 101, fixed64 field 102)
        val extra = ProtoWriter().apply {
            writeInt32(99, 123456)
            writeString(100, "future-extension-payload")
            writeTag(101, ProtoWire.WIRE_FIXED32)
            // write 4 raw bytes via sub-trick: use writeTag + 4 varint single-byte zeros
            repeat(4) { writeRawVarint64(0x11) }
            writeTag(102, ProtoWire.WIRE_FIXED64)
            repeat(8) { writeRawVarint64(0x22) }
        }.toByteArray()

        val decoded = TableMessageProtobufCodec.decode(baseBytes + extra)
        assertEquals(original, decoded)
    }

    @Test
    fun inviteLinkCompactProtobufRoundTripsAndIsShorterThanQueryFormatForSymbolHeavyPayloads() {
        // Base64URL costs 4/3 per byte, while the query format percent-encodes every reserved symbol at 3x,
        // so the compact link wins for symbol-heavy payloads such as a manual SDP fingerprint.
        val payload = InviteLinkPayload(
            roomCode = "A7K9P2",
            presetId = "double-deck-pinochle",
            rulesetCode = "MCG1:double-deck-pinochle:reverseRankOrder=true;deckCopiesOverride=2",
            manualSdp = "a=fingerprint:sha-256 " + (0 until 32).joinToString(":") { "%02X".format(it * 7 % 256) } +
                " a=ice-ufrag:Ab+/ a=ice-pwd:Cd+/Ef+/Gh+/Ij+/Kl+/Mn+/"
        )
        val queryUrl = InviteLinkCodec.encode(payload)
        val compactUrl = InviteLinkCodec.encodeCompact(payload)
        val rawProtoBytes = InviteLinkProtobufCodec.encode(payload)

        assertTrue(compactUrl.startsWith("mcg://join?pb="))
        assertEquals(payload, InviteLinkCodec.decode(compactUrl))
        assertEquals(payload, InviteLinkCodec.decode(queryUrl))
        assertTrue(
            "Expected raw Protobuf invite (${rawProtoBytes.size}B) to be smaller than query invite (${queryUrl.length}B)",
            rawProtoBytes.size < queryUrl.length
        )
        assertTrue(
            "Expected compact invite URL (${compactUrl.length} chars) to be shorter than query URL (${queryUrl.length} chars)",
            compactUrl.length < queryUrl.length
        )
    }

    @Test
    fun pausedMatchProtobufCodecPreservesNegativeScoresSeedsAndHistory() {
        val snapshots = listOf(
            PausedMatchSnapshot(
                matchId = "m-1",
                rulesetCode = "MCG1:spades",
                familyId = "trick-taking",
                presetId = "spades",
                fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
                dealNumber = 4,
                savedAtEpochMs = 1750000000000L,
                playMode = PlayMode.WEBRTC_P2P,
                seats = listOf(
                    Seat(0, "peer-a", "Alice", isAi = false, playChips = 2500L),
                    Seat(1, "peer-b", "Bob", isAi = false, playChips = -50L)
                ),
                cumulativeScoresBySeat = mapOf(0 to 140, 1 to -100),
                dealSeed = -987654321012345L,
                dealActionHistory = listOf("BID:0:4", "BID:1:0", "PLAY:0:12"),
                recentEvents = listOf("Alice won trick 1", "Bob set Nil (-100)"),
                spadesBagsByTeam = mapOf(0 to 7, 1 to 0)
            )
        )
        val bytes = PausedMatchProtobufCodec.encodeList(snapshots)
        val decoded = PausedMatchProtobufCodec.decodeList(bytes)
        assertEquals(snapshots, decoded)
    }

    @Test
    fun savedMatchKeepsWhoSitsWhereAtATableWithOtherDevices() {
        val match = PausedMatchSnapshot("m-1", "MCG1:hearts", "trick-taking", "hearts", FairPlayMode.PRIVATE_SHUFFLING, 2, 1L)
        val hosted = match.copy(
            hosted = HostedTable(
                seats = listOf(
                    HostedSeat(0, ConnectionKind.PASS_AND_PLAY),
                    HostedSeat(1, ConnectionKind.RELAY_ROOM_CODE, playerKey = "ab".repeat(32), isAiHolding = true),
                    HostedSeat(2, ConnectionKind.BROWSER_DIRECT_INVITE, playerKey = "cd".repeat(32), isKeyProven = false),
                    HostedSeat(3, ConnectionKind.RELAY_ROOM_CODE, hasJoined = false)
                ),
                roomCode = "A7K9P2",
                hostToken = "t0ken"
            )
        )
        assertEquals(listOf(hosted), PausedMatchProtobufCodec.decodeList(PausedMatchProtobufCodec.encodeList(listOf(hosted))))
        // Everyone on this screen is a different thing from a table whose connections were lost.
        assertEquals(null, PausedMatchProtobufCodec.decodeList(PausedMatchProtobufCodec.encodeList(listOf(match))).single().hosted)
    }

    @Test
    fun savedMatchWithAnUnknownConnectionIsRefusedInsteadOfGuessed() {
        val bytes = ProtoWriter().apply {
            writeMessage(1) {
                writeString(1, "m-1")
                writeMessage(22) { writeMessage(1) { writeString(2, "CARRIER_PIGEON") } }
            }
        }.toByteArray()
        assertThrows(IllegalArgumentException::class.java) { PausedMatchProtobufCodec.decodeList(bytes) }
    }

    @Test
    fun protoReaderRejectsIntegerOverflowLengthAndExcessiveNesting() {
        // 1. Crafted field 1 (wire type LENGTH_DELIMITED) claiming length = Int.MAX_VALUE (would overflow pos + len)
        val overflowPayload = ProtoWriter().apply {
            writeTag(1, ProtoWire.WIRE_LENGTH_DELIMITED)
            writeRawVarint64(Int.MAX_VALUE.toLong())
            writeRawVarint64(0x41)
        }.toByteArray()

        val overflowReader = ProtoReader(overflowPayload)
        val tag = overflowReader.readTag()
        assertEquals(1, tag ushr 3)
        try {
            overflowReader.readBytes()
            fail("Expected IllegalArgumentException for Int.MAX_VALUE length-delimited field")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Also ensure skipField rejects overflow length cleanly
        val skipReader = ProtoReader(overflowPayload)
        val skipTag = skipReader.readTag()
        try {
            skipReader.skipField(skipTag and 0x07)
            fail("Expected IllegalArgumentException when skipping Int.MAX_VALUE field")
        } catch (e: IllegalArgumentException) {
            assertTrue("Must fail on the oversized length, not the wire type: ${e.message}", e.message.orEmpty().contains("length-delimited"))
        }

        // 2. Deeply nested submessages (>32 levels) must throw IllegalArgumentException instead of StackOverflowError
        var nested = byteArrayOf(0x08, 0x01)
        repeat(40) {
            nested = ProtoWriter().apply { writeBytes(1, nested) }.toByteArray()
        }
        // Open valid wrappers up to the supported depth (32), never descending into the leaf
        var cur = ProtoReader(nested)
        repeat(32) { level ->
            val t = cur.readTag()
            assertEquals("Wrapper ${level + 1} must be field 1, length-delimited", (1 shl 3) or ProtoWire.WIRE_LENGTH_DELIMITED, t)
            cur = cur.readSubReader()
        }
        // The 33rd wrapper is still a valid nested field, so only the depth guard can reject it
        assertEquals((1 shl 3) or ProtoWire.WIRE_LENGTH_DELIMITED, cur.readTag())
        try {
            cur.readSubReader()
            fail("Expected IllegalArgumentException for recursion depth > 32")
        } catch (e: IllegalArgumentException) {
            assertTrue("Must be the depth-limit error: ${e.message}", e.message.orEmpty().contains("nesting depth"))
        }
    }

    @Test
    fun round15RejectsTruncatedDeflateAndOversizedInviteTurnCodes() {
        // 1. Truncated raw deflate stream must fail instead of returning partial data
        val full = CompactCompression.deflateRaw("hello-card-games-".repeat(40).toByteArray())
        val truncated = full.copyOfRange(0, (full.size / 2).coerceAtLeast(2))
        try {
            CompactCompression.inflateRaw(truncated, maxOutputBytes = 4096)
            fail("Expected truncated deflate stream to throw")
        } catch (_: Exception) {
            // Expected
        }

        // 2. Oversized MCGT3 / MCGJ2 inputs are rejected before Base64 decoding
        val hugeTurn = MessageTurnCodec.PREFIX + "A".repeat(MessageTurnCodec.MAX_ENCODED_CHARS + 10)
        assertNull(MessageTurnCodec.extractCode(hugeTurn))
        try {
            MessageTurnCodec.decode(hugeTurn)
            fail("Expected oversized turn packet input to throw")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val hugeInvite = com.cardgames.core.model.JoinInviteCodec.PREFIX +
            "A".repeat(com.cardgames.core.model.JoinInviteCodec.MAX_ENCODED_CHARS + 10)
        assertNull(com.cardgames.core.model.JoinInviteCodec.extractCode(hugeInvite))
        try {
            com.cardgames.core.model.JoinInviteCodec.decode(hugeInvite)
            fail("Expected oversized join invite input to throw")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun round17CapsProtobufRepeatedFieldsAndRedactsUnshownPokerWinnerHoleCards() {
        // 1. TableMessageProtobufCodec caps packed deckOrder (HostAuditBroadcast) to 1024 entries
        val hugeAudit = TableMessage.HostAuditBroadcast(
            HostDealAuditReveal(
                dealId = "deal-flood",
                deckOrder = (0 until 5000).toList(),
                dealNonceHex = "00112233",
                signatureHex = "aa"
            )
        )
        val decodedAudit = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(hugeAudit)) as TableMessage.HostAuditBroadcast
        assertEquals("HostAuditBroadcast deckOrder must be capped at 1024", 1024, decodedAudit.auditReveal.deckOrder.size)

        // 2. Poker hand won uncontested by fold (no Showdown) must NOT persist winner's unshown hole cards
        val registry = com.cardgames.core.families.DefaultFamilyRegistry.create()
        val holdem = registry.getPreset("texas-holdem")!!
        val seats = listOf(
            Seat(0, "peer-alice", "Alice", isAi = false, playChips = 1000L),
            Seat(1, "peer-bob", "Bob", isAi = false, playChips = 1000L)
        )
        val ctrl = com.cardgames.core.engine.TableMatchController(
            matchId = "poker-fold-priv",
            preset = holdem,
            ruleset = holdem.defaultRuleset,
            playMode = PlayMode.PASS_AND_PLAY,
            seats = seats,
            rng = kotlin.random.Random(17)
        )
        val activeSeat = ctrl.snapshot().activeSeatIndex
        assertTrue("Active seat should be able to fold", ctrl.triggerAction(activeSeat, "FOLD"))
        assertTrue("Deal should end immediately when opponent folds", ctrl.isDealComplete())
        val replay = ctrl.exportReplayRecord()
        assertTrue(
            "Uncontested fold-win Poker replay must NOT expose either player's unshown hole cards: ${replay.shownHandsByPeer}",
            replay.shownHandsByPeer.isEmpty()
        )
        assertTrue(
            "Folded peer must be recorded in redactedFoldedPeers",
            replay.redactedFoldedPeers.contains(seats[activeSeat].peerId)
        )
    }
}
