package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.WireCodec
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.*
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class Pr1aAppWireAndPersistenceFixesTest {

    @Test
    fun wireCodecDecodesProtobufLobbySyncStartingWith0x0A7B() {
        // Craft a LobbySync whose inner protobuf message length is exactly 123 bytes (0x7B),
        // so the outer oneof bytes start with 0x0A ('\n') 0x7B ('{').
        val base = TableMessage.LobbySync(
            matchId = "m1",
            hostPeerId = "host",
            rulesetCode = "",
            playTempo = PlayTempo.TURN_BASED,
            fairPlayMode = FairPlayMode.HOST_DEALT,
            seats = listOf(Seat(0, "host", "Host")),
            spectators = emptyList(),
            initialDealSeed = 42L
        )
        var matched: TableMessage.LobbySync? = null
        var matchedBytes: ByteArray? = null
        for (padLen in 1..200) {
            val candidate = base.copy(rulesetCode = "A".repeat(padLen))
            val encoded = WireCodec.encode(candidate)
            if (encoded.size >= 2 && (encoded[0].toInt() and 0xFF) == 0x0A && (encoded[1].toInt() and 0xFF) == 0x7B) {
                matched = candidate
                matchedBytes = encoded
                break
            }
        }
        assertNotNull("Expected to construct a 0x0A 0x7B LobbySync protobuf frame", matchedBytes)
        val decoded = WireCodec.decode(matchedBytes!!)
        assertEquals(matched, decoded)
    }

    @Test
    fun persistenceMutationsAbortWhenExistingArchiveIsCorrupt() {
        val dir = Files.createTempDirectory("mcg-pr1a-test").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val pausedFile = File(dir, "paused_matches.pb")
            pausedFile.writeBytes(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01))

            val snap = PausedMatchSnapshot(
                matchId = "m-new",
                rulesetCode = "MCG1:test",
                familyId = "trick-taking",
                presetId = "spades",
                fairPlayMode = FairPlayMode.HOST_DEALT,
                dealNumber = 1,
                seatScores = emptyMap(),
                savedAtEpochMs = 1_000L
            )
            try {
                repo.savePausedMatch(snap)
                fail("Expected savePausedMatch to abort on corrupt archive")
            } catch (_: IOException) {
                // Corrupt file must remain untouched rather than overwritten.
                assertEquals(4, pausedFile.readBytes().size)
            }

            val replayFile = File(dir, "deal_history.json")
            replayFile.writeText("{not-valid-json")
            val replay = DealReplayRecord(
                dealId = "d-1",
                matchId = "m-1",
                familyId = "trick-taking",
                presetId = "spades",
                isRealTimeSummaryOnly = false,
                events = listOf("Deal started"),
                shownHandsByPeer = emptyMap(),
                redactedFoldedPeers = emptySet(),
                scoreDeltasByPeer = emptyMap(),
                completedAtEpochMs = 1_000L
            )
            try {
                repo.appendDealReplay(replay)
                fail("Expected appendDealReplay to abort on corrupt replay archive")
            } catch (_: IOException) {
                assertEquals("{not-valid-json", replayFile.readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pendingRebindPreservesUnreadableMarkerAndChainsMultipleRotations() {
        val dir = Files.createTempDirectory("mcg-pr1a-rebind").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val marker = File(dir, "pending_identity_rebind.json")
            marker.writeText("{corrupt")
            // loadOrCreateProfile should NOT delete an unreadable rebind marker
            val initial = repo.loadOrCreateProfile()
            assertTrue("Unreadable pending rebind marker must be preserved", marker.exists())
            assertTrue(marker.delete())

            // Save a paused match bound to identity A
            val peerA = initial.publicKeyHex
            val snap = PausedMatchSnapshot(
                matchId = "m-chain",
                rulesetCode = "MCG1:test",
                familyId = "trick-taking",
                presetId = "spades",
                fairPlayMode = FairPlayMode.HOST_DEALT,
                dealNumber = 1,
                seatScores = mapOf(peerA to 50),
                savedAtEpochMs = 1_000L,
                seats = listOf(Seat(0, peerA, "Alice"))
            )
            repo.savePausedMatch(snap)

            // Simulate an unfinished A -> B rebind marker left behind after B committed
            val profileB = Ed25519.createProfile("Alice")
            val peerB = profileB.publicKeyHex
            marker.writeText("""{"old":"$peerA","new":"$peerB"}""")

            // Rotate B -> C resolves A -> B first, then B -> C!
            val profileC = Ed25519.createProfile("Alice")
            val peerC = profileC.publicKeyHex
            repo.rotateIdentity(
                peerB,
                initial.copy(publicKeyHex = peerC, privateKeyHex = profileC.privateKeyHex)
            )
            val reloaded = repo.loadPausedMatches()
            assertEquals(1, reloaded.size)
            assertEquals(peerC, reloaded.first().seats.first().peerId)
            assertEquals(50, reloaded.first().seatScores[peerC])
            assertFalse("Pending rebind marker should clear once rebind succeeds", marker.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
